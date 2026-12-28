import { Injectable, computed, signal } from '@angular/core';
import { Observable, map, of, switchMap, tap } from 'rxjs';
import { GitHubPullRequestsService } from '../../rest';
import { GitHubPrCriteriaDTO } from '../../rest';
import { GitHubPrIdAndLastUpdateTimeDTO } from '../../rest';
import { GitHubPrPartitionStatsDTO } from '../../rest';
import { GitHubPullRequestDTO } from '../../rest';
import { NearbyGitHubPullRequestsDTO } from '../../rest';
import { EntityCache } from '../../utils/entity-cache';
import { sameCriteria } from '../../utils/same-criteria';
import { GithubPrCriteria } from './GithubPrCriteria';

const DEFAULT_LIMIT = 5000;

/** Orders pull request numbers descending (most recent first). */
function comparePrNumbersDesc(left: number, right: number): number {
  return right - left;
}

@Injectable({ providedIn: 'root' })
export class GithubPullRequestsDataService {

  // Search criteria (and fetch limit) of the github pull requests search page, edited in-place by the criteria
  // view. Held here, in this root-scoped service, so they are not lost when navigating away from and back to the page.
  readonly criteria: GitHubPrCriteriaDTO = {
    fromYear: 2020,
    toYear: 2050,
    draftAvailability: 'any',
    mergedAvailability: 'no',
    mergeableAvailability: 'any',
    analysisAvailability: 'any',
    developmentWorkAvailability: 'any',
    personalInterrestAvailability: 'any',
    excludedStates: 'closed',
  };

  limit = DEFAULT_LIMIT;

  // Every pull request fetched from the server so far, so that changing the criteria only downloads the
  // pull requests newly matched, and not the ones already held (see query()).
  private readonly cache = new EntityCache<number, GitHubPullRequestDTO>((pr) => pr.number!);

  // Numbers of the pull requests matching the last searched criteria, descending.
  private readonly resultIds = signal<number[]>([]);

  // Row Data: the pull requests of the last search, shared with anyone injecting this service.
  readonly pullRequests = computed<GitHubPullRequestDTO[]>(() => {
    this.cache.version(); // re-evaluate whenever the cached PRs change, and not only the result numbers
    return this.cache.getAll(this.resultIds());
  });

  // Snapshot (deep copy) of the criteria, and the limit, that produced the current `pullRequests` result list:
  // a copy, because `criteria` is a mutable object that the criteria view keeps editing in place.
  readonly lastCriteria = signal<GitHubPrCriteriaDTO | undefined>(undefined);
  readonly lastLimit = signal<number>(DEFAULT_LIMIT);

  // Count of locally-synced PRs per "created_year" partition, loaded once and used to show how many
  // PRs are available versus how many currently match the search criteria.
  readonly partitionStats = signal<GitHubPrPartitionStatsDTO | undefined>(undefined);

  constructor(private gitHubPullRequestsService: GitHubPullRequestsService) {}

  /** True when the pull request is already held by the cache, and therefore worth refreshing. */
  isCached(number: number): boolean {
    return this.cache.has(number);
  }

  /** Finds a pull request by number, from the cached pull requests if present, otherwise from the server. */
  findByNumber(number: number): Observable<GitHubPullRequestDTO> {
    const cached = this.cache.get(number);
    if (cached) {
      return of(cached);
    }
    return this.gitHubPullRequestsService.findPullRequestByNumber(number)
      .pipe(tap((pullRequest) => this.cache.put(pullRequest)));
  }

  /** Finds the numbers of the PRs nearest to the given one (by PR number). */
  findNearbyPullRequests(number: number): Observable<NearbyGitHubPullRequestsDTO> {
    return this.gitHubPullRequestsService.findNearbyPullRequests(number);
  }

  /** Re-fetches a pull request by number from the server, bypassing the cache, and updates it in the cache. */
  refreshByNumber(number: number): Observable<GitHubPullRequestDTO> {
    return this.gitHubPullRequestsService.findPullRequestByNumber(number)
      .pipe(tap((pullRequest) => this.cache.put(pullRequest)));
  }

  /** True when `pullRequests` already holds the result of exactly this criteria+limit, so re-querying is useless. */
  isUpToDate(criteria: GitHubPrCriteriaDTO, limit: number): boolean {
    const lastCriteria = this.lastCriteria();
    return lastCriteria !== undefined && limit === this.lastLimit() && sameCriteria(lastCriteria, criteria);
  }

  /**
   * Queries the PRs matching the criteria: the returned (cold) Observable performs the query on
   * subscription, and updates the cached `pullRequests` signal with the result.
   *
   * Only what is not held yet, or whose cached copy has a different server version, is downloaded:
   * - no result held yet: the full result is downloaded (see {@link queryFull});
   * - otherwise: the matching numbers and their versions are downloaded, and only the missing or outdated
   *   pull requests are fetched (see {@link queryRefreshOutdated}). The version covers the annotations too,
   *   so this picks up analyses or personal interests written after the pull request was cached, whatever the criteria.
   *
   * The criteria are copied at call time, not at subscription: later in-place edits do not affect this query.
   */
  query(criteria: GitHubPrCriteriaDTO, limit = DEFAULT_LIMIT): Observable<GitHubPullRequestDTO[]> {
    const snapshot = structuredClone(criteria);
    if (this.lastCriteria() === undefined) {
      return this.queryFull(snapshot, limit);
    }
    return this.queryRefreshOutdated(snapshot, limit);
  }

  /** Forces the next query() to re-download the full result, instead of refreshing the held one: to be
   * called when the pull requests held by the server may have changed. */
  invalidateDeltaBaseline() {
    this.lastCriteria.set(undefined);
  }

  /** Loads the per-partition counts, once: they only change when re-syncing sources. */
  loadPartitionStats() {
    if (this.partitionStats()) {
      return;
    }
    this.gitHubPullRequestsService.queryPartitionStats2()
      .subscribe({
        next: (stats) => {
          this.partitionStats.set(stats);
        },
        error: (err) => {
          console.error('failed to load github pr partition stats', err)
        },
      });
  }

  /** Downloads the whole result: used for the first search, having nothing to compare with. */
  private queryFull(criteria: GitHubPrCriteriaDTO, limit: number): Observable<GitHubPullRequestDTO[]> {
    return this.gitHubPullRequestsService.queryPullRequests({ criteria, limit })
      .pipe(map((pullRequests) => {
        this.cache.putAll(pullRequests);
        return this.publishResult(pullRequests.map((pr) => pr.number!), criteria, limit);
      }));
  }

  /**
   * Runs the search again: only the matching numbers, each with the version of its pull request, are
   * downloaded, and only the pull requests that are not cached yet, or whose cached copy has another
   * version, are fetched.
   *
   * Nothing but the number+version list travels over the wire when nothing changed server-side.
   */
  private queryRefreshOutdated(criteria: GitHubPrCriteriaDTO, limit: number): Observable<GitHubPullRequestDTO[]> {
    return this.gitHubPullRequestsService.queryPullRequestIdAndLastUpdateTimes({ criteria, limit })
      .pipe(
        switchMap((idAndTimes) => {
          const ids = idAndTimes.map((idAndTime) => idAndTime.id!);
          const outdatedIds = idAndTimes.filter((idAndTime) => this.isOutdated(idAndTime))
              .map((idAndTime) => idAndTime.id!);
          return (outdatedIds.length === 0) ? of(ids)
              : this.fetchIntoCache(outdatedIds).pipe(map(() => ids));
        }),
        map((ids) => this.publishResult(ids, criteria, limit)));
  }

  /** True when the pull request is not cached yet, or its cached copy has another server version. */
  private isOutdated(idAndVersion: GitHubPrIdAndLastUpdateTimeDTO): boolean {
    const cached = this.cache.get(idAndVersion.id!);
    return cached === undefined || cached.version !== idAndVersion.version;
  }

  /** Fetches the pull requests having the given numbers from the server, into the cache. */
  private fetchIntoCache(ids: number[]): Observable<GitHubPullRequestDTO[]> {
    return this.gitHubPullRequestsService.findByIds1(ids)
      .pipe(tap((pullRequests) => this.cache.putAll(pullRequests)));
  }

  /** Publishes the numbers of a new result: sorting them here, and not in the query methods, is what
   * makes the full and the refresh query return the pull requests in the very same order.
   *
   * Re-applies the full criteria against the cached PRs before publishing: the refresh query only asks
   * the server for the matching numbers, so a criteria the server matches more loosely than the client
   * (or a field the client added that the server doesn't know about yet) would otherwise leak stale
   * extra rows into the result. */
  private publishResult(ids: number[], criteria: GitHubPrCriteriaDTO, limit: number): GitHubPullRequestDTO[] {
    const matchingIds = ids.filter((id) => {
      const pullRequest = this.cache.get(id);
      return pullRequest !== undefined && GithubPrCriteria.match(criteria, pullRequest);
    });
    this.resultIds.set(matchingIds.sort(comparePrNumbersDesc));
    this.lastCriteria.set(criteria); // already a snapshot, see query()
    this.lastLimit.set(limit);
    return this.pullRequests();
  }

}
