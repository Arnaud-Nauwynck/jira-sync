import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of, shareReplay } from 'rxjs';
import { JiraProjectComponentDTO, JiraProjectVersionDTO, JiraReferentialService } from '../../rest';

@Injectable({ providedIn: 'root' })
export class JiraReferentialDataService {

  private readonly api = inject(JiraReferentialService);

  // Cached on first subscription (lazy), then replayed to every later subscriber without calling the server again.
  // The error fallback is placed after shareReplay: a failed load is not cached, so a later subscription retries.
  readonly projectComponents$: Observable<JiraProjectComponentDTO[]> =
    this.api.getProjectComponents().pipe(
      shareReplay({ bufferSize: 1, refCount: false }),
      catchError((err) => this.emptyOnError<JiraProjectComponentDTO>('projectComponents', err)));

  readonly projectVersions$: Observable<JiraProjectVersionDTO[]> =
    this.api.getProjectVersions().pipe(
      shareReplay({ bufferSize: 1, refCount: false }),
      catchError((err) => this.emptyOnError<JiraProjectVersionDTO>('projectVersions', err)));

  private emptyOnError<T>(name: string, err: unknown): Observable<T[]> {
    console.error(`failed to load referential ${name}, using empty list`, err);
    return of([]);
  }

}
