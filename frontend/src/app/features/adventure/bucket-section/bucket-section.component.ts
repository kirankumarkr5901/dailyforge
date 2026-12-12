import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Check, ListChecks, LucideAngularModule, Trash2, Undo2 } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { BucketItem } from '../../../core/adventure/adventure.types';
import { Photo, PhotosApi } from '../../../core/photos/photos.api';
import { PointsStore } from '../../../core/points/points.store';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/**
 * Bucket list (fun idea 12): life adventures, ticked off with a date, an optional progress
 * photo and a note that's added to that day's journal entry.
 */
@Component({
  selector: 'df-bucket-section',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfSheetComponent],
  template: `
    <section aria-labelledby="bucket-title">
      <div class="adv__head">
        <h2 class="adv__title" id="bucket-title">
          <lucide-icon class="adv__icon" [img]="icons.ListChecks" [size]="20" aria-hidden="true" />
          Bucket list
        </h2>
        @if (doneCount() > 0) {
          <span class="adv__muted">{{ doneCount() }} done</span>
        }
      </div>

      <df-card>
        <form class="bucket__add" (submit)="$event.preventDefault(); add()">
          <label class="df-sr-only" for="bucket-new">Add to your bucket list</label>
          <input id="bucket-new" class="adv__field" maxlength="120" placeholder="e.g. Run a full marathon"
                 [ngModel]="draft()" (ngModelChange)="draft.set($event)" name="title" />
          <button dfButton type="submit" variant="secondary" [disabled]="!draft().trim()">Add</button>
        </form>

        @if (items().length === 0) {
          <p class="adv__muted bucket__empty">The big ones: a marathon, a Himalayan trek, learning to swim. Add them here.</p>
        } @else {
          <ul class="bucket__list">
            @for (i of items(); track i.id) {
              <li class="bucket__item" [class.bucket__item--done]="i.doneOn">
                @if (i.photoUrl) {
                  <img class="bucket__photo" [src]="i.photoUrl" alt="" loading="lazy" />
                }
                <div class="bucket__text">
                  <span class="bucket__title">{{ i.title }}</span>
                  @if (i.doneOn) {
                    <span class="adv__muted">Done {{ date(i.doneOn) }}</span>
                  }
                  @if (i.note) {
                    <span class="bucket__note">{{ i.note }}</span>
                  }
                </div>
                @if (i.doneOn) {
                  <button type="button" class="adv__icon-btn" [attr.aria-label]="'Put back on the list: ' + i.title" (click)="reopen(i)">
                    <lucide-icon [img]="icons.Undo2" [size]="16" aria-hidden="true" />
                  </button>
                } @else {
                  <button type="button" class="bucket__tick" [attr.aria-label]="'Tick off: ' + i.title" (click)="startTicking(i)">
                    <lucide-icon [img]="icons.Check" [size]="18" aria-hidden="true" />
                  </button>
                }
                <button type="button" class="adv__icon-btn" [attr.aria-label]="'Delete: ' + i.title" (click)="remove(i)">
                  <lucide-icon [img]="icons.Trash2" [size]="16" aria-hidden="true" />
                </button>
              </li>
            }
          </ul>
        }
      </df-card>
    </section>

    <df-sheet [open]="ticking() !== null" (openChange)="$event ? null : ticking.set(null)" heading="Tick it off">
      @if (ticking(); as item) {
        <p class="bucket__sheet-title">{{ item.title }}</p>
        <label class="adv__label" for="bucket-on">When did you do it?</label>
        <input id="bucket-on" class="adv__field" type="date" [max]="today()" [ngModel]="doneOn()" (ngModelChange)="doneOn.set($event)" />

        <label class="adv__label" for="bucket-note">How was it? (optional)</label>
        <textarea id="bucket-note" class="adv__field bucket__textarea" rows="4" maxlength="1000"
                  placeholder="It's added to that day's journal entry too."
                  [ngModel]="note()" (ngModelChange)="note.set($event)"></textarea>

        @if (photos().length > 0) {
          <p class="adv__label">Add a progress photo (optional)</p>
          <div class="bucket__photos" role="radiogroup" aria-label="Progress photo">
            @for (p of photos(); track p.id) {
              <button type="button" role="radio" class="bucket__photo-pick" [class.bucket__photo-pick--on]="photoId() === p.id"
                      [attr.aria-checked]="photoId() === p.id" [attr.aria-label]="'Photo from ' + date(p.takenOn)"
                      (click)="photoId.set(photoId() === p.id ? null : p.id)">
                <img [src]="p.url" alt="" loading="lazy" />
              </button>
            }
          </div>
        }
      }
      <div sheetActions class="bucket__sheet-actions">
        <button dfButton type="button" variant="primary" [fullWidth]="true" [disabled]="!doneOn() || doneOn() > today()"
                [loading]="saving()" (click)="tick()">Done!</button>
      </div>
    </df-sheet>
  `,
  styles: `
    @use '../adventure-shared';
    .bucket__add { display: flex; gap: var(--space-2); }
    .bucket__empty { margin-top: var(--space-3); }
    .bucket__list { display: grid; margin: var(--space-3) 0 0; padding: 0; list-style: none; }
    .bucket__item { display: flex; align-items: center; gap: var(--space-2); padding: var(--space-2) 0;
      border-bottom: 1px solid var(--line); }
    .bucket__item:last-child { border-bottom: 0; }
    .bucket__photo { flex: none; width: 48px; height: 48px; border-radius: 8px; object-fit: cover; }
    .bucket__text { display: grid; flex: 1; gap: 2px; min-width: 0; }
    .bucket__title { font-weight: 600; overflow-wrap: anywhere; }
    .bucket__item--done .bucket__title { text-decoration: line-through; text-decoration-color: var(--heat-2); }
    .bucket__note { color: var(--ink-muted); font-size: var(--text-sm); white-space: pre-wrap; }
    .bucket__tick { display: grid; flex: none; place-items: center; width: 44px; height: 44px; border: 2px solid var(--heat-2);
      border-radius: 50%; background: transparent; color: var(--heat-ink-2); cursor: pointer; }
    .bucket__tick:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .bucket__sheet-title { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .bucket__textarea { min-height: 6rem; resize: vertical; line-height: 1.5; }
    .bucket__photos { display: grid; grid-template-columns: repeat(4, 1fr); gap: var(--space-2); }
    .bucket__photo-pick { overflow: hidden; aspect-ratio: 1; padding: 0; border: 2px solid transparent; border-radius: 8px;
      background: var(--surface-sunken); cursor: pointer; }
    .bucket__photo-pick img { width: 100%; height: 100%; object-fit: cover; }
    .bucket__photo-pick--on { border-color: var(--heat-2); }
    .bucket__photo-pick:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .bucket__sheet-actions { width: 100%; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BucketSectionComponent {
  private readonly api = inject(AdventureApi);
  private readonly photosApi = inject(PhotosApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly items = input<BucketItem[]>([]);
  readonly today = input.required<LogicalDate>();
  readonly changed = output<void>();

  protected readonly icons = { Check, ListChecks, Trash2, Undo2 };
  protected readonly draft = signal('');
  protected readonly doneCount = computed(() => this.items().filter((i) => i.doneOn).length);

  protected readonly ticking = signal<BucketItem | null>(null);
  protected readonly doneOn = signal<LogicalDate>('');
  protected readonly note = signal('');
  protected readonly photoId = signal<string | null>(null);
  protected readonly photos = signal<Photo[]>([]);
  protected readonly saving = signal(false);

  protected date(d: LogicalDate): string {
    return formatLong(d);
  }

  protected async add(): Promise<void> {
    const title = this.draft().trim();
    if (!title) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.addBucket(title)), null, "Couldn't add it.")) {
      this.draft.set('');
      this.changed.emit();
    }
  }

  protected startTicking(item: BucketItem): void {
    this.doneOn.set(this.today());
    this.note.set('');
    this.photoId.set(null);
    this.ticking.set(item);
    void firstValueFrom(this.photosApi.list()).then(
      (list) => this.photos.set(list.enabled ? list.photos.slice(0, 8) : []),
      () => this.photos.set([]),
    );
  }

  protected async tick(): Promise<void> {
    const item = this.ticking();
    if (!item) return;
    this.saving.set(true);
    const ok = await runAction(this.toasts, this.points,
      () => firstValueFrom(this.api.completeBucket(item.id, this.doneOn(), this.photoId(), this.note().trim())),
      `Ticked off: ${item.title}.`, "Couldn't save it.");
    this.saving.set(false);
    if (ok) {
      this.ticking.set(null);
      this.changed.emit();
    }
  }

  protected async reopen(item: BucketItem): Promise<void> {
    if (!confirm(`Put "${item.title}" back on the list? Its points are taken back.`)) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.reopenBucket(item.id)), 'Back on the list.', "Couldn't do that.")) {
      this.changed.emit();
    }
  }

  protected async remove(item: BucketItem): Promise<void> {
    const extra = item.doneOn ? ' Its points are taken back.' : '';
    if (!confirm(`Delete "${item.title}"?${extra}`)) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.deleteBucket(item.id)), null, "Couldn't delete it.")) {
      this.changed.emit();
    }
  }
}
