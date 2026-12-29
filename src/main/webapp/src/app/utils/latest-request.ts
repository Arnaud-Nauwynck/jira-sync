import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { EMPTY, Observable, Subject, catchError, switchMap } from 'rxjs';

/**
 * Runs at most one request at a time for a component: starting a new request cancels the in-flight one
 * (switchMap), so a late response to an outdated request never overwrites the result of a newer one.
 *
 * The subscription is released when the owning component is destroyed.
 */
export class LatestRequest<T> {

  private readonly requests = new Subject<() => Observable<T>>();

  constructor(
    destroyRef: DestroyRef,
    private readonly onResult: (value: T) => void,
    private readonly onError: (err: unknown) => void,
  ) {
    this.requests
      .pipe(
        switchMap((request) => request().pipe(
          // Caught on the inner request, so that a failed request does not end the stream.
          catchError((err) => {
            this.onError(err);
            return EMPTY;
          }))),
        takeUntilDestroyed(destroyRef))
      .subscribe((value) => this.onResult(value));
  }

  /** Starts a new request, cancelling any request still in flight. */
  run(request: () => Observable<T>): void {
    this.requests.next(request);
  }
}
