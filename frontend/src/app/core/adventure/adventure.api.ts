import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import {
  Adventure,
  AdventureHomeCard,
  AdventureKind,
  BucketItem,
  CampaignStatus,
  Dare,
  EnvelopeResponse,
  MysteryCard,
  OverviewResponse,
  OwnDare,
} from './adventure.types';

/** The Adventure page: planner, bucket list, dare, expeditions, campaign, events, mystery finisher. */
@Injectable({ providedIn: 'root' })
export class AdventureApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/adventure`;

  overview(): Observable<OverviewResponse> {
    return this.http.get<OverviewResponse>(this.base);
  }

  home(): Observable<AdventureHomeCard> {
    return this.http.get<AdventureHomeCard>(`${this.base}/home`);
  }

  addAdventure(name: string, kind: AdventureKind, onDate: LogicalDate): Observable<Adventure> {
    return this.http.post<Adventure>(`${this.base}/adventures`, { name, kind, onDate });
  }

  deleteAdventure(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/adventures/${id}`);
  }

  addBucket(title: string): Observable<BucketItem> {
    return this.http.post<BucketItem>(`${this.base}/bucket`, { title });
  }

  completeBucket(id: string, doneOn: LogicalDate, photoId: string | null, note: string): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/bucket/${id}/done`, { doneOn, photoId, note });
  }

  reopenBucket(id: string): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/bucket/${id}/reopen`, {});
  }

  deleteBucket(id: string): Observable<EnvelopeResponse> {
    return this.http.delete<EnvelopeResponse>(`${this.base}/bucket/${id}`);
  }

  acceptDare(): Observable<Dare> {
    return this.http.post<Dare>(`${this.base}/dare/accept`, {});
  }

  passDare(): Observable<Dare> {
    return this.http.post<Dare>(`${this.base}/dare/pass`, {});
  }

  dareDone(): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/dare/done`, {});
  }

  addDare(text: string): Observable<OwnDare> {
    return this.http.post<OwnDare>(`${this.base}/dares`, { text });
  }

  deleteDare(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/dares/${id}`);
  }

  startExpedition(key: string): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/expedition`, { key });
  }

  abandonExpedition(): Observable<void> {
    return this.http.delete<void>(`${this.base}/expedition`);
  }

  logClimb(on: LogicalDate, metres: number, note: string): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/climbs`, { on, metres, note });
  }

  deleteClimb(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/climbs/${id}`);
  }

  nextSeason(): Observable<CampaignStatus> {
    return this.http.post<CampaignStatus>(`${this.base}/campaign/next-season`, {});
  }

  mystery(): Observable<MysteryCard> {
    return this.http.get<MysteryCard>(`${this.base}/mystery`);
  }

  openMystery(): Observable<MysteryCard> {
    return this.http.post<MysteryCard>(`${this.base}/mystery/open`, {});
  }

  mysteryDone(): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/mystery/done`, {});
  }
}
