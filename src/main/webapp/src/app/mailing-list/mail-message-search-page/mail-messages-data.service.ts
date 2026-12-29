import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { MailMessageCriteriaDTO, MailMessageDTO, MailMessagePartitionStatsDTO, MailMessagesService, NearbyMailMessagesDTO } from '../../rest';
import { extractMessageId } from '../../utils/mail-message-id';
import { IdAndVersion, SearchDataService } from '../../utils/search-data-service';
import { MailingListCriteria } from '../service/MailingListCriteria';

// Date of a message, as a comparable number; messages without a parsable Date sort last in a
// descending order. Unlike a jira issue key or a github PR number, a Message-ID carries no order at
// all, so the result is ordered on the Date of the messages, and not on their ids.
function timeOf(message: MailMessageDTO | undefined): number {
  const time = message?.date ? Date.parse(message.date) : NaN;
  return Number.isNaN(time) ? -Infinity : time;
}

@Injectable({ providedIn: 'root' })
export class MailMessagesDataService extends SearchDataService<string, MailMessageDTO, MailMessageCriteriaDTO, MailMessagePartitionStatsDTO> {

  protected readonly label = 'mailing-list';

  constructor(private mailMessagesService: MailMessagesService) {
    // Search criteria of the mailing-list search page, held here, in this root-scoped service, so they are not lost
    // when navigating away from and back to the page.
    super({
      analysisAvailability: 'any',
      developmentWorkAvailability: 'any',
      personalInterrestAvailability: 'any',
    });
  }

  protected idOf(message: MailMessageDTO): string {
    return message.messageId!;
  }

  protected versionOf(message: MailMessageDTO): string | undefined {
    return message.version;
  }

  protected matches(criteria: MailMessageCriteriaDTO, message: MailMessageDTO): boolean {
    return MailingListCriteria.match(criteria, message);
  }

  /** Orders the messages by Date, descending: the ids carry no order of their own. */
  protected sortIds(messageIds: string[]): void {
    messageIds.sort((left, right) => timeOf(this.cache.get(right)) - timeOf(this.cache.get(left)));
  }

  protected queryEntities(criteria: MailMessageCriteriaDTO, limit: number): Observable<MailMessageDTO[]> {
    return this.mailMessagesService.queryMessages({ criteria, limit });
  }

  /** The server returns each id in its "{yyyy-MM-dd}-{messageId}" display form (see {@code MailMessageDTO#id()}),
   * normalized back to the plain Message-ID right away, since that is what the cache is keyed by. */
  protected queryIdsAndVersions(criteria: MailMessageCriteriaDTO, limit: number): Observable<IdAndVersion<string>[]> {
    return this.mailMessagesService.queryMessageIdAndLastUpdateTimes({ criteria, limit })
      .pipe(map((idAndTimes) => idAndTimes.map((idAndTime) => ({
        id: extractMessageId(idAndTime.id!),
        version: idAndTime.version,
      }))));
  }

  protected fetchByIds(messageIds: string[]): Observable<MailMessageDTO[]> {
    return this.mailMessagesService.findByIds(messageIds);
  }

  protected queryPartitionStats(): Observable<MailMessagePartitionStatsDTO> {
    return this.mailMessagesService.queryPartitionStats();
  }

  /** Whether the message is held, whether given as a plain Message-ID or as a date-prefixed one. */
  override isCached(messageId: string): boolean {
    return super.isCached(extractMessageId(messageId));
  }

  /**
   * Finds a message by messageId (optionally "{yyyy-MM-dd}-" prefixed, see {@link extractMessageId}),
   * from the cached messages if present, otherwise from the server. The date-prefixed form is passed
   * through as-is to the server so it can load only the relevant partition.
   */
  findByMessageId(dateMessageIdOrMessageId: string): Observable<MailMessageDTO> {
    return this.findCachedOr(extractMessageId(dateMessageIdOrMessageId),
        () => this.mailMessagesService.findMessageByMessageId(dateMessageIdOrMessageId));
  }

  /** Finds the Message-IDs of the messages nearest to the given one (by Date, overall and from the same sender). */
  findNearbyMessages(messageId: string): Observable<NearbyMailMessagesDTO> {
    return this.mailMessagesService.findNearbyMessages(extractMessageId(messageId));
  }

  /** Re-fetches a message by messageId from the server, bypassing the cache, and updates it in the cache. */
  refreshByMessageId(messageId: string): Observable<MailMessageDTO> {
    return this.fetchOneIntoCache(() => this.mailMessagesService.findMessageByMessageId(messageId));
  }

}
