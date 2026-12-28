package fr.an.projectanalysis.jira.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JiraIssueRepositoryDamagedPartitionTest {

    @TempDir
    Path baseDir;

    @Test
    void damagedSnapshotIsNeverOverwritten() throws IOException {
        Path dir = Files.createDirectories(baseDir.resolve("created_year=2023"));
        Path snapshot = Files.writeString(dir.resolve("data.ndjson.zip"), "damaged");
        Path changes = Files.writeString(dir.resolve("changes.ndjson"), "not json\n");
        JiraIssueRepository repository = new JiraIssueRepository(baseDir, new ObjectMapper());

        repository.compactAll();
        repository.recompactAll();
        assertThrows(RuntimeException.class, () -> repository.compact(2023));
        assertThrows(RuntimeException.class, () -> repository.recompact(2023));
        // not cached as an empty partition: the next access reads the disk again
        assertThrows(RuntimeException.class, repository::findAll);

        assertEquals("damaged", Files.readString(snapshot));
        assertEquals("not json\n", Files.readString(changes));
    }

    @Test
    void unparsableChangeLineSurvivesCompaction() throws IOException {
        Path dir = Files.createDirectories(baseDir.resolve("created_year=2022"));
        Path changes = Files.writeString(dir.resolve("changes.ndjson"), "not json\n");
        JiraIssueRepository repository = new JiraIssueRepository(baseDir, new ObjectMapper());

        repository.compactAll();

        assertTrue(Files.notExists(changes));
        assertEquals("not json\n", Files.readString(dir.resolve("changes-rejected.ndjson")));
    }

}
