import { Injectable, computed, signal } from '@angular/core';
import { Observable, map, of, switchMap, tap } from 'rxjs';
import { IssueIdAndLastUpdateTimeDTO, IssuesCriteriaDTO, IssuesPartitionStatsDTO, JiraIssueDTO, JiraIssuesService, NearbyJiraIssuesDTO } from '../../rest';
import { EntityCache } from '../../utils/entity-cache';
import { sameCriteria } from '../../utils/same-criteria';
import { compareIssueKeysDesc } from './issue-key-order';
import { IssueCriteria } from './IssueCriteria';

const DEFAULT_LIMIT = 5000;

@Injectable({ providedIn: 'root' })
export class IssuesDataService {

  // Search criteria (and fetch limit) of the issues search page, edited in-place by the criteria view.
  // Held here, in this root-scoped service, so they are not lost when navigating away from and back to the page.
  readonly criteria: IssuesCriteriaDTO = {
    fromYear: 2020,
    toYear: 2050,
    pullRequestAvailableLabel: 'any',
    analysisAvailability: 'any',
    developmentWorkAvailability: 'any',
    personalInterrestAvailability: 'any',
    excludedStatuses: 'Resolved,Closed',
  };

  limit = DEFAULT_LIMIT;

  // Every issue fetched from the server so far, so that changing the criteria only downloads the
  // issues newly matched, and not the ones already held (see query()).
  private readonly cache = new EntityCache<string, JiraIssueDTO>((issue) => issue.key!);

  // Keys of the issues matching the last searched criteria, ordered by issue number descending.
  private readonly resultIds = signal<string[]>([]);

  // Row Data: the issues of the last search, shared with anyone injecting this service.
  readonly issues = computed<JiraIssueDTO[]>(() => {
    this.cache.version(); // re-evaluate whenever the cached issues change, and not only the result keys
    return this.cache.getAll(this.resultIds());
  });

  // Snapshot (deep copy) of the criteria, and the limit, that produced the current `issues` result list:
  // a copy, because `criteria` is a mutable object that the criteria view keeps editing in place.
  readonly lastCriteria = signal<IssuesCriteriaDTO | undefined>(undefined);
  readonly lastLimit = signal<number>(DEFAULT_LIMIT);

  // Count of locally-synced issues per "created_year" partition, loaded once and used to show how many
  // issues are available versus how many currently match the search criteria.
  readonly partitionStats = signal<IssuesPartitionStatsDTO | undefined>(undefined);

  constructor(private jiraIssuesService: JiraIssuesService) {}

  /** True when `issues` already holds the result of exactly this criteria+limit, so re-querying is useless. */
  isUpToDate(criteria: IssuesCriteriaDTO, limit: number): boolean {
    const lastCriteria = this.lastCriteria();
    return lastCriteria !== undefined && limit === this.lastLimit() && sameCriteria(lastCriteria, criteria);
  }

  /**
   * Queries the issues matching the criteria: the returned (cold) Observable performs the query on
   * subscription, and updates the cached `issues` signal with the result.
   *
   * Only what is not held yet, or whose cached copy has a different server version, is downloaded:
   * - no result held yet: the full result is downloaded (see {@link queryFull});
   * - otherwise: the matching keys and their versions are downloaded, and only the missing or outdated
   *   issues are fetched (see {@link queryRefreshOutdated}). The version covers the annotations too, so
   *   this picks up analyses or personal interests written after the issue was cached, whatever the criteria.
   *
   * The criteria are copied at call time, not at subscription: later in-place edits do not affect this query.
   */
  query(criteria: IssuesCriteriaDTO, limit = DEFAULT_LIMIT): Observable<JiraIssueDTO[]> {
    const snapshot = structuredClone(criteria);
    if (this.lastCriteria() === undefined) {
      return this.queryFull(snapshot, limit);
    }
    return this.queryRefreshOutdated(snapshot, limit);
  }

  /** Forces the next query() to re-download the full result, instead of refreshing the held one: to be
   * called when the issues held by the server may have changed. */
  invalidateDeltaBaseline() {
    this.lastCriteria.set(undefined);
  }

  /** Loads the per-partition counts, once: they only change when re-syncing sources. */
  loadPartitionStats() {
    if (this.partitionStats()) {
      return;
    }
    this.jiraIssuesService.queryPartitionStats1()
      .subscribe({
        next: (stats) => {
          this.partitionStats.set(stats);
        },
        error: (err) => {
          console.error('failed to load jira issues partition stats', err)
        },
      });
  }

  /** True when the issue is already held by the cache, and therefore worth refreshing. */
  isCached(key: string): boolean {
    return this.cache.has(key);
  }

  /** Finds an issue by key, from the cached issues if present, otherwise from the server. */
  findByKey(key: string): Observable<JiraIssueDTO> {
    const cached = this.cache.get(key);
    if (cached) {
      return of(cached);
    }
    return this.jiraIssuesService.findIssueByKey(key)
      .pipe(tap((issue) => this.cache.put(issue)));
  }

  /** Finds the keys of the issues nearest to the given one (by issue number, within the same project). */
  findNearbyIssues(key: string): Observable<NearbyJiraIssuesDTO> {
    return this.jiraIssuesService.findNearbyIssues(key);
  }

  /** Re-fetches an issue by key from the server, bypassing the cache, and updates it in the cache. */
  refreshByKey(key: string): Observable<JiraIssueDTO> {
    return this.jiraIssuesService.findIssueByKey(key)
      .pipe(tap((issue) => this.cache.put(issue)));
  }

  /** Downloads the whole result: used for the first search, having nothing to compare with. */
  private queryFull(criteria: IssuesCriteriaDTO, limit: number): Observable<JiraIssueDTO[]> {
    return this.jiraIssuesService.queryIssues({ criteria, limit })
      .pipe(map((issues) => {
        this.putAllInCache(issues);
        return this.publishResult(issues.map((issue) => issue.key!), criteria, limit);
      }));
  }

  /**
   * Runs the search again: only the matching keys, each with the version of its issue, are downloaded,
   * and only the issues that are not cached yet, or whose cached copy has another version, are fetched.
   *
   * Nothing but the key+version list travels over the wire when nothing changed server-side.
   */
  private queryRefreshOutdated(criteria: IssuesCriteriaDTO, limit: number): Observable<JiraIssueDTO[]> {
    return this.jiraIssuesService.queryIssueIdAndLastUpdateTimes({ criteria, limit })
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

  /** True when the issue is not cached yet, or its cached copy has another server version. */
  private isOutdated(idAndVersion: IssueIdAndLastUpdateTimeDTO): boolean {
    const cached = this.cache.get(idAndVersion.id!);
    return cached === undefined || cached.version !== idAndVersion.version;
  }

  /** Fetches the issues having the given keys from the server, into the cache. */
  private fetchIntoCache(ids: string[]): Observable<JiraIssueDTO[]> {
    return this.jiraIssuesService.findIssuesByIds(ids)
      .pipe(tap((issues) => this.putAllInCache(issues)));
  }

  private putAllInCache(issues: JiraIssueDTO[]) {
    try {
      this.cache.putAll(issues);
    }  catch (ex) {
      console.error('Failed putAll', ex, issues);
    }
  }

  /** Publishes the keys of a new result: sorting them here, and not in the query methods, is what
   * makes the full and the refresh query return the issues in the very same order.
   *
   * Re-applies the full criteria against the cached issues before publishing: the refresh query only
   * asks the server for the matching keys, so a criteria the server matches more loosely than the client
   * (or a field the client added that the server doesn't know about yet) would otherwise leak stale
   * extra rows into the result. */
  private publishResult(ids: string[], criteria: IssuesCriteriaDTO, limit: number): JiraIssueDTO[] {
    const matchingIds = ids.filter((id) => {
      const issue = this.cache.get(id);
      return issue !== undefined && IssueCriteria.match(criteria, issue);
    });
    this.resultIds.set(matchingIds.sort(compareIssueKeysDesc));
    this.lastCriteria.set(criteria); // already a snapshot, see query()
    this.lastLimit.set(limit);
    return this.issues();
  }

}
