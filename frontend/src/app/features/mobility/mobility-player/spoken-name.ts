/** "Pigeon · L" is read out as "Pigeon, left side". */
export function spokenName(name: string): string {
  return name
    .replace(/ · L$/, ', left side')
    .replace(/ · R$/, ', right side')
    .replace(/ · /g, ', ')
    .replace(/ \/ /g, ' or ')
    .replace(/&/g, 'and');
}
