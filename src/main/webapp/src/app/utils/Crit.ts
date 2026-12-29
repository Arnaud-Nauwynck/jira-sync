
export class Crit {

  /** Full-match regex test; a blank pattern always matches, and an invalid regex is treated as no filter. */
  public static matchesRegex(patternText: string | undefined, value: string | undefined): boolean {
    const text = (patternText ?? '').trim();
    if (!text) {
      return true;
    }
    if (value == null) {
      return false;
    }
    try {
      return new RegExp(`^(?:${text})$`).test(value);
    } catch {
      return true;
    }
  }

  public static matchesAny(filterValue: string | undefined, ...values: (string | undefined)[]): boolean {
    const terms = Crit.parseCsvList(filterValue);
    if (terms.length === 0) {
      return true;
    }
    return values.some((value) =>
      value != null && terms.some((term) => value.toLowerCase().includes(term.toLowerCase())));
  }

  /** Whether the value is in the comma-separated excluded list. */
  public static isExcluded(excludedCsv: string | undefined, value: string): boolean {
    return Crit.parseEscapedCsvList(excludedCsv).includes(value);
  }

  public static matchesDateRange(from: string | undefined, to: string | undefined, value: string | undefined): boolean {
    if (!from && !to) {
      return true;
    }
    if (value == null) {
      return false;
    }
    if (from && value < from) {
      return false;
    }
    if (to && value > `${to}T23:59:59`) {
      return false;
    }
    return true;
  }

  public static matchesNumberRange(min: number | undefined, max: number | undefined, value: number | undefined): boolean {
    if (min == null && max == null) {
      return true;
    }
    if (value == null) {
      return false;
    }
    if (min != null && value < min) {
      return false;
    }
    if (max != null && value > max) {
      return false;
    }
    return true;
  }

  /** min/max are expressed in kilo-tokens (thousands); value is the raw token count. */
  public static matchesTokensRangeK(minK: number | undefined, maxK: number | undefined, value: number | undefined): boolean {
    if (minK == null && maxK == null) {
      return true;
    }
    if (value == null) {
      return false;
    }
    if (minK != null && value < minK * 1000) {
      return false;
    }
    if (maxK != null && value > maxK * 1000) {
      return false;
    }
    return true;
  }


  public static matchesYesNoAny(filter: string | undefined, value: boolean): boolean {
    if (filter === 'yes') {
      return value;
    }
    if (filter === 'no') {
      return !value;
    }
    return true;
  }

  /** Whether the created date's year falls within [fromYear, toYear] (inclusive); unparsable/missing dates pass through. */
  public static matchesDateTextInYearRange(fromYear: number|undefined, toYear: number|undefined, created: string | undefined): boolean {
    if (created == null) {
      return true;
    }
    const year = parseInt(created.substring(0, 4), 10);
    if (isNaN(year)) {
      return true;
    }
    return (fromYear == null || year >= fromYear) && (toYear == null || year <= toYear);
  }


  public static parseCsvList(value: string | undefined): string[] {
    return (value ?? '')
      .split(',')
      .map((term) => term.trim())
      .filter((term) => term.length > 0);
  }

  /** Escape-aware CSV parsing of the "excluded values" filters, whose values may contain commas (e.g. Jira
   * component names): a backslash escapes the next character, so `\,` is a literal comma and `\\` a literal
   * backslash. Unlike {@link parseCsvList}, values are exact (not trimmed). Mirrors CritUtils.parseEscapedCsvList. */
  public static parseEscapedCsvList(value: string | undefined): string[] {
    const text = value ?? '';
    const values: string[] = [];
    let current = '';
    for (let i = 0; i < text.length; i++) {
      const ch = text.charAt(i);
      if (ch === '\\' && i + 1 < text.length) {
        i++;
        current += text.charAt(i);
      } else if (ch === ',') {
        values.push(current);
        current = '';
      } else {
        current += ch;
      }
    }
    values.push(current);
    return values.filter((v) => v.length > 0);
  }

  /** Escapes one value for the escape-aware CSV format (see {@link parseEscapedCsvList}). */
  public static escapeCsvValue(value: string): string {
    return value.replace(/[\\,]/g, (ch) => `\\${ch}`);
  }

  /** Joins values into the escape-aware CSV format (see {@link parseEscapedCsvList}). */
  public static joinEscapedCsv(values: Iterable<string>): string {
    return Array.from(values, (v) => Crit.escapeCsvValue(v)).join(',');
  }

  /** The value, or undefined when blank: an empty text box means "no filter" for the server. */
  public static orUndefined(value: string | undefined): string | undefined {
    return value != null && value.trim().length > 0 ? value : undefined;
  }

  /** Unanchored, case-insensitive regex test, used by the user statistics filters; an invalid pattern matches nothing. */
  public static matchesPatternIgnoreCase(value: string, pattern: string): boolean {
    try {
      return new RegExp(pattern, 'i').test(value);
    } catch {
      return false;
    }
  }

}
