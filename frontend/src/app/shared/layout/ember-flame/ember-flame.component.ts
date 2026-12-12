import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, computed, effect, inject, signal, viewChild } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { FunApi } from '../../../core/fun/fun.api';
import { emberHeat, emberMood } from '../../../core/fun/ember-mood';
import { Ember } from '../../../core/fun/fun.types';
import { PointsStore } from '../../../core/points/points.store';
import { SessionStore } from '../../../core/auth/session.store';
import { DfButtonComponent } from '../../ui/df-button/df-button.component';

/**
 * The forge's ember (fun idea 8), as a small flame beside the wordmark on every page. It
 * glows with the days in the last 7 that earned points and cools when they're skipped;
 * tapping it says how warm the forge is. It re-reads when the points total changes (so
 * logging something lights today) and when the app comes back to the front (a new day).
 */
@Component({
  selector: 'df-ember-flame',
  imports: [DfButtonComponent],
  templateUrl: './ember-flame.component.html',
  styleUrl: './ember-flame.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmberFlameComponent {
  private readonly api = inject(FunApi);
  private readonly session = inject(SessionStore);
  private readonly points = inject(PointsStore);

  protected readonly ember = signal<Ember | null>(null);
  private readonly dialog = viewChild<ElementRef<HTMLDialogElement>>('dialog');
  protected readonly heat = computed(() => emberHeat(this.ember()?.activeDays ?? 0));
  protected readonly mood = computed(() => emberMood(this.ember()?.activeDays ?? 0));

  constructor() {
    effect(() => {
      this.points.total();
      if (this.session.isResolved() && this.session.isAuthenticated()) {
        this.load();
      } else {
        this.ember.set(null);
      }
    });

    const document = inject(DOCUMENT);
    const onVisible = () => {
      if (document.visibilityState === 'visible' && this.session.isAuthenticated()) {
        this.load();
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    inject(DestroyRef).onDestroy(() => document.removeEventListener('visibilitychange', onVisible));
  }

  protected show(): void {
    this.dialog()?.nativeElement.showModal();
  }

  /** A tap on the dim backdrop (the dialog itself, outside its panel) closes it. */
  protected onDialogClick(event: MouseEvent): void {
    const dialog = this.dialog()?.nativeElement;
    if (event.target === dialog) {
      dialog.close();
    }
  }

  private load(): void {
    void firstValueFrom(this.api.ember()).then(
      (e) => this.ember.set(e),
      () => this.ember.set(null),
    );
  }
}
