import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Mail } from 'lucide-angular';

import { FunApi } from '../../../core/fun/fun.api';
import { Letter } from '../../../core/fun/fun.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/** A letter from your past self whose day has come (fun idea 7), shown until it is read. */
@Component({
  selector: 'df-letters-ready',
  imports: [LucideAngularModule, DfButtonComponent, DfCardComponent],
  template: `
    @for (letter of letters(); track letter.id) {
      <df-card class="lr" elevation="raised">
        <div class="lr__head">
          <lucide-icon class="lr__icon" [img]="mailIcon" [size]="20" aria-hidden="true" />
          <div>
            <p class="lr__title">A letter from your past self</p>
            <p class="lr__meta">Written {{ date(letter.writtenOn) }}</p>
          </div>
        </div>
        @if (letter.body) {
          <p class="lr__body">{{ letter.body }}</p>
          <button dfButton type="button" variant="ghost" (click)="dismiss(letter)">Done</button>
        } @else {
          <button dfButton type="button" variant="primary" [fullWidth]="true" (click)="open(letter)">Open it</button>
        }
      </df-card>
    }
  `,
  styles: `
    :host { display: grid; gap: var(--space-3); }
    .lr__head { display: flex; gap: var(--space-3); align-items: flex-start; margin-bottom: var(--space-3); }
    .lr__icon { flex: none; margin-top: 2px; color: var(--heat-ink-2); }
    .lr__title { margin: 0; font-weight: 600; }
    .lr__meta { margin: 2px 0 0; color: var(--ink-muted); font-size: var(--text-sm); }
    .lr__body { margin: 0 0 var(--space-3); white-space: pre-wrap; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LettersReadyComponent {
  private readonly api = inject(FunApi);
  readonly today = input.required<string>();
  protected readonly mailIcon = Mail;
  protected readonly letters = signal<Letter[]>([]);

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.readyLetters()).then(
        (l) => this.letters.set(l),
        () => this.letters.set([]),
      );
    });
  }

  protected date(d: string): string {
    return formatLong(d);
  }

  protected async open(letter: Letter): Promise<void> {
    const opened = await firstValueFrom(this.api.openLetter(letter.id));
    this.letters.update((all) => all.map((l) => (l.id === letter.id ? opened : l)));
  }

  protected dismiss(letter: Letter): void {
    this.letters.update((all) => all.filter((l) => l.id !== letter.id));
  }
}
