package fr.an.projectanalysis.jira.rest.dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** An issue key ("id"), with the version of the issue. */
@Data
@NoArgsConstructor @AllArgsConstructor
public class IssueIdAndLastUpdateTimeDTO {

    /** Issue key, as returned by the "query-ids" endpoint. */
    public String id;

    /** Opaque version of the issue, equal to {@code JiraIssueDTO.version}: a cached copy is current iff equal. */
    public String version;

}
