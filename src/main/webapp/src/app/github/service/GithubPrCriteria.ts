import {GitHubPrCriteriaDTO, GitHubPullRequestDTO} from '../../rest';
import {AnnotationCriteria} from '../../utils/annotation-criteria';
import {Crit} from '../../utils/Crit';

export class GithubPrCriteria {

  static anyCriteriaSet(c: GitHubPrCriteriaDTO): boolean {
    return c.fromYear != null
      || c.toYear != null
      || (c.usernamePattern ?? '').trim().length > 0
      || c.fromPullRequestNumber != null
      || c.toPullRequestNumber != null
      || (c.pullRequestNumberPattern ?? '').trim().length > 0
      || Crit.parseCsvList(c.titleContains).length > 0
      || Crit.parseCsvList(c.bodyContains).length > 0
      || Crit.parseCsvList(c.authorContains).length > 0
      || Crit.parseCsvList(c.labelContains).length > 0
      || Crit.parseCsvList(c.baseRefContains).length > 0
      || Crit.parseCsvList(c.excludedStates).length > 0
      || (c.draftAvailability ?? 'any') !== 'any'
      || (c.mergedAvailability ?? 'any') !== 'any'
      || (c.mergeableAvailability ?? 'any') !== 'any'
      || (c.mergeableStatePattern ?? '').trim().length > 0
      || AnnotationCriteria.anySet(c);
  }

  static match(c: GitHubPrCriteriaDTO, pr: GitHubPullRequestDTO): boolean {
    if (!Crit.matchesDateTextInYearRange(c.fromYear, c.toYear, pr.createdAt)) {
      return false;
    }
    if (c.usernamePattern) {
      const name = (pr.authorLogin && pr.authorLogin.trim()) ? pr.authorLogin : 'unknown';
      if (!Crit.matchesRegex(c.usernamePattern, name)) {
        return false;
      }
    }
    if (!Crit.matchesRegex(c.pullRequestNumberPattern, pr.number != null ? String(pr.number) : undefined)) {
      return false;
    }
    if (!Crit.matchesNumberRange(c.fromPullRequestNumber, c.toPullRequestNumber, pr.number)) {
      return false;
    }
    if (!Crit.matchesAny(c.titleContains, pr.title)) {
      return false;
    }
    if (!Crit.matchesAny(c.bodyContains, pr.body)) {
      return false;
    }
    if (!Crit.matchesAny(c.authorContains, pr.authorLogin, ...(pr.assigneeLogins ?? []), ...(pr.requestedReviewerLogins ?? []))) {
      return false;
    }
    if (!Crit.matchesAny(c.labelContains, ...(pr.labelNames ?? []))) {
      return false;
    }
    if (!Crit.matchesAny(c.baseRefContains, pr.baseRef)) {
      return false;
    }
    if (pr.state != null && Crit.isExcluded(c.excludedStates, pr.state)) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.draftAvailability, !!pr.draft)) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.mergedAvailability, !!pr.merged)) {
      return false;
    }
    if (!Crit.matchesYesNoAny(c.mergeableAvailability, !!pr.mergeable)) {
      return false;
    }
    if (!Crit.matchesRegex(c.mergeableStatePattern, pr.mergeableState)) {
      return false;
    }
    return AnnotationCriteria.match(c, pr.annotated);
  }

}
