import { HttpErrorResponse } from '@angular/common/http';

import { PointsEnvelope } from './points.types';
import { PointsStore } from './points.store';
import { ToastService } from '../../shared/ui/df-toast/toast.service';
import { serverMessage } from '../http/server-message';

/** The server's own message for a refused action, or the fallback. */
export function errorMessage(error: unknown, fallback: string): string {
  const detail = error instanceof HttpErrorResponse ? (error.error as { detail?: unknown } | null)?.detail : null;
  return serverMessage(error) ?? (typeof detail === 'string' && detail ? detail : fallback);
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
