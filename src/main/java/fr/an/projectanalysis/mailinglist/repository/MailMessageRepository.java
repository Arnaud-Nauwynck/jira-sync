package fr.an.projectanalysis.mailinglist.repository;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import fr.an.projectanalysis.mailinglist.client.dtos.SourceMailMessageDTO;
import fr.an.projectanalysis.mailinglist.configuration.MailingListSyncProperties;
import fr.an.projectanalysis.mailinglist.mapper.SourceMailMessageToAnnotatedMailMessageMapper;
import fr.an.projectanalysis.mailinglist.rest.dtos.MailMessageDTO;
import fr.an.projectanalysis.mailinglist.rest.dtos.MailMessageExtraFieldsDTO;
import fr.an.projectanalysis.mailinglist.rest.dtos.SenderCountDTO;
import fr.an.projectanalysis.service.MailingListChange;
import fr.an.projectanalysis.service.RecentChangeLogService;
import fr.an.projectanalysis.util.LockedPartition;
import fr.an.projectanalysis.util.RejectedChangeLines;
import jakarta.annotation.Nonnull;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Reads, writes and queries the mailing-list messages persisted to disk, partitioned by the month
 * of the mbox archive they come from, which may differ from the month of their Date header
 * ("archived={yyyy-MM}" sub-directories, e.g. "archived=2026-01" — see
 * {@code src/test/data/mailing-list/archived=2026-01/}), each holding:
 * - "data.ndjson.zip": a single-entry zip of the compacted snapshot of all messages in the partition
 *   (one JSON object per line).
 * - "changes.ndjson": an append-only log of inserts/updates/annotations recorded since the last
 *   {@link #compact}, one JSON object per line, shaped as
 *   {@code {"change":"create"|"update","data":<message>}} or
 *   {@code {"change":"updateAnnotation","messageId":<id>,"annotated":<extraFields>}} or
 *   {@code {"change":"removeAnnotation","messageId":<id>}}.
 * The effective state of a partition is the snapshot with the changes log replayed on top.
 * The {@link #UNKNOWN_MONTH} partition ("archived=unknown") is left out of date range queries.
 * <p>
 * Mirrors {@code fr.an.jira.github.repository.GitHubPullRequestRepository}'s on-disk format,
 * keyed by Message-ID instead of a PR number.
 * <p>
 * Messages are held and persisted in their type-safe {@link MailMessageDTO} (flattened/annotated)
 * shape; {@link #savePartitionData} is the only place a raw
 * {@link SourceMailMessageDTO} (mirroring the parsed mbox archive message) still comes in,
 * immediately converted via {@link SourceMailMessageToAnnotatedMailMessageMapper}.
 */
@Component
@Slf4j
public class MailMessageRepository {

    static final String PARTITION_PREFIX = "archived=";
    static final String UNKNOWN_MONTH = "unknown";
    private static final String UNKNOWN_USER = "unknown";
    private static final String SNAPSHOT_FILE = "data.ndjson.zip";
    private static final String SNAPSHOT_ENTRY = "data.ndjson";
    private static final String CHANGES_FILE = "changes.ndjson";
    private static final String STATS_FILE = "data-stats.json";

    private final ObjectMapper mapper;

    private final Path baseDir;

    /** Not null when Spring-managed; null when constructed directly by a one-off migration tool,
     * which should not feed the live "recent activity" feed. */
    private final RecentChangeLogService changeLogService;

    /** partition month ("yyyy-MM") -> (Message-ID -> current message), lazily loaded from disk. */
    private final Map<String, LockedPartition<String, MailMessageDTO>> partitions = new ConcurrentHashMap<>();

    /** partition month -> message count, and sender -> {count,minDate,maxDate}, loaded from {@value #STATS_FILE}
     * (or recomputed if missing) on first access, kept up to date incrementally as messages are created, and
     * re-persisted on compact/recompact.
     * Updated under the lock on {@code this}, which must be taken before any partition lock, never after. */
    private final Map<String, Integer> partitionCounts = new ConcurrentHashMap<>();
    private final Map<String, SenderStats> senderStats = new ConcurrentHashMap<>();
    private volatile boolean partitionCountsLoaded = false;

    /** Count, and earliest/latest message date, sent by a single sender (the raw {@code From} header). */
    public static class SenderStats {
        public int count;
        public OffsetDateTime minDate;
        public OffsetDateTime maxDate;

        void addDate(OffsetDateTime date) {
            count++;
            if (date == null) {
                return;
            }
            if (minDate == null || date.isBefore(minDate)) {
                minDate = date;
            }
            if (maxDate == null || date.isAfter(maxDate)) {
                maxDate = date;
            }
        }

        public SenderCountDTO toDTO(String sender) {
            return new SenderCountDTO(sender, count, minDate, maxDate);
        }
    }

    private static class StatsFile {
        public Map<String, Integer> partitionMonthCounts = new LinkedHashMap<>();
        public Map<String, SenderStats> senderStats = new LinkedHashMap<>();
    }

    @Autowired
    public MailMessageRepository(MailingListSyncProperties props, ObjectMapper mapper, RecentChangeLogService changeLogService) throws IOException {
        this(Path.of(props.getMailingListSyncLocalDir()).resolve("messages"), mapper, changeLogService);
    }

    public MailMessageRepository(Path baseDir, ObjectMapper mapper, RecentChangeLogService changeLogService) throws IOException {
        // dropping null-valued fields on write keeps the persisted ndjson files compact; the
        // injected mapper (used elsewhere, e.g. REST responses) is left untouched.
        this.mapper = mapper.rebuild()
                .changeDefaultPropertyInclusion(incl -> JsonInclude.Value.ALL_NON_NULL)
                .build();
        this.baseDir = baseDir;
        this.changeLogService = changeLogService;
        if (!Files.exists(baseDir)) {
            log.warn("baseDir {} does not exist for mailing-list messages, creating", baseDir);
            Files.createDirectories(baseDir);
        }
    }

    private void fireChange(String messageId, String subject, String changeType) {
        if (changeLogService != null) {
            changeLogService.addEvent(new MailingListChange(messageId, subject, changeType));
        }
    }

    /**
     * Maps each message to its persisted {@link MailMessageDTO} form and creates or updates it,
     * recording a "create" or "update" change in its partition. On update, the previously
     * persisted {@code annotated} data (not coming from the source mailing-list archive) is
     * carried over onto the newly mapped message; on insert, {@code annotated} is left null.
     */
    public void savePartitionData(String partition, List<SourceMailMessageDTO> partitionData) {
        if (partitionData.isEmpty()) {
            return;
        }
        List<MailMessageDTO> messages = new ArrayList<>(partitionData.size());
        for (SourceMailMessageDTO src : partitionData) {
            MailMessageDTO msg = SourceMailMessageToAnnotatedMailMessageMapper.from(src);
            requireMessageId(msg);
            messages.add(msg);
        }
        saveMessages(partition, messages);
    }

    /** Creates or updates the messages of one partition, carrying over their previous annotations. */
    private void saveMessages(String month, List<MailMessageDTO> messages) {
        ensurePartitionCountsLoaded();
        List<MailMessageDTO> created = new ArrayList<>();
        List<MailMessageDTO> updated = new ArrayList<>();
        synchronized (this) {
            partition(month).write(msgById -> {
                Map<String, MailMessageDTO> staged = new LinkedHashMap<>();
                List<MailMessageChangeRecord> chgRecords = new ArrayList<>(messages.size());
                for (MailMessageDTO msg : messages) {
                    MailMessageDTO previous = staged.containsKey(msg.messageId)
                            ? staged.get(msg.messageId) : msgById.get(msg.messageId);
                    if (previous == null) {
                        chgRecords.add(new CreateMailMessageChangeRecord(msg));
                        created.add(msg);
                    } else {
                        msg.annotated = previous.annotated;
                        chgRecords.add(new UpdateMailMessageChangeRecord(msg));
                        updated.add(msg);
                    }
                    staged.put(msg.messageId, msg);
                }
                appendChanges(month, chgRecords);
                msgById.putAll(staged);
                return null;
            });
            if (!created.isEmpty()) {
                partitionCounts.merge(month, created.size(), Integer::sum);
                for (MailMessageDTO msg : created) {
                    senderStats.computeIfAbsent(senderOf(msg), s -> new SenderStats()).addDate(msg.date);
                }
            }
        }
        created.forEach(msg -> fireChange(msg.messageId, msg.subject, "create"));
        updated.forEach(msg -> fireChange(msg.messageId, msg.subject, "update"));
    }

    public boolean exists(String messageId) {
        return findByMessageId(messageId) != null;
    }

    /** Matches the "{yyyy-MM-dd}-{messageId}" shape that mail-message-search-page.ts's "Open As Page"
     * link builds (see src/main/webapp .../mail-message-search-page.ts), capturing the "yyyy-MM"
     * partition month and the plain Message-ID separately. */
    private static final Pattern DATE_PREFIXED_KEY =
            java.util.regex.Pattern.compile("^(\\d{4}-\\d{2})-\\d{2}-(.+)$");

    /**
     * Reads a single message by Message-ID, or null if not found. When {@code key} carries the
     * "{yyyy-MM-dd}-{messageId}" date prefix (see {@link #DATE_PREFIXED_KEY}), the partition month
     * is inferred from it and only that single partition is loaded; otherwise (or if the hinted
     * partition doesn't have it) every partition is scanned, as before.
     */
    public MailMessageDTO findByMessageId(String key) {
        Location location = locate(key);
        return location != null ? location.message() : null;
    }

    /** A message, with the partition month actually holding it. */
    private record Location(String month, MailMessageDTO message) {
    }

    private Location locate(String key) {
        Matcher m = DATE_PREFIXED_KEY.matcher(key);
        String messageId = key;
        if (m.matches()) {
            messageId = m.group(2);
            MailMessageDTO found = partition(m.group(1)).get(messageId);
            if (found != null) {
                return new Location(m.group(1), found);
            }
        }
        for (String month : findAllPartitionMonths()) {
            MailMessageDTO found = partition(month).get(messageId);
            if (found != null) {
                return new Location(month, found);
            }
        }
        return null;
    }

    /** get by Message-ID, throws exception if not found. */
    @Nonnull
    public MailMessageDTO getByMessageId(String messageId) {
        MailMessageDTO found = findByMessageId(messageId);
        if (found == null) {
            throw new IllegalArgumentException("Mail message " + messageId + " not found");
        }
        return found;
    }

    /** Lists the Message-IDs of all messages currently stored on disk. */
    public List<String> findAllMessageIds() {
        List<String> ids = new ArrayList<>();
        for (String month : findAllPartitionMonths()) {
            ids.addAll(partition(month).keys());
        }
        return ids;
    }

    /** Reads all messages currently stored on disk, across all partitions. */
    public List<MailMessageDTO> findAll() {
        List<MailMessageDTO> all = new ArrayList<>();
        for (String month : findAllPartitionMonths()) {
            all.addAll(partition(month).values());
        }
        return all;
    }

    /** Lists the months ("yyyy-MM", or "unknown") of the partitions currently present on disk, sorted. */
    public List<String> findAllPartitionMonths() {
        if (!Files.exists(baseDir)) {
            return List.of();
        }
        try (Stream<Path> dirs = Files.list(baseDir)) {
            return dirs.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> name.startsWith(PARTITION_PREFIX))
                    .map(name -> name.substring(PARTITION_PREFIX.length()))
                    .sorted()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to list " + baseDir, e);
        }
    }

    /** Count of messages per "archived" (month) partition, from the in-memory stats (see {@link #STATS_FILE}). */
    public Map<String, Integer> countByPartitionMonth() {
        ensurePartitionCountsLoaded();
        return new LinkedHashMap<>(partitionCounts);
    }

    /** Count, and earliest/latest message date, per sender (the raw {@code From} header), from the in-memory
     * stats (see {@link #STATS_FILE}). */
    public Map<String, SenderStats> senderStats() {
        ensurePartitionCountsLoaded();
        return new LinkedHashMap<>(senderStats);
    }

    /** Loads {@link #partitionCounts} and {@link #senderStats} from {@value #STATS_FILE} on first call, or
     * recomputes and persists them from the partitions on disk when the file is missing/unreadable. */
    private void ensurePartitionCountsLoaded() {
        if (!partitionCountsLoaded) {
            loadPartitionCounts();
        }
    }

    private synchronized void loadPartitionCounts() {
        if (partitionCountsLoaded) {
            return;
        }
        Path statsFile = baseDir.resolve(STATS_FILE);
        if (Files.exists(statsFile)) {
            try {
                String json = Files.readString(statsFile, StandardCharsets.UTF_8);
                StatsFile loaded = mapper.readValue(json, StatsFile.class);
                if (loaded.partitionMonthCounts != null) {
                    partitionCounts.putAll(loaded.partitionMonthCounts);
                }
                if (loaded.senderStats != null) {
                    senderStats.putAll(loaded.senderStats);
                }
                partitionCountsLoaded = true;
                return;
            } catch (Exception e) {
                log.warn("failed to read {}, recomputing from partitions", statsFile, e);
            }
        }
        recomputePartitionStatsFromPartitions();
        partitionCountsLoaded = true;
        writePartitionCountsFile();
    }

    /** Recounts {@link #partitionCounts} and {@link #senderStats} from the partitions on disk, from scratch. */
    private void recomputePartitionStatsFromPartitions() {
        // a previous attempt may have failed half-way on a damaged partition: do not count twice
        partitionCounts.clear();
        senderStats.clear();
        for (String month : findAllPartitionMonths()) {
            List<MailMessageDTO> data = partition(month).values();
            partitionCounts.put(month, data.size());
            for (MailMessageDTO msg : data) {
                senderStats.computeIfAbsent(senderOf(msg), s -> new SenderStats()).addDate(msg.date);
            }
        }
    }

    private void writePartitionCountsFile() {
        try {
            Path statsFile = baseDir.resolve(STATS_FILE);
            StatsFile toWrite = new StatsFile();
            toWrite.partitionMonthCounts = new java.util.TreeMap<>(partitionCounts);
            toWrite.senderStats = new java.util.TreeMap<>(senderStats);
            String json = mapper.writeValueAsString(toWrite);
            Files.writeString(statsFile, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write " + STATS_FILE, e);
        }
    }

    private static String senderOf(MailMessageDTO msg) {
        String from = msg.from;
        return from != null && !from.isBlank() ? from : UNKNOWN_USER;
    }

    /** Streams every message whose partition month falls within [fromMonth, toMonth] to the callback. */
    public void scanMessages(String fromMonth, String toMonth, BiConsumer<String, MailMessageDTO> callback) {
        for (String month : findPartitionMonthsBetween(fromMonth, toMonth)) {
            for (MailMessageDTO msg : partition(month).values()) {
                callback.accept(month, msg);
            }
        }
    }

    @FunctionalInterface
    public interface StoppableMailMessageCallback {
        /** @return true to keep scanning further messages/partitions, false to stop the scan immediately. */
        boolean accept(String month, MailMessageDTO msg);
    }

    /**
     * Streams messages whose partition month falls within [fromMonth, toMonth], starting from the
     * most recent partition (toMonth) and working backwards towards fromMonth, stopping as soon as
     * the callback returns false (e.g. once a result limit is reached). This prunes partitions:
     * older partitions are never loaded once the callback is satisfied.
     */
    public void scanMessagesFromMostRecent(String fromMonth, String toMonth, StoppableMailMessageCallback callback) {
        List<String> partitions = findPartitionMonthsBetween(fromMonth, toMonth);
        for (int i = partitions.size() - 1; i >= 0; i--) {
            String month = partitions.get(i);
            for (MailMessageDTO msg : partition(month).values()) {
                if (!callback.accept(month, msg)) {
                    return;
                }
            }
        }
    }

    /** Lists the partition months within [fromMonth, toMonth] (both "yyyy-MM", either bound optional) that exist on disk. */
    public List<String> findPartitionMonthsBetween(String fromMonth, String toMonth) {
        List<String> res = new ArrayList<>();
        for (String month : findAllPartitionMonths()) {
            if (UNKNOWN_MONTH.equals(month)) {
                continue;
            }
            if ((fromMonth == null || month.compareTo(fromMonth) >= 0)
                    && (toMonth == null || month.compareTo(toMonth) <= 0)) {
                res.add(month);
            }
        }
        return res;
    }

    public void putAnnotation(String messageId, MailMessageExtraFieldsDTO annotated) {
        replaceAnnotation(messageId, "updateAnnotation", msg -> msg.annotated = annotated,
                msg -> new UpdateAnnotationMailMessageChangeRecord(msg.messageId, msg.annotated));
    }

    /** Atomically modifies the annotation of a message (created if absent). {@code mutator} receives a
     * private copy, and may be called again in case of a concurrent change. */
    public void mutateAnnotation(String messageId, Consumer<MailMessageExtraFieldsDTO> mutator) {
        replaceAnnotation(messageId, "updateAnnotation", msg -> mutator.accept(msg.annotatedOrCreate()),
                msg -> new UpdateAnnotationMailMessageChangeRecord(msg.messageId, msg.annotated));
    }

    public void removeAnnotation(String messageId) {
        replaceAnnotation(messageId, "removeAnnotation", msg -> msg.annotated = null,
                msg -> new RemoveAnnotationMailMessageChangeRecord(msg.messageId));
    }

    /** Returns the plain Message-ID of a key, without the "{yyyy-MM-dd}-" prefix of the UI "Open As Page" link. */
    public static String stripDatePrefix(String key) {
        Matcher m = DATE_PREFIXED_KEY.matcher(key);
        return m.matches() ? m.group(2) : key;
    }

    /**
     * Re-applies an annotation recovered from a rejected change line, to the partition actually holding the
     * message (the key may carry a date prefix). Not applied, and returns false, if the message is absent or
     * already has an annotation, which is newer than the recovered one and must not be overwritten.
     */
    public boolean recoverAnnotation(String key, MailMessageExtraFieldsDTO annotated) {
        Location location = locate(stripDatePrefix(key));
        if (location == null) {
            return false;
        }
        String month = location.month();
        String messageId = location.message().messageId;
        MailMessageDTO applied = partition(month).write(map -> {
            MailMessageDTO current = map.get(messageId);
            if (current == null || current.annotated != null) {
                return null;
            }
            MailMessageDTO copy = mapper.readValue(mapper.writeValueAsString(current), MailMessageDTO.class);
            copy.annotated = annotated;
            appendChange(month, new UpdateAnnotationMailMessageChangeRecord(messageId, annotated));
            map.put(messageId, copy);
            return copy;
        });
        if (applied == null) {
            return false;
        }
        fireChange(applied.messageId, applied.subject, "updateAnnotation");
        return true;
    }

    private void replaceAnnotation(String key, String changeType, Consumer<MailMessageDTO> change,
            Function<MailMessageDTO, MailMessageChangeRecord> toChangeRecord) {
        Location location = locate(key);
        if (location == null) {
            throw new IllegalArgumentException("Mail message " + key + " not found");
        }
        String month = location.month();
        MailMessageDTO msg = partition(month).replace(location.message().messageId, current -> {
            MailMessageDTO copy = mapper.readValue(mapper.writeValueAsString(current), MailMessageDTO.class);
            change.accept(copy);
            return copy;
        }, updated -> appendChange(month, toChangeRecord.apply(updated)));
        fireChange(msg.messageId, msg.subject, changeType);
    }

    /** Folds the pending changes log into a fresh compacted snapshot, then clears the changes log
     * and re-persists the partition/sender stats (see {@value #STATS_FILE}). */
    public void compact(String month) {
        partition(month).compact();
        updatePartitionCount(month);
    }

    /** Compacts all partitions, then recounts the stats from the partitions so any earlier drift is healed. */
    public void compactAll() {
        for (String month : findAllPartitionMonths()) {
            try {
                compact(month);
            } catch (Exception ex) {
                log.error("Failed to compact partition {}, continuing with the others", partitionDirName(month), ex);
            }
        }
        rebuildPartitionStats();
    }

    /** Recounts and re-persists {@link #partitionCounts} and {@link #senderStats} from the partitions on disk. */
    private void rebuildPartitionStats() {
        ensurePartitionCountsLoaded();
        synchronized (this) {
            recomputePartitionStatsFromPartitions();
            writePartitionCountsFile();
        }
    }

    /**
     * Discards any cached in-memory state for the partition, reloads it from disk (snapshot +
     * replayed changes), then rewrites the compacted snapshot and clears the changes log.
     */
    public void recompact(String month) {
        partition(month).recompact();
        updatePartitionCount(month);
    }

    private void updatePartitionCount(String month) {
        ensurePartitionCountsLoaded();
        synchronized (this) {
            partitionCounts.put(month, partition(month).size());
            writePartitionCountsFile();
        }
    }

    public void recompactAll() {
        for (String month : findAllPartitionMonths()) {
            try {
                recompact(month);
            } catch (Exception ex) {
                log.error("Failed to recompact partition {}, continuing with the others", partitionDirName(month), ex);
            }
        }
    }

    private void clearChangesFile(String month) {
        try {
            Files.deleteIfExists(changesFile(month));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to clear changes log for " + partitionDirName(month), e);
        }
    }

    private static String requireMessageId(MailMessageDTO msg) {
        String messageId = msg.messageId;
        if (messageId == null || messageId.isBlank()) {
            throw new IllegalArgumentException("mail message is missing its 'messageId' field");
        }
        return messageId;
    }

    private LockedPartition<String, MailMessageDTO> partition(String month) {
        return partitions.computeIfAbsent(month, m -> new LockedPartition<>(
                () -> readPartitionFromDisk(m),
                messages -> writeSnapshot(m, messages),
                () -> clearChangesFile(m)));
    }

    private Map<String, MailMessageDTO> readPartitionFromDisk(String month) {
        Map<String, MailMessageDTO> result = new LinkedHashMap<>();
        try {
            readSnapshot(month, result);
        } catch (Exception ex) {
            // never cache a partial partition: compaction would overwrite the snapshot with it
            throw new RuntimeException("Failed to read mail message snapshot "
                    + snapshotFile(month) + " of partition " + partitionDirName(month), ex);
        }
        replayChanges(month, result);
        return result;
    }

    private void readSnapshot(String month, Map<String, MailMessageDTO> target) {
        Path zipFile = snapshotFile(month);
        if (!Files.exists(zipFile)) {
            return;
        }
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile), StandardCharsets.UTF_8)) {
            ZipEntry entry = zis.getNextEntry();
            if (entry == null) {
                // writeSnapshot() always writes an entry: the file is damaged, not an empty partition
                throw new IOException("no zip entry, empty or corrupted file");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(zis, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                MailMessageDTO msg = mapper.readValue(line, MailMessageDTO.class);
                target.put(msg.messageId, msg);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read snapshot " + zipFile, e);
        }
    }

    public enum MailMessageChangeType {
        create,
        update,
        updateAnnotation,
        removeAnnotation
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "change")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = CreateMailMessageChangeRecord.class, name = "create"),
            @JsonSubTypes.Type(value = UpdateMailMessageChangeRecord.class, name = "update"),
            @JsonSubTypes.Type(value = UpdateAnnotationMailMessageChangeRecord.class, name = "updateAnnotation"),
            @JsonSubTypes.Type(value = RemoveAnnotationMailMessageChangeRecord.class, name = "removeAnnotation")
    })
    public static abstract class MailMessageChangeRecord {
        public abstract MailMessageChangeType getChange();
        public abstract String messageId();
    }

    @AllArgsConstructor
    public static class CreateMailMessageChangeRecord extends MailMessageChangeRecord {
        public MailMessageDTO data;

        @Override
        public MailMessageChangeType getChange() { return MailMessageChangeType.create; }

        @Override
        public String messageId() { return data.messageId; }
    }

    @AllArgsConstructor
    public static class UpdateMailMessageChangeRecord extends MailMessageChangeRecord {
        public MailMessageDTO data;

        @Override
        public MailMessageChangeType getChange() { return MailMessageChangeType.update; }

        @Override
        public String messageId() { return data.messageId; }
    }

    @AllArgsConstructor
    public static class UpdateAnnotationMailMessageChangeRecord extends MailMessageChangeRecord {
        public String messageId;
        public MailMessageExtraFieldsDTO annotated;

        @Override
        public MailMessageChangeType getChange() { return MailMessageChangeType.updateAnnotation; }

        @Override
        public String messageId() { return messageId; }
    }

    @AllArgsConstructor
    public static class RemoveAnnotationMailMessageChangeRecord extends MailMessageChangeRecord {
        public String messageId;

        @Override
        public MailMessageChangeType getChange() { return MailMessageChangeType.removeAnnotation; }

        @Override
        public String messageId() { return messageId; }
    }

    private void replayChanges(String month, Map<String, MailMessageDTO> msgByMessageId) {
        Path file = changesFile(month);
        if (!Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                MailMessageChangeRecord rec;
                try {
                    rec = mapper.readValue(line, MailMessageChangeRecord.class);
                } catch(Exception ex) {
                    log.error("Failed to reload a change of " + file + ", keeping it in "
                            + RejectedChangeLines.REJECTED_FILE + ", line:\n" + line + "\n", ex);
                    RejectedChangeLines.keep(file, line);
                    continue;
                }
                if (rec instanceof CreateMailMessageChangeRecord chg) {
                    msgByMessageId.put(chg.data.messageId, chg.data);
                } else if (rec instanceof UpdateMailMessageChangeRecord chg) {
                    msgByMessageId.put(chg.data.messageId, chg.data);
                } else if (rec instanceof UpdateAnnotationMailMessageChangeRecord chg) {
                    MailMessageDTO prev = msgByMessageId.get(chg.messageId);
                    if (prev != null) {
                        prev.annotated = chg.annotated;
                    } else {
                        keepOrphanChange(file, line);
                    }
                } else if (rec instanceof RemoveAnnotationMailMessageChangeRecord chg) {
                    MailMessageDTO prev = msgByMessageId.get(chg.messageId);
                    if (prev != null) {
                        prev.annotated = null;
                    } else {
                        keepOrphanChange(file, line);
                    }
                } else {
                    log.warn("unexpected change type " + rec.getChange() + " in file '" + file + "' ... ignore");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read changes log " + file, e);
        }
    }

    /** An annotation change of a message absent from this partition: keep it, compaction would lose it. */
    private void keepOrphanChange(Path changesFile, String line) {
        log.warn("No message for a change of {}, keeping it in {}, line:\n{}",
                changesFile, RejectedChangeLines.REJECTED_FILE, line);
        RejectedChangeLines.keep(changesFile, line);
    }

    private void appendChange(String month, MailMessageChangeRecord chgRecord) {
        appendChanges(month, List.of(chgRecord));
    }

    private void appendChanges(String month, Collection<MailMessageChangeRecord> chgRecords) {
        StringBuilder sb = new StringBuilder();
        for (MailMessageChangeRecord chgRecord : chgRecords) {
            sb.append(mapper.writeValueAsString(chgRecord)).append("\n");
        }
        String appendText = sb.toString();
        try {
            Files.createDirectories(partitionDir(month));
            Files.writeString(changesFile(month), appendText, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to append changes in " + partitionDirName(month), e);
        }
    }

    private void writeSnapshot(String month, Collection<MailMessageDTO> messages) {
        Path dir = partitionDir(month);
        Path zipFile = snapshotFile(month);
        Path tmpFile = dir.resolve(SNAPSHOT_FILE + ".tmp");
        try {
            Files.createDirectories(dir);
            try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tmpFile), StandardCharsets.UTF_8)) {
                zos.putNextEntry(new ZipEntry(SNAPSHOT_ENTRY));
                Writer writer = new OutputStreamWriter(zos, StandardCharsets.UTF_8);
                for (MailMessageDTO msg : messages) {
                    writer.write(mapper.writeValueAsString(msg));
                    writer.write("\n");
                }
                writer.flush();
                zos.closeEntry();
            }
            Files.move(tmpFile, zipFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write snapshot for " + partitionDirName(month), e);
        }
    }

    private Path partitionDir(String month) {
        return baseDir.resolve(partitionDirName(month));
    }

    private Path snapshotFile(String month) {
        return partitionDir(month).resolve(SNAPSHOT_FILE);
    }

    /** Path of the changes log of a partition (its rejected lines are kept next to it, see {@link RejectedChangeLines}). */
    public Path changesFile(String month) {
        return partitionDir(month).resolve(CHANGES_FILE);
    }

    static String partitionDirName(String month) {
        return PARTITION_PREFIX + month;
    }

}
