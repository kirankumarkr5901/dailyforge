import { HttpErrorResponse } from '@angular/common/http';

/** What most forms say when a save fails for a reason the server didn't explain. */
export const SAVE_FAILED = 'That did not save. Check your connection and try again.';

/**
 * The server's own message for a refused request ("That looks out of range."), or null
 * when there isn't one (no connection, a crash, an empty body).
 */
export function serverMessage(error: unknown): string | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  const message = (error.error as { message?: unknown } | null)?.message;
  return typeof message === 'string' && message ? message : null;
}

/** The server's own message, or the fallback (by default the "did not save" line). */
export function errorMessage(error: unknown, fallback: string = SAVE_FAILED): string {
  return serverMessage(error) ?? fallback;
}
