package fr.an.projectanalysis.github.client;

import lombok.Getter;

/** A GitHub REST API call answered with a non-200 status, after the retries of {@link GitHubApiClient}. */
@Getter
public class GitHubApiException extends RuntimeException {

    private final int statusCode;

    public GitHubApiException(int statusCode, String message) {
        super(message);
        this.statusCode = statusCode;
    }

    /** true when the resource does not exist (404), or does not exist anymore (410): retrying is useless. */
    public boolean isNotFound() {
        return statusCode == 404 || statusCode == 410;
    }

    /** true for rate limiting (403, 429) and server errors (5xx): the same call may succeed later. */
    public boolean isTransient() {
        return statusCode == 403 || statusCode == 429 || statusCode >= 500;
    }
}
