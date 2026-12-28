package fr.an.projectanalysis.github.rest.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import fr.an.projectanalysis.github.client.dtos.SourceGitHubPullRequestCommitDTO;
import fr.an.projectanalysis.util.EntityVersion;
import lombok.Data;

import java.util.List;

/**
 * Flattened / simplified copy of the {@code fr.an.jira.github.client.dtos.SourceGitHubPullRequestDTO}
 * class hierarchy: "reference" objects (user, assignees, requested reviewers, labels, milestone,
 * merged-by) are collapsed to their plain login/name, instead of being kept as nested objects.
 * An {@link #annotated} section is added to carry extra data that does not come from the source
 * GitHub server, and is not filled in by the mapping from {@code SourceGitHubPullRequestDTO}.
 * See {@code fr.an.jira.github.mapper.SourceGitHubToAnnotatedPullRequestMapper} for the conversion
 * from {@code SourceGitHubPullRequestDTO}.
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GitHubPullRequestDTO {

    public long id;
    public int number;
    public String state;
    public String title;
    public String body;
    public String authorLogin;
    public String createdAt;
    public String updatedAt;
    public String closedAt;
    public String mergedAt;
    public boolean draft;
    public boolean merged;
    public List<String> assigneeLogins;
    public List<String> requestedReviewerLogins;
    public List<String> labelNames;
    public String milestoneTitle;
    public String headRef;
    public String headSha;
    public String baseRef;
    public String baseSha;
    public Boolean mergeable;
    public String mergeableState;
    public String mergedByLogin;

    /** TODO remove: useless, redundant once all reviewCommentsData are loaded */
    public Integer comments;
    /** loaded on demand when 'comments' > 0 */
    public List<GitHubIssueCommentDTO> commentsData;

    public Integer reviewComments;
    /** loaded on demand when 'reviewComments' > 0 */
    public List<GitHubPullRequestReviewCommentDTO> reviewCommentsData;

    public Integer commits;
    /** loaded on demand when 'commits' > 0 */
    // TODO currently ignored, remove (migrate data from commitsData2)
    @Deprecated
    public List<SourceGitHubPullRequestCommitDTO> commitsData;

    public List<GitHubPullRequestCommitDTO> commitsData2;

    public Integer additions;
    public Integer deletions;
    public Integer changedFiles;

    /** loaded on demand, once, via GET .../issues/{number}/events */
    public List<GitHubIssueEventDTO> issueEventsData;

    /** TODO remove:  useless, redundant with "https://github.com/{orga}/{repo}/pull/{number}" */
    public String htmlUrl;

    /** Extra data not coming from the source GitHub server; not set by the mapper. */
    public GitHubPullRequestExtraFieldsDTO annotated;

    /** Opaque version: changes when the source pull request or its annotations change; see {@link EntityVersion}. */
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    public String getVersion() {
        return EntityVersion.of(updatedAt, annotated);
    }

    public GitHubPullRequestExtraFieldsDTO annotatedOrCreate() {
        if (annotated == null) {
            annotated = new GitHubPullRequestExtraFieldsDTO();
        }
        return annotated;
    }
}
