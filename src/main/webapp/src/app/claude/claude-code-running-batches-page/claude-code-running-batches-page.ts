import { Component, OnDestroy, OnInit, signal } from '@angular/core';
import { AgGridAngular } from 'ag-grid-angular';
import type { CellClickedEvent, ColDef, GetRowIdParams } from 'ag-grid-community';
import { EMPTY, Subscription, catchError, exhaustMap, tap, timer } from 'rxjs';
import { ClaudeCodeService } from '../../rest/api/claudeCode.service';
import { ResizableHeightDirective } from '../../utils/resizable-height.directive';
import { httpErrorMessage } from '../../utils/http-error-message';
import {ClaudeCodePromptRunningBatchDTO} from '../../rest';

const POLL_INTERVAL_MS = 2000;

/** Polls {@code GET .../claude-code/calls} and displays the currently-running {@code claude} CLI
 * prompt invocations in an ag-grid, refreshed every {@link POLL_INTERVAL_MS}. */
@Component({
  imports: [AgGridAngular, ResizableHeightDirective],
  selector: 'app-claude-code-running-batches-page',
  templateUrl: './claude-code-running-batches-page.html',
})
export class ClaudeCodeRunningBatchesPage implements OnInit, OnDestroy {

  readonly calls = signal<ClaudeCodePromptRunningBatchDTO[]>([]);

  readonly suspended = signal(false);

  // Message of the last failed poll, or undefined once a poll succeeds again.
  readonly pollError = signal<string | undefined>(undefined);

  // The call currently shown in the master-detail panel below the grid, or undefined when closed.
  readonly selectedCall = signal<ClaudeCodePromptRunningBatchDTO | undefined>(undefined);

  // Stable row id: polled data replaces rows in place, so selection and scroll position survive a refresh.
  getRowId = (params: GetRowIdParams<ClaudeCodePromptRunningBatchDTO>) => String(params.data.id);

  colDefs: ColDef<ClaudeCodePromptRunningBatchDTO>[] = [
    { headerName: 'Id', field: 'id', width: 160,
      cellStyle: { cursor: 'pointer', textDecoration: 'underline' },
      onCellClicked: (params: CellClickedEvent<ClaudeCodePromptRunningBatchDTO>) => {
        if (params.data) {
          this.selectedCall.set(params.data);
        }
      },
    },
    { headerName: 'Pid', field: 'pid', width: 100 },
    { headerName: 'Started', width: 180,
      valueGetter: (params) => params.data?.startTime,
      valueFormatter: (params) => this.formatTime(params.value),
    },
    { headerName: 'Elapsed', width: 110,
      // the getter returns the changing elapsed seconds, so each poll refreshes the cell (startTime alone never changes)
      valueGetter: (params) => this.elapsedSeconds(params.data?.startTime),
      valueFormatter: (params) => params.value != null ? params.value + 's' : '',
    },
    { headerName: 'Prompt', field: 'prompt', width: 300, flex: 1 },
    { headerName: 'Allowed Tools', width: 400,
      valueGetter: (params) => (params.data?.allowedTools ?? []).join(', '),
    },
  ];

  private pollSubscription?: Subscription;

  constructor(private claudeCodeService: ClaudeCodeService) {}

  ngOnInit() {
    this.resume();
  }

  ngOnDestroy() {
    this.suspend();
  }

  toggleSuspend() {
    if (this.suspended()) {
      this.resume();
    } else {
      this.suspend();
    }
  }

  resume() {
    if (this.pollSubscription) {
      return;
    }
    this.suspended.set(false);
    this.pollError.set(undefined);
    // errors are caught inside the inner request, so a failed poll does not terminate the timer;
    // exhaustMap (not switchMap) lets a slow response complete instead of being cancelled by the next tick
    this.pollSubscription = timer(0, POLL_INTERVAL_MS)
      .pipe(exhaustMap(() => this.claudeCodeService.getCurrentRunningBatches().pipe(
        tap((calls) => {
          this.calls.set(calls);
          this.pollError.set(undefined);
        }),
        catchError((err) => {
          console.error('failed to poll claude-code current calls', err);
          this.pollError.set(httpErrorMessage(err));
          return EMPTY;
        }),
      )))
      .subscribe();
  }

  suspend() {
    this.pollSubscription?.unsubscribe();
    this.pollSubscription = undefined;
    this.suspended.set(true);
    this.pollError.set(undefined);
  }

  closeDetail() {
    this.selectedCall.set(undefined);
  }

  formatTime(startTime: number | undefined): string {
    return startTime != null ? new Date(startTime).toLocaleString() : '';
  }

  elapsedSeconds(startTime: number | undefined): number | undefined {
    if (startTime == null) {
      return undefined;
    }
    return Math.max(0, Math.round((Date.now() - startTime) / 1000));
  }

  formatElapsed(startTime: number | undefined): string {
    const seconds = this.elapsedSeconds(startTime);
    return seconds != null ? seconds + 's' : '';
  }
}
