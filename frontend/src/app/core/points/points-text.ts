/** "+12 pts", "-5 pts", "0 pts". */
export function signedPoints(delta: number): string {
  return `${delta > 0 ? '+' : ''}${delta} pts`;
}
