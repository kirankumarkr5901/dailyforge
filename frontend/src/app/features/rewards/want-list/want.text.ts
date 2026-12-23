import { Want, WantList } from '../../../core/reward/reward.types';

export function rupees(n: number): string {
  return '₹' + n.toLocaleString('en-IN');
}

/** A typed price in whole rupees ("4,000", "₹4000", "4000.50"), or null when it isn't one. */
export function parsePrice(text: string): number | null {
  const clean = text.replace(/[₹,\s]/g, '');
  if (!/^\d+(\.\d+)?$/.test(clean)) return null;
  const n = Math.round(Number(clean));
  return n >= 1 && n <= 10_000_000 ? n : null;
}

/** The folded line: "1 to decide · 2 waiting · ₹12,400 not spent". */
export function wantSummary(list: WantList): string {
  const ready = list.waiting.filter((w) => w.ready).length;
  const waiting = list.waiting.length - ready;
  const parts = [
    ready ? `${ready} to decide` : '',
    waiting ? `${waiting} waiting` : '',
    list.notSpent ? `${rupees(list.notSpent)} not spent` : '',
  ].filter(Boolean);
  return parts.length ? parts.join(' · ') : 'Wait before you buy';
}

/** Buying before the wait is over costs what earning it would have. */
export function boughtLabel(want: Want): string {
  return want.ready ? 'Bought it' : `Bought it (−${want.points} pts)`;
}

export function boughtToast(name: string, charged: number): string {
  return charged > 0 ? `${name} bought early. −${charged} pts.` : `${name} marked as bought.`;
}

export function wantStatus(want: Want): string {
  switch (want.status) {
    case 'DROPPED':
      return 'Not spent';
    case 'BOUGHT':
      return want.charged ? `Bought early, −${want.charged} pts` : 'Bought';
    case 'EARNING':
      return 'Moved to rewards';
    default:
      return want.ready ? 'Do you still want it?' : `${want.daysLeft} ${want.daysLeft === 1 ? 'day' : 'days'} to go`;
  }
}
