package fr.an.projectanalysis.jira.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReConvertSourceMigrationToolTest {

    private static final String OLD = "2024-01-01T10:00:00.000+0000";
    private static final String NEW = "2024-06-01T10:00:00.000+0000";

    @TempDir
    Path baseDir;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void newerAndMissingIssuesOfSnapshotAreKept() throws IOException {
        Path dir = Files.createDirectories(baseDir.resolve("created_year=2024"));
        Path snapshot = dir.resolve("data.ndjson.zip");
        writeZip(snapshot, issue("P-1", NEW, "newer"), issue("P-2", OLD, "before"), issue("P-3", NEW, "added"));
        writeZip(dir.resolve("data-source.ndjson.gz"), issue("P-1", OLD, "source"), issue("P-2", OLD, "source"));
        byte[] previous = Files.readAllBytes(snapshot);

        assertTrue(reconvertAll());

        JiraIssueRepository repository = new JiraIssueRepository(baseDir, mapper);
        assertEquals("newer", repository.getByKey("P-1").fields.summary);
        assertEquals("source", repository.getByKey("P-2").fields.summary);
        assertEquals("added", repository.getByKey("P-3").fields.summary);
        for (String key : List.of("P-1", "P-2", "P-3")) {
            assertNotNull(repository.getByKey(key).annotated);
        }
        try (Stream<Path> files = Files.list(dir)) {
            Path backup = files.filter(f -> f.getFileName().toString().startsWith("data.ndjson.zip.backup-"))
                    .findFirst().orElseThrow();
            assertArrayEquals(previous, Files.readAllBytes(backup));
        }
    }

    @Test
    void partitionWithUnconvertibleRecordIsNotWritten() throws IOException {
        Path dir = Files.createDirectories(baseDir.resolve("created_year=2024"));
        Path snapshot = dir.resolve("data.ndjson.zip");
        writeZip(snapshot, "{\"key\":\"P-3\",\"fields\":\"not an object\"}");
        writeZip(dir.resolve("data-source.ndjson.gz"), issue("P-1", OLD, "source"));
        byte[] previous = Files.readAllBytes(snapshot);

        assertFalse(reconvertAll());

        assertArrayEquals(previous, Files.readAllBytes(snapshot));
    }

    private boolean reconvertAll() throws IOException {
        JiraIssueRepository repository = new JiraIssueRepository(baseDir, mapper);
        return new ReConvertSourceMigrationTool(repository, mapper, baseDir).reconvertAll();
    }

    private static String issue(String key, String updated, String summary) {
        return "{\"key\":\"" + key + "\",\"fields\":{\"updated\":\"" + updated + "\",\"summary\":\"" + summary
                + "\"},\"annotated\":{}}";
    }

    private static void writeZip(Path file, String... lines) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(file))) {
            zos.putNextEntry(new ZipEntry("data.ndjson"));
            zos.write(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
    }
}
