import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { GitHubPrCriteriaDTO, GitHubPrPartitionStatsDTO, GitHubPullRequestDTO, GitHubPullRequestsService, NearbyGitHubPullRequestsDTO } from '../../rest';
import { IdAndVersion, SearchDataService } from '../../utils/search-data-service';
import { GithubPrCriteria } from './GithubPrCriteria';

@Injectable({ providedIn: 'root' })
export class GithubPullRequestsDataService extends SearchDataService<number, GitHubPullRequestDTO, GitHubPrCriteriaDTO, GitHubPrPartitionStatsDTO> {

  protected readonly label = 'github pr';

  constructor(private gitHubPullRequestsService: GitHubPullRequestsService) {
    // Search criteria of the github pull requests search page, held here, in this root-scoped service, so they are
    // not lost when navigating away from and back to the page.
    super({
      fromYear: 2020,
      toYear: 2050,
      draftAvailability: 'any',
      mergedAvailability: 'no',
      mergeableAvailability: 'any',
      analysisAvailability: 'any',
      developmentWorkAvailability: 'any',
      personalInterrestAvailability: 'any',
      excludedStates: 'closed',
    });
  }

  protected idOf(pullRequest: GitHubPullRequestDTO): number {
    return pullRequest.number!;
  }

  protected versionOf(pullRequest: GitHubPullRequestDTO): string | undefined {
    return pullRequest.version;
  }

  protected matches(criteria: GitHubPrCriteriaDTO, pullRequest: GitHubPullRequestDTO): boolean {
    return GithubPrCriteria.match(criteria, pullRequest);
  }

  /** Orders pull request numbers descending (most recent first). */
  protected sortIds(numbers: number[]): void {
    numbers.sort((left, right) => right - left);
  }

  protected queryEntities(criteria: GitHubPrCriteriaDTO, limit: number): Observable<GitHubPullRequestDTO[]> {
    return this.gitHubPullRequestsService.queryPullRequests({ criteria, limit });
  }

  protected queryIdsAndVersions(criteria: GitHubPrCriteriaDTO, limit: number): Observable<IdAndVersion<number>[]> {
    return this.gitHubPullRequestsService.queryPullRequestIdAndLastUpdateTimes({ criteria, limit })
      .pipe(map((idAndTimes) => idAndTimes.map((idAndTime) => ({ id: idAndTime.id!, version: idAndTime.version }))));
  }

  protected fetchByIds(numbers: number[]): Observable<GitHubPullRequestDTO[]> {
    return this.gitHubPullRequestsService.findByIds1(numbers);
  }

  protected queryPartitionStats(): Observable<GitHubPrPartitionStatsDTO> {
    return this.gitHubPullRequestsService.queryPartitionStats2();
  }

  /** Finds a pull request by number, from the cached pull requests if present, otherwise from the server. */
  findByNumber(number: number): Observable<GitHubPullRequestDTO> {
    return this.findCachedOr(number, () => this.gitHubPullRequestsService.findPullRequestByNumber(number));
  }

  /** Finds the numbers of the PRs nearest to the given one (by PR number). */
  findNearbyPullRequests(number: number): Observable<NearbyGitHubPullRequestsDTO> {
    return this.gitHubPullRequestsService.findNearbyPullRequests(number);
  }

  /** Re-fetches a pull request by number from the server, bypassing the cache, and updates it in the cache. */
  refreshByNumber(number: number): Observable<GitHubPullRequestDTO> {
    return this.fetchOneIntoCache(() => this.gitHubPullRequestsService.findPullRequestByNumber(number));
  }

}
