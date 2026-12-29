/** Zero-pads a number to two digits. */
function pad2(n: number): string {
  return n < 10 ? '0' + n : '' + n;
}

/**
 * The ISO date text ("yyyy-MM-dd") of a date, in the local time zone.
 * Unlike `toISOString()`, which gives the UTC date, this gives the local calendar day.
 */
export function toLocalIsoDate(d: Date): string {
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
}

/**
 * The date `months` months before `from` (local time zone), with the day limited to the last day
 * of the target month: e.g. May 31 minus 3 months gives Feb 28 (or 29), not March 2 or 3.
 */
export function localMonthsBefore(from: Date, months: number): Date {
  const targetFirstDay = new Date(from.getFullYear(), from.getMonth() - months, 1);
  const lastDayOfTargetMonth = new Date(targetFirstDay.getFullYear(), targetFirstDay.getMonth() + 1, 0).getDate();
  const day = Math.min(from.getDate(), lastDayOfTargetMonth);
  return new Date(targetFirstDay.getFullYear(), targetFirstDay.getMonth(), day);
}
