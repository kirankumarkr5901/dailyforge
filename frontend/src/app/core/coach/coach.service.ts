import { Injectable, computed, inject } from '@angular/core';

import { SessionStore } from '../auth/session.store';
import { CoachMoment, coachLine } from './coach-lines';

/** The signed-in user's coach voice, for the toasts that change with it. */
@Injectable({ providedIn: 'root' })
export class CoachService {
  private readonly session = inject(SessionStore);
  readonly voice = computed(() => this.session.user()?.settings.coachVoice ?? 'STANDARD');

  line(moment: CoachMoment, n = 0): string {
    return coachLine(this.voice(), moment, n);
  }
}
