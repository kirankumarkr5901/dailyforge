import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Briefcase, Handshake, LucideAngularModule, Plus, Search, SquarePen, Trash2 } from 'lucide-angular';

import { AuthApi } from '../../../core/auth/auth.api';
import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { JobApi } from '../../../core/job/job.api';
import { PointsStore } from '../../../core/points/points.store';
import { InterviewStage, JobApplication, JobMetrics, JobSource, JobStatus, Referral, ReferralState } from '../../../core/job/job.types';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSelectComponent, DfSelectOption } from '../../../shared/ui/df-select/df-select.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { JobFormSheetComponent } from '../job-form-sheet/job-form-sheet.component';
import { ReferralCardComponent } from '../referral-card/referral-card.component';
import { fmt2 } from '../../../core/format/decimals';

const STATUS_LABELS: Record<JobStatus, string> = {
  APPLIED: 'Applied',
  ASSESSMENT: 'Assessment',
  INTERVIEW: 'Interview',
  OFFER: 'Offer',
  REJECTED: 'Rejected',
  WITHDRAWN: 'Withdrawn',
  GHOSTED: 'Ghosted',
};

const NEXT_STATUS_OPTIONS: readonly DfSelectOption[] = (Object.keys(STATUS_LABELS) as JobStatus[]).map((value) => ({
  value,
  label: STATUS_LABELS[value],
}));

/** How many rounds each interview stage runs to — the backend enforces the same ceilings. */
const STAGE_ROUNDS: Record<InterviewStage, number> = { TECHNICAL: 3, HR: 2 };

const STAGE_NAMES: Record<InterviewStage, string> = { TECHNICAL: 'Technical', HR: 'HR' };

/** Mid-sentence, "technical" is an ordinary word but "HR" is still an acronym. */
const STAGE_NAMES_INLINE: Record<InterviewStage, string> = { TECHNICAL: 'technical', HR: 'HR' };

function stageLabel(stage: InterviewStage, round: number): string {
  return `${STAGE_NAMES[stage]} round ${round}`;
}

/**
 * "Interview" on its own never said what was actually happening (owner feedback), so
 * the row's status control offers each interview round as its own option instead of a
 * status plus a second dropdown that only sometimes applies. The value carries the
 * stage and round with it; {@link JobsPageComponent.advance} parses it back apart.
 */
const INTERVIEW_OPTIONS: readonly DfSelectOption[] = (Object.keys(STAGE_ROUNDS) as InterviewStage[]).flatMap((stage) =>
  Array.from({ length: STAGE_ROUNDS[stage] }, (_, i) => ({
    value: `INTERVIEW:${stage}:${i + 1}`,
    label: stageLabel(stage, i + 1),
  })),
);

/** Every status, with INTERVIEW expanded into its rounds in the place it used to sit. */
const ROW_STATUS_OPTIONS: readonly DfSelectOption[] = (Object.keys(STATUS_LABELS) as JobStatus[]).flatMap((status) =>
  status === 'INTERVIEW' ? INTERVIEW_OPTIONS : [{ value: status, label: STATUS_LABELS[status] }],
);

/**
 * Most urgent first. The API returns referrals oldest-ask-first, which is close but not
 * the same thing: one asked eight days ago with no date recorded should not outrank one
 * that crossed the "apply anyway" line yesterday. Rank by what to do about it, then by
 * how long it has waited.
 */
const REFERRAL_URGENCY: Record<ReferralState, number> = { APPLY_DIRECTLY: 0, FOLLOW_UP: 1, WAITING: 2 };

/** The job pipeline (spec §8.7). Stage transitions are a per-row status change rather than a dedicated stepper sheet. */
@Component({
  selector: 'df-jobs-page',
  imports: [
    FormsModule,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfIconButtonComponent,
    DfInputComponent,
    DfSelectComponent,
    DfSkeletonComponent,
    JobFormSheetComponent,
    ReferralCardComponent,
  ],
  templateUrl: './jobs-page.component.html',
  styleUrl: './jobs-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class JobsPageComponent {
  /** Two decimals, no trailing zeros (owner request). */
  protected readonly fmt2 = fmt2;
  private readonly api = inject(JobApi);
  private readonly authApi = inject(AuthApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  private readonly sync = inject(SyncStore);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);

  protected readonly plusIcon = Plus;
  protected readonly briefcaseIcon = Briefcase;
  protected readonly referralIcon = Handshake;
  protected readonly searchIcon = Search;
  protected readonly deleteIcon = Trash2;
  protected readonly editIcon = SquarePen;
  protected readonly statusLabels = STATUS_LABELS;
  protected readonly statusOptions = NEXT_STATUS_OPTIONS;
  protected readonly rowStatusOptions = ROW_STATUS_OPTIONS;
  protected readonly formatLong = formatLong;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly applications = signal<JobApplication[]>([]);
  protected readonly metrics = signal<JobMetrics | null>(null);
  protected readonly todayDate = signal<LogicalDate | null>(null);
  protected readonly statusFilter = signal<JobStatus | ''>('');
  protected readonly formOpen = signal(false);
  /** The application the form is editing, or null when it is creating. */
  protected readonly editingApplication = signal<JobApplication | null>(null);

  /** Which board is showing. Applications is the default: it is the bigger list. */
  protected readonly view = signal<'applications' | 'referrals'>('applications');
  protected readonly referrals = signal<Referral[]>([]);
  /** null means every referral; otherwise only those in that state. */
  protected readonly referralFilter = signal<ReferralState | null>(null);
  /** True when the referral list could not be fetched — see loadReferrals(). */
  protected readonly referralsUnavailable = signal(false);

  /** Free-text company search (owner feedback). Applied on top of the status filter. */
  protected readonly companyQuery = signal('');

  /** Delete is irreversible, so the button arms on one press and acts on the next. */
  protected readonly armedDeleteId = signal<string | null>(null);
  private disarmTimer?: ReturnType<typeof setTimeout>;

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.loadAll();
      }
      if (!isAuthenticated && this.session.isResolved()) {
        this.applications.set([]);
        this.metrics.set(null);
        this.referrals.set([]);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });

    // Re-read whenever this device may be behind: the tab came back after a while,
    // the network returned, a session was restored, or the server just refused a
    // write as stale (SyncStore).
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe(() => void this.loadAll());
  }

  private async loadAll(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const [today, apps, metrics] = await Promise.all([
        firstValueFrom(this.authApi.today()),
        firstValueFrom(this.api.list()),
        firstValueFrom(this.api.metrics()),
      ]);
      this.todayDate.set(today.date);
      this.applications.set(apps);
      this.metrics.set(metrics);
      await this.loadReferrals();
    } catch {
      this.error.set('Could not load your applications. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  private async refresh(): Promise<void> {
    const [apps, metrics] = await Promise.all([firstValueFrom(this.api.list()), firstValueFrom(this.api.metrics())]);
    this.applications.set(apps);
    this.metrics.set(metrics);
    await this.loadReferrals();
  }

  /**
   * Referrals load on their own, and are allowed to fail on their own.
   *
   * They were originally fetched in the same Promise.all as the applications and the
   * metrics, which meant one rejected request took the whole page down — the
   * applications board, which had worked for months, showed "could not load" because a
   * newer endpoint was missing. A frontend deploy reaches Cloudflare in under a minute
   * while the backend is still building on Render, so that window is not hypothetical;
   * it is every single deploy that adds an endpoint.
   *
   * An additive feature must never be able to break the board that already worked, so
   * this failure is contained and reported where it belongs: on the referrals tab, in
   * its own words, rather than as a lie about the applications.
   */
  /** The retry the referrals empty state offers. */
  protected async reload(): Promise<void> {
    await this.loadReferrals();
  }

  private async loadReferrals(): Promise<void> {
    try {
      this.referrals.set(await firstValueFrom(this.api.referrals()));
      this.referralsUnavailable.set(false);
    } catch {
      this.referrals.set([]);
      this.referralsUnavailable.set(true);
    }
  }

  /** Every referral, most urgent first — the order the list is read in. */
  protected readonly sortedReferrals = computed<Referral[]>(() =>
    [...this.referrals()].sort(
      (a, b) => REFERRAL_URGENCY[a.state] - REFERRAL_URGENCY[b.state] || b.daysWaiting - a.daysWaiting,
    ),
  );

  protected readonly visibleReferrals = computed<Referral[]>(() => {
    const filter = this.referralFilter();
    return filter ? this.sortedReferrals().filter((r) => r.state === filter) : this.sortedReferrals();
  });

  /** How many sit in each state, so the filter can say so without the user opening it. */
  protected readonly referralCounts = computed<Record<ReferralState, number>>(() => {
    const counts: Record<ReferralState, number> = { WAITING: 0, FOLLOW_UP: 0, APPLY_DIRECTLY: 0 };
    for (const referral of this.referrals()) {
      counts[referral.state]++;
    }
    return counts;
  });

  /** The one number worth surfacing on the tab itself: what is asking for action now. */
  protected readonly referralsNeedingAction = computed(
    () => this.referralCounts().FOLLOW_UP + this.referralCounts().APPLY_DIRECTLY,
  );

  protected filteredApplications() {
    const filter = this.statusFilter();
    const query = this.companyQuery().trim().toLowerCase();
    let apps = this.applications();
    if (filter) {
      apps = apps.filter((a) => a.status === filter);
    }
    if (query) {
      // Company first, but role too: "the Stripe backend one" is as likely a memory as
      // the company alone, and a search that only matched one of them would feel broken.
      apps = apps.filter(
        (a) => a.company.toLowerCase().includes(query) || a.role.toLowerCase().includes(query),
      );
    }
    return apps;
  }

  /** Newest applied-on date first, each group already in that order from the API
   * (findAllByUserIdOrderByAppliedOnDesc) — same day-grouping pattern Home's own
   * activity log uses. */
  protected readonly groupedApplications = computed<{ date: LogicalDate; apps: JobApplication[] }[]>(() => {
    const groups: { date: LogicalDate; apps: JobApplication[] }[] = [];
    for (const app of this.filteredApplications()) {
      const last = groups[groups.length - 1];
      if (last && last.date === app.appliedOn) {
        last.apps.push(app);
      } else {
        groups.push({ date: app.appliedOn, apps: [app] });
      }
    }
    return groups;
  });

  /** A more specific line than the raw status where the timeline has more to say — an
   * interview round, or which stage a rejection actually came from (owner feedback:
   * "if application moved to rejected from applied then it got... rejected at
   * screening"). Purely a display label; the underlying status is unchanged. */
  protected displayLabel(app: JobApplication): string {
    if (app.status === 'INTERVIEW' && app.interviewStage) {
      return stageLabel(app.interviewStage, app.currentRound);
    }
    if (app.status === 'INTERVIEW' && app.currentRound > 0) {
      return `Interview — Round ${app.currentRound}`;
    }
    if (app.status === 'REJECTED' && app.rejectedFromStatus) {
      // Rejected out of an interview names the round it fell at ("Rejected after HR
      // round 1"); rejected before ever interviewing is a screening rejection.
      if (app.rejectedFromStage && app.rejectedFromRound) {
        return `Rejected after ${STAGE_NAMES_INLINE[app.rejectedFromStage]} round ${app.rejectedFromRound}`;
      }
      return app.rejectedFromStatus === 'APPLIED' || app.rejectedFromStatus === 'ASSESSMENT'
        ? 'Rejected at screening'
        : 'Rejected after interview';
    }
    return this.statusLabels[app.status];
  }

  /** What the row's control shows as selected — an interview's own round, or the status. */
  protected rowStatusValue(app: JobApplication): string {
    return app.status === 'INTERVIEW' && app.interviewStage
      ? `INTERVIEW:${app.interviewStage}:${app.currentRound}`
      : app.status;
  }

  protected openForm(): void {
    this.editingApplication.set(null);
    this.formOpen.set(true);
  }

  protected closeForm(): void {
    this.formOpen.set(false);
  }

  protected async onSaved(): Promise<void> {
    const wasEditing = this.editingApplication() !== null;
    this.closeForm();
    await this.refresh();
    this.toasts.show(wasEditing ? 'Application updated.' : 'Application added.');
  }

  /** `value` is either a plain status or an `INTERVIEW:STAGE:ROUND` triple. */
  protected async advance(app: JobApplication, value: string): Promise<void> {
    if (value === this.rowStatusValue(app)) {
      return;
    }
    const [status, stage, round] = value.split(':');
    const toStatus = status as JobStatus;
    const interviewStage = stage ? (stage as InterviewStage) : undefined;
    const roundNumber = round ? Number(round) : undefined;
    const label = interviewStage ? stageLabel(interviewStage, roundNumber!) : this.statusLabels[toStatus];

    try {
      await firstValueFrom(
        this.api.transition(app.id, { toStatus, roundNumber, interviewStage, occurredOn: this.todayDate()! }),
      );
      await this.refresh();
      this.toasts.show(`${app.company} moved to ${label}.`);
    } catch {
      this.toasts.show('Could not update that application. Try again.', { tone: 'penalty' });
    }
  }

  /**
   * The badge that marks an application as having come through a referral, or null for
   * an ordinary one. A referral is not a separate kind of record (owner feedback) — it
   * is an application whose origin is worth remembering, because which referrers
   * actually come through is the thing you learn from a job search.
   */
  protected referralBadge(app: JobApplication): string | null {
    switch (app.source) {
      case 'REFERRAL_REQUESTED':
        return 'Referral requested';
      case 'REFERRED':
        return app.referrerName ? `Referred by ${app.referrerName}` : 'Referred';
      default:
        return null;
    }
  }

  protected openEdit(app: JobApplication): void {
    this.editingApplication.set(app);
    this.formOpen.set(true);
  }

  protected armDelete(app: JobApplication): void {
    this.armedDeleteId.set(app.id);
    clearTimeout(this.disarmTimer);
    this.disarmTimer = setTimeout(() => this.armedDeleteId.set(null), 4000);
  }

  /**
   * Deletes an application and everything hanging off it. The server reverses any
   * points its stage advances paid, so the score cannot keep credit for a pipeline
   * the user has just said never happened.
   */
  protected async remove(app: JobApplication): Promise<void> {
    clearTimeout(this.disarmTimer);
    this.armedDeleteId.set(null);
    try {
      await firstValueFrom(this.api.delete(app.id));
      await this.refresh();
      void this.points.refresh();
      this.toasts.show('Application deleted.');
    } catch {
      this.toasts.show('Could not delete that. Try again.', { tone: 'penalty' });
    }
  }

  /**
   * Turns a referral request into a live application (owner feedback).
   *
   * Two ways out of waiting, and the difference is worth keeping: somebody actually put
   * you forward (REFERRED), or the wait was given up on and you applied yourself
   * (APPLIED). Either stops the referral clock, which is what moves the card off the
   * referral board; the badge on the applications list still says a referral was asked
   * for.
   */
  protected async convertReferral(app: JobApplication, source: JobSource): Promise<void> {
    try {
      await firstValueFrom(this.api.update(app.id, { source }, app.version));
      await this.refresh();
      this.toasts.show(source === 'REFERRED' ? 'Marked as referred.' : 'Marked as applied.');
    } catch {
      this.toasts.show('Could not update that. Try again.', { tone: 'penalty' });
    }
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  protected countFor(status: JobStatus): number {
    return this.metrics()?.countsByStatus[status] ?? 0;
  }
}
