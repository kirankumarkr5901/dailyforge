/**
 * Millilitres as litres with up to two decimals, without trailing zeros (owner request:
 * 1750 ml reads 1.75, not 1.8): 1750 → "1.75", 2500 → "2.5", 3000 → "3".
 */
export function litres(ml: number): string {
  return String(Math.round(ml / 10) / 100);
}
