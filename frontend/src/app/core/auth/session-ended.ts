import { HttpErrorResponse } from '@angular/common/http';

/**
 * Whether the server refused the session itself: ended or revoked (401), account
 * disabled (403) or gone (404). Anything else (no connection, a sleeping or restarting
 * server, a 5xx, a rate limit) says nothing about the session, so it is kept.
 */
export function sessionEnded(error: unknown): boolean {
  return (
    error instanceof HttpErrorResponse &&
    (error.status === 401 || error.status === 403 || error.status === 404)
  );
}
