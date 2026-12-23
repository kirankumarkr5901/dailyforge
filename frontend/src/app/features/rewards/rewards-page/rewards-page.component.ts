import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { FormsModule } from '@angular/forms';
import { Gift, LucideAngularModule, Package, Pencil, PiggyBank, Plus, Trash2 } from 'lucide-angular';

import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { PointsStore } from '../../../core/points/points.store';
import { RewardApi } from '../../../core/reward/reward.api';
import { Reward, RewardTier } from '../../../core/reward/reward.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfEditingNoteComponent } from '../../../shared/ui/df-editing-note/df-editing-note.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { CONDITION_UNITS, RewardFormSheetComponent } from '../reward-form-sheet/reward-form-sheet.component';
import { WantListComponent } from '../want-list/want-list.component';
import { StakeCardComponent } from '../stake-card/stake-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';

/**
 * Rewards (spec §8.9) — the spend side of the loop the plan's own first line promises.
 * The redeem button's disabled reason ("Costs 500. You have 340.") reads the score
 * fetched from the server; it never decides on its own whether a redemption is allowed
 * — the backend re-checks the same thing and is the only answer that actually counts.
 */
/**
 * The window each tier's stock allowance covers. Mirrors RewardTier.windowLabel() on
 * the backend — the server decides the dates, this only writes the words.
 */
const TIER_WINDOW: Record<RewardTier, string> = {
  MICRO: 'today',
  WEEKLY: 'this week',
  MONTHLY: 'this month',
};

@Component({
  selector: 'df-rewards-page',
  imports: [
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfIconButtonComponent,
    DfSkeletonComponent,
    DfEditingNoteComponent,
    RewardFormSheetComponent,
    StakeCardComponent,
    WantListComponent,
    DfSheetComponent,
    DfStepperInputComponent,
    FormsModule,
  ],
  templateUrl: './rewards-page.component.html',
  styleUrl: './rewards-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RewardsPageComponent {
  private readonly api = inject(RewardApi);
  private readonly toasts = inject(ToastService);

  protected readonly points = inject(PointsStore);

  private readonly sync = inject(SyncStore);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);

  protected readonly plusIcon = Plus;
  protected readonly giftIcon = Gift;
  protected readonly deleteIcon = Trash2;
  protected readonly editIcon = Pencil;
  protected readonly boxIcon = Package;
  protected readonly piggyIcon = PiggyBank;

  /** The mystery box (points idea 7): its price, and the last thing it gave. */
  protected readonly mysteryPrice = signal<number | null>(null);
  protected readonly openingBox = signal(false);
  protected readonly lastPick = signal<string | null>(null);
  /** Saving toward a reward (points idea 4): the reward the sheet is for, and how much. */
  protected readonly savingFor = signal<Reward | null>(null);
  protected readonly saveAmount = signal(50);
  protected readonly savingBusy = signal(false);
  /** Bumped after anything that moves points, so the bet card re-reads its progress. */
  protected readonly refreshKey = signal(0);

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly rewards = signal<Reward[]>([]);
  protected readonly formOpen = signal(false);
  /** The reward the form sheet is editing, or null when it is creating one. */
  protected readonly editingReward = signal<Reward | null>(null);
  protected readonly redeemingId = signal<string | null>(null);
  /** null means "every tier" — the default, unfiltered view. */
  protected readonly tierFilter = signal<RewardTier | null>(null);

  private static readonly TIER_ORDER: readonly RewardTier[] = ['MICRO', 'WEEKLY', 'MONTHLY'];
  private static readonly TIER_LABELS: Record<RewardTier, string> = {
    MICRO: 'Micro — daily',
    WEEKLY: 'Weekly',
    MONTHLY: 'Monthly',
  };

  protected readonly tierFilterOptions = RewardsPageComponent.TIER_ORDER.map((tier) => ({
    tier,
    label: RewardsPageComponent.TIER_LABELS[tier],
  }));

  /** Three sections, owner feedback's own order — a small daily treat first, a monthly
   * splurge last. A tier with nothing in it is skipped rather than shown empty. The
   * clickable tier filter above narrows this to one tier at a time. */
  protected readonly tierSections = computed<{ tier: RewardTier; label: string; rewards: Reward[] }[]>(() => {
    const all = this.rewards();
    const filter = this.tierFilter();
    const order = filter ? [filter] : RewardsPageComponent.TIER_ORDER;
    return order
      .map((tier) => ({
        tier,
        label: RewardsPageComponent.TIER_LABELS[tier],
        rewards: all.filter((r) => r.tier === tier),
      }))
      .filter((section) => section.rewards.length > 0);
  });

  protected setTierFilter(tier: RewardTier | null): void {
    this.tierFilter.set(tier);
  }

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.loadAll();
      }
      if (!isAuthenticated && this.session.isResolved()) {
        this.rewards.set([]);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });

    // Re-read whenever this device may be behind: the tab came back after a while,
    // the network returned, a session was restored, or the server just refused a
    // write as stale (SyncStore).
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe((reason) => {
      // A refused write leaves the editor holding the copy that was just rejected;
      // saving it again would fail forever. Close it so the next edit starts from what
      // is actually on the server. Only on a conflict — closing a half-typed form just
      // because the tab regained focus would lose work for no reason.
      if (reason === 'conflict') {
        this.closeForm();
      }
      void this.loadAll();
    });
  }

  private async loadAll(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const [rewards] = await Promise.all([firstValueFrom(this.api.list()), this.points.refresh()]);
      this.rewards.set(rewards);
      this.mysteryPrice.set((await firstValueFrom(this.api.mysteryPrice())).price);
    } catch {
      this.error.set('Could not load your rewards. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  protected async refresh(): Promise<void> {
    this.rewards.set(await firstValueFrom(this.api.list()));
    this.refreshKey.update((n) => n + 1);
  }

  protected openForm(): void {
    this.editingReward.set(null);
    this.formOpen.set(true);
  }

  protected openEdit(reward: Reward): void {
    this.editingReward.set(reward);
    this.formOpen.set(true);
  }

  protected closeForm(): void {
    this.formOpen.set(false);
    this.editingReward.set(null);
  }

  protected async onSaved(): Promise<void> {
    const wasEditing = this.editingReward() !== null;
    this.closeForm();
    await this.refresh();
    this.toasts.show(wasEditing ? 'Reward updated.' : 'Reward created.');
  }

  /** What the balance still has to cover once savings pay their part. Read from the server's figures. */
  protected stillToPay(reward: Reward): number {
    return Math.max(0, reward.cost - reward.saved);
  }

  protected canAfford(reward: Reward): boolean {
    return this.points.total() >= this.stillToPay(reward) && !this.isOutOfStock(reward) && reward.conditionMet;
  }

  /** "42.5 of 150 km run since last time" — the condition, with where it stands. */
  protected conditionLabel(reward: Reward): string | null {
    const metric = reward.conditionMetric;
    if (!metric) {
      return null;
    }
    const unit = CONDITION_UNITS[metric];
    const now = reward.conditionCurrent ?? 0;
    switch (metric) {
      case 'RUN_KM':
        return `${now} of ${reward.conditionTarget} km run since last time`;
      case 'WORKOUTS':
        return `${now} of ${reward.conditionTarget} workouts since last time`;
      case 'BENCHMARK':
        return reward.conditionMet ? 'Benchmark target reached' : 'Needs a benchmark target reached';
      case 'HABIT_STREAK':
        return `Habit streak ${now} of ${reward.conditionTarget} ${unit}`;
      case 'BODY_WEIGHT':
        return reward.conditionCurrent === null
          ? `Needs body weight at or below ${reward.conditionTarget} kg`
          : `Weight ${now} kg, target ${reward.conditionTarget} kg or less`;
      case 'LIFT_1RM':
        return `One-rep max ${now} of ${reward.conditionTarget} kg`;
    }
  }

  protected savedPercent(reward: Reward): number {
    return Math.min(100, Math.round((reward.saved / reward.cost) * 100));
  }

  protected openSaving(reward: Reward): void {
    this.saveAmount.set(Math.max(1, Math.min(50, this.stillToPay(reward), this.points.total())));
    this.savingFor.set(reward);
  }

  protected async saveToward(): Promise<void> {
    const reward = this.savingFor();
    if (!reward || this.savingBusy()) {
      return;
    }
    this.savingBusy.set(true);
    try {
      const response = await firstValueFrom(this.api.save(reward.id, this.saveAmount()));
      this.points.applyEnvelope(response.points);
      this.savingFor.set(null);
      await this.refresh();
      this.toasts.show(`Put ${this.saveAmount()} pts toward ${reward.name}.`);
    } catch (error) {
      this.toasts.show(this.messageFor(error), { tone: 'penalty' });
    } finally {
      this.savingBusy.set(false);
    }
  }

  protected async takeBack(reward: Reward): Promise<void> {
    try {
      const response = await firstValueFrom(this.api.withdraw(reward.id));
      this.points.applyEnvelope(response.points);
      this.savingFor.set(null);
      await this.refresh();
      this.toasts.show(`Savings for ${reward.name} are back in your balance.`);
    } catch (error) {
      this.toasts.show(this.messageFor(error), { tone: 'penalty' });
    }
  }

  protected async openBox(): Promise<void> {
    if (this.openingBox()) {
      return;
    }
    this.openingBox.set(true);
    this.lastPick.set(null);
    try {
      const response = await firstValueFrom(this.api.openMystery());
      this.points.applyEnvelope(response.points);
      this.lastPick.set(response.rewardName);
      await this.refresh();
      const redemptionId = response.redemptionId;
      this.toasts.show(`The box gave you ${response.rewardName}. ${response.points.delta} pts`, {
        tone: 'penalty',
        actionLabel: 'Undo',
        action: () => void this.undoRedeem(redemptionId),
      });
    } catch (error) {
      this.toasts.show(this.messageFor(error), { tone: 'penalty' });
    } finally {
      this.openingBox.set(false);
    }
  }

  /**
   * Used up *for now* — not gone. Stock is an allowance per tier period, so this is a
   * temporary state that lifts on its own when the period turns.
   */
  protected isOutOfStock(reward: Reward): boolean {
    return reward.remaining !== null && reward.remaining <= 0;
  }

  /** "2 left today" / "1 left this week" — the window matters as much as the count. */
  protected stockLabel(reward: Reward): string | null {
    if (reward.remaining === null) {
      return null;
    }
    return `${reward.remaining} left ${TIER_WINDOW[reward.tier]}`;
  }

  /** What a spent reward says instead of a count: when it comes back. */
  protected refreshLabel(reward: Reward): string | null {
    if (!this.isOutOfStock(reward) || !reward.refreshesOn) {
      return null;
    }
    return `Comes back ${formatLong(reward.refreshesOn)}`;
  }

  protected redeemReason(reward: Reward): string {
    if (this.isOutOfStock(reward)) {
      return `Out of stock for ${TIER_WINDOW[reward.tier]}.`;
    }
    if (!reward.conditionMet) {
      return 'Achievement not reached yet';
    }
    return reward.saved > 0
      ? `${this.stillToPay(reward)} more needed. You have ${this.points.total()}.`
      : `Costs ${reward.cost}. You have ${this.points.total()}.`;
  }

  protected async redeem(reward: Reward): Promise<void> {
    if (this.redeemingId()) {
      return;
    }
    this.redeemingId.set(reward.id);
    try {
      const response = await firstValueFrom(this.api.redeem(reward.id));
      this.points.applyEnvelope(response.points);
      await this.refresh();
      const redemptionId = response.redemptionId;
      this.toasts.show(`Redeemed ${reward.name}. ${response.points.delta} pts`, {
        tone: 'penalty',
        actionLabel: 'Undo',
        action: () => void this.undoRedeem(redemptionId),
      });
    } catch (error) {
      this.toasts.show(this.messageFor(error), { tone: 'penalty' });
    } finally {
      this.redeemingId.set(null);
    }
  }

  private async undoRedeem(redemptionId: string): Promise<void> {
    try {
      const response = await firstValueFrom(this.api.refund(redemptionId));
      this.points.applyEnvelope(response.points);
      await this.refresh();
      this.toasts.show('Redemption refunded.');
    } catch {
      this.toasts.show('Could not refund that. Try again.', { tone: 'penalty' });
    }
  }

  protected async archive(reward: Reward): Promise<void> {
    try {
      await firstValueFrom(this.api.archive(reward.id));
      await this.refresh();
      this.toasts.show('Reward removed.');
    } catch {
      this.toasts.show('Could not remove that reward. Try again.', { tone: 'penalty' });
    }
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  private messageFor(error: unknown): string {
    const body = (error as { error?: { message?: string } })?.error;
    return body?.message ?? 'Could not redeem that. Try again.';
  }
}
