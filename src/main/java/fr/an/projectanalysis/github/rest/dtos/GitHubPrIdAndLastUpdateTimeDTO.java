package fr.an.projectanalysis.github.rest.dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A pull request number ("id"), with the version of the pull request. */
@Data
@NoArgsConstructor @AllArgsConstructor
public class GitHubPrIdAndLastUpdateTimeDTO {

    /** Pull request number, as returned by the "query-ids" endpoint. */
    public int id;

    /** Opaque version of the pull request, equal to {@code GitHubPullRequestDTO.version}: a cached copy is current iff equal. */
    public String version;

}
