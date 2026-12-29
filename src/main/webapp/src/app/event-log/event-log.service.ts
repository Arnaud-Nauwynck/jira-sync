import { Injectable, signal } from '@angular/core';
import { EMPTY, Subscription, catchError, exhaustMap, tap, timer } from 'rxjs';
import {ChangeLogEvent, ChangeLogService, GithubPRChange, JiraIssueChange, MailingListChange} from '../rest';
import { IssuesDataService } from '../jira/service/issues-data.service';
import { GithubPullRequestsDataService } from '../github/service/github-pull-requests-data.service';
import { MailMessagesDataService } from '../mailing-list/mail-message-search-page/mail-messages-data.service';
import { httpErrorMessage } from '../utils/http-error-message';

const DEFAULT_MAX_EVENTS = 500;
const POLL_INTERVAL_MS = 5000;

/**
 * Polls the server's {@link ChangeLogService} for recent Jira issue / GitHub PR / mailing-list
 * changes, keeps an in-memory rolling window of them (most recent first), and, for each incoming
 * event, refreshes the corresponding entity in whichever *DataService already caches it (so open
 * grids/pages pick up the change without a manual reload), or invalidates that cache when the entity
 * is not held yet. Polling can be suspended/resumed, e.g. while the event-log page is not visible.
 */
@Injectable({ providedIn: 'root' })
export class EventLogService {

  // Most recent events first, capped at DEFAULT_MAX_EVENTS.
  readonly events = signal<ChangeLogEvent[]>([]);

  readonly suspended = signal(true);

  // Message of the last failed poll, or undefined once a poll succeeds again.
  readonly pollError = signal<string | undefined>(undefined);

  private lastSeq = 0;
  private pollSubscription?: Subscription;

  constructor(
    private changeLogService: ChangeLogService,
    private issuesDataService: IssuesDataService,
    private githubPullRequestsDataService: GithubPullRequestsDataService,
    private mailMessagesDataService: MailMessagesDataService,
  ) {}

  resume() {
    if (this.pollSubscription) {
      return;
    }
    this.suspended.set(false);
    this.pollError.set(undefined);
    // errors are caught inside the inner request, so a failed poll does not terminate the timer;
    // exhaustMap (not switchMap) lets a slow response complete instead of being cancelled by the next tick
    this.pollSubscription = timer(0, POLL_INTERVAL_MS)
      .pipe(exhaustMap(() => this.changeLogService.getEventsSince(this.lastSeq).pipe(
        tap(() => this.pollError.set(undefined)),
        catchError((err) => {
          console.error('failed to poll change-log events', err);
          this.pollError.set(httpErrorMessage(err));
          return EMPTY;
        }),
      )))
      .subscribe((newEvents) => this.onNewEvents(newEvents));
  }

  suspend() {
    this.pollSubscription?.unsubscribe();
    this.pollSubscription = undefined;
    this.suspended.set(true);
    this.pollError.set(undefined);
  }

  clear() {
    this.events.set([]);
  }

  private onNewEvents(newEvents: ChangeLogEvent[]) {
    if (newEvents.length === 0) {
      return;
    }
    const minSeq = Math.min(...newEvents.map((event) => event.seq ?? 0));
    if (this.lastSeq > 0 && minSeq > this.lastSeq + 1) {
      // events were lost between two polls (server backlog overflow, or backend restart with a new sequence): nothing can be trusted as a delta
      this.invalidateAllDeltaBaselines();
    }
    for (const event of newEvents) {
      this.lastSeq = Math.max(this.lastSeq, event.seq ?? 0);
    }
    this.refreshCachedEntities(newEvents);
    const mostRecentFirst = [...newEvents].reverse();
    this.events.set([...mostRecentFirst, ...this.events()].slice(0, DEFAULT_MAX_EVENTS));
  }

  /** Refreshes each entity referred by the batch at most once, however many events refer to it. */
  private refreshCachedEntities(newEvents: ChangeLogEvent[]) {
    const jiraKeys = new Set<string>();
    const githubNumbers = new Set<number>();
    const mailMessageIds = new Set<string>();
    for (const event of newEvents) {
      switch (event.eventType) {
        case 'jiraIssue': {
          const key = (<JiraIssueChange>event).issueKey;
          if (key) {
            jiraKeys.add(key);
          }
          break;
        }
        case 'githubPR': {
          const number = (<GithubPRChange>event).number;
          if (number != null) {
            githubNumbers.add(number);
          }
          break;
        }
        case 'mailingList': {
          const messageId = (<MailingListChange>event).messageId;
          if (messageId) {
            mailMessageIds.add(messageId);
          }
          break;
        }
      }
    }
    this.refreshJiraIssues(jiraKeys);
    this.refreshGithubPullRequests(githubNumbers);
    this.refreshMailMessages(mailMessageIds);
  }

  /** Re-fetches the entities held by the *DataService cache — no point fetching entities nothing currently displays.
   * An entity held by none of them is a new one: the result sets of the server changed, so the data service is told
   * not to compute its next search as a difference with the result it currently holds. */
  private refreshJiraIssues(keys: Set<string>) {
    let newEntity = false;
    for (const key of keys) {
      if (this.issuesDataService.isCached(key)) {
        this.issuesDataService.refreshByKey(key).subscribe({ error: (err) => console.error('failed to refresh jira issue', key, err) });
      } else {
        newEntity = true;
      }
    }
    if (newEntity) {
      this.issuesDataService.invalidateDeltaBaseline();
    }
  }

  private refreshGithubPullRequests(numbers: Set<number>) {
    let newEntity = false;
    for (const number of numbers) {
      if (this.githubPullRequestsDataService.isCached(number)) {
        this.githubPullRequestsDataService.refreshByNumber(number).subscribe({ error: (err) => console.error('failed to refresh github PR', number, err) });
      } else {
        newEntity = true;
      }
    }
    if (newEntity) {
      this.githubPullRequestsDataService.invalidateDeltaBaseline();
    }
  }

  private refreshMailMessages(messageIds: Set<string>) {
    let newEntity = false;
    for (const messageId of messageIds) {
      if (this.mailMessagesDataService.isCached(messageId)) {
        this.mailMessagesDataService.refreshByMessageId(messageId).subscribe({ error: (err) => console.error('failed to refresh mailing-list message', messageId, err) });
      } else {
        newEntity = true;
      }
    }
    if (newEntity) {
      this.mailMessagesDataService.invalidateDeltaBaseline();
    }
  }

  private invalidateAllDeltaBaselines() {
    this.issuesDataService.invalidateDeltaBaseline();
    this.githubPullRequestsDataService.invalidateDeltaBaseline();
    this.mailMessagesDataService.invalidateDeltaBaseline();
  }
}
