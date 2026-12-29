import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { IssuesCriteriaDTO, IssuesPartitionStatsDTO, JiraIssueDTO, JiraIssuesService, NearbyJiraIssuesDTO } from '../../rest';
import { IdAndVersion, SearchDataService } from '../../utils/search-data-service';
import { compareIssueKeysDesc } from './issue-key-order';
import { IssueCriteria } from './IssueCriteria';

@Injectable({ providedIn: 'root' })
export class IssuesDataService extends SearchDataService<string, JiraIssueDTO, IssuesCriteriaDTO, IssuesPartitionStatsDTO> {

  protected readonly label = 'jira issues';

  constructor(private jiraIssuesService: JiraIssuesService) {
    // Search criteria of the issues search page, held here, in this root-scoped service, so they are not lost
    // when navigating away from and back to the page.
    super({
      fromYear: 2020,
      toYear: 2050,
      pullRequestAvailableLabel: 'any',
      analysisAvailability: 'any',
      developmentWorkAvailability: 'any',
      personalInterrestAvailability: 'any',
      excludedStatuses: 'Resolved,Closed',
    });
  }

  protected idOf(issue: JiraIssueDTO): string {
    return issue.key!;
  }

  protected versionOf(issue: JiraIssueDTO): string | undefined {
    return issue.version;
  }

  protected matches(criteria: IssuesCriteriaDTO, issue: JiraIssueDTO): boolean {
    return IssueCriteria.match(criteria, issue);
  }

  protected sortIds(keys: string[]): void {
    keys.sort(compareIssueKeysDesc);
  }

  protected queryEntities(criteria: IssuesCriteriaDTO, limit: number): Observable<JiraIssueDTO[]> {
    return this.jiraIssuesService.queryIssues({ criteria, limit });
  }

  protected queryIdsAndVersions(criteria: IssuesCriteriaDTO, limit: number): Observable<IdAndVersion<string>[]> {
    return this.jiraIssuesService.queryIssueIdAndLastUpdateTimes({ criteria, limit })
      .pipe(map((idAndTimes) => idAndTimes.map((idAndTime) => ({ id: idAndTime.id!, version: idAndTime.version }))));
  }

  protected fetchByIds(keys: string[]): Observable<JiraIssueDTO[]> {
    return this.jiraIssuesService.findIssuesByIds(keys);
  }

  protected queryPartitionStats(): Observable<IssuesPartitionStatsDTO> {
    return this.jiraIssuesService.queryPartitionStats1();
  }

  /** Finds an issue by key, from the cached issues if present, otherwise from the server. */
  findByKey(key: string): Observable<JiraIssueDTO> {
    return this.findCachedOr(key, () => this.jiraIssuesService.findIssueByKey(key));
  }

  /** Finds the keys of the issues nearest to the given one (by issue number, within the same project). */
  findNearbyIssues(key: string): Observable<NearbyJiraIssuesDTO> {
    return this.jiraIssuesService.findNearbyIssues(key);
  }

  /** Re-fetches an issue by key from the server, bypassing the cache, and updates it in the cache. */
  refreshByKey(key: string): Observable<JiraIssueDTO> {
    return this.fetchOneIntoCache(() => this.jiraIssuesService.findIssueByKey(key));
  }

}
