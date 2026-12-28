package fr.an.projectanalysis.mailinglist.repository;

import fr.an.projectanalysis.mailinglist.client.dtos.SourceMailMessageDTO;
import fr.an.projectanalysis.mailinglist.rest.dtos.MailMessageExtraFieldsDTO;
import fr.an.projectanalysis.util.RejectedChangeLines;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Annotations must survive a restart, even when the Date month differs from the archive month. */
class MailMessageRepositoryAnnotationTest {

    private static final String ARCHIVE_MONTH = "2026-01";
    private static final String ID = "<msg-1@apache.org>";
    private static final String DATE_PREFIXED_ID = "2025-12-31-" + ID;

    @TempDir
    Path baseDir;

    /** A new instance reloads from disk, as after an application restart. */
    private MailMessageRepository restart() throws IOException {
        return new MailMessageRepository(baseDir, JsonMapper.builder().build(), null);
    }

    private MailMessageRepository repositoryWithMessage() throws IOException {
        SourceMailMessageDTO src = new SourceMailMessageDTO();
        src.messageId = ID;
        src.date = OffsetDateTime.parse("2025-12-31T20:00:00-08:00");
        MailMessageRepository repository = restart();
        repository.savePartitionData(ARCHIVE_MONTH, List.of(src));
        return repository;
    }

    private static MailMessageExtraFieldsDTO comment(String text) {
        MailMessageExtraFieldsDTO annotated = new MailMessageExtraFieldsDTO();
        annotated.personalInterrestComment = text;
        return annotated;
    }

    @Test
    void annotationSurvivesRestart() throws IOException {
        for (String key : List.of(ID, DATE_PREFIXED_ID)) {
            repositoryWithMessage().putAnnotation(key, comment(key));
            assertThat(restart().getByMessageId(ID).annotated.personalInterrestComment).isEqualTo(key);

            restart().removeAnnotation(key);
            assertThat(restart().getByMessageId(ID).annotated).isNull();
        }
    }

    @Test
    void misplacedAnnotationRecordSurvivesCompaction() throws IOException {
        repositoryWithMessage();
        Path otherPartition = Files.createDirectories(baseDir.resolve("archived=2025-12"));
        String line = "{\"change\":\"updateAnnotation\",\"messageId\":\"" + ID + "\",\"annotated\":{}}";
        Files.writeString(otherPartition.resolve("changes.ndjson"), line + "\n");

        restart().compact("2025-12");

        assertThat(Files.readAllLines(otherPartition.resolve(RejectedChangeLines.REJECTED_FILE)))
                .containsExactly(line);
    }

}
