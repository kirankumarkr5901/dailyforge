import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { SwPush } from '@angular/service-worker';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../../environments/environment';
import { TokenStorage } from '../auth/token-storage';
import { RestPushSync } from './rest-push-sync';

/** Mirrors PushController.ConfigResponse. */
export interface PushConfig {
  /** False when the server has no VAPID keys: notifications are switched off there. */
  enabled: boolean;
  publicKey: string;
  /** "HH:mm:ss", or null when the daily reminder is off. */
  reminderTime: string | null;
  /** How many devices of this account are subscribed. */
  devices: number;
}

/**
 * Phone notifications through Web Push and Angular's service worker: subscribing this
 * device, the daily reminder time, and asking the server to push "Rest is over" so it
 * arrives even with the app in the background or closed.
 *
 * Only works in a production build (the service worker is off in development) and, on
 * iPhone, only once the app has been added to the Home Screen.
 */
@Injectable({ providedIn: 'root' })
export class PushService {
  private readonly http = inject(HttpClient);
  private readonly swPush = inject(SwPush, { optional: true });
  private readonly tokens = inject(TokenStorage);
  private readonly base = environment.apiBaseUrl;
  private readonly rest = new RestPushSync((seconds) => this.sendRest(seconds));

  /** Whether this device currently has a push subscription. */
  readonly subscribedHere = signal(false);

  constructor() {
    this.swPush?.subscription.subscribe((sub) => this.subscribedHere.set(sub !== null));
    // Locking the phone is the last moment this page is sure to run; opening it, the next one.
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', () => this.rest.nudge());
    }
  }

  /** False in development, in browsers without push, and on iPhone outside the installed app. */
  supported(): boolean {
    return !!this.swPush?.isEnabled && typeof window !== 'undefined' && 'Notification' in window;
  }

  config(): Promise<PushConfig> {
    return firstValueFrom(this.http.get<PushConfig>(`${this.base}/push/config`));
  }

  /** Asks the phone for permission and registers this device with the server. */
  async enableHere(publicKey: string): Promise<void> {
    if (!this.swPush) throw new Error('unsupported');
    const sub = await this.swPush.requestSubscription({ serverPublicKey: publicKey });
    const json = sub.toJSON();
    await firstValueFrom(
      this.http.post<void>(`${this.base}/push/subscriptions`, {
        endpoint: json.endpoint,
        keys: { p256dh: json.keys?.['p256dh'], auth: json.keys?.['auth'] },
      }),
    );
    this.subscribedHere.set(true);
  }

  async disableHere(): Promise<void> {
    const sub = this.swPush ? await firstValueFrom(this.swPush.subscription) : null;
    if (sub) {
      await firstValueFrom(
        this.http.delete<void>(`${this.base}/push/subscriptions`, {
          body: { endpoint: sub.endpoint },
        }),
      );
      await this.swPush!.unsubscribe();
    }
    this.subscribedHere.set(false);
  }

  /** "HH:mm" or null to turn the reminder off. */
  setReminder(time: string | null): Promise<PushConfig> {
    return firstValueFrom(this.http.put<PushConfig>(`${this.base}/push/reminder`, { time }));
  }

  sendTest(): Promise<{ delivered: number }> {
    return firstValueFrom(this.http.post<{ delivered: number }>(`${this.base}/push/test`, {}));
  }

  /** The rest ends at `endsAt` (epoch ms): the server rings then, even with this app frozen. */
  scheduleRest(endsAt: number): void {
    this.rest.set(endsAt);
  }

  cancelRest(): void {
    this.rest.set(null);
  }

  /** One try at telling the server. True when it's settled, including "this device has no push". */
  private async sendRest(seconds: number | null): Promise<boolean> {
    const device = await this.device();
    if (!device) return true;
    const url = `${this.base}/push/rest`;
    const body = seconds === null ? null : { seconds: Math.min(900, seconds), device };
    // keepalive lets the request finish after the phone is locked, which HttpClient can't ask for.
    const token = this.tokens.read()?.accessToken;
    if (token) {
      const response = await fetch(url, {
        method: body ? 'POST' : 'DELETE',
        keepalive: true,
        signal: AbortSignal.timeout(8_000),
        headers: { Authorization: `Bearer ${token}`, ...(body ? { 'Content-Type': 'application/json' } : {}) },
        body: body ? JSON.stringify(body) : undefined,
      });
      if (response.status !== 401) return response.ok;
    }
    // The session needs renewing first, which the normal client does by itself.
    await firstValueFrom(body ? this.http.post<void>(url, body) : this.http.delete<void>(url));
    return true;
  }

  /** This device's subscription, read fresh: just after opening, the signal may not be set yet. */
  private async device(): Promise<{ endpoint: string; keys: { p256dh: string; auth: string } } | null> {
    if (!this.supported()) return null;
    const registration = await navigator.serviceWorker.getRegistration();
    const json = (await registration?.pushManager.getSubscription())?.toJSON();
    const p256dh = json?.keys?.['p256dh'];
    const auth = json?.keys?.['auth'];
    return json?.endpoint && p256dh && auth ? { endpoint: json.endpoint, keys: { p256dh, auth } } : null;
  }
}
