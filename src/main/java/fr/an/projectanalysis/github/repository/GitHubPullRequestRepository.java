package fr.an.projectanalysis.github.repository;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import fr.an.projectanalysis.github.configuration.GitHubSyncProperties;
import fr.an.projectanalysis.github.rest.dtos.GitHubPullRequestDTO;
import fr.an.projectanalysis.github.rest.dtos.GitHubPullRequestExtraFieldsDTO;
import fr.an.projectanalysis.github.rest.dtos.YearCountDTO;
import fr.an.projectanalysis.service.GithubPRChange;
import fr.an.projectanalysis.service.RecentChangeLogService;
import fr.an.projectanalysis.util.LockedPartition;
import fr.an.projectanalysis.util.RejectedChangeLines;
import fr.an.projectanalysis.util.YearPartitionUtils;
import jakarta.annotation.Nonnull;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Reads, writes and queries the GitHub pull requests persisted to disk, partitioned by PR
 * creation year ("created_year={yyyy}" sub-directories), each holding:
 * - "data.ndjson.zip": a single-entry zip of the compacted snapshot of all PRs in the partition
 *   (one JSON object per line).
 * - "changes.ndjson": an append-only log of inserts/updates recorded since the last
 *   {@link #compact}, one JSON object per line, shaped as {@code {"change":"create"|"update","data":<pr>}}.
 * The effective state of a partition is the snapshot with the changes log replayed on top.
 * Partitions are identified by their year as an {@code int}; PRs with a missing/unparsable
 * "created" date fall into the {@link #UNKNOWN_YEAR} partition ("created_year=unknown").
 * <p>
 */
@Component
@Slf4j
public class GitHubPullRequestRepository {

    static final int UNKNOWN_YEAR = YearPartitionUtils.UNKNOWN_YEAR;
    private static final String STATS_FILE = YearPartitionUtils.STATS_FILE;

    private final ObjectMapper mapper;

    private final Path baseDir;

    /** Not null when Spring-managed; null when constructed directly by a one-off migration tool,
     * which should not feed the live "recent activity" feed. */
    private final RecentChangeLogService changeLogService;

    /** partition year -> (PR number -> current PR), lazily loaded from disk and kept up to date. */
    private final Map<Integer, LockedPartition<Integer, GitHubPullRequestDTO>> partitions = new ConcurrentHashMap<>();

    /** partition year -> PR count/min/max number, loaded from {@value #STATS_FILE} (or recomputed if missing)
     * on first access, kept up to date incrementally as PRs are created, and re-persisted on compact/recompact.
     * Updated under the lock on {@code this}, which must be taken before any partition lock, never after. */
    private final Map<Integer, PartitionIndexes> partitionStats = new ConcurrentHashMap<>();
    private volatile boolean partitionStatsLoaded = false;

    /** Count, and lowest/highest PR number, of the PRs in a single partition. PR numbers are sequential, so
     * min/max give a cheap sense of the partition's covered range without listing every PR. */
    public static class PartitionIndexes {
        public int count;
        public Integer minId;
        public Integer maxId;

        void addId(int id) {
            count++;
            if (minId == null || id < minId) {
                minId = id;
            }
            if (maxId == null || id > maxId) {
                maxId = id;
            }
        }

        public YearCountDTO toDTO(int year) {
            return new YearCountDTO(year, count, minId, maxId);
        }
    }

    private static class StatsFile {
        public Map<Integer, PartitionIndexes> partitionStats = new LinkedHashMap<>();
    }

    @Autowired
    public GitHubPullRequestRepository(GitHubSyncProperties props, ObjectMapper mapper, RecentChangeLogService changeLogService) throws IOException {
        this(Path.of(props.getGithubSyncLocalDir()).resolve("pulls"), mapper, changeLogService);
    }

    public GitHubPullRequestRepository(Path baseDir, ObjectMapper mapper) throws IOException {
        this(baseDir, mapper, null);
    }

    public GitHubPullRequestRepository(Path baseDir, ObjectMapper mapper, RecentChangeLogService changeLogService) throws IOException {
        // dropping null-valued fields on write keeps the persisted ndjson files compact; the
        // injected mapper (used elsewhere, e.g. REST responses) is left untouched.
        this.mapper = mapper.rebuild()
                .changeDefaultPropertyInclusion(incl -> JsonInclude.Value.ALL_NON_NULL)
                .build();
        this.baseDir = baseDir;
        this.changeLogService = changeLogService;
        if (!Files.exists(baseDir)) {
            log.warn("baseDir {} does not exist for github pulls, creating", baseDir);
            Files.createDirectories(baseDir);
        }
    }

    private void fireChange(int number, String changeType) {
        if (changeLogService != null) {
            changeLogService.addEvent(new GithubPRChange(number, changeType));
        }
    }

    /**
     * Maps the pull request to its {@link GitHubPullRequestDTO} form and creates or updates it,
     * recording a "create" or "update" change in its partition. On update, the previously
     * persisted {@code annotated} data (not coming from the source GitHub server) is carried over
     * onto the newly mapped PR; on insert, {@code annotated} is left null.
     */
    public void save(GitHubPullRequestDTO pr) {
        int number = requireNumber(pr);
        int year = partitionYearOf(pr);
        ensurePartitionStatsLoaded();
        boolean created;
        synchronized (this) {
            created = partition(year).write(prByNumber -> {
                GitHubPullRequestDTO previous = prByNumber.get(number);
                PullRequestChangeRecord chgRecord;
                if (previous == null) {
                    chgRecord = new CreatePullRequestChangeRecord(pr);
                } else {
                    pr.annotated = previous.annotated;
                    chgRecord = new UpdatePullRequestChangeRecord(pr);
                }
                appendChange(year, chgRecord);
                prByNumber.put(number, pr);
                return previous == null;
            });
            if (created) {
                partitionStats.computeIfAbsent(year, y -> new PartitionIndexes()).addId(number);
            }
        }
        fireChange(number, created ? "create" : "update");
    }

    public boolean exists(int number) {
        return findByNumber(number) != null;
    }

    /**
     * Reads a single PR by number, or null if not found. Uses the per-partition min/max PR-number
     * index ({@link #partitionStats}) to load (from disk, if not already cached) only the partitions
     * whose range could contain the number, instead of every partition.
     */
    public GitHubPullRequestDTO findByNumber(int number) {
        ensurePartitionStatsLoaded();
        for (Map.Entry<Integer, PartitionIndexes> entry : partitionStats.entrySet()) {
            PartitionIndexes stats = entry.getValue();
            if (stats.minId == null || stats.maxId == null || number < stats.minId || number > stats.maxId) {
                continue;
            }
            GitHubPullRequestDTO found = partition(entry.getKey()).get(number);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** get by number, throws exception if not found. */
    @Nonnull
    public GitHubPullRequestDTO getByNumber(int number) {
        GitHubPullRequestDTO found = findByNumber(number);
        if (found == null) {
            throw new IllegalArgumentException("Pull request #" + number + " not found");
        }
        return found;
    }

    /** Lists the numbers of all PRs currently stored on disk. */
    public List<Integer> findAllNumbers() {
        List<Integer> numbers = new ArrayList<>();
        for (int year : findAllPartitionYears()) {
            numbers.addAll(partition(year).keys());
        }
        return numbers;
    }

    /** Reads all PRs currently stored on disk, across all partitions. */
    public List<GitHubPullRequestDTO> findAll() {
        List<GitHubPullRequestDTO> all = new ArrayList<>();
        for (int year : findAllPartitionYears()) {
            all.addAll(partition(year).values());
        }
        return all;
    }

    /**
     * Dumps the number and last-known {@code updatedAt} of every PR currently stored locally,
     * across all partitions. Used by the initial-load sync to tell, for each PR number in the
     * repo's number range, whether it still needs to be fetched (i.e. is absent from this map) —
     * see {@code GitHubPrSyncRunner#initialLoad}.
     */
    public Map<Integer, Instant> listAllPRNumberWithUpdateTime() {
        Map<Integer, Instant> res = new LinkedHashMap<>();
        for (int year : findAllPartitionYears()) {
            for (GitHubPullRequestDTO pr : partition(year).values()) {
                res.put(pr.number, parseInstantOrNull(pr.updatedAt));
            }
        }
        return res;
    }

    private static Instant parseInstantOrNull(String isoInstant) {
        if (isoInstant == null) {
            return null;
        }
        try {
            return Instant.parse(isoInstant);
        } catch (Exception e) {
            return null;
        }
    }

    /** Streams every PR whose "created_year" partition falls within [fromYear, toYear] to the callback. */
    public void scanPullRequests(int fromYear, int toYear, BiConsumer<Integer, GitHubPullRequestDTO> callback) {
        for (int year : findPartitionYearBetween(fromYear, toYear)) {
            for (GitHubPullRequestDTO pr : partition(year).values()) {
                callback.accept(year, pr);
            }
        }
    }

    @FunctionalInterface
    public interface StoppablePullRequestCallback {
        /** @return true to keep scanning further PRs/partitions, false to stop the scan immediately. */
        boolean accept(int year, GitHubPullRequestDTO pr);
    }

    /**
     * Streams PRs whose "created_year" partition falls within [fromYear, toYear], starting from the
     * most recent partition (toYear) and working backwards towards fromYear, stopping as soon as the
     * callback returns false (e.g. once a result limit is reached). This prunes partitions: older
     * partitions are never loaded once the callback is satisfied.
     */
    public void scanPullRequestsFromMostRecent(int fromYear, int toYear, StoppablePullRequestCallback callback) {
        List<Integer> partitions = findPartitionYearBetween(fromYear, toYear);
        for (int i = partitions.size() - 1; i >= 0; i--) {
            int year = partitions.get(i);
            for (GitHubPullRequestDTO pr : partition(year).values()) {
                if (!callback.accept(year, pr)) {
                    return;
                }
            }
        }
    }

    /** Lists the PRs in a single "created_year" partition matching the given filter. */
    public List<GitHubPullRequestDTO> findByPartitionYear(int year, Predicate<GitHubPullRequestDTO> filter) {
        List<GitHubPullRequestDTO> result = new ArrayList<>();
        for (GitHubPullRequestDTO pr : partition(year).values()) {
            if (filter == null || filter.test(pr)) {
                result.add(pr);
            }
        }
        return result;
    }

    /** Lists the partition years within [fromYear, toYear] that currently exist on disk. */
    public List<Integer> findPartitionYearBetween(int fromYear, int toYear) {
        return YearPartitionUtils.findPartitionYearBetween(baseDir, fromYear, toYear);
    }

    /** Lists the years of the "created_year=yyyy" partitions currently present on disk. */
    public List<Integer> findAllPartitionYears() {
        return YearPartitionUtils.findAllPartitionYears(baseDir);
    }

    /** Count, and lowest/highest PR number, per "created_year" partition, from the in-memory stats
     * (see {@link #STATS_FILE}). */
    public Map<Integer, PartitionIndexes> partitionStats() {
        ensurePartitionStatsLoaded();
        return new LinkedHashMap<>(partitionStats);
    }

    /** Loads {@link #partitionStats} from {@value #STATS_FILE} on first call, or recomputes and persists it
     * from the partitions on disk when the file is missing/unreadable. */
    private void ensurePartitionStatsLoaded() {
        if (!partitionStatsLoaded) {
            loadPartitionStats();
        }
    }

    private synchronized void loadPartitionStats() {
        if (partitionStatsLoaded) {
            return;
        }
        Path statsFile = baseDir.resolve(STATS_FILE);
        StatsFile loaded = YearPartitionUtils.readJsonFileOrNull(mapper, statsFile, StatsFile.class, log);
        if (loaded != null) {
            if (loaded.partitionStats != null) {
                partitionStats.putAll(loaded.partitionStats);
            }
            reconcileLoadedPartitionStats();
            partitionStatsLoaded = true;
            return;
        }
        recomputeAllPartitionStats();
        partitionStatsLoaded = true;
        writePartitionStatsFile();
    }

    /** Corrects the stats read from {@value #STATS_FILE}, which can lag behind the partitions after an
     * interrupted sync: a partition absent from the stats, or with pending changes not yet compacted, is
     * recomputed (loading it); entries of partitions no longer on disk are dropped. Other partitions keep
     * their cheap, stats-only load. */
    private void reconcileLoadedPartitionStats() {
        List<Integer> yearsOnDisk = findAllPartitionYears();
        boolean changed = partitionStats.keySet().retainAll(yearsOnDisk);
        for (int year : yearsOnDisk) {
            if (!partitionStats.containsKey(year) || YearPartitionUtils.hasPendingChanges(baseDir, year)) {
                partitionStats.put(year, recomputePartitionStats(year));
                changed = true;
            }
        }
        if (changed) {
            writePartitionStatsFile();
        }
    }

    private void recomputeAllPartitionStats() {
        for (int year : findAllPartitionYears()) {
            partitionStats.put(year, recomputePartitionStats(year));
        }
    }

    private PartitionIndexes recomputePartitionStats(int year) {
        PartitionIndexes stats = new PartitionIndexes();
        for (GitHubPullRequestDTO pr : partition(year).values()) {
            stats.addId(pr.number);
        }
        return stats;
    }

    private void writePartitionStatsFile() {
        try {
            Path statsFile = baseDir.resolve(STATS_FILE);
            StatsFile toWrite = new StatsFile();
            toWrite.partitionStats = new java.util.TreeMap<>(partitionStats);
            String json = mapper.writeValueAsString(toWrite);
            Files.writeString(statsFile, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write " + STATS_FILE, e);
        }
    }

    /** Atomically modifies a pull request. {@code updateCallback} receives a private copy, and may be
     * called again in case of a concurrent change. */
    public void mutateIssue(int number, Consumer<GitHubPullRequestDTO> updateCallback) {
        int year = partitionYearOf(getByNumber(number));
        partition(year).replace(number, current -> {
            GitHubPullRequestDTO copy = mapper.readValue(mapper.writeValueAsString(current), GitHubPullRequestDTO.class);
            updateCallback.accept(copy);
            return copy;
        }, updated -> appendChange(year, new UpdatePullRequestChangeRecord(updated)));
        fireChange(number, "update");
    }


    /** Folds the pending changes log into a fresh compacted snapshot, then clears the changes log
     * and re-persists the partition stats (see {@value #STATS_FILE}). */
    public void compact(int year) {
        partition(year).compact();
        updatePartitionStats(year);
    }

    public void compactAll() {
        for (int year : findAllPartitionYears()) {
            try {
                compact(year);
            } catch (Exception ex) {
                log.error("Failed to compact partition {}, continuing with the others", partitionDirName(year), ex);
            }
        }
    }

    /**
     * Discards any cached in-memory state for the partition, reloads it from disk (snapshot +
     * replayed changes), then rewrites the compacted snapshot, clears the changes log, and
     * re-persists the partition stats (see {@value #STATS_FILE}).
     */
    public void recompact(int year) {
        partition(year).recompact();
        updatePartitionStats(year);
    }

    private void updatePartitionStats(int year) {
        ensurePartitionStatsLoaded();
        synchronized (this) {
            partitionStats.put(year, recomputePartitionStats(year));
            writePartitionStatsFile();
        }
    }

    public void recompactAll() {
        for (int year : findAllPartitionYears()) {
            try {
                recompact(year);
            } catch (Exception ex) {
                log.error("Failed to recompact partition {}, continuing with the others", partitionDirName(year), ex);
            }
        }
    }

    private void clearChangesFile(int year) {
        try {
            Files.deleteIfExists(changesFile(year));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to clear changes log for " + partitionDirName(year), e);
        }
    }

    static int partitionYearOf(GitHubPullRequestDTO pr) {
        String created = pr.createdAt;
        if (created != null && created.length() >= 4) {
            try {
                return Integer.parseInt(created.substring(0, 4));
            } catch (NumberFormatException ignored) {
                // fall through to UNKNOWN_YEAR
            }
        }
        return UNKNOWN_YEAR;
    }

    private static int requireNumber(GitHubPullRequestDTO pr) {
        if (pr.number <= 0) {
            throw new IllegalArgumentException("pull request is missing its 'number' field");
        }
        return pr.number;
    }

    private LockedPartition<Integer, GitHubPullRequestDTO> partition(int year) {
        return partitions.computeIfAbsent(year, y -> new LockedPartition<>(
                () -> readPartitionFromDisk(y),
                prs -> writeSnapshot(y, prs),
                () -> clearChangesFile(y)));
    }

    private Map<Integer, GitHubPullRequestDTO> readPartitionFromDisk(int year) {
        Map<Integer, GitHubPullRequestDTO> result = new LinkedHashMap<>();
        try {
            readSnapshot(year, result);
        } catch (Exception ex) {
            // never cache a partial partition: compaction would overwrite the snapshot with it
            throw new RuntimeException("Failed to read pull request snapshot "
                    + YearPartitionUtils.snapshotFile(baseDir, year) + " of partition " + partitionDirName(year), ex);
        }
        replayChanges(year, result);
        return result;
    }

    private void readSnapshot(int year, Map<Integer, GitHubPullRequestDTO> target) {
        YearPartitionUtils.readSnapshot(mapper, baseDir, year, GitHubPullRequestDTO.class, pr -> pr.number, target);
    }

    public enum PullRequestChangeType {
        create,
        update,
        updateAnnotation,
        removeAnnotation
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "change")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = CreatePullRequestChangeRecord.class, name = "create"),
            @JsonSubTypes.Type(value = UpdatePullRequestChangeRecord.class, name = "update"),
            @JsonSubTypes.Type(value = UpdateAnnotationPullRequestChangeRecord.class, name = "updateAnnotation"),
            @JsonSubTypes.Type(value = RemoveAnnotationPullRequestChangeRecord.class, name = "removeAnnotation")
    })
    public static abstract class PullRequestChangeRecord {
        public abstract PullRequestChangeType getChange();
        public abstract int number();
    }

    @AllArgsConstructor
    public static class CreatePullRequestChangeRecord extends PullRequestChangeRecord {
        public GitHubPullRequestDTO data;

        @Override
        public PullRequestChangeType getChange() { return PullRequestChangeType.create; }

        @Override
        public int number() { return data.number; }
    }

    @AllArgsConstructor
    public static class UpdatePullRequestChangeRecord extends PullRequestChangeRecord {
        public GitHubPullRequestDTO data;

        @Override
        public PullRequestChangeType getChange() { return PullRequestChangeType.update; }

        @Override
        public int number() { return data.number; }
    }

    @AllArgsConstructor
    public static class UpdateAnnotationPullRequestChangeRecord extends PullRequestChangeRecord {
        public int number;
        public GitHubPullRequestExtraFieldsDTO annotated;

        @Override
        public PullRequestChangeType getChange() { return PullRequestChangeType.updateAnnotation; }

        @Override
        public int number() { return number; }
    }

    @AllArgsConstructor
    public static class RemoveAnnotationPullRequestChangeRecord extends PullRequestChangeRecord {
        public int number;

        @Override
        public PullRequestChangeType getChange() { return PullRequestChangeType.removeAnnotation; }

        @Override
        public int number() { return number; }
    }

    private void replayChanges(int year, Map<Integer, GitHubPullRequestDTO> prByNumber) {
        Path file = changesFile(year);
        if (!Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                PullRequestChangeRecord rec;
                try {
                    rec = mapper.readValue(line, PullRequestChangeRecord.class);
                } catch(Exception ex) {
                    log.error("Failed to reload a change of " + file + ", keeping it in "
                            + RejectedChangeLines.REJECTED_FILE + ", line:\n" + line + "\n", ex);
                    RejectedChangeLines.keep(file, line);
                    continue;
                }
                if (rec instanceof CreatePullRequestChangeRecord chg) {
                    prByNumber.put(chg.data.number, chg.data);
                } else if (rec instanceof UpdatePullRequestChangeRecord chg) {
                    prByNumber.put(chg.data.number, chg.data);
                } else if (rec instanceof UpdateAnnotationPullRequestChangeRecord chg) {
                    GitHubPullRequestDTO prev = prByNumber.get(chg.number);
                    if (prev != null) {
                        prev.annotated = chg.annotated;
                    } else {
                        keepOrphanChange(file, line);
                    }
                } else if (rec instanceof RemoveAnnotationPullRequestChangeRecord chg) {
                    GitHubPullRequestDTO prev = prByNumber.get(chg.number);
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

    /** An annotation change of a PR absent from this partition: keep it, compaction would lose it. */
    private void keepOrphanChange(Path changesFile, String line) {
        log.warn("No pull request for a change of {}, keeping it in {}, line:\n{}",
                changesFile, RejectedChangeLines.REJECTED_FILE, line);
        RejectedChangeLines.keep(changesFile, line);
    }

    private void appendChange(int year, PullRequestChangeRecord chgRecord) {
        YearPartitionUtils.appendChangeLine(mapper, baseDir, year, chgRecord, "#" + chgRecord.number());
    }

    private void writeSnapshot(int year, Collection<GitHubPullRequestDTO> prs) {
        YearPartitionUtils.writeSnapshot(mapper, baseDir, year, prs);
    }

    private Path changesFile(int year) {
        return YearPartitionUtils.changesFile(baseDir, year);
    }

    static String partitionDirName(int year) {
        return YearPartitionUtils.partitionDirName(year);
    }
}
