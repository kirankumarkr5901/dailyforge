import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Lock, LucideAngularModule } from 'lucide-angular';

import { CardSet, MilestoneApi } from '../../../core/milestone/milestone.api';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/**
 * The card collection (points idea 21): benchmark targets, distance milestones, PRs and
 * habit streaks unlock cards; a full set earns a title. Everything is worked out on the
 * server from data that already exists.
 */
@Component({
  selector: 'df-collection-section',
  imports: [LucideAngularModule, DfCardComponent],
  templateUrl: './collection-section.component.html',
  styleUrl: './collection-section.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CollectionSectionComponent {
  private readonly api = inject(MilestoneApi);

  protected readonly lockIcon = Lock;
  protected readonly sets = signal<CardSet[]>([]);
  protected readonly titles = computed(() => this.sets().filter((s) => s.complete).map((s) => s.title));

  constructor() {
    void firstValueFrom(this.api.collection()).then(
      (sets) => this.sets.set(sets),
      () => this.sets.set([]),
    );
  }

  protected unlockedCount(set: CardSet): number {
    return set.cards.filter((c) => c.unlocked).length;
  }

  protected date(on: string | null): string {
    return on ? formatLong(on) : '';
  }
}
