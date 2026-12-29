package fr.an.projectanalysis.mailinglist.service;

import fr.an.projectanalysis.mailinglist.repository.MailMessageRepository;
import fr.an.projectanalysis.mailinglist.repository.MailMessageRepository.MailMessageChangeRecord;
import fr.an.projectanalysis.mailinglist.repository.MailMessageRepository.UpdateAnnotationMailMessageChangeRecord;
import fr.an.projectanalysis.util.RejectedChangeLines;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Re-applies the annotation changes kept in the "changes-rejected.ndjson" file of each partition, typically
 * recorded in the wrong month partition, or with a date-prefixed key. Each one is applied to the partition
 * holding its message, unless that message already has a newer annotation. Applied lines are removed from
 * the rejected file; the others are kept for manual review.
 * Must run before compaction, which would otherwise leave those lines out of the partitions.
 */
@Component
@Slf4j
public class MailMessageRejectedChangeRecovery {

    /** Counts of the rejected lines applied, and kept. */
    public record Report(int applied, int kept) {
    }

    private final MailMessageRepository repository;

    private final ObjectMapper mapper;

    public MailMessageRejectedChangeRecovery(MailMessageRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    public Report recoverAll() {
        int applied = 0;
        int kept = 0;
        for (String month : repository.findAllPartitionMonths()) {
            Path changesFile = repository.changesFile(month);
            List<String> rejectedLines = RejectedChangeLines.readAll(changesFile);
            List<String> remaining = new ArrayList<>();
            for (String line : rejectedLines) {
                if (recoverLine(month, line)) {
                    applied++;
                } else {
                    remaining.add(line);
                    kept++;
                }
            }
            if (remaining.size() != rejectedLines.size()) {
                RejectedChangeLines.replaceAll(changesFile, remaining);
            }
        }
        log.info("recovered rejected mail annotation changes: {} applied, {} kept", applied, kept);
        return new Report(applied, kept);
    }

    private boolean recoverLine(String month, String line) {
        MailMessageChangeRecord rec;
        try {
            rec = mapper.readValue(line, MailMessageChangeRecord.class);
        } catch (Exception ex) {
            log.warn("unparseable rejected change in partition {}, kept: {}", month, line);
            return false;
        }
        // removeAnnotation is kept: without a timestamp, it can not be known whether a later annotation exists
        if (!(rec instanceof UpdateAnnotationMailMessageChangeRecord upd)) {
            return false;
        }
        boolean applied = repository.recoverAnnotation(upd.messageId, upd.annotated);
        if (applied) {
            log.info("re-applied rejected annotation of {} (partition {})", upd.messageId, month);
        }
        return applied;
    }

}
