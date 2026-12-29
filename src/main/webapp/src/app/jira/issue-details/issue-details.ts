import { Component, DestroyRef, EventEmitter, Input, OnChanges, OnInit, Output, SimpleChanges, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import { EMPTY, Subject, catchError, finalize, merge, switchMap, tap } from 'rxjs';
import { JiraIssueDTO, NearbyJiraIssuesDTO } from '../../rest';
import { IssuesDataService } from '../service/issues-data.service';
import { IssueView } from '../issue-view/issue-view';
import { httpErrorMessage } from '../../utils/http-error-message';

@Component({
  imports: [IssueView],
  selector: 'app-issue-details',
  templateUrl: './issue-details.html',
})
export class IssueDetailsPage implements OnInit, OnChanges {

  /** Issue key to load when embedded directly (e.g. in a master-detail panel); takes precedence over the route param. */
  @Input() issueKey?: string;

  /** Emits the key of the issue navigated to with prev/next when embedded, so that the parent's selection stays in sync. */
  @Output() issueKeyChange = new EventEmitter<string>();

  readonly issue = signal<JiraIssueDTO | undefined>(undefined);
  readonly nearby = signal<NearbyJiraIssuesDTO | undefined>(undefined);
  readonly notFound = signal(false);
  readonly errorMessage = signal('');
  readonly refreshing = signal(false);

  private currentKey?: string;

  // One emission per load: switchMap cancels the previous load, so a late response never overwrites a newer issue.
  private readonly loadRequests = new Subject<string>();

  // One emission per refresh: switchMap cancels the previous refresh.
  private readonly refreshRequests = new Subject<string>();

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private issuesDataService: IssuesDataService,
    private destroyRef: DestroyRef,
  ) {
    this.loadRequests
      .pipe(
        switchMap((key) => merge(
          this.issuesDataService.findByKey(key).pipe(
            tap((issue) => {
              this.issue.set(issue);
              this.notFound.set(false);
              this.errorMessage.set('');
            }),
            catchError((err) => {
              this.showLoadError(err, 'failed to load issue');
              return EMPTY;
            })),
          this.issuesDataService.findNearbyIssues(key).pipe(
            tap((nearby) => this.nearby.set(nearby)),
            catchError((err) => {
              console.error('failed to load nearby issues', err);
              return EMPTY;
            })),
        )),
        takeUntilDestroyed(this.destroyRef))
      .subscribe();

    this.refreshRequests
      .pipe(
        switchMap((key) => this.issuesDataService.refreshByKey(key).pipe(
          tap((issue) => {
            if (key === this.currentKey) {
              this.issue.set(issue);
              this.errorMessage.set('');
            }
          }),
          catchError((err) => {
            if (key === this.currentKey) {
              // The previous issue stays displayed: the error is shown next to it.
              console.error('failed to refresh issue', err);
              this.errorMessage.set('Refresh failed: ' + httpErrorMessage(err));
            }
            return EMPTY;
          }),
          finalize(() => this.refreshing.set(false)))),
        takeUntilDestroyed(this.destroyRef))
      .subscribe();
  }

  ngOnInit() {
    if (this.issueKey) {
      this.loadIssue(this.issueKey);
    } else {
      this.route.paramMap
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe((params) => {
          const key = params.get('key');
          if (key) {
            this.loadIssue(key);
          }
        });
    }
  }

  ngOnChanges(changes: SimpleChanges) {
    if (changes['issueKey'] && !changes['issueKey'].firstChange && this.issueKey && this.issueKey !== this.currentKey) {
      this.loadIssue(this.issueKey);
    }
  }

  /** Navigates the "prev"/"next" toolbar buttons to another issue: reloads in place when embedded
   * (driven by the `issueKey` @Input, not the route), otherwise navigates the route. */
  goToIssue(key: string | undefined | null) {
    if (!key) {
      return;
    }
    if (this.issueKey) {
      this.issueKeyChange.emit(key);
      this.loadIssue(key);
    } else {
      this.router.navigate(['/issue', key]);
    }
  }

  refresh() {
    if (this.currentKey == null) {
      return;
    }
    this.refreshing.set(true);
    this.refreshRequests.next(this.currentKey);
  }

  private loadIssue(key: string) {
    this.currentKey = key;
    this.nearby.set(undefined);
    this.notFound.set(false);
    this.errorMessage.set('');
    this.loadRequests.next(key);
  }

  private showLoadError(err: unknown, logMessage: string) {
    console.error(logMessage, err);
    this.issue.set(undefined);
    this.notFound.set(err instanceof HttpErrorResponse && err.status === 404);
    this.errorMessage.set(this.notFound() ? '' : httpErrorMessage(err));
  }
}
