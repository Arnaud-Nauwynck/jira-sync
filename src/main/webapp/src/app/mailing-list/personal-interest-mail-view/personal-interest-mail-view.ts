import { Component, Input, OnChanges, SimpleChanges, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MailMessageDTO, MailMessagesService } from '../../rest';

@Component({
  imports: [FormsModule],
  selector: 'app-personal-interest-mail-view',
  templateUrl: './personal-interest-mail-view.html',
})
export class PersonalInterestMailView implements OnChanges {
  @Input() message?: MailMessageDTO;

  editing = signal(false);
  saving = signal(false);
  saveError = signal<string | null>(null);
  draftComment = '';
  draftPriority10 = 0;

  /** incremented when another item is displayed, so that a late save response does not touch the new item's editor */
  private itemSession = 0;

  constructor(private mailMessagesService: MailMessagesService) {}

  ngOnChanges(changes: SimpleChanges) {
    const change = changes['message'];
    // compare ids, not references: a refresh of the same item must keep the draft
    if (change && change.previousValue?.messageId !== change.currentValue?.messageId) {
      this.resetEditor();
    }
  }

  private resetEditor() {
    this.itemSession++;
    this.editing.set(false);
    this.saving.set(false);
    this.saveError.set(null);
    this.draftComment = '';
    this.draftPriority10 = 0;
  }

  toggleEdit() {
    this.saveError.set(null);
    if (this.editing()) {
      this.editing.set(false);
      return;
    }
    this.draftComment = this.message?.annotated?.personalInterrestComment ?? '';
    this.draftPriority10 = this.message?.annotated?.personalInterrestPriority10 ?? 0;
    this.editing.set(true);
  }

  save() {
    const saved = this.message;
    const messageId = saved?.messageId;
    if (!saved || !messageId) {
      return;
    }
    const session = this.itemSession;
    const personalInterrestComment = this.draftComment;
    const personalInterrestPriority10 = this.draftPriority10;
    this.saveError.set(null);
    this.saving.set(true);
    this.mailMessagesService.putPersonalInterrestComment({
      messageId,
      personalInterrestComment,
      personalInterrestPriority10,
    }).subscribe({
      next: () => {
        // the same item may have been refreshed (new object) during the save
        const target = this.message?.messageId === messageId ? this.message : saved;
        target.annotated = { ...target.annotated, personalInterrestComment, personalInterrestPriority10 };
        if (session === this.itemSession) {
          this.saving.set(false);
          this.editing.set(false);
        }
      },
      error: (ex) => {
        console.error('... Failed call putPersonalInterrestComment', ex);
        if (session === this.itemSession) {
          this.saving.set(false);
          this.saveError.set('Failed to save personal interest: ' + (ex?.message ?? 'unknown error'));
        }
      },
    });
  }
}
