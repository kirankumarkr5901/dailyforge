import { ChangeDetectionStrategy, Component, computed, inject, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { ChevronDown, LucideAngularModule } from 'lucide-angular';
import { Observable, firstValueFrom } from 'rxjs';

import { errorMessage } from '../../../core/http/server-message';
import { RewardApi } from '../../../core/reward/reward.api';
import { Want, WantChoice, WantList } from '../../../core/reward/reward.types';
import { SyncStore } from '../../../core/sync/sync.store';
import { formatLong } from '../../../core/time/logical-date';
import { PointsStore } from '../../../core/points/points.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { boughtLabel, boughtToast, parsePrice, rupees, wantStatus, wantSummary } from './want.text';

/**
 * The want list (owner design 2026-12-23): write down what you feel like buying, and decide
 * after a wait. Folded to one line on Rewards; the push's link (?wants=1) opens it.
 */
@Component({
  selector: 'df-want-list',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfInputComponent, DfSheetComponent, DfStepperInputComponent],
  templateUrl: './want-list.component.html',
  styleUrl: './want-list.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WantListComponent {
  private readonly api = inject(RewardApi);
  private readonly toasts = inject(ToastService);

  /** A want was turned into a reward, so the page's list is out of date. */
  readonly rewardMade = output<void>();

  protected readonly chevron = ChevronDown;
  protected readonly rupees = rupees;
  protected readonly status = wantStatus;
  protected readonly boughtLabel = boughtLabel;
  protected readonly date = formatLong;

  private readonly pointsStore = inject(PointsStore);

  protected readonly list = signal<WantList | null>(null);
  protected readonly open = signal(false);
  protected readonly busy = signal(false);
  /** The waiting item whose choices are showing. */
  protected readonly selected = signal<string | null>(null);
  protected readonly name = signal('');
  protected readonly price = signal('');
  protected readonly earning = signal<Want | null>(null);
  protected readonly points = signal(1);

  protected readonly summary = computed(() => wantSummary(this.list()!));
  protected readonly hasReady = computed(() => !!this.list()?.waiting.some((w) => w.ready));
  protected readonly canAdd = computed(() => !!this.name().trim() && parsePrice(this.price()) !== null);

  constructor() {
    inject(ActivatedRoute)
      .queryParamMap.pipe(takeUntilDestroyed())
      .subscribe((q) => {
        if (q.has('wants')) this.open.set(true);
      });
    inject(SyncStore)
      .refreshes.pipe(takeUntilDestroyed())
      .subscribe(() => void this.load());
    void this.load();
  }

  protected async add(): Promise<void> {
    const price = parsePrice(this.price());
    if (price === null || !this.name().trim()) return;
    if (await this.run(this.api.addWant(this.name().trim(), price))) {
      this.name.set('');
      this.price.set('');
    }
  }

  protected async decide(want: Want, choice: WantChoice): Promise<void> {
    if (!(await this.run(this.api.decideWant(want.id, choice)))) return;
    if (choice === 'WAIT') {
      this.toasts.show(`${want.name} waits again.`);
      return;
    }
    const charged = this.list()?.decided.find((w) => w.id === want.id)?.charged ?? 0;
    if (charged > 0) void this.pointsStore.refresh();
    this.toasts.show(choice === 'DROP' ? `${rupees(want.price)} not spent.` : boughtToast(want.name, charged), {
      actionLabel: 'Undo',
      action: () => void this.undo(want, charged),
      ...(charged > 0 ? { tone: 'penalty' as const } : {}),
    });
  }

  private async undo(want: Want, charged: number): Promise<void> {
    if ((await this.run(this.api.reopenWant(want.id))) && charged > 0) void this.pointsStore.refresh();
  }

  protected startEarning(want: Want): void {
    this.points.set(want.points);
    this.earning.set(want);
  }

  protected async earn(want: Want): Promise<void> {
    if (!(await this.run(this.api.decideWant(want.id, 'EARN', this.points())))) return;
    this.earning.set(null);
    this.rewardMade.emit();
    this.toasts.show(`${want.name} is in your monthly rewards.`);
  }

  protected async remove(want: Want): Promise<void> {
    if (await this.run(this.api.deleteWant(want.id))) this.toasts.show(`${want.name} removed.`);
  }

  private async load(): Promise<void> {
    try {
      this.list.set(await firstValueFrom(this.api.wants()));
    } catch {
      // The rest of Rewards works without it; the next refresh tries again.
    }
  }

  private async run(call: Observable<WantList>): Promise<boolean> {
    if (this.busy()) return false;
    this.busy.set(true);
    try {
      this.list.set(await firstValueFrom(call));
      this.selected.set(null);
      return true;
    } catch (error) {
      this.toasts.show(errorMessage(error), { tone: 'penalty' });
      return false;
    } finally {
      this.busy.set(false);
    }
  }
}
