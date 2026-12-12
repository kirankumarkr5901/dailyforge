import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '../../../environments/environment';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';

import { AuthApi } from '../../core/auth/auth.api';
import { BodyApi } from '../../core/body/body.api';
import { BodyGoal, BodySex } from '../../core/body/body.types';
import { AuthSheetService } from '../../core/auth/auth-sheet.service';
import { SessionStore } from '../../core/auth/session.store';
import { InstallService } from '../../core/sync/install.service';
import { TPipe } from '../../core/i18n/i18n.service';
import { MotionChoice, MotionService } from '../../core/motion/motion.service';
import { OnboardingService } from '../../core/onboarding/onboarding.service';
import { ThemeChoice, ThemeService } from '../../core/theme/theme.service';
import { DfButtonComponent } from '../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../shared/ui/df-empty-state/df-empty-state.component';
import { DfSelectComponent, DfSelectOption } from '../../shared/ui/df-select/df-select.component';
import { DfStepperInputComponent } from '../../shared/ui/df-stepper-input/df-stepper-input.component';
import { DfSwitchComponent } from '../../shared/ui/df-switch/df-switch.component';
import { ToastService } from '../../shared/ui/df-toast/toast.service';
import { RestTimerService } from '../workouts/rest-timer/rest-timer.service';
import { ChevronDown, LucideAngularModule, Settings as SettingsIcon } from 'lucide-angular';
import { ProteinSettingsComponent } from '../nutrition/protein-settings/protein-settings.component';
import { NotificationsSettingsComponent } from './notifications-settings/notifications-settings.component';
import { FEATURES, FeatureCode } from '../../core/features/features';
import { GymDaysSettingsComponent } from './gym-days-settings/gym-days-settings.component';
import { PointCostsSettingsComponent } from './point-costs-settings/point-costs-settings.component';

/**
 * Settings.
 *
 * Theme and motion apply immediately and locally — they are how the interface behaves,
 * and waiting for a round trip to change them would feel broken. The time zone and unit
 * system are server state, because streaks resolve through them and every device must
 * agree.
 */
@Component({
  selector: 'df-settings',
  imports: [
    GymDaysSettingsComponent,
    PointCostsSettingsComponent,
    FormsModule,
    TPipe,
    LucideAngularModule,
    DfCardComponent,
    DfSelectComponent,
    DfStepperInputComponent,
    DfButtonComponent,
    DfEmptyStateComponent,
    DfSwitchComponent,
    ProteinSettingsComponent,
    NotificationsSettingsComponent,
  ],
  templateUrl: './settings.component.html',
  styleUrl: './settings.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SettingsComponent {
  private readonly api = inject(AuthApi);
  private readonly toasts = inject(ToastService);
  private readonly http = inject(HttpClient);
  protected readonly exporting = signal(false);

  protected readonly session = inject(SessionStore);
  protected readonly theme = inject(ThemeService);
  protected readonly motion = inject(MotionService);
  protected readonly authSheet = inject(AuthSheetService);
  protected readonly onboarding = inject(OnboardingService);
  protected readonly restTimer = inject(RestTimerService);

  protected readonly install = inject(InstallService);
  /** Which build this device is actually running (see scripts/set-api-url.mjs). */
  protected readonly appVersion = environment.appVersion;

  protected readonly settingsIcon = SettingsIcon;
  protected readonly saving = signal(false);

  /**
   * Every section starts collapsed (owner request: the page is long on a phone). A link
   * with a fragment, like /settings#editing from "Turn it on in Settings", opens that
   * section so the switch it points at is right there.
   */
  // "This app" and "Account" start open (owner request); everything else starts folded.
  protected readonly openSections = signal<ReadonlySet<string>>(new Set(['app', 'account']));
  protected readonly chevronIcon = ChevronDown;

  protected isOpen(key: string): boolean {
    return this.openSections().has(key);
  }

  protected toggle(key: string): void {
    this.openSections.update((set) => {
      const next = new Set(set);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });
  }

  private readonly openFromFragment = inject(ActivatedRoute)
    .fragment.pipe(takeUntilDestroyed())
    .subscribe((fragment) => {
      if (fragment) {
        this.openSections.update((set) => new Set(set).add(fragment));
      }
    });

  /** Height for the BMI on Body. Follows the saved value until you change it here. */
  protected readonly savedHeight = computed(() => this.session.user()?.settings.heightCm ?? null);
  protected readonly heightDraft = linkedSignal(() => this.savedHeight() ?? 170);

  /** Daily steps target (owner request: changeable, like water). */
  protected readonly savedStepsTarget = computed(
    () => this.session.user()?.settings.stepsTarget ?? 8000,
  );
  protected readonly stepsTargetDraft = linkedSignal(() => this.savedStepsTarget());

  /**
   * Sex lives here, not on Body (owner request: it doesn't change). It picks the body-fat
   * formula and the healthy body-fat target. Stored with the Body goal, which is kept.
   */
  private readonly bodyApi = inject(BodyApi);
  protected readonly sex = signal<BodySex | null>(null);
  private readonly bodyGoal = signal<BodyGoal | null>(null);
  protected readonly sexOptions: readonly DfSelectOption[] = [
    { value: '', label: 'Not set' },
    { value: 'MALE', label: 'Male' },
    { value: 'FEMALE', label: 'Female' },
  ];
  /** Whether the Body profile has loaded: until then the goal it's saved with is unknown. */
  private readonly profileLoaded = signal(false);
  private readonly loadSex = effect(() => {
    if (this.session.isAuthenticated()) {
      untracked(() => void this.loadProfile());
    }
  });

  private async loadProfile(): Promise<boolean> {
    try {
      const p = await firstValueFrom(this.bodyApi.profile());
      this.sex.set(p.sex);
      this.bodyGoal.set(p.goal);
      this.profileLoaded.set(true);
      return true;
    } catch {
      return false;
    }
  }

  protected async saveSex(value: string): Promise<void> {
    const sex = (value || null) as BodySex | null;
    // Sex and the Body goal are saved together: never send a goal we haven't read, or a
    // slow or failed load would wipe it.
    if (!this.profileLoaded() && !(await this.loadProfile())) {
      this.toasts.show('Could not load your Body settings. Try again.', { tone: 'penalty' });
      return;
    }
    try {
      const p = await firstValueFrom(this.bodyApi.saveProfile(sex, this.bodyGoal()));
      this.sex.set(p.sex);
      this.bodyGoal.set(p.goal);
      this.toasts.show('Saved.');
    } catch {
      this.toasts.show('That did not save. Try again.', { tone: 'penalty' });
    }
  }

  protected readonly themeOptions: readonly DfSelectOption[] = [
    { value: 'SYSTEM', label: 'System' },
    { value: 'LIGHT', label: 'Light' },
    { value: 'DARK', label: 'Dark' },
  ];

  protected readonly motionOptions: readonly DfSelectOption[] = [
    { value: 'SYSTEM', label: 'System' },
    { value: 'FULL', label: 'Full' },
    { value: 'REDUCED', label: 'Reduced' },
  ];

  protected readonly unitOptions: readonly DfSelectOption[] = [
    { value: 'METRIC', label: 'Metric (kg, km)' },
    { value: 'IMPERIAL', label: 'Imperial (lb, mi)' },
  ];

  /**
   * The full IANA list is thousands of entries; a select of that size is unusable. The
   * browser's own zone is offered plus a short common set, and anything else can be set
   * through the API until a searchable picker exists.
   */
  protected readonly timeZoneOptions = computed<readonly DfSelectOption[]>(() => {
    const current = this.session.user()?.settings.timeZone ?? SessionStore.browserTimeZone();
    const common = [
      SessionStore.browserTimeZone(),
      'UTC',
      'Asia/Kolkata',
      'Europe/London',
      'Europe/Berlin',
      'America/New_York',
      'America/Los_Angeles',
      'Australia/Sydney',
    ];
    const unique = Array.from(new Set([current, ...common]));
    return unique.map((zone) => ({ value: zone, label: zone }));
  });

  protected readonly currentTimeZone = computed(
    () => this.session.user()?.settings.timeZone ?? SessionStore.browserTimeZone(),
  );

  protected readonly currentUnits = computed(
    () => this.session.user()?.settings.unitSystem ?? 'METRIC',
  );

  protected setTheme(value: string): void {
    this.theme.set(value as ThemeChoice);
    void this.persist({ theme: value });
  }

  protected setMotion(value: string): void {
    this.motion.set(value as MotionChoice);
  }

  protected setTimeZone(value: string): void {
    void this.persist({ timeZone: value });
  }

  protected setUnits(value: string): void {
    void this.persist({ unitSystem: value });
  }

  protected setEditing(enabled: boolean): void {
    void this.persist({ editingEnabled: enabled });
  }

  protected readonly features = FEATURES;

  /** On or off for one feature; the server refuses it unless editing is on. */
  protected setFeature(code: FeatureCode, on: boolean): void {
    const off = new Set(this.session.disabledFeatures());
    if (on) off.delete(code);
    else off.add(code);
    void this.persist({ disabledFeatures: [...off] });
  }

  protected saveHeight(): void {
    void this.persist({ heightCm: this.heightDraft() });
  }

  protected readonly savedBirthDate = computed(() => this.session.user()?.settings.birthDate ?? null);
  protected readonly birthDraft = linkedSignal(() => this.savedBirthDate() ?? '');
  /** At least 10 years old; the server checks too. */
  protected readonly maxBirthDate = `${new Date().getUTCFullYear() - 10}-12-31`;

  protected saveBirthDate(): void {
    void this.persist({ birthDate: this.birthDraft() });
  }

  protected clearBirthDate(): void {
    void this.persist({ clearBirthDate: true });
  }

  protected readonly coachVoiceOptions: readonly DfSelectOption[] = [
    { value: 'STANDARD', label: 'Standard' },
    { value: 'SERGEANT', label: 'Drill sergeant' },
    { value: 'ZEN', label: 'Zen monk' },
    { value: 'SARCASTIC', label: 'Sarcastic friend' },
  ];

  protected saveCoachVoice(voice: string): void {
    if (voice && voice !== this.session.user()?.settings.coachVoice) {
      void this.persist({ coachVoice: voice });
    }
  }

  protected saveStepsTarget(): void {
    void this.persist({ stepsTarget: Math.round(this.stepsTargetDraft()) });
  }

  protected setRestTimerDefault(seconds: number): void {
    this.restTimer.setDefault(seconds);
  }

  protected replayTour(): void {
    this.onboarding.replay();
  }

  protected async installApp(): Promise<void> {
    const outcome = await this.install.install();
    if (outcome === 'accepted') {
      this.toasts.show('Installed. Look for DailyForge on your home screen.');
    }
    // A dismissal needs no comment: they said no, and saying so back is nagging.
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  /**
   * Everything you've logged as one Excel file (owner request): a backup, and something
   * to share with a coach. Fetched with your sign-in, then saved through a temporary link.
   */
  protected async exportData(): Promise<void> {
    this.exporting.set(true);
    try {
      const file = await firstValueFrom(
        this.http.get(`${environment.apiBaseUrl}/export`, { responseType: 'blob' }),
      );
      const url = URL.createObjectURL(file);
      const link = document.createElement('a');
      link.href = url;
      link.download = `dailyforge-${new Date().toISOString().slice(0, 10)}.xlsx`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
    } catch {
      this.toasts.show('The export did not download. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.exporting.set(false);
    }
  }

  protected async signOut(): Promise<void> {
    await this.session.logout();
  }

  /** Server-side settings only. Anonymous visitors keep their local preferences. */
  private async persist(patch: Record<string, unknown>): Promise<void> {
    if (!this.session.isAuthenticated()) {
      return;
    }

    this.saving.set(true);
    try {
      const settings = await firstValueFrom(
        this.api.updateSettings(patch, this.session.user()?.settings.version),
      );
      const user = this.session.user();
      if (user) {
        this.session.patchUser({ ...user, settings });
      }
      this.toasts.show('Saved.');
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.saving.set(false);
    }
  }
}
