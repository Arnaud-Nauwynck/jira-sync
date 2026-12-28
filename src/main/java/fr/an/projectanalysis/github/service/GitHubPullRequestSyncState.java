package fr.an.projectanalysis.github.service;

import java.time.Instant;
import java.util.Set;

/**
 * Persisted state of the pull requests sync.
 *
 * @param lastSyncTime    start time of the last successful run, or null if none
 * @param failedPrNumbers PR numbers that could not be fetched, to be fetched again by the next run
 */
public record GitHubPullRequestSyncState(Instant lastSyncTime, Set<Integer> failedPrNumbers) {
}
