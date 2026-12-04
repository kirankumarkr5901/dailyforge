import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SessionStore } from '../../../core/auth/session.store';
import { NutritionHistoryComponent } from './nutrition-history.component';

function days(n: number, today: string) {
  const end = Date.parse(today);
  return Array.from({ length: n }, (_, i) => {
    const d = new Date(end - (n - 1 - i) * 86_400_000).toISOString().slice(0, 10);
    const logged = i >= n - 3;
    return {
      start: d,
      end: d,
      value: logged ? 400 + i : null,
      target: logged ? 2000 : null,
      daysLogged: logged ? 1 : 0,
      days: 1,
      dailyTarget: 2000,
    };
  });
}

describe('NutritionHistoryComponent', () => {
  it('draws a bar for every logged day and a target line', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: SessionStore, useValue: { isAuthenticated: signal(true) } },
      ],
    });
    const fixture = TestBed.createComponent(NutritionHistoryComponent);
    fixture.detectChanges();
    (fixture.componentInstance as unknown as { open: { set(v: boolean): void } }).open.set(true);
    fixture.detectChanges();
    await fixture.whenStable();

    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne((r) => r.url.endsWith('/nutrition/history'))
      .flush({
        metric: 'CALORIES',
        period: 'DAY',
        unit: 'kcal',
        targetIsLimit: true,
        points: days(90, '2026-12-04'),
      });
    await fixture.whenStable();
    fixture.detectChanges();

    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelectorAll('rect.hist__bar').length).toBe(3);
    const bar = el.querySelector('rect.hist__bar')!;
    expect(Number(bar.getAttribute('height'))).toBeGreaterThan(0);
    expect(el.querySelector('path.hist__target')!.getAttribute('d')).toContain('M');
    // Created as real SVG, or a browser draws nothing.
    expect(bar.namespaceURI).toBe('http://www.w3.org/2000/svg');
    expect(el.querySelector('line.hist__grid')!.namespaceURI).toBe('http://www.w3.org/2000/svg');
  });
});
