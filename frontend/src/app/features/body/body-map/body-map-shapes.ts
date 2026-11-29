/**
 * The body map's drawing: one half of the body (the viewer's left), front and back, in a
 * 200 × 410 box; the other half is its mirror image. Each shape is a muscle (one of the
 * ten main muscles, tappable), `x` for a muscle with no weekly target (forearms, shins),
 * or `null` for tendon and skin. `a` is the fibre angle in degrees (90 = vertical).
 */
export interface BodyShape {
  readonly m: MainMuscle | 'x' | null;
  readonly d: string;
  readonly a?: number;
}

export type MainMuscle =
  | 'chest'
  | 'back'
  | 'shoulders'
  | 'biceps'
  | 'triceps'
  | 'quads'
  | 'hamstrings'
  | 'glutes'
  | 'calves'
  | 'core';

export const MAIN_MUSCLES: readonly MainMuscle[] = [
  'chest',
  'back',
  'shoulders',
  'biceps',
  'triceps',
  'core',
  'quads',
  'hamstrings',
  'glutes',
  'calves',
];

/** The silhouette under the muscles; its colour shows through the gaps as tendon. */
export const BODY_OUTLINE =
  'M100 50 L90 52 Q78 60 66 63 Q51 66 48 82 L46 108 L50 150 L44 196 L58 200 L64 150 L68 112 L70 152 Q73 176 74 192 Q66 226 68 264 Q71 290 78 300 Q70 326 74 352 L78 372 L72 394 Q84 402 94 396 L92 370 Q98 340 96 300 Q99 262 99 222 L100 200 Z';

const FOREARM = 'M49 151 Q43 168 43 184 Q45 195 49 199 L55 199 Q59 180 61 162 Q60 152 57 150 Z';
const UPPER_ARM = 'M55 107 Q49 120 49 134 Q51 145 57 148 Q63 138 65 122 Q64 111 59 105 Z';

export const FRONT: readonly BodyShape[] = [
  { m: 'back', a: 30, d: 'M90 54 Q80 60 70 63 L92 66 Z' },
  { m: null, d: 'M92 51 L99 70 L96 71 L89 55 Z' },
  { m: 'shoulders', a: 70, d: 'M69 64 Q55 66 51 82 Q50 96 55 104 Q62 92 69 84 Q75 74 79 68 Z' },
  {
    m: 'chest',
    a: 15,
    d: 'M81 68 Q90 66 99 69 L99 104 Q86 108 75 102 Q68 97 64 92 Q70 79 81 68 Z',
  },
  { m: 'biceps', a: 85, d: UPPER_ARM },
  { m: 'x', a: 80, d: FOREARM },
  { m: 'core', a: 60, d: 'M72 106 Q70 126 74 146 Q78 160 84 168 L86 112 Q80 108 72 106 Z' },
  { m: 'core', a: 90, d: 'M88 108 L98.5 108 L98.5 121 L87.5 122 Q87 114 88 108 Z' },
  { m: 'core', a: 90, d: 'M87.5 124 L98.5 123.5 L98.5 138 L87.5 138.5 Z' },
  { m: 'core', a: 90, d: 'M87.5 140.5 L98.5 140 L98.5 155 L88 156 Z' },
  { m: 'core', a: 90, d: 'M88 158 L98.5 157 L98.5 186 Q93 178 88 158 Z' },
  { m: 'quads', a: 95, d: 'M78 194 Q68 226 70 262 Q73 280 81 287 Q79 250 82 210 Z' },
  { m: 'quads', a: 92, d: 'M85 200 Q80 232 83 264 Q86 280 91 285 Q96 252 94 214 Q90 204 85 200 Z' },
  { m: 'quads', a: 100, d: 'M95 252 Q98 270 96 291 Q90 293 87 284 Q93 268 95 252 Z' },
  { m: 'quads', a: 100, d: 'M96 204 L99 206 L98.5 242 Q95 232 95 216 Z' },
  { m: 'calves', a: 95, d: 'M78 306 Q72 330 76 354 Q80 362 83 360 Q83 334 84 310 Z' },
  { m: 'x', a: 92, d: 'M86 306 Q91 334 88 362 L84.5 362 Q86 334 86 306 Z' },
];

export const BACK: readonly BodyShape[] = [
  { m: 'back', a: 25, d: 'M99.5 53 L91 54 Q80 62 68 65 Q83 80 89 102 Q94 120 99.5 134 Z' },
  { m: 'shoulders', a: 70, d: 'M67 66 Q54 68 51 84 Q50 97 55 104 Q63 90 71 80 Q71 72 67 66 Z' },
  { m: 'back', a: 40, d: 'M73 81 Q67 90 67 100 Q75 104 86 100 Q84 88 79 80 Z' },
  {
    m: 'back',
    a: 65,
    d: 'M67 104 Q67 128 74 150 Q82 166 91 170 L97 168 Q95 140 91 121 Q88 108 86 103 Q76 107 67 104 Z',
  },
  { m: 'triceps', a: 90, d: UPPER_ARM },
  { m: 'x', a: 80, d: FOREARM },
  { m: 'glutes', a: 30, d: 'M78 172 Q72 180 74 192 L84 182 Q85 176 78 172 Z' },
  { m: 'glutes', a: 25, d: 'M99 183 Q86 179 78 187 Q72 200 76 214 Q86 224 99 222 Z' },
  { m: 'hamstrings', a: 95, d: 'M76 220 Q70 250 76 280 Q80 290 85 290 Q84 256 84 226 Z' },
  { m: 'hamstrings', a: 88, d: 'M86 226 Q88 256 88 288 Q94 286 96 276 Q98 250 96 224 Z' },
  { m: 'calves', a: 95, d: 'M77 298 Q70 318 74 338 Q80 344 85.5 340 L85.5 300 Z' },
  { m: 'calves', a: 88, d: 'M88 300 L88 340 Q94 344 97 334 Q99 314 94 300 Z' },
  { m: 'x', a: 92, d: 'M78 342 Q80 360 84 368 L91 368 Q95 356 96 337 Q89 346 78 342 Z' },
];

/** Mirrors a shape onto the other half of the body. */
export const MIRROR = 'matrix(-1 0 0 1 200 0)';
