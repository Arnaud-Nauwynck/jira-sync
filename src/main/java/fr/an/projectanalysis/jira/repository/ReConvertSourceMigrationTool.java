package fr.an.projectanalysis.jira.repository;

import fr.an.projectanalysis.jira.mapper.SourceJiraToAnnotatedIssueMapper;
import fr.an.projectanalysis.jira.rest.dtos.JiraIssueDTO;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.ZipInputStream;

/**
 * Re-runs {@link SourceJiraToAnnotatedIssueMapper} over the raw-source partitions set aside by
 * {@link JiraIssueAnnotateMigration} ("issues/created_year={yyyy}/data-source.ndjson.gz", still a
 * single-entry zip container despite the ".gz" name), merging the result into the annotated snapshot
 * ("data.ndjson.zip").
 * <p>
 * Useful after a change to the mapper or to the {@link JiraIssueDTO} shape (e.g. a removed field):
 * lets the annotated snapshot be re-derived from the raw source without re-fetching from the Jira
 * server. The source files are not updated by later syncs, so the current snapshot stays the
 * reference (see {@link ReConvertPartitionMerger}), and is backed up before being replaced.
 * A partition having a record which can not be converted is left untouched.
 * Pending "changes.ndjson" logs are left in place, to be replayed over the new snapshot.
 * <p>
 * Run manually, e.g. {@code java -cp ... fr.an.jira.repository.ReConvertSourceMigrationTool [jiraSyncLocalDir]}
 * (defaults to "/home/arnaud/spark/spark-jira", matching {@code jira.out}/"issues"). Does not run
 * automatically at application startup.
 */
public class ReConvertSourceMigrationTool {

    private static final String SOURCE_FILE = "data-source.ndjson.gz";
    private static final String SNAPSHOT_FILE = "data.ndjson.zip";
    private static final DateTimeFormatter BACKUP_TIMESTAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    public static void main(String[] args) throws Exception {
        String jiraBaseDir = args.length > 0 ? args[0] : "/home/arnaud/spark/spark-jira";
        Path issuesDir = Path.of(jiraBaseDir).resolve("issues");
        ObjectMapper mapper = JsonMapper.builder().build();
        JiraIssueRepository repository = new JiraIssueRepository(issuesDir, mapper);
        if (!new ReConvertSourceMigrationTool(repository, mapper, issuesDir).reconvertAll()) {
            System.exit(1);
        }
    }

    private final JiraIssueRepository repository;
    private final ObjectMapper mapper;
    private final Path issuesDir;

    public ReConvertSourceMigrationTool(JiraIssueRepository repository, ObjectMapper mapper, Path issuesDir) {
        this.repository = repository;
        this.mapper = mapper;
        this.issuesDir = issuesDir;
    }

    /** @return false if some partition could not be re-converted */
    public boolean reconvertAll() {
        List<Integer> years = repository.findAllPartitionYears().stream()
                .filter(year -> Files.exists(sourceFile(year)))
                .collect(Collectors.toList());
        if (years.isEmpty()) {
            System.out.println("no " + SOURCE_FILE + " partitions found under " + issuesDir);
            return true;
        }
        int writtenCount = 0;
        for (int year : years) {
            try {
                if (reconvertPartition(year)) {
                    writtenCount++;
                }
            } catch (RuntimeException ex) {
                System.out.println("failed to re-convert " + JiraIssueRepository.partitionDirName(year)
                        + ": " + ex);
            }
        }
        System.out.printf("re-conversion done: %d/%d partitions rewritten%n", writtenCount, years.size());
        return writtenCount == years.size();
    }

    private boolean reconvertPartition(int year) {
        // The previous snapshot is read as raw lines rather than through the repository's typed read:
        // the "fields" shape may have changed since it was written.
        ReConvertPartitionMerger.Result result = new ReConvertPartitionMerger(mapper)
                .merge(readNdjsonZip(snapshotFile(year)), readNdjsonZip(sourceFile(year)));
        String partitionName = JiraIssueRepository.partitionDirName(year);
        result.failures.forEach(failure -> System.out.println("cannot convert " + failure));
        System.out.printf("%s: %d re-converted, %d kept from snapshot, %d failed%n",
                partitionName, result.reconvertedCount, result.keptCount, result.failures.size());
        if (!result.isWritable()) {
            System.out.println(partitionName + " NOT written, fetch again from Jira: "
                    + String.join(", ", result.unresolved));
            return false;
        }
        backupSnapshot(year);
        repository.importSnapshot(year, result.issues);
        return true;
    }

    private void backupSnapshot(int year) {
        Path snapshot = snapshotFile(year);
        if (!Files.exists(snapshot)) {
            return;
        }
        String timestamp = LocalDateTime.now().format(BACKUP_TIMESTAMP_FMT);
        Path backup = snapshot.resolveSibling(SNAPSHOT_FILE + ".backup-" + timestamp);
        try {
            Files.copy(snapshot, backup);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to backup " + snapshot + " to " + backup, e);
        }
    }

    /** Reads the lines of a single-entry ndjson zip file, or an empty list if absent. */
    private List<String> readNdjsonZip(Path zipFile) {
        if (!Files.exists(zipFile)) {
            return List.of();
        }
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile), StandardCharsets.UTF_8)) {
            if (zis.getNextEntry() == null) {
                throw new IOException("no zip entry, empty or corrupted file");
            }
            return new BufferedReader(new InputStreamReader(zis, StandardCharsets.UTF_8))
                    .lines()
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + zipFile, e);
        }
    }

    private Path sourceFile(int year) {
        return issuesDir.resolve(JiraIssueRepository.partitionDirName(year)).resolve(SOURCE_FILE);
    }

    private Path snapshotFile(int year) {
        return issuesDir.resolve(JiraIssueRepository.partitionDirName(year)).resolve(SNAPSHOT_FILE);
    }
}
