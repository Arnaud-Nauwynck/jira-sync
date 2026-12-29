import { Params } from '@angular/router';
import { clearCriteriaFields } from './clear-criteria';

/**
 * Serialization of a flat search-criteria DTO (+ its fetch `limit`) to/from the URL query params,
 * so a search is bookmarkable, shareable, and restored on a browser reload / Back-Forward.
 *
 * Only the criteria fields that are actually set are written; on the way back, the URL is the complete
 * description of the search: the criteria are cleared first, then the known params are applied onto them.
 */

/** Query param holding the server-fetch cap, alongside the criteria fields. */
const LIMIT_PARAM = 'limit';

export function criteriaToQueryParams(criteria: object, limit: number): Params {
  const params: Params = {};
  for (const [key, value] of Object.entries(criteria)) {
    if (value !== undefined && value !== null && value !== '') {
      params[key] = String(value);
    }
  }
  params[LIMIT_PARAM] = String(limit);
  return params;
}

/**
 * Applies the criteria fields found in `params` onto `criteria`, in place.
 * - When `params` holds at least one search param (a known criteria key, or `limit`), the criteria are
 *   cleared first, so a field absent from the URL is "cleared" rather than keeping its default.
 *   With no search param at all, the criteria are left untouched, so the defaults apply.
 * - Params not listed in `criteriaKeys` are ignored.
 * - Fields listed in `numericKeys` are converted back to `number` (query params are always strings);
 *   values that do not convert to a finite number are ignored.
 * Returns the `limit` param when present and numeric, otherwise undefined.
 */
export function applyQueryParamsToCriteria(
    criteria: object,
    params: Params,
    criteriaKeys: readonly string[],
    numericKeys: readonly string[],
): number | undefined {
  const known = new Set(criteriaKeys);
  const numerics = new Set(numericKeys);
  const target = criteria as Record<string, string | number | undefined>;
  const criteriaParams = Object.entries(params)
    .filter(([key]) => known.has(key))
    .map(([key, rawValue]) => [key, Array.isArray(rawValue) ? rawValue[0] : rawValue] as const);
  const hasLimit = params[LIMIT_PARAM] !== undefined;

  if (criteriaParams.length > 0 || hasLimit) {
    clearCriteriaFields(criteria);
  }
  for (const [key, value] of criteriaParams) {
    if (numerics.has(key)) {
      const numeric = Number(value);
      if (value !== '' && Number.isFinite(numeric)) {
        target[key] = numeric;
      }
    } else {
      target[key] = value;
    }
  }
  const limit = Number(params[LIMIT_PARAM]);
  return Number.isFinite(limit) && limit > 0 ? limit : undefined;
}
