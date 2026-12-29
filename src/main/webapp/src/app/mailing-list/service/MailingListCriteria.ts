import {MailMessageCriteriaDTO, MailMessageDTO} from '../../rest';
import {AnnotationCriteria} from '../../utils/annotation-criteria';
import {Crit} from '../../utils/Crit';

export class MailingListCriteria {

  static anyCriteriaSet(c: MailMessageCriteriaDTO): boolean {
    return Crit.parseCsvList(c.subjectContains).length > 0
      || Crit.parseCsvList(c.bodyContains).length > 0
      || Crit.parseCsvList(c.fromContains).length > 0
      || Crit.parseCsvList(c.toCcContains).length > 0
      || AnnotationCriteria.anySet(c);
  }

  static match(c: MailMessageCriteriaDTO, msg: MailMessageDTO): boolean {
    if (!Crit.matchesAny(c.subjectContains, msg.subject)) {
      return false;
    }
    if (!Crit.matchesAny(c.bodyContains, msg.bodyText)) {
      return false;
    }
    if (!Crit.matchesAny(c.fromContains, msg.from)) {
      return false;
    }
    if (!Crit.matchesAny(c.toCcContains, ...(msg.to ?? []), ...(msg.cc ?? []))) {
      return false;
    }
    return AnnotationCriteria.match(c, msg.annotated);
  }

}
