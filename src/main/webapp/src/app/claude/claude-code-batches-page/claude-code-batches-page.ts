import { Component, DestroyRef, OnInit, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, debounceTime } from 'rxjs';
import { AgGridAngular } from 'ag-grid-angular';
import type { CellClickedEvent, ColDef, GetRowIdParams } from 'ag-grid-community';
import { ClaudeCodeService } from '../../rest/api/claudeCode.service';
import { ResizableHeightDirective } from '../../utils/resizable-height.directive';
import { ClaudeCodeBatchCriteriaDTO, ClaudeCodePromptBatchDTO } from '../../rest';
import { DateRangeFilter } from '../../shared/filters/date-range-filter';
import { TextContainsFilter } from '../../shared/filters/text-contains-filter';
import { NumberRangeFilter } from '../../shared/filters/number-range-filter';
import { LatestRequest } from '../../utils/latest-request';

/** Lists the finished {@code claude} CLI prompt invocations persisted by
 * {@code ClaudeCodePromptBatchRepository}, matching the Search Criteria panel, fetched via
 * {@code POST .../claude-code/query}. */
@Component({
  imports: [AgGridAngular, ResizableHeightDirective, DateRangeFilter, TextContainsFilter, NumberRangeFilter],
  selector: 'app-claude-code-prompt-batches-page',
  templateUrl: './claude-code-batches-page.html',
})
export class ClaudeCodeBatchesPage implements OnInit {

  // Batches shown in the grid, as returned by the last /query call, sorted by startTime desc.
  readonly batches = signal<ClaudeCodePromptBatchDTO[]>([]);

  readonly loading = signal(false);

  // Search criteria, sent as-is to POST .../claude-code/query.
  fromDate = '';
  toDate = '';
  promptContains = '';
  outputResultContains = '';
  minOutputTokens: number | null = null;
  maxOutputTokens: number | null = null;

  // The batch currently shown in the master-detail panel below the grid, or undefined when closed.
  readonly selectedBatch = signal<ClaudeCodePromptBatchDTO | undefined>(undefined);

  // Finished batches have no id in the DTO: startTime (epoch millis, set once when the batch starts) identifies the row.
  getRowId = (params: GetRowIdParams<ClaudeCodePromptBatchDTO>) => String(params.data.startTime);

  colDefs: ColDef<ClaudeCodePromptBatchDTO>[] = [
    { headerName: 'Started', width: 180,
      cellStyle: { cursor: 'pointer', textDecoration: 'underline' },
      valueGetter: (params) => params.data?.startTime,
      valueFormatter: (params) => this.formatTime(params.value),
      onCellClicked: (params: CellClickedEvent<ClaudeCodePromptBatchDTO>) => {
        if (params.data) {
          this.selectedBatch.set(params.data);
        }
      },
    },
    { headerName: 'Elapsed', width: 110,
      valueGetter: (params) => params.data?.elapsedSeconds,
      valueFormatter: (params) => this.formatElapsed(params.value),
    },
    { headerName: 'Prompt', flex: 1, field: 'prompt' },
    { headerName: 'Output', flex: 1, field: 'outputResult' },
    { headerName: 'Cost ($)', width: 110,
      valueGetter: (params) => params.data?.total_cost_usd,
      valueFormatter: (params) => params.value != null ? params.value.toFixed(4) : '',
    },
    { headerName: 'Input Tokens', width: 130, field: 'input_tokens' },
    { headerName: 'Cache Creation Tokens', width: 160, field: 'cache_creation_input_tokens' },
    { headerName: 'Cache Read Tokens', width: 150, field: 'cache_read_input_tokens' },
    { headerName: 'Output Tokens', width: 130, field: 'output_tokens' },
    { headerName: 'Thinking Tokens', width: 140, field: 'output_thinking_tokens' },
    { headerName: 'Turns', width: 90,
      valueGetter: (params) => params.data?.details?.num_turns,
    },
    { headerName: 'Error', width: 90,
      valueGetter: (params) => params.data?.details?.is_error,
    },
  ];

  // Typing in a criteria filter emits here: the search runs once the typing pauses.
  private readonly criteriaChanges = new Subject<void>();

  // Only the last query is published: a late response to an outdated criteria is dropped.
  private readonly queryRequest: LatestRequest<ClaudeCodePromptBatchDTO[]>;

  constructor(private claudeCodeService: ClaudeCodeService, destroyRef: DestroyRef) {
    this.queryRequest = new LatestRequest(destroyRef,
      (batches) => {
        this.batches.set(batches.slice().sort((a, b) => (b.startTime ?? 0) - (a.startTime ?? 0)));
        this.loading.set(false);
      },
      (err) => {
        console.error('failed to query claude-code prompt batches', err);
        this.loading.set(false);
      });
    this.criteriaChanges
      .pipe(debounceTime(300), takeUntilDestroyed(destroyRef))
      .subscribe(() => this.onSearch());
  }

  ngOnInit() {
    this.reload();
  }

  reload() {
    this.onSearch();
  }

  /** Called on every criteria edit: debounced, so that fast typing sends a single query. */
  onCriteriaChanged() {
    this.criteriaChanges.next();
  }

  onSearch() {
    this.loading.set(true);
    const criteria: ClaudeCodeBatchCriteriaDTO = {
      fromDate: this.fromDate || undefined,
      toDate: this.toDate || undefined,
      promptContains: this.promptContains || undefined,
      outputResultContains: this.outputResultContains || undefined,
      minOutputTokens: this.minOutputTokens ?? undefined,
      maxOutputTokens: this.maxOutputTokens ?? undefined,
    };
    this.queryRequest.run(() => this.claudeCodeService.queryPromptBatches(criteria));
  }

  closeDetail() {
    this.selectedBatch.set(undefined);
  }

  formatTime(startTime: number | undefined): string {
    return startTime != null ? new Date(startTime).toLocaleString() : '';
  }

  formatElapsed(elapsedSeconds: number | undefined): string {
    return elapsedSeconds != null ? Math.round(elapsedSeconds) + 's' : '';
  }
}
