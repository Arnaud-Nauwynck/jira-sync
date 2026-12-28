package fr.an.projectanalysis.jira.rest.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import fr.an.projectanalysis.util.EntityVersion;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Flattened / simplified copy of the {@code fr.an.jira.client.dtos.JiraIssueDTO} class hierarchy:
 * - small "reference" objects (resolution, priority, status, statusCategory, user, project,
 *   issuetype, component) are collapsed to their plain {@code name} (the user is a special case,
 *   see {@code JiraToAnnotatedIssueMapper.userDisplay}), instead of being kept as nested
 *   self/id/name objects.
 * - an {@link #annotated} section is added to carry extra data that does not come from the
 *   source Jira server, and is not filled in by the mapping from {@code JiraIssueDTO}.
 * See {@code fr.an.jira.mapper.JiraToAnnotatedIssueMapper} for the conversion from
 * {@code JiraIssueDTO}.
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class JiraIssueDTO {

    public String id;
    public String key;
    public IssueFieldsDTO fields;
    public List<IssueHistoryDTO> histories;

    /** Extra data not coming from the source Jira server; not set by the mapper. */
    public IssueExtraFieldsDTO annotated;

    /** Opaque version: changes when the source issue or its annotations change; see {@link EntityVersion}. */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String getVersion() {
        return EntityVersion.of(fields != null ? fields.updated : null, annotated);
    }

    public IssueExtraFieldsDTO annotatedOrCreate() {
        if (annotated == null) {
            annotated = new IssueExtraFieldsDTO();
        }
        return annotated;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueFieldsDTO {
        public List<Object> fixVersions;
        public String resolution;
        public String lastViewed;
        public String priority;
        public List<String> labels;
        public Long aggregatetimeoriginalestimate;
        public Long timeestimate;
        public List<String> versions;
        public List<IssueLinkDTO> issuelinks;
        public String assignee;
        public List<Object> subtasks;
        public String status;
        public List<String> components;
        public String archiveddate;
        public Long aggregatetimeestimate;
        public String creator;
        public String reporter;
        public IssueProgressDTO aggregateprogress;
        public IssueProgressDTO progress;
        public int votes;
        public Boolean hasVoted;
        public List<Object> worklogs;
        public Object archivedby;
        public String issuetype;
        public Long timespent;
        public String project;
        public Long aggregatetimespent;
        public String resolutiondate;
        public Integer workratio;
        public Integer watchCount;
        public Boolean watching;
        public String created;
        public String updated;
        public Long timeoriginalestimate;
        public String description;
        public String summary;
        public String environment;
        public String duedate;
        public List<IssueCommentDTO> comments;
        public Map<String, Object> timetracking;
        public Map<String, Object> customFields = new LinkedHashMap<>();
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueLinkDTO {
        public String id;
        public IssueLinkTypeDTO type;
        public LinkedIssueDTO inwardIssue;
        public LinkedIssueDTO outwardIssue;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueLinkTypeDTO {
        public String id;
        public String name;
        public String inward;
        public String outward;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LinkedIssueDTO {
        public String id;
        public String key;
        public AnnotatedJiraLinkedIssueFieldsDTO fields;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class AnnotatedJiraLinkedIssueFieldsDTO {
        public String summary;
        public String status;
        public String priority;
        public String issuetype;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueProgressDTO {
        public int progress;
        public int total;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueCommentDTO {
        public String id;
        public String author;
        public String body;
        public String updateAuthor;
        public String created;
        public String updated;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueHistoryDTO {
        public String id;
        public String author;
        public String created;
        public List<IssueHistoryItemDTO> items;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class IssueHistoryItemDTO {
        public String field;
        public String fieldtype;
        public String from;
        public String fromString;
        public String to;
        public String toString;
    }

}
