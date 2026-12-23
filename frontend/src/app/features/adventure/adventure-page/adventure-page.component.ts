import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Mountain } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { AdventureOverview } from '../../../core/adventure/adventure.types';
import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { BountiesSectionComponent } from '../bounties-section/bounties-section.component';
import { BucketSectionComponent } from '../bucket-section/bucket-section.component';
import { CampaignSectionComponent } from '../campaign-section/campaign-section.component';
import { ComebackCardComponent } from '../comeback-card/comeback-card.component';
import { DareCardComponent } from '../dare-card/dare-card.component';
import { EventsSectionComponent } from '../events-section/events-section.component';
import { GauntletCardComponent } from '../gauntlet/gauntlet-card.component';
import { PlannerSectionComponent } from '../planner-section/planner-section.component';

/**
 * Adventure (fun ideas 11-15 and 18, owner decision 2026-12-12: one page for all of it).
 * Loads everything in one read; whatever was reached since the last look (a base camp, a
 * chapter, an event) is paid by that read and announced here.
 */
@Component({
  selector: 'df-adventure-page',
  imports: [
    BountiesSectionComponent,
    ComebackCardComponent,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfSkeletonComponent,
    BucketSectionComponent,
    CampaignSectionComponent,
    DareCardComponent,
    EventsSectionComponent,
    GauntletCardComponent,
    PlannerSectionComponent,
  ],
  template: `
    <header class="adventure__header">
      <h1 class="adventure__title">Adventure</h1>
      <p class="adventure__subtitle">Real-world goals, a story to play through, and a dare for the weekend.</p>
    </header>

    @if (!session.isResolved() || (session.isAuthenticated() && !data() && !failed())) {
      <df-card>
        <df-skeleton height="5rem" />
        <df-skeleton height="8rem" />
      </df-card>
    } @else if (!session.isAuthenticated()) {
      <df-empty-state [icon]="icon" title="You are browsing as a guest" body="Sign in to plan adventures, follow the Forge Road and take on weekend dares.">
        <button dfButton type="button" variant="primary" (click)="authSheet.open('manual')">Sign in</button>
      </df-empty-state>
    } @else if (data(); as d) {
      @if (d.comeback; as q) {
        <df-comeback-card [quest]="q" />
      }
      <div class="adventure__grid">
        <div class="adventure__col">
          <df-gauntlet-card />
          <df-dare-card [dare]="d.dare" [own]="d.ownDares" (changed)="load()" />
          <df-bounties-section [week]="d.bounties" (changed)="load()" />
          <df-planner-section [adventures]="d.adventures" [today]="d.today" (changed)="load()" />
        </div>
        <div class="adventure__col">
          <df-campaign-section [status]="d.campaign" (changed)="load()" />
          <df-events-section [status]="d.events" />
          <df-bucket-section [items]="d.bucket" [today]="d.today" (changed)="load()" />
        </div>
      </div>
    } @else {
      <df-empty-state [icon]="icon" title="Couldn't load your adventures" body="Check your connection and try again.">
        <button dfButton type="button" variant="primary" (click)="load()">Try again</button>
      </df-empty-state>
    }
  `,
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--space-4); }
    .adventure__header { display: grid; gap: var(--space-1); }
    .adventure__title { margin: 0; }
    .adventure__subtitle { margin: 0; color: var(--ink-muted); }
    .adventure__grid, .adventure__col { display: flex; flex-direction: column; gap: var(--space-5); }
    @media (min-width: 1024px) {
      .adventure__grid { display: grid; grid-template-columns: 1fr 1fr; align-items: start; }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdventurePageComponent {
  private readonly api = inject(AdventureApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);

  protected readonly icon = Mountain;
  protected readonly data = signal<AdventureOverview | null>(null);
  protected readonly failed = signal(false);

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) {
        void this.load();
      }
    });
  }

  protected async load(): Promise<void> {
    try {
      const response = await firstValueFrom(this.api.overview());
      this.failed.set(false);
      this.data.set(response.overview);
      if (response.points && response.points.delta !== 0) {
        this.points.applyEnvelope(response.points);
        this.toasts.show(`Adventure progress: +${response.points.delta} pts`, { tone: 'earned' });
      }
    } catch {
      this.failed.set(true);
    }
  }
}
