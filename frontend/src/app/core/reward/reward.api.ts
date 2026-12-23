import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ifMatch } from '../sync/if-match';
import {
  CreateRewardPayload,
  MysteryResponse,
  Redemption,
  RedeemResponse,
  RefundResponse,
  Reward,
  SavingsResponse,
  WantChoice,
  WantList,
} from './reward.types';

@Injectable({ providedIn: 'root' })
export class RewardApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  list(): Observable<Reward[]> {
    return this.http.get<Reward[]>(`${this.base}/rewards`);
  }

  create(payload: CreateRewardPayload): Observable<Reward> {
    return this.http.post<Reward>(`${this.base}/rewards`, payload);
  }

  /** A full replace, same body as create — past redemptions keep what they were charged. */
  update(id: string, payload: CreateRewardPayload, version?: number): Observable<Reward> {
    return this.http.put<Reward>(`${this.base}/rewards/${id}`, payload, ifMatch(version));
  }

  archive(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/rewards/${id}`);
  }

  redeem(id: string): Observable<RedeemResponse> {
    return this.http.post<RedeemResponse>(`${this.base}/rewards/${id}/redeem`, {});
  }

  redemptions(): Observable<Redemption[]> {
    return this.http.get<Redemption[]>(`${this.base}/reward-redemptions`);
  }

  refund(redemptionId: string): Observable<RefundResponse> {
    return this.http.delete<RefundResponse>(`${this.base}/reward-redemptions/${redemptionId}`);
  }

  /** Puts points aside toward a reward (points idea 4). */
  save(id: string, amount: number): Observable<SavingsResponse> {
    return this.http.post<SavingsResponse>(`${this.base}/rewards/${id}/savings`, { amount });
  }

  /** Takes all of a reward's savings back to the balance. */
  withdraw(id: string): Observable<SavingsResponse> {
    return this.http.delete<SavingsResponse>(`${this.base}/rewards/${id}/savings`);
  }

  mysteryPrice(): Observable<{ price: number }> {
    return this.http.get<{ price: number }>(`${this.base}/rewards/mystery`);
  }

  /** The mystery box (points idea 7): a random reward from the list. */
  openMystery(): Observable<MysteryResponse> {
    return this.http.post<MysteryResponse>(`${this.base}/rewards/mystery`, {});
  }

  /** The want list. Every call answers with the whole list. */
  wants(): Observable<WantList> {
    return this.http.get<WantList>(`${this.base}/wants`);
  }

  addWant(name: string, price: number): Observable<WantList> {
    return this.http.post<WantList>(`${this.base}/wants`, { name, price });
  }

  decideWant(id: string, choice: WantChoice, points?: number): Observable<WantList> {
    return this.http.post<WantList>(`${this.base}/wants/${id}/decision`, { choice, points });
  }

  reopenWant(id: string): Observable<WantList> {
    return this.http.post<WantList>(`${this.base}/wants/${id}/reopen`, {});
  }

  deleteWant(id: string): Observable<WantList> {
    return this.http.delete<WantList>(`${this.base}/wants/${id}`);
  }
}
