import { Component, DestroyRef, Input, OnChanges, OnInit, SimpleChanges, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router } from '@angular/router';
import { EMPTY, Subject, catchError, merge, switchMap, tap } from 'rxjs';
import { MailMessageDTO, NearbyMailMessagesDTO } from '../../rest';
import { MailMessagesDataService } from '../mail-message-search-page/mail-messages-data.service';
import { MailMessageView } from '../mail-message-view/mail-message-view';
import { httpErrorMessage } from '../../utils/http-error-message';

@Component({
  imports: [MailMessageView],
  selector: 'app-mail-message-details',
  templateUrl: './mail-message-details-page.component.html',
})
export class MailMessageDetailsPage implements OnInit, OnChanges {

  /** Message id to load when embedded directly (e.g. in a master-detail panel); takes precedence over the route param. */
  @Input() messageId?: string;

  readonly message = signal<MailMessageDTO | undefined>(undefined);
  readonly nearby = signal<NearbyMailMessagesDTO | undefined>(undefined);
  readonly notFound = signal(false);
  readonly errorMessage = signal('');

  // One emission per load: switchMap cancels the previous load, so a late response never overwrites a newer message.
  private readonly loadRequests = new Subject<string>();

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private messagesDataService: MailMessagesDataService,
    private destroyRef: DestroyRef,
  ) {
    this.loadRequests
      .pipe(
        switchMap((messageId) => merge(
          this.messagesDataService.findByMessageId(messageId).pipe(
            tap((message) => {
              this.message.set(message);
              this.notFound.set(false);
              this.errorMessage.set('');
            }),
            catchError((err) => {
              this.showLoadError(err);
              return EMPTY;
            })),
          this.messagesDataService.findNearbyMessages(messageId).pipe(
            tap((nearby) => this.nearby.set(nearby)),
            catchError((err) => {
              console.error('failed to load nearby mail messages', err);
              return EMPTY;
            })),
        )),
        takeUntilDestroyed(this.destroyRef))
      .subscribe();
  }

  ngOnInit() {
    if (this.messageId) {
      this.loadMessage(this.messageId);
    } else {
      this.route.paramMap
        .pipe(takeUntilDestroyed(this.destroyRef))
        .subscribe((params) => {
          const id = params.get('messageId');
          if (id) {
            this.loadMessage(id);
          }
        });
    }
  }

  ngOnChanges(changes: SimpleChanges) {
    if (changes['messageId'] && !changes['messageId'].firstChange && this.messageId) {
      this.loadMessage(this.messageId);
    }
  }

  /** Navigates the "prev"/"next" toolbar buttons to another message: reloads in place when embedded
   * (driven by the `messageId` @Input, not the route), otherwise navigates the route. */
  goToMessage(messageId: string | undefined | null) {
    if (!messageId) {
      return;
    }
    if (this.messageId) {
      this.loadMessage(messageId);
    } else {
      this.router.navigate(['/mailing-list-message', messageId]);
    }
  }

  private loadMessage(messageId: string) {
    this.nearby.set(undefined);
    this.notFound.set(false);
    this.errorMessage.set('');
    this.loadRequests.next(messageId);
  }

  private showLoadError(err: unknown) {
    console.error('failed to load mail message', err);
    this.message.set(undefined);
    this.notFound.set(err instanceof HttpErrorResponse && err.status === 404);
    this.errorMessage.set(this.notFound() ? '' : httpErrorMessage(err));
  }
}
