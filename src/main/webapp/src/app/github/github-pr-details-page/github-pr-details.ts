import { Component, DestroyRef, Input, OnChanges, OnInit, SimpleChanges, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import { EMPTY, Subject, catchError, finalize, merge, switchMap, tap } from 'rxjs';
import { GitHubPullRequestDTO, NearbyGitHubPullRequestsDTO } from '../../rest';
import { GithubPullRequestsDataService } from '../service/github-pull-requests-data.service';
import { GithubPrView } from '../github-pr-view/github-pr-view';
import { httpErrorMessage } from '../../utils/http-error-message';

@Component({
  imports: [GithubPrView],
  selector: 'app-github-pr-details',
  templateUrl: './github-pr-details.html',
})
export class GithubPrDetailsPage implements OnInit, OnChanges {

  /** Pull request number to load when embedded directly (e.g. in a master-detail panel); takes precedence over the route param. */
  @Input() pullRequestNumber?: number;

  readonly pullRequest = signal<GitHubPullRequestDTO | undefined>(undefined);
  readonly nearby = signal<NearbyGitHubPullRequestsDTO | undefined>(undefined);
  readonly notFound = signal(false);
  readonly errorMessage = signal('');
  readonly refreshing = signal(false);

  private currentNumber?: number;

  // One emission per load: switchMap cancels the previous load, so a late response never overwrites a newer pull request.
  private readonly loadRequests = new Subject<number>();

  // One emission per refresh: switchMap cancels the previous refresh.
  private readonly refreshRequests = new Subject<number>();

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private pullRequestsDataService: GithubPullRequestsDataService,
    private destroyRef: DestroyRef,
  ) {
    this.loadRequests
      .pipe(
        switchMap((number) => merge(
          this.pullRequestsDataService.findByNumber(number).pipe(
            tap((pullRequest) => {
              this.pullRequest.set(pullRequest);
              this.notFound.set(false);
              this.errorMessage.set('');
            }),
            catchError((err) => {
              this.showLoadError(err);
              return EMPTY;
            })),
          this.pullRequestsDataService.findNearbyPullRequests(number).pipe(
            tap((nearby) => this.nearby.set(nearby)),
            catchError((err) => {
              console.error('failed to load nearby pull requests', err);
              return EMPTY;
            })),
        )),
        takeUntilDestroyed(this.destroyRef))
      .subscribe();

    this.refreshRequests
      .pipe(
        switchMap((number) => this.pullRequestsDataService.refreshByNumber(number).pipe(
          tap((pullRequest) => {
            if (number === this.currentNumber) {
              this.pullRequest.set(pullRequest);
              this.errorMessage.set('');
            }
          }),
          catchError((err) => {
            if (number === this.currentNumber) {
              // The previous pull request stays displayed: the error is shown next to it.
              console.error('failed to refresh pull request', err);
              this.errorMessage.set('Refresh failed: ' + httpErrorMessage(err));
            }
            return EMPTY;
          }),
          finalize(() => this.refreshing.set(false)))),
        takeUntilDestroyed(this.destroyRef))
      .subscribe();
  }

  ngOnInit() {
    if (this.pullRequestNumber != null) {
      this.loadPullRequest(this.pullRequestNumber);
    } else {
      this.route.paramMap
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe((params) => {
          const number = Number(params.get('number'));
          if (!isNaN(number)) {
            this.loadPullRequest(number);
          }
        });
    }
  }

  ngOnChanges(changes: SimpleChanges) {
    if (changes['pullRequestNumber'] && !changes['pullRequestNumber'].firstChange && this.pullRequestNumber != null) {
      this.loadPullRequest(this.pullRequestNumber);
    }
  }

  /** Navigates the "prev"/"next" toolbar buttons to another PR: reloads in place when embedded
   * (driven by the `pullRequestNumber` @Input, not the route), otherwise navigates the route. */
  goToPullRequest(number: number | undefined | null) {
    if (number == null) {
      return;
    }
    if (this.pullRequestNumber != null) {
      this.loadPullRequest(number);
    } else {
      this.router.navigate(['/github-pull-request', number]);
    }
  }

  refresh() {
    if (this.currentNumber == null) {
      return;
    }
    this.refreshing.set(true);
    this.refreshRequests.next(this.currentNumber);
  }

  private loadPullRequest(number: number) {
    this.currentNumber = number;
    this.nearby.set(undefined);
    this.notFound.set(false);
    this.errorMessage.set('');
    this.loadRequests.next(number);
  }

  private showLoadError(err: unknown) {
    console.error('failed to load pull request', err);
    this.pullRequest.set(undefined);
    this.notFound.set(err instanceof HttpErrorResponse && err.status === 404);
    this.errorMessage.set(this.notFound() ? '' : httpErrorMessage(err));
  }
}
