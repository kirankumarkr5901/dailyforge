import { ShareStat } from '../../core/fun/fun.types';

/** Phone-story size. */
const WIDTH = 1080;
const HEIGHT = 1920;
const MARGIN = 96;

/** Splits text into at most `maxLines` lines that fit, ending in "…" when some is left over. */
export function wrapText(text: string, maxWidth: number, maxLines: number, measure: (s: string) => number): string[] {
  const lines: string[] = [];
  let line = '';
  for (const word of text.split(' ')) {
    const next = line ? `${line} ${word}` : word;
    if (!line || measure(next) <= maxWidth) {
      line = next;
    } else {
      lines.push(line);
      line = word;
    }
  }
  lines.push(line);
  if (lines.length <= maxLines) return lines;
  const kept = lines.slice(0, maxLines);
  let last = kept[maxLines - 1];
  while (last && measure(`${last}…`) > maxWidth) last = last.slice(0, -1);
  kept[maxLines - 1] = `${last.trimEnd()}…`;
  return kept;
}

/** Draws the year's numbers as a picture: only the title and the stats given, nothing else. */
export async function sharePicture(title: string, stats: readonly ShareStat[]): Promise<Blob> {
  const canvas = document.createElement('canvas');
  canvas.width = WIDTH;
  canvas.height = HEIGHT;
  const ctx = canvas.getContext('2d')!;
  const style = getComputedStyle(document.documentElement);
  const display = style.getPropertyValue('--font-display').trim() || 'sans-serif';
  const body = style.getPropertyValue('--font-body').trim() || 'sans-serif';
  await document.fonts?.ready;

  const fill = ctx.createLinearGradient(0, 0, WIDTH, HEIGHT);
  fill.addColorStop(0, '#b32d12');
  fill.addColorStop(1, '#2a0b04');
  ctx.fillStyle = fill;
  ctx.fillRect(0, 0, WIDTH, HEIGHT);

  ctx.fillStyle = '#fff8f0';
  ctx.textBaseline = 'top';
  ctx.font = `800 104px ${display}`;
  let y = 140;
  for (const line of wrapText(title, WIDTH - 2 * MARGIN, 2, (s) => ctx.measureText(s).width)) {
    ctx.fillText(line, MARGIN, y);
    y += 116;
  }
  y += 50;
  const row = Math.min(210, (HEIGHT - y - 170) / Math.max(1, stats.length));
  for (const stat of stats) {
    ctx.globalAlpha = 0.8;
    ctx.font = `600 34px ${body}`;
    ctx.fillText(stat.label.toUpperCase(), MARGIN, y);
    ctx.globalAlpha = 1;
    ctx.font = `800 ${stat.value.length > 22 ? 48 : 64}px ${display}`;
    ctx.fillText(wrapText(stat.value, WIDTH - 2 * MARGIN, 1, (s) => ctx.measureText(s).width)[0], MARGIN, y + 48);
    y += row;
  }
  ctx.globalAlpha = 0.8;
  ctx.font = `700 40px ${display}`;
  ctx.fillText('DailyForge', MARGIN, HEIGHT - 120);
  ctx.globalAlpha = 1;
  return new Promise((resolve, reject) =>
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error('no picture'))), 'image/png'),
  );
}

/** Opens the phone's share sheet, or saves the picture where there is none. */
export async function shareOrSave(blob: Blob, name: string, title: string): Promise<'shared' | 'saved' | 'cancelled'> {
  const file = new File([blob], name, { type: 'image/png' });
  if (navigator.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ files: [file], title });
      return 'shared';
    } catch (e) {
      if ((e as DOMException).name === 'AbortError') return 'cancelled';
    }
  }
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
  return 'saved';
}
