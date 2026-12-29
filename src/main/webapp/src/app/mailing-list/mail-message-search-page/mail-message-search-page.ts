import { Component, OnInit, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { EMPTY, Subject, catchError, switchMap } from 'rxjs';
import { MailMessageCriteriaDTO, MailMessageDTO } from '../../rest';
import { MailMessagesDataService } from './mail-messages-data.service';
import { MailMessageView } from '../mail-message-view/mail-message-view';
import { MailMessageListView } from '../mail-message-list-view/mail-message-list-view';
import { MailMessageCriteriaView, MailMessageSearchMode } from '../mail-message-criteria-view/mail-message-criteria-view';
import { SearchStatsBar } from '../../jira/issues-search-page/filters/search-stats-bar';
import { applyQueryParamsToCriteria, criteriaToQueryParams } from '../../utils/criteria-query-params';
import { httpErrorMessage } from '../../utils/http-error-message';
import { toDisplayId } from '../../utils/mail-message-id';

/** Criteria fields to convert back from string to number when read from the URL query params. */
/** Criteria fields that can be restored from the URL query params (other params are ignored). */
const CRITERIA_KEYS = ['fromMonth', 'toMonth', 'fromPattern', 'subjectPattern', 'bodyPattern', 'messageIdPattern',
  'subjectContains', 'bodyContains', 'fromContains', 'toCcContains', 'analysisSummaryContains',
  'analysisUserExtraPromptsContains', 'analysisSummaryUpdatedFrom', 'analysisSummaryUpdatedTo',
  'analysisSummaryMinTokensK', 'analysisSummaryMaxTokensK', 'analysisAvailability',
  'developmentWorkDescribedContains', 'developmentWorkUserExtraPromptsContains', 'developmentWorkUpdatedFrom',
  'developmentWorkUpdatedTo', 'developmentWorkMinTokensK', 'developmentWorkMaxTokensK', 'developmentWorkAvailability',
  'personalInterrestCommentContains', 'personalInterrestMinPriority', 'personalInterrestMaxPriority',
  'personalInterrestAvailability'];

const NUMERIC_CRITERIA_KEYS = ['analysisSummaryMinTokensK', 'analysisSummaryMaxTokensK',
  'developmentWorkMinTokensK', 'developmentWorkMaxTokensK',
  'personalInterrestMinPriority', 'personalInterrestMaxPriority'];

@Component({
  imports: [MailMessageView, MailMessageListView, MailMessageCriteriaView, SearchStatsBar],
  selector: 'app-mail-message-list',
  templateUrl: './mail-message-search-page.html',
})
export class MailMessageSearchPage implements OnInit {

  /** Search criteria, edited in-place by the criteria view, and sent as-is to the server on a search.
   * Held by the root-scoped data service, so it survives leaving and re-entering this page. */
  get criteria(): MailMessageCriteriaDTO {
    return this.messagesDataService.criteria;
  }

  /** Cap passed to the server on a search: held by the data service, alongside the criteria. */
  get limit(): number {
    return this.messagesDataService.limit;
  }
  set limit(limit: number) {
    this.messagesDataService.limit = limit;
  }

  // The message currently shown in the master-detail panel below the grid, or undefined when closed.
  readonly selectedMessage = signal<MailMessageDTO | undefined>(undefined);

  // The grid, absent while hidden (see hideList): queried by type since a template reference variable
  // declared inside an @if block isn't visible to bindings outside of that block.
  private readonly listView = viewChild(MailMessageListView);

  // Mode of the criteria view's shrinked panel, mirrored here to know when a "by id" search should
  // auto-open its unique match (see search()).
  searchMode: MailMessageSearchMode = 'recent';

  // True once a "by id" search auto-opened its unique match: the grid is then hidden, as if the row
  // had been picked from it. Reset by closeDetail() or by leaving "by id" mode.
  readonly hideList = signal(false);

  // True while a server search is in-flight, to disable the "Search" button.
  // Signals, so that the template refreshes when an HTTP callback changes them (the app runs without zone.js).
  readonly loading = signal(false);

  // Error of the last failed search, displayed next to the "Search" button, or '' when the last search succeeded.
  readonly loadErrorMessage = signal('');

  // One emission per search(): switchMap drops the previous request, so an outdated response is never published.
  private readonly searchRequests = new Subject<void>();

  constructor(
    readonly messagesDataService: MailMessagesDataService,
    private router: Router,
    private route: ActivatedRoute,
  ) {
    this.searchRequests
      .pipe(
        switchMap(() => this.messagesDataService.query(this.criteria, this.limit).pipe(
          // Caught on the inner query, so that a failed search does not end the stream.
          catchError((err) => {
            console.error('failed to search mailing-list messages', err)
            this.loadErrorMessage.set(httpErrorMessage(err));
            this.loading.set(false);
            return EMPTY;
          }))),
        takeUntilDestroyed())
      .subscribe(() => {
        this.loading.set(false);
        this.applyByIdAutoSelect(this.messagesDataService.messages());
      });
  }

  ngOnInit() {
    const limitParam = applyQueryParamsToCriteria(this.criteria, this.route.snapshot.queryParams, CRITERIA_KEYS, NUMERIC_CRITERIA_KEYS);
    if (limitParam) {
      this.limit = limitParam;
    }
    // Re-use the rows already cached by the data service when they match: re-entering the page is then instant.
    if (!this.messagesDataService.isUpToDate(this.criteria, this.limit)) {
      this.search();
    }
    this.messagesDataService.loadPartitionStats();
  }

  closeDetail() {
    this.selectedMessage.set(undefined);
    this.hideList.set(false);
  }

  onSearchModeChange(mode: MailMessageSearchMode) {
    this.searchMode = mode;
    if (mode !== 'byId') {
      this.hideList.set(false);
    }
  }

  onCriteriaChanged() {
    const listView = this.listView();
    listView?.onFilterInputsChanged();
    // The grid's client-side filter reflects the in-place criteria edit immediately; `messagesDataService.messages()`
    // does not, since it still holds the last *server* search's rows until a new search is issued.
    this.applyByIdAutoSelect(listView?.getDisplayedRows() ?? []);
  }

  openDetailAsRoute() {
    const message = this.selectedMessage();
    if (message?.messageId) {
      this.router.navigate(['/mailing-list-message', toDisplayId(message)]);
    }
  }

  search() {
    this.loading.set(true);
    this.loadErrorMessage.set('');
    this.publishCriteriaAsQueryParams();
    this.searchRequests.next();
  }

  /** In "by id" mode, opens the detail panel and hides the grid as soon as `results` narrows down to a
   * single message, as if that row had been picked from the grid; otherwise leaves the grid showing. */
  private applyByIdAutoSelect(results: MailMessageDTO[]) {
    if (this.searchMode !== 'byId') {
      return;
    }
    if (results.length === 1) {
      this.selectedMessage.set(results[0]);
      this.hideList.set(true);
    } else {
      this.selectedMessage.set(undefined);
      this.hideList.set(false);
    }
  }

  /** Mirrors the searched criteria into the URL, so the search is bookmarkable and survives a reload. */
  private publishCriteriaAsQueryParams() {
    this.router.navigate([], {
      relativeTo: this.route,
      queryParams: criteriaToQueryParams(this.criteria, this.limit),
      replaceUrl: true,
    });
  }

  /** Sum of the "archived" (month) partition counts falling within the current [fromMonth, toMonth] criteria. */
  availableInRange(): number {
    const stats = this.messagesDataService.partitionStats()?.statsPerMonth ?? [];
    const fromMonth = this.criteria.fromMonth;
    const toMonth = this.criteria.toMonth;
    return stats
      .filter((s) => (!fromMonth || (s.month ?? '') >= fromMonth) && (!toMonth || (s.month ?? '') <= toMonth))
      .reduce((sum, s) => sum + (s.count ?? 0), 0);
  }

  /** Grand total of messages across every "archived" (month) partition. */
  grandTotal(): number {
    const stats = this.messagesDataService.partitionStats()?.statsPerMonth ?? [];
    return stats.reduce((sum, s) => sum + (s.count ?? 0), 0);
  }

}
