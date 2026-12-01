import {
  HttpErrorResponse,
  HttpEvent,
  HttpHandlerFn,
  HttpInterceptorFn,
  HttpRequest,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Observable, catchError, filter, from, switchMap, take, throwError } from 'rxjs';
import { BehaviorSubject } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ApiError, ApiErrorCode } from '../api/api.types';
import { AuthApi, SKIP_AUTH_REFRESH } from './auth.api';
import { AuthSheetService } from './auth-sheet.service';
import { SessionStore } from './session.store';
import { sessionEnded } from './session-ended';
import { TokenStorage } from './token-storage';

/**
 * One refresh at a time, shared by every request that hits a 401 while it runs.
 *
 * Module scope rather than a service field so the state is genuinely global: five
 * parallel requests expiring together must produce one refresh and four waiters, not
 * five refreshes that invalidate each other through token rotation.
 */
let refreshing = false;

/** What a finished refresh tells the requests that queued behind it — including failure. */
interface RefreshOutcome {
  token: string | null;
  error?: unknown;
}

const outcome = new BehaviorSubject<RefreshOutcome | null>(null);

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const storage = inject(TokenStorage);
  const api = inject(AuthApi);
  const sheet = inject(AuthSheetService);
  const session = inject(SessionStore);

  const isOurApi = request.url.startsWith(environment.apiBaseUrl);
  const skipRefresh = request.context.get(SKIP_AUTH_REFRESH);

  // Never send a token to the endpoints whose whole job is issuing one.
  //
  // The token was attached to every call to our API, /auth/login included. Once an
  // access token expired, Spring's resource server rejected it before the login handler
  // ever ran — so signing in again failed with the same 401 that caused the problem,
  // and the only escape was clearing site data. Locked out by the credential you were
  // trying to replace.
  // Every /auth/ endpoint is public. Logout sent an expired token, which the server
  // refused before revoking anything, so the refresh token lived on after signing out.
  const isAuthEndpoint = /\/auth\//.test(request.url);
  const authed =
    isOurApi && !isAuthEndpoint ? withToken(request, storage.read()?.accessToken) : request;

  return next(authed).pipe(
    catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse) || !isOurApi) {
        return throwError(() => error);
      }

      const code = errorCodeOf(error);

      // An expired access token is recoverable without involving the user at all.
      //
      // The test is "do we hold a session?", not "which code came back". It used to
      // exclude AUTH_REQUIRED, which the server returned for an expired token as well
      // as for an anonymous one — so the refresh never ran and every session ended
      // after fifteen minutes. The server now distinguishes the two, and this no longer
      // depends on it getting that right.
      if (error.status === 401 && !skipRefresh && !isAuthEndpoint && storage.read()) {
        return retryAfterRefresh(request, next, storage, api, sheet, session);
      }

      // No stored session and a write was refused: a genuinely anonymous visitor. This
      // is the moment the login sheet opens and the action is held for replay.
      if (error.status === 401 && code === 'AUTH_REQUIRED') {
        sheet.open('write');
      }

      return throwError(() => error);
    }),
  );
};

function retryAfterRefresh(
  request: HttpRequest<unknown>,
  next: HttpHandlerFn,
  storage: TokenStorage,
  api: AuthApi,
  sheet: AuthSheetService,
  session: SessionStore,
): Observable<HttpEvent<unknown>> {
  if (refreshing) {
    // Wait for the in-flight refresh, then go again with whatever it produced.
    //
    // `outcome` carries a failure as well as a token. Filtering for a non-null token
    // alone meant that when the lead refresh failed, it emitted nothing the waiters
    // would accept and they hung forever — no response, no error, just requests that
    // never settled and spinners that never stopped. A failed refresh has to reach the
    // waiters as a failure.
    return outcome.pipe(
      filter((state): state is RefreshOutcome => state !== null),
      take(1),
      switchMap((state) =>
        state.token
          ? next(withToken(request, state.token))
          : throwError(() => state.error ?? new Error('Session refresh failed')),
      ),
    );
  }

  const tokens = storage.read();
  if (!tokens) {
    return throwError(() => new Error('No session to refresh'));
  }

  refreshing = true;
  outcome.next(null);

  return from(
    (async () => {
      try {
        const response = await firstValue(api.refresh(tokens.refreshToken));
        storage.write({
          accessToken: response.accessToken,
          refreshToken: response.refreshToken,
        });
        outcome.next({ token: response.accessToken });
        return response.accessToken;
      } catch (error) {
        // Rotation means a refresh token works exactly once (see RefreshTokenService):
        // presenting an already-used one looks identical to theft, and the backend
        // responds by revoking the whole session. `refreshing` only dedupes concurrent
        // refreshes within this one tab — a second tab (or a request already in flight
        // across a reload) can still present the same now-stale token here. Before
        // treating that as a genuine expiry, check whether storage has since moved on:
        // if another attempt already won and rotated it, this failure is stale, not
        // real, and the session is actually still fine.
        let current = storage.read();
        if (
          error instanceof HttpErrorResponse &&
          error.status === 409 &&
          current?.refreshToken === tokens.refreshToken
        ) {
          // Another tab or the installed app won this refresh: give it a moment to store
          // the new tokens, then carry on with them.
          await new Promise((resolve) => setTimeout(resolve, 1000));
          current = storage.read();
        }
        if (current && current.refreshToken !== tokens.refreshToken) {
          outcome.next({ token: current.accessToken });
          return current.accessToken;
        }
        // Only the server saying "this session is over" ends it. A server that is asleep,
        // restarting, overloaded or out of reach says nothing about the session, and
        // signing out then logged people out while a friend was using the app (owner
        // report): keep the tokens, fail this request, and the next one tries again.
        if (!sessionEnded(error)) {
          outcome.next({ token: null, error });
          throw error;
        }
        // Through SessionStore, not storage directly: clearing only the tokens left the
        // store still holding the user, so the header kept showing their name and their
        // data while every request 401'd. "You are signed in" and "sign in again" on the
        // same screen is worse than either one alone.
        session.clear();
        sheet.open('expired');
        // Release the waiters with the failure rather than leaving them queued on a
        // refresh that is never coming.
        outcome.next({ token: null, error });
        throw error;
      } finally {
        refreshing = false;
      }
    })(),
  ).pipe(switchMap((token) => next(withToken(request, token))));
}

function withToken(request: HttpRequest<unknown>, token: string | undefined): HttpRequest<unknown> {
  return token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
}

function errorCodeOf(error: HttpErrorResponse): ApiErrorCode | null {
  const body = error.error as ApiError | null;
  return body && typeof body.code === 'string' ? body.code : null;
}

/** Local helper so this file does not depend on rxjs/firstValueFrom import ordering. */
function firstValue<T>(source: Observable<T>): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const subscription = source.subscribe({
      next: (value) => {
        resolve(value);
        subscription.unsubscribe();
      },
      error: reject,
    });
  });
}
