/**
 * The "excluded values" enum filters are edited as a Set by their widget, but carried by the criteria
 * DTOs as a plain comma-separated string: these 2 functions convert between both representations.
 * Values may contain commas (e.g. Jira component names): they are escaped with a backslash, see {@link Crit.parseEscapedCsvList}.
 */

import { Crit } from './Crit';

export function csvToSet(csv: string | undefined): Set<string> {
  return new Set(Crit.parseEscapedCsvList(csv));
}

export function setToCsv(values: Set<string>): string {
  return Crit.joinEscapedCsv(values);
}
