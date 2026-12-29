import {IssuesCriteriaDTO, JiraIssueDTO} from '../../rest';
import {AnnotationCriteria} from '../../utils/annotation-criteria';
import {Crit} from '../../utils/Crit';
import {
  KNOWN_RESOLUTIONS,
  KNOWN_TYPES,
  NO_RESOLUTION,
  OTHER_RESOLUTIONS, OTHER_TYPES,
  PULL_REQUEST_AVAILABLE_LABEL
} from './issue-constants';

export class IssueCriteria {

  static anyCriteriaSet(c: IssuesCriteriaDTO) {
    return c.fromYear != null
      || c.toYear != null
      || (c.usernamePattern ?? '').trim().length > 0
      || c.fromNumber != null
      || c.toNumber != null
      || (c.keyPattern ?? '').trim().length > 0
      || Crit.parseCsvList(c.summaryContains).length > 0
      || Crit.parseCsvList(c.descriptionContains).length > 0
      || Crit.parseCsvList(c.authorContains).length > 0
      || Crit.parseCsvList(c.commentsContains).length > 0
      || Crit.parseCsvList(c.excludedResolutions).length > 0
      || Crit.parseCsvList(c.excludedStatuses).length > 0
      || Crit.parseCsvList(c.excludedPriorities).length > 0
      || Crit.parseCsvList(c.excludedTypes).length > 0
      || Crit.parseCsvList(c.commentAuthorContains).length > 0
      || Crit.parseCsvList(c.labelsContains).length > 0
      || (c.pullRequestAvailableLabel ?? 'any') !== 'any'
      || Crit.parseCsvList(c.projectComponents).length > 0
      || AnnotationCriteria.anySet(c);
  }

  public static match(c: IssuesCriteriaDTO, src: JiraIssueDTO): boolean {
    const fields = src.fields;
    if (!fields) {
      return true;
    }
    if (!Crit.matchesDateTextInYearRange(c.fromYear, c.toYear, fields.created)) {
      return false;
    }

    if (c.usernamePattern) {
      const creator = fields.creator;
      const reporter = fields.reporter;
      const name = (creator && creator.trim()) ? creator : ((reporter && reporter.trim()) ? reporter : 'unknown');
      if (! Crit.matchesRegex(c.usernamePattern, name)) {
        return false;
      }
    }
    if (!Crit.matchesRegex(c.keyPattern, src.key)) {
      return false;
    }
    if (!IssueCriteria.matchesKeyNumberRange(c.fromNumber, c.toNumber, src.key)) {
      return false;
    }
    if (!Crit.matchesAny(c.summaryContains, fields.summary)) {
      return false;
    }
    if (!Crit.matchesAny(c.descriptionContains, fields.description)) {
      return false;
    }
    if (!Crit.matchesAny(c.authorContains, fields.creator, fields.reporter)) {
      return false;
    }
    if (Crit.isExcluded(c.excludedResolutions, IssueCriteria.resolutionFilterKey(fields.resolution))) {
      return false;
    }
    if (fields.status != null && Crit.isExcluded(c.excludedStatuses, fields.status)) {
      return false;
    }
    if (fields.priority != null && Crit.isExcluded(c.excludedPriorities, fields.priority)) {
      return false;
    }
    if (Crit.isExcluded(c.excludedTypes, IssueCriteria.typeFilterKey(fields.issuetype))) {
      return false;
    }
    const labels = fields.labels ?? [];
    if (!Crit.matchesAny(c.labelsContains, ...labels)) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.pullRequestAvailableLabel, labels.includes(PULL_REQUEST_AVAILABLE_LABEL))) {
      return false;
    }
    const components = fields.components ?? [];
    if (components.some((component) => Crit.isExcluded(c.projectComponents, component))) {
      return false;
    }
    const comments = fields.comments ?? [];
    if (!Crit.matchesAny(c.commentsContains, ...comments.map((cm) => cm.body))) {
      return false;
    }
    if (!Crit.matchesAny(c.commentAuthorContains, ...comments.map((cm) => cm.author))) {
      return false;
    }
    return AnnotationCriteria.match(c, src.annotated);
  }


  /** Maps an issue type to itself if it is a known enum option, or to the "(others)" bucket otherwise. */
  private static typeFilterKey(type: string | undefined): string {
    const value = type ?? '';
    return KNOWN_TYPES.has(value) ? value : OTHER_TYPES;
  }

  /** Maps a missing/empty resolution to the "(none)" bucket, a known enum option to itself, or any other value to the "(others)" bucket. */
  private static resolutionFilterKey(resolution: string | undefined): string {
    const value = resolution ?? '';
    if (value === '') {
      return NO_RESOLUTION;
    }
    return KNOWN_RESOLUTIONS.has(value) ? value : OTHER_RESOLUTIONS;
  }

  /** Whether the numeric suffix of the key (eg "123" in "PROJ-123") falls within [fromNumber, toNumber] (inclusive, either bound optional). */
  public static matchesKeyNumberRange(fromNumber: number | undefined, toNumber: number | undefined, key: string | undefined): boolean {
    if (fromNumber == null && toNumber == null) {
      return true;
    }
    const number = IssueCriteria.issueNumberOf(key);
    if (number == null) {
      return false;
    }
    if (fromNumber != null && number < fromNumber) {
      return false;
    }
    if (toNumber != null && number > toNumber) {
      return false;
    }
    return true;
  }

  public static issueNumberOf(key: string | undefined): number | undefined {
    if (!key) {
      return undefined;
    }
    const dashIdx = key.lastIndexOf('-');
    if (dashIdx < 0 || dashIdx === key.length - 1) {
      return undefined;
    }
    const n = Number(key.substring(dashIdx + 1));
    return Number.isFinite(n) ? n : undefined;
  }


}
