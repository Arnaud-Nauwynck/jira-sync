import { Crit } from './Crit';

/**
 * Criteria fields on the user-written annotations (analysis, development work, personal interest), shared by
 * the issue, pull request and mailing-list criteria DTOs: structurally typed, so each generated DTO fits.
 */
export interface AnnotationCriteriaFields {
  analysisAvailability?: string;
  analysisSummaryContains?: string;
  analysisSummaryUpdatedFrom?: string;
  analysisSummaryUpdatedTo?: string;
  analysisSummaryMinTokensK?: number;
  analysisSummaryMaxTokensK?: number;
  analysisUserExtraPromptsContains?: string;
  developmentWorkAvailability?: string;
  developmentWorkDescribedContains?: string;
  developmentWorkUpdatedFrom?: string;
  developmentWorkUpdatedTo?: string;
  developmentWorkMinTokensK?: number;
  developmentWorkMaxTokensK?: number;
  developmentWorkUserExtraPromptsContains?: string;
  personalInterrestAvailability?: string;
  personalInterrestCommentContains?: string;
  personalInterrestMinPriority?: number;
  personalInterrestMaxPriority?: number;
}

/** The annotations of one entity, as carried by the `annotated` field of the entity DTOs. */
export interface AnnotationFields {
  analysisSummary?: string;
  analysisSummaryLastUpdateTime?: string;
  analysisSummaryTokensConsumed?: number;
  analysisUserExtraPrompts?: string[];
  developmentWorkDescribed?: string;
  developmentWorkLastUpdateTime?: string;
  developmentWorkTokensConsumed?: number;
  developmentWorkUserExtraPrompts?: string[];
  personalInterrestComment?: string;
  personalInterrestPriority10?: number;
}

/** Matches the annotation criteria against the annotations of an entity: shared by the three criteria classes. */
export class AnnotationCriteria {

  /** True when at least one annotation criteria field restricts the search. */
  static anySet(c: AnnotationCriteriaFields): boolean {
    return Crit.parseCsvList(c.analysisSummaryContains).length > 0
      || (c.analysisSummaryUpdatedFrom ?? '').length > 0
      || (c.analysisSummaryUpdatedTo ?? '').length > 0
      || c.analysisSummaryMinTokensK != null
      || c.analysisSummaryMaxTokensK != null
      || Crit.parseCsvList(c.analysisUserExtraPromptsContains).length > 0
      || (c.analysisAvailability ?? 'any') !== 'any'
      || Crit.parseCsvList(c.developmentWorkDescribedContains).length > 0
      || (c.developmentWorkUpdatedFrom ?? '').length > 0
      || (c.developmentWorkUpdatedTo ?? '').length > 0
      || c.developmentWorkMinTokensK != null
      || c.developmentWorkMaxTokensK != null
      || Crit.parseCsvList(c.developmentWorkUserExtraPromptsContains).length > 0
      || (c.developmentWorkAvailability ?? 'any') !== 'any'
      || Crit.parseCsvList(c.personalInterrestCommentContains).length > 0
      || c.personalInterrestMinPriority != null
      || c.personalInterrestMaxPriority != null
      || (c.personalInterrestAvailability ?? 'any') !== 'any';
  }

  /** True when the annotations of the entity satisfy every annotation criteria field. */
  static match(c: AnnotationCriteriaFields, annotated: AnnotationFields | undefined): boolean {
    if (!Crit.matchesYesNoAny(c.analysisAvailability, !!annotated?.analysisSummary)) {
      return false;
    }
    if (!Crit.matchesAny(c.analysisSummaryContains, annotated?.analysisSummary)) {
      return false;
    }
    if (!Crit.matchesDateRange(c.analysisSummaryUpdatedFrom, c.analysisSummaryUpdatedTo, annotated?.analysisSummaryLastUpdateTime)) {
      return false;
    }
    if (!Crit.matchesTokensRangeK(c.analysisSummaryMinTokensK, c.analysisSummaryMaxTokensK, annotated?.analysisSummaryTokensConsumed)) {
      return false;
    }
    if (!Crit.matchesAny(c.analysisUserExtraPromptsContains, ...(annotated?.analysisUserExtraPrompts ?? []))) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.developmentWorkAvailability, !!annotated?.developmentWorkDescribed)) {
      return false;
    }
    if (!Crit.matchesAny(c.developmentWorkDescribedContains, annotated?.developmentWorkDescribed)) {
      return false;
    }
    if (!Crit.matchesDateRange(c.developmentWorkUpdatedFrom, c.developmentWorkUpdatedTo, annotated?.developmentWorkLastUpdateTime)) {
      return false;
    }
    if (!Crit.matchesTokensRangeK(c.developmentWorkMinTokensK, c.developmentWorkMaxTokensK, annotated?.developmentWorkTokensConsumed)) {
      return false;
    }
    if (!Crit.matchesAny(c.developmentWorkUserExtraPromptsContains, ...(annotated?.developmentWorkUserExtraPrompts ?? []))) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.personalInterrestAvailability, !!annotated?.personalInterrestComment)) {
      return false;
    }
    if (!Crit.matchesAny(c.personalInterrestCommentContains, annotated?.personalInterrestComment)) {
      return false;
    }
    if (!Crit.matchesNumberRange(c.personalInterrestMinPriority, c.personalInterrestMaxPriority, annotated?.personalInterrestPriority10)) {
      return false;
    }
    return true;
  }

}
