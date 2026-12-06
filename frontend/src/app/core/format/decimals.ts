/**
 * Two decimals everywhere (owner request). Numbers are kept and shown to two decimals,
 * without trailing zeros: 1.75 stays 1.75, 2.5 stays 2.5, 3 stays 3.
 */
export function round2(n: number): number {
  // toPrecision first, so float noise like 1.255 * 100 = 125.49999999999999 rounds up
  // as written (1.26), not down. + 0 turns -0 into 0.
  return Math.round(Number((n * 100).toPrecision(12))) / 100 + 0;
}

/** Up to two decimals, no trailing zeros: 72.456 → "72.46", 72.4 → "72.4", 72 → "72". */
export function fmt2(n: number): string {
  return String(round2(n));
}
