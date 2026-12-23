import { describe, expect, it } from 'vitest';

import { Want } from '../../../core/reward/reward.types';
import { boughtLabel, boughtToast, parsePrice, rupees, wantStatus, wantSummary } from './want.text';

const want = (over: Partial<Want>): Want => ({
  id: '1', name: 'Shoes', price: 4000, addedOn: '2026-12-23', askOn: '2027-01-06', daysLeft: 14, ready: false,
  status: 'WAITING', decidedOn: null, points: 400, charged: 0, ...over,
});

describe('want list wording', () => {
  it('names the price of buying early, before and after', () => {
    expect(boughtLabel(want({}))).toBe('Bought it (−400 pts)');
    expect(boughtLabel(want({ ready: true }))).toBe('Bought it');
    expect(boughtToast('Shoes', 150)).toBe('Shoes bought early. −150 pts.');
    expect(boughtToast('Shoes', 0)).toBe('Shoes marked as bought.');
    expect(wantStatus(want({ status: 'BOUGHT', charged: 150 }))).toBe('Bought early, −150 pts');
  });

  it('writes rupees the Indian way', () => {
    expect(rupees(124000)).toBe('₹1,24,000');
  });

  it('reads a typed price and refuses anything else', () => {
    expect(parsePrice('₹4,000')).toBe(4000);
    expect(parsePrice(' 499.50 ')).toBe(500);
    for (const bad of ['', 'abc', '0', '-5', '1e5', '10000001']) expect(parsePrice(bad)).toBeNull();
  });

  it('puts what needs an answer first in the folded line', () => {
    expect(wantSummary({ waiting: [], decided: [], notSpent: 0 })).toBe('Wait before you buy');
    expect(wantSummary({ waiting: [want({ ready: true, daysLeft: 0 }), want({})], decided: [], notSpent: 12400 })).toBe(
      '1 to decide · 1 waiting · ₹12,400 not spent',
    );
  });

  it('says where an item stands', () => {
    expect(wantStatus(want({ daysLeft: 1 }))).toBe('1 day to go');
    expect(wantStatus(want({ ready: true, daysLeft: 0 }))).toBe('Do you still want it?');
    expect(wantStatus(want({ status: 'EARNING' }))).toBe('Moved to rewards');
  });
});
