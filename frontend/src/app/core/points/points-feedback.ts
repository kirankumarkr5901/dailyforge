import { Injectable, inject } from '@angular/core';

import { ToastService } from '../../shared/ui/df-toast/toast.service';
import { PointsStore } from './points.store';
import { PointsEnvelope } from './points.types';
import { signedPoints } from './points-text';

/**
 * What most actions do with the points they return: move the header total, and say
 * "+12 pts" (or "-5 pts") when anything changed.
 */
@Injectable({ providedIn: 'root' })
export class PointsFeedback {
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);

  apply(envelope: PointsEnvelope): void {
    this.points.applyEnvelope(envelope);
    const delta = envelope.delta;
    if (delta !== 0) {
      this.toasts.show(signedPoints(delta), { tone: delta > 0 ? 'earned' : 'penalty', heatStep: 1 });
    }
  }
}
