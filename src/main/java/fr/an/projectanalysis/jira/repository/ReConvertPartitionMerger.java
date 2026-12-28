package fr.an.projectanalysis.jira.repository;

import fr.an.projectanalysis.jira.client.dtos.SourceJiraIssueDTO;
import fr.an.projectanalysis.jira.mapper.SourceJiraToAnnotatedIssueMapper;
import fr.an.projectanalysis.jira.rest.dtos.IssueExtraFieldsDTO;
import fr.an.projectanalysis.jira.rest.dtos.JiraIssueDTO;
import fr.an.projectanalysis.util.DateTimeUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Merges, for one partition of {@link ReConvertSourceMigrationTool}, the current snapshot with the
 * raw source records. The snapshot is the reference: all its issues are kept, and an issue is
 * replaced by its re-converted source record only when the latter's "fields.updated" is not older.
 */
class ReConvertPartitionMerger {

    /**
     * Outcome of a merge. {@code issues} is complete, hence safe to persist, only if
     * {@link #isWritable()}.
     */
    static class Result {
        final List<JiraIssueDTO> issues = new ArrayList<>();
        int reconvertedCount;
        int keptCount;
        /** description of each record which could not be converted */
        final List<String> failures = new ArrayList<>();
        /** keys (or line locations) of the failures for which there is nothing to persist */
        final List<String> unresolved = new ArrayList<>();

        boolean isWritable() {
            return unresolved.isEmpty();
        }
    }

    private final ObjectMapper mapper;

    ReConvertPartitionMerger(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** @param snapshotLines ndjson lines of the current snapshot
     * @param sourceLines ndjson lines of the raw source */
    Result merge(List<String> snapshotLines, List<String> sourceLines) {
        Result result = new Result();
        Map<String, JsonNode> snapshotByKey = indexByKey(snapshotLines, "snapshot", result);
        Map<String, JsonNode> sourceByKey = indexByKey(sourceLines, "source", result);
        Set<String> keys = new LinkedHashSet<>(snapshotByKey.keySet());
        keys.addAll(sourceByKey.keySet());
        for (String key : keys) {
            mergeIssue(key, snapshotByKey.get(key), sourceByKey.get(key), result);
        }
        return result;
    }

    private Map<String, JsonNode> indexByKey(List<String> lines, String origin, Result result) {
        Map<String, JsonNode> byKey = new LinkedHashMap<>();
        int lineNumber = 0;
        for (String line : lines) {
            lineNumber++;
            if (line.isBlank()) continue;
            String location = origin + " line " + lineNumber;
            try {
                JsonNode issue = mapper.readTree(line);
                JsonNode key = issue.path("key");
                if (key.isString()) {
                    byKey.put(key.stringValue(), issue);
                    continue;
                }
                result.failures.add(location + ": no 'key'");
            } catch (RuntimeException ex) {
                result.failures.add(location + ": " + ex.getMessage());
            }
            result.unresolved.add(location);
        }
        return byKey;
    }

    private void mergeIssue(String key, JsonNode snapshot, JsonNode source, Result result) {
        if (source != null && (snapshot == null || !isOlder(source, snapshot))) {
            try {
                result.issues.add(reconvert(source, snapshot));
                result.reconvertedCount++;
                return;
            } catch (RuntimeException ex) {
                result.failures.add(key + " (source): " + ex.getMessage());
            }
        }
        if (snapshot != null) {
            try {
                result.issues.add(mapper.treeToValue(snapshot, JiraIssueDTO.class));
                result.keptCount++;
                return;
            } catch (RuntimeException ex) {
                result.failures.add(key + " (snapshot): " + ex.getMessage());
            }
        }
        result.unresolved.add(key);
    }

    private JiraIssueDTO reconvert(JsonNode source, JsonNode snapshot) {
        JiraIssueDTO issue = SourceJiraToAnnotatedIssueMapper.from(
                mapper.treeToValue(source, SourceJiraIssueDTO.class));
        if (snapshot != null) {
            JsonNode annotated = snapshot.path("annotated");
            if (!annotated.isMissingNode() && !annotated.isNull()) {
                issue.annotated = mapper.treeToValue(annotated, IssueExtraFieldsDTO.class);
            }
        }
        return issue;
    }

    /** Whether the source may be older than the snapshot: true too when the dates can not be compared. */
    private static boolean isOlder(JsonNode source, JsonNode snapshot) {
        String sourceUpdated = updatedOf(source);
        String snapshotUpdated = updatedOf(snapshot);
        if (snapshotUpdated == null || snapshotUpdated.equals(sourceUpdated)) {
            return false;
        }
        long sourceMillis = DateTimeUtils.toEpochMillisOr0(sourceUpdated);
        long snapshotMillis = DateTimeUtils.toEpochMillisOr0(snapshotUpdated);
        return sourceMillis == 0L || snapshotMillis == 0L || sourceMillis < snapshotMillis;
    }

    private static String updatedOf(JsonNode issue) {
        JsonNode updated = issue.path("fields").path("updated");
        return updated.isString() ? updated.stringValue() : null;
    }
}
