import { HttpErrorResponse } from '@angular/common/http';

import { PointsEnvelope } from '../../core/points/points.types';
import { PointsStore } from '../../core/points/points.store';
import { ToastService } from '../../shared/ui/df-toast/toast.service';

/** The server's own message for a refused action, or the fallback. */
export function errorMessage(error: unknown, fallback: string): string {
  const body = error instanceof HttpErrorResponse ? error.error : (error as { error?: unknown })?.error;
  const message = (body as { message?: string; detail?: string } | undefined)?.message
    ?? (body as { detail?: string } | undefined)?.detail;
  return typeof message === 'string' && message ? message : fallback;
}

/**
 * Runs one adventure action: applies any points it returns, says what happened, and
 * shows the server's reason when it is refused. Resolves true on success.
 */
export async function runAction(
  toasts: ToastService,
  points: PointsStore,
  work: () => Promise<unknown>,
  done: string | null,
  failed: string,
): Promise<boolean> {
  try {
    const result = (await work()) as { points?: PointsEnvelope | null } | null | undefined;
    const envelope = result?.points;
    if (envelope) {
      points.applyEnvelope(envelope);
    }
    if (done) {
      const earned = envelope && envelope.delta > 0 ? ` +${envelope.delta} pts` : '';
      toasts.show(done + earned, { tone: earned ? 'earned' : 'neutral' });
    }
    return true;
  } catch (error) {
    toasts.show(errorMessage(error, failed), { tone: 'penalty' });
    return false;
  }
}
