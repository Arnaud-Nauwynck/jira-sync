import { Component, Input, OnChanges, SimpleChanges, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { JiraIssueDTO } from '../../rest/model/jiraIssueDTO';
import { JiraIssuesService } from '../../rest';

@Component({
  imports: [FormsModule],
  selector: 'app-personal-interest-issue-view',
  templateUrl: './personal-interest-issue-view.html',
})
export class PersonalInterestIssueView implements OnChanges {
  @Input() issue?: JiraIssueDTO;

  editing = signal(false);
  saving = signal(false);
  saveError = signal<string | null>(null);
  draftComment = '';
  draftPriority10 = 0;

  /** incremented when another item is displayed, so that a late save response does not touch the new item's editor */
  private itemSession = 0;

  constructor(private jiraIssuesService: JiraIssuesService) {}

  ngOnChanges(changes: SimpleChanges) {
    const change = changes['issue'];
    // compare ids, not references: a refresh of the same item must keep the draft
    if (change && change.previousValue?.key !== change.currentValue?.key) {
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
    this.draftComment = this.issue?.annotated?.personalInterrestComment ?? '';
    this.draftPriority10 = this.issue?.annotated?.personalInterrestPriority10 ?? 0;
    this.editing.set(true);
  }

  save() {
    const saved = this.issue;
    const key = saved?.key;
    if (!saved || !key) {
      return;
    }
    const session = this.itemSession;
    const personalInterrestComment = this.draftComment;
    const personalInterrestPriority10 = this.draftPriority10;
    this.saveError.set(null);
    this.saving.set(true);
    this.jiraIssuesService.putPersonalInterrestComment1({
      key,
      personalInterrestComment,
      personalInterrestPriority10,
    }).subscribe({
      next: () => {
        // the same item may have been refreshed (new object) during the save
        const target = this.issue?.key === key ? this.issue : saved;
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
