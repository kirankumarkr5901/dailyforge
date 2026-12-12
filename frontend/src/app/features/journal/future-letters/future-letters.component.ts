import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Lock, LucideAngularModule, Mail, MailOpen, Trash2 } from 'lucide-angular';

import { FunApi } from '../../../core/fun/fun.api';
import { Letter } from '../../../core/fun/fun.types';
import { LogicalDate, formatLong, plusDays, plusMonths } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

const MIN_BODY = 10;
const MAX_BODY = 5000;


/**
 * Letters to future you (fun idea 7). Write one now and pick when it opens, anywhere
 * from a week to five years ahead. Until then only its open date shows; on the day a
 * push says it's ready and Home shows it until read.
 */
@Component({
  selector: 'df-future-letters',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfSheetComponent],
  templateUrl: './future-letters.component.html',
  styleUrl: './future-letters.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FutureLettersComponent {
  private readonly api = inject(FunApi);
  private readonly toasts = inject(ToastService);

  readonly today = input.required<LogicalDate>();

  protected readonly icons = { Lock, Mail, MailOpen, Trash2 };
  protected readonly maxBody = MAX_BODY;
  protected readonly letters = signal<Letter[]>([]);
  protected readonly writing = signal(false);
  protected readonly saving = signal(false);
  protected readonly body = signal('');
  protected readonly openOn = signal<LogicalDate>('');
  protected readonly expanded = signal<string | null>(null);

  protected readonly minDate = computed(() => plusDays(this.today(), 7));
  protected readonly maxDate = computed(() => plusMonths(this.today(), 60));
  protected readonly presets = computed(() => [
    { label: '1 month', date: plusMonths(this.today(), 1) },
    { label: '6 months', date: plusMonths(this.today(), 6) },
    { label: '1 year', date: plusMonths(this.today(), 12) },
    { label: '5 years', date: this.maxDate() },
  ]);
  protected readonly canSave = computed(() => {
    const d = this.openOn();
    return (
      this.body().trim().length >= MIN_BODY && !!d && d >= this.minDate() && d <= this.maxDate()
    );
  });

  constructor() {
    effect(() => {
      this.today();
      void this.load();
    });
  }

  protected date(d: LogicalDate): string {
    return formatLong(d);
  }

  protected startWriting(): void {
    this.body.set('');
    this.openOn.set(plusMonths(this.today(), 12));
    this.writing.set(true);
  }

  protected async save(): Promise<void> {
    if (!this.canSave()) return;
    this.saving.set(true);
    try {
      await firstValueFrom(this.api.writeLetter(this.body().trim(), this.openOn()));
      this.writing.set(false);
      this.toasts.show(`Sealed. It opens on ${formatLong(this.openOn())}.`);
      await this.load();
    } catch (e) {
      this.toasts.show(this.message(e, "Couldn't save the letter. Try again."), { tone: 'penalty' });
    } finally {
      this.saving.set(false);
    }
  }

  protected async open(letter: Letter): Promise<void> {
    try {
      const opened = await firstValueFrom(this.api.openLetter(letter.id));
      this.letters.update((all) => all.map((l) => (l.id === letter.id ? opened : l)));
      this.expanded.set(letter.id);
    } catch (e) {
      this.toasts.show(this.message(e, "Couldn't open the letter."), { tone: 'penalty' });
    }
  }

  protected toggle(letter: Letter): void {
    this.expanded.update((id) => (id === letter.id ? null : letter.id));
  }

  protected async remove(letter: Letter): Promise<void> {
    const what = letter.opened ? 'this letter' : 'this sealed letter without reading it';
    if (!confirm(`Delete ${what}? This can't be undone.`)) return;
    try {
      await firstValueFrom(this.api.deleteLetter(letter.id));
      this.letters.update((all) => all.filter((l) => l.id !== letter.id));
    } catch {
      this.toasts.show("Couldn't delete the letter.", { tone: 'penalty' });
    }
  }

  private async load(): Promise<void> {
    try {
      this.letters.set(await firstValueFrom(this.api.letters()));
    } catch {
      this.letters.set([]);
    }
  }

  private message(e: unknown, fallback: string): string {
    const detail = e instanceof HttpErrorResponse ? e.error?.detail ?? e.error?.message : null;
    return typeof detail === 'string' && detail ? detail : fallback;
  }
}
