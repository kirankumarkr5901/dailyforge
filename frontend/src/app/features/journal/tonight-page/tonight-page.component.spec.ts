import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { JournalApi, JournalTonight } from '../../../core/journal/journal.api';
import { PointsFeedback } from '../../../core/points/points-feedback';
import { TonightPageComponent } from './tonight-page.component';

const TONIGHT: JournalTonight = {
  date: '2026-12-13',
  page: 23,
  streak: 4,
  winsInJar: 41,
  day: ['Push day · Bench Press 85 kg', '5.2 km run'],
  questions: [
    { key: 'train', kind: 'TRAINING', tag: 'From your workout', title: 'Push day done, 18 sets. How did it feel?', why: 'w', options: ['Strong', 'Solid', 'Heavy', 'Rough'], hint: 'h' },
    { key: 'run', kind: 'RUN', tag: 'From your run', title: 'You ran 5.2 km. How did it feel?', why: 'w', options: ['Easy', 'Steady', 'Hard', 'Brutal'], hint: 'h' },
    { key: 'win', kind: 'WIN', tag: 'Your win', title: 'Pick tonight’s win.', why: 'w', options: ['Push day done', 'Something else'], hint: 'h' },
  ],
  wildcard: { key: 'wild', kind: 'WILD', tag: 'Wildcard', title: 'Today in one word?', why: 'w', options: ['Busy', 'Calm', 'Messy', 'Good'], hint: 'h' },
  entry: null,
};

describe('TonightPageComponent', () => {
  it('goes from a flame through the questions to a sealed page, with one wildcard', async () => {
    localStorage.removeItem('df.journal.wild');
    const seal = vi.fn(() =>
      of({
        entry: { date: '2026-12-13', note: 'Felt good tonight. Push day felt strong.', win: 'Push day done', grateful: '', earned: true, updatedAt: null, mood: 4, guided: true, sticker: 'Honest page' },
        points: { delta: 15, total: 100 },
        sticker: 'Honest page',
        page: 24,
        streak: 5,
        winsInJar: 42,
      }),
    );
    const setMood = vi.fn(() => of({}));
    TestBed.configureTestingModule({
      imports: [TonightPageComponent],
      providers: [
        { provide: JournalApi, useValue: { tonight: () => of(TONIGHT), setMood, seal } },
        { provide: PointsFeedback, useValue: { apply: vi.fn() } },
      ],
    });
    const fixture = TestBed.createComponent(TonightPageComponent);
    fixture.componentRef.setInput('date', '2026-12-13');
    fixture.componentRef.setInput('today', '2026-12-13');
    fixture.detectChanges();
    await fixture.whenStable();
    await Promise.resolve();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const click = (el: Element | null | undefined) => {
      (el as HTMLElement).click();
      fixture.detectChanges();
    };
    const button = (text: string) =>
      Array.from(root.querySelectorAll('button')).find((b) => b.textContent?.trim().startsWith(text));

    expect(root.textContent).toContain('Push day · Bench Press 85 kg · 5.2 km run');
    expect(button('Pick a flame')?.disabled).toBe(true);
    click(root.querySelectorAll('.tp__flame')[3]);
    expect(setMood).toHaveBeenCalledWith('2026-12-13', 4);
    click(button('3 quick questions'));

    expect(root.querySelector('.tp__q')?.textContent).toContain('Push day done');
    click(button('Strong'));
    click(button('Next'));
    // The dice swaps this question once; after that it's gone for the night.
    click(button('Roll a wildcard'));
    expect(root.querySelector('.tp__q')?.textContent).toContain('Today in one word?');
    expect(button('Roll a wildcard')).toBeUndefined();
    click(button('Calm'));
    click(button('Next'));
    expect(button('Roll a wildcard')).toBeUndefined(); // never on the win
    click(button('Push day done'));
    click(button('Seal the page'));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(seal).toHaveBeenCalledWith('2026-12-13', 4, [
      { key: 'train', answer: 'Strong', note: '' },
      { key: 'wild', answer: 'Calm', note: '' },
      { key: 'win', answer: 'Push day done', note: '' },
    ]);
    expect(root.textContent).toContain('Page 24 sealed');
    expect(root.textContent).toContain('Felt good tonight. Push day felt strong.');
    expect(root.textContent).toContain('Honest page');
  });
});
