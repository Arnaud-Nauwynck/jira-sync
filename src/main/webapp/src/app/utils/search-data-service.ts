import { Signal, computed, signal } from '@angular/core';
import { Observable, map, of, switchMap, tap } from 'rxjs';
import { EntityCache } from './entity-cache';
import { sameCriteria } from './same-criteria';

export const DEFAULT_SEARCH_LIMIT = 5000;

/** Id and server version of one entity matching a criteria, as listed by the server before any download. */
export interface IdAndVersion<ID> {
  id: ID;
  version: string | undefined;
}

/**
 * Root-scoped data holder of one search page: the criteria (edited in-place by the criteria view), the
 * entities fetched so far, and the keys of the result of the last search.
 *
 * Only what is not held yet, or whose cached copy has another server version, is downloaded:
 * - no result held yet: the whole result is downloaded (see {@link queryFull});
 * - otherwise: the matching ids and their versions are downloaded, and only the missing or outdated
 *   entities are fetched (see {@link queryRefreshOutdated}). The version covers the annotations too.
 *
 * Subclasses (one per module: jira, github, mailing-list) only supply the server calls, the id, the version,
 * the criteria match and the result order of their entity type.
 */
export abstract class SearchDataService<ID, T, C extends object, S> {

  /** Search criteria, edited in-place by the criteria view, and sent as-is to the server on a search. */
  readonly criteria: C;

  /** Cap passed to the server on a search. */
  limit = DEFAULT_SEARCH_LIMIT;

  // Every entity fetched from the server so far, so that changing the criteria only downloads the entities newly matched.
  protected readonly cache: EntityCache<ID, T>;

  // Ids of the entities matching the last searched criteria, in result order.
  private readonly resultIds = signal<ID[]>([]);

  // Row Data: the entities of the last search, shared with anyone injecting the subclass.
  readonly results: Signal<T[]> = computed<T[]>(() => {
    this.cache.version(); // re-evaluate whenever the cached entities change, and not only the result ids
    return this.cache.getAll(this.resultIds());
  });

  // Snapshot (deep copy) of the criteria, and the limit, that produced the current `results`:
  // a copy, because `criteria` is a mutable object that the criteria view keeps editing in place.
  readonly lastCriteria = signal<C | undefined>(undefined);
  readonly lastLimit = signal<number>(DEFAULT_SEARCH_LIMIT);

  // Count of locally-synced entities per partition, loaded once and used to show how many are available
  // versus how many currently match the search criteria.
  readonly partitionStats = signal<S | undefined>(undefined);

  protected constructor(criteria: C) {
    this.criteria = criteria;
    this.cache = new EntityCache<ID, T>((entity) => this.idOf(entity));
  }

  /** Identifier of an entity, as used by the cache and the result ids. */
  protected abstract idOf(entity: T): ID;

  /** Server version of an entity: changes whenever the entity or its annotations change server-side. */
  protected abstract versionOf(entity: T): string | undefined;

  /** Whether the entity matches the full criteria, applied client-side. */
  protected abstract matches(criteria: C, entity: T): boolean;

  /** Sorts the ids into result order (in place), using the cache when the order depends on the entities. */
  protected abstract sortIds(ids: ID[]): void;

  /** Server call: the entities matching the criteria, in full. */
  protected abstract queryEntities(criteria: C, limit: number): Observable<T[]>;

  /** Server call: the ids and versions of the entities matching the criteria. The ids are normalized to {@link idOf} form. */
  protected abstract queryIdsAndVersions(criteria: C, limit: number): Observable<IdAndVersion<ID>[]>;

  /** Server call: the entities having the given ids. */
  protected abstract fetchByIds(ids: ID[]): Observable<T[]>;

  /** Server call: the per-partition counts. */
  protected abstract queryPartitionStats(): Observable<S>;

  /** Name of the entities, used in log messages. */
  protected abstract readonly label: string;

  /** True when `results` already holds the result of exactly this criteria+limit, so re-querying is useless. */
  isUpToDate(criteria: C, limit: number): boolean {
    const lastCriteria = this.lastCriteria();
    return lastCriteria !== undefined && limit === this.lastLimit() && sameCriteria(lastCriteria, criteria);
  }

  /**
   * Queries the entities matching the criteria: the returned (cold) Observable performs the query on
   * subscription, and updates the `results` signal with the result.
   *
   * The criteria are copied at call time, not at subscription: later in-place edits do not affect this query.
   */
  query(criteria: C, limit = DEFAULT_SEARCH_LIMIT): Observable<T[]> {
    const snapshot = structuredClone(criteria);
    if (this.lastCriteria() === undefined) {
      return this.queryFull(snapshot, limit);
    }
    return this.queryRefreshOutdated(snapshot, limit);
  }

  /** Forces the next query() to re-download the full result, instead of refreshing the held one: to be
   * called when the entities held by the server may have changed. */
  invalidateDeltaBaseline() {
    this.lastCriteria.set(undefined);
  }

  /** Loads the per-partition counts, once: they only change when re-syncing sources. */
  loadPartitionStats() {
    if (this.partitionStats()) {
      return;
    }
    this.queryPartitionStats()
      .subscribe({
        next: (stats) => {
          this.partitionStats.set(stats);
        },
        error: (err) => {
          console.error(`failed to load ${this.label} partition stats`, err);
        },
      });
  }

  /** True when the entity is already held by the cache, and therefore worth refreshing. */
  isCached(id: ID): boolean {
    return this.cache.has(id);
  }

  /** Finds an entity by id, from the cache if present, otherwise from the server (see {@link fetchOneIntoCache}). */
  protected findCachedOr(id: ID, fetch: () => Observable<T>): Observable<T> {
    const cached = this.cache.get(id);
    if (cached !== undefined) {
      return of(cached);
    }
    return this.fetchOneIntoCache(fetch);
  }

  /** Fetches one entity from the server, bypassing the cache, and updates it in the cache. */
  protected fetchOneIntoCache(fetch: () => Observable<T>): Observable<T> {
    return fetch().pipe(tap((entity) => this.cache.put(entity)));
  }

  /** Downloads the whole result: used for the first search, having nothing to compare with. */
  private queryFull(criteria: C, limit: number): Observable<T[]> {
    return this.queryEntities(criteria, limit)
      .pipe(map((entities) => {
        this.putAllInCache(entities);
        return this.publishResult(entities.map((entity) => this.idOf(entity)), criteria, limit);
      }));
  }

  /**
   * Runs the search again: only the matching ids, each with the version of its entity, are downloaded,
   * and only the entities that are not cached yet, or whose cached copy has another version, are fetched.
   *
   * Nothing but the id+version list travels over the wire when nothing changed server-side.
   */
  private queryRefreshOutdated(criteria: C, limit: number): Observable<T[]> {
    return this.queryIdsAndVersions(criteria, limit)
      .pipe(
        switchMap((idAndVersions) => {
          const ids = idAndVersions.map((idAndVersion) => idAndVersion.id);
          const outdatedIds = idAndVersions.filter((idAndVersion) => this.isOutdated(idAndVersion))
              .map((idAndVersion) => idAndVersion.id);
          return (outdatedIds.length === 0) ? of(ids)
              : this.fetchIntoCache(outdatedIds).pipe(map(() => ids));
        }),
        map((ids) => this.publishResult(ids, criteria, limit)));
  }

  /** True when the entity is not cached yet, or its cached copy has another server version. */
  private isOutdated(idAndVersion: IdAndVersion<ID>): boolean {
    const cached = this.cache.get(idAndVersion.id);
    return cached === undefined || this.versionOf(cached) !== idAndVersion.version;
  }

  /** Fetches the entities having the given ids from the server, into the cache. */
  private fetchIntoCache(ids: ID[]): Observable<T[]> {
    return this.fetchByIds(ids)
      .pipe(tap((entities) => this.putAllInCache(entities)));
  }

  private putAllInCache(entities: T[]) {
    try {
      this.cache.putAll(entities);
    } catch (ex) {
      console.error(`Failed putAll ${this.label}`, ex, entities);
    }
  }

  /** Publishes the ids of a new result: sorting them here, and not in the query methods, is what
   * makes the full and the refresh query return the entities in the very same order.
   *
   * Re-applies the full criteria against the cached entities before publishing: the refresh query only
   * asks the server for the matching ids, so a criteria the server matches more loosely than the client
   * (or a field the client added that the server doesn't know about yet) would otherwise leak stale
   * extra rows into the result. */
  private publishResult(ids: ID[], criteria: C, limit: number): T[] {
    const matchingIds = ids.filter((id) => {
      const entity = this.cache.get(id);
      return entity !== undefined && this.matches(criteria, entity);
    });
    this.sortIds(matchingIds);
    this.resultIds.set(matchingIds);
    this.lastCriteria.set(criteria); // already a snapshot, see query()
    this.lastLimit.set(limit);
    return this.results();
  }

}
