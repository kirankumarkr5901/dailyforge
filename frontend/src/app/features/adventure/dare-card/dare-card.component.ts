import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Dices, LucideAngularModule, Trash2 } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { Dare, OwnDare } from '../../../core/adventure/adventure.types';
import { PointsStore } from '../../../core/points/points.store';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/** This weekend's dare (fun idea 13): accept or pass on Friday, mark it done by Sunday. */
@Component({
  selector: 'df-dare-card',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfSheetComponent],
  template: `
    <df-card class="dare" [class.dare--live]="dare().open && dare().status !== 'PASSED'">
      <div class="adv__head">
        <h2 class="adv__title">
          <lucide-icon class="adv__icon" [img]="icons.Dices" [size]="20" aria-hidden="true" />
          Weekend dare
        </h2>
        <button type="button" class="adv__link" (click)="managing.set(true)">Your dares</button>
      </div>

      @if (dare().text; as text) {
        <p class="dare__text">{{ text }}</p>
      }

      @switch (state()) {
        @case ('offered') {
          <div class="adv__actions">
            <button dfButton type="button" variant="primary" [loading]="busy()" (click)="act('accept')">Accept</button>
            <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="act('pass')">Pass</button>
          </div>
        }
        @case ('accepted') {
          <p class="adv__muted">Accepted. Do it by Sunday night.</p>
          <div class="adv__actions">
            <button dfButton type="button" variant="primary" [loading]="busy()" (click)="act('done')">I did it</button>
          </div>
        }
        @case ('done') {
          <p class="adv__muted">Done. Nice one.</p>
        }
        @case ('passed') {
          <p class="adv__muted">Passed this week. A new dare comes on {{ date(dare().nextOn) }}.</p>
        }
        @default {
          <p class="adv__muted">
            @if (dare().status === 'DONE') {
              Last weekend's dare: done.
            } @else if (dare().status === 'ACCEPTED') {
              Last weekend's dare wasn't marked done.
            }
            The next dare comes on Friday, {{ date(dare().nextOn) }}.
          </p>
        }
      }
    </df-card>

    <df-sheet [open]="managing()" (openChange)="managing.set($event)" heading="Your dares">
      <p class="adv__muted">Add your own. They're mixed in with the built-in dares on Fridays.</p>
      <label class="adv__label" for="dare-new">New dare</label>
      <div class="dare__add">
        <input id="dare-new" class="adv__field" maxlength="160" placeholder="e.g. Swim at Ulsoor lake"
               [ngModel]="draft()" (ngModelChange)="draft.set($event)" (keydown.enter)="add()" />
        <button dfButton type="button" variant="secondary" [disabled]="draft().trim().length < 3" (click)="add()">Add</button>
      </div>
      @if (own().length > 0) {
        <ul class="adv__list dare__own">
          @for (d of own(); track d.id) {
            <li class="dare__own-row">
              <span>{{ d.text }}</span>
              <button type="button" class="adv__icon-btn" [attr.aria-label]="'Delete dare: ' + d.text" (click)="remove(d)">
                <lucide-icon [img]="icons.Trash2" [size]="16" aria-hidden="true" />
              </button>
            </li>
          }
        </ul>
      }
    </df-sheet>
  `,
  styles: `
    @use '../adventure-shared';
    .dare--live { border: 1px solid var(--heat-2); }
    .dare__text { margin: 0; font-size: var(--text-lg); font-weight: 700; line-height: 1.3; }
    .dare__add { display: flex; gap: var(--space-2); }
    .dare__own { margin-top: var(--space-3); gap: 0; }
    .dare__own-row { display: flex; align-items: center; justify-content: space-between; gap: var(--space-2);
      border-bottom: 1px solid var(--line); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DareCardComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly dare = input.required<Dare>();
  readonly own = input<OwnDare[]>([]);
  readonly changed = output<void>();

  protected readonly icons = { Dices, Trash2 };
  protected readonly busy = signal(false);
  protected readonly managing = signal(false);
  protected readonly draft = signal('');

  protected state(): 'offered' | 'accepted' | 'done' | 'passed' | 'closed' {
    const d = this.dare();
    if (!d.open) return 'closed';
    switch (d.status) {
      case 'OFFERED': return 'offered';
      case 'ACCEPTED': return 'accepted';
      case 'DONE': return 'done';
      default: return 'passed';
    }
  }

  protected date(d: string): string {
    return formatLong(d);
  }

  protected async act(what: 'accept' | 'pass' | 'done'): Promise<void> {
    this.busy.set(true);
    const work = {
      accept: () => firstValueFrom(this.api.acceptDare()),
      pass: () => firstValueFrom(this.api.passDare()),
      done: () => firstValueFrom(this.api.dareDone()),
    }[what];
    const label = { accept: 'Dare accepted.', pass: 'Passed.', done: 'Dare done!' }[what];
    if (await runAction(this.toasts, this.points, work, label, "Couldn't do that. Try again.")) {
      this.changed.emit();
    }
    this.busy.set(false);
  }

  protected async add(): Promise<void> {
    const text = this.draft().trim();
    if (text.length < 3) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.addDare(text)), 'Dare added.', "Couldn't add it.")) {
      this.draft.set('');
      this.changed.emit();
    }
  }

  protected async remove(d: OwnDare): Promise<void> {
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.deleteDare(d.id)), null, "Couldn't delete it.")) {
      this.changed.emit();
    }
  }
}
