/**
 * The body map's figure (owner request: drawn like their 5-day plan's map): a simple front
 * and back figure in a 200 × 410 box each, every tracked muscle a shape. A shape is an
 * ellipse `[cx, cy, rx, ry, rotation]` or a path; `m` mirrors it onto the other side.
 */
export interface Shape {
  readonly e?: readonly [number, number, number, number, number];
  readonly d?: string;
  readonly m?: boolean;
}

const E = (cx: number, cy: number, rx: number, ry: number, rot = 0, m = false): Shape => ({
  e: [cx, cy, rx, ry, rot],
  m,
});

/** The silhouette under the muscles. */
export const BASE: readonly Shape[] = [
  E(100, 30, 17, 21),
  { d: 'M92 46h16v18H92z' },
  {
    d: 'M68 66Q100 58 132 66L135 84Q132 120 126 150Q123 172 128 192H72Q77 172 74 150Q68 120 65 84Z',
  },
  E(60, 112, 11, 34, 8, true),
  E(52, 170, 9, 30, 6, true),
  E(47, 208, 7, 10, 0, true),
  E(84, 240, 15, 52, 0, true),
  E(83, 292, 10, 9, 0, true),
  E(82, 330, 11, 40, -2, true),
  E(81, 378, 12, 6, 0, true),
];

export const FRONT: readonly (readonly [string, Shape])[] = [
  ['upper_traps', { d: 'M93 56Q82 62 70 67L90 68Z', m: true }],
  ['side_delts', E(60, 86, 7, 13, 0, true)],
  ['front_delts', E(70, 80, 9, 12, 0, true)],
  ['chest', { d: 'M99 70L78 71Q69 82 74 97Q85 109 99 104Z', m: true }],
  ['biceps', E(59, 117, 8, 20, 8, true)],
  ['forearms', E(52, 170, 7.5, 26, 6, true)],
  ['obliques', { d: 'M87 110L76 104Q73 132 78 160L87 172Z', m: true }],
  ['abs', { d: 'M89 108h22v64q0 8-11 8t-11-8z' }],
  ['hip_flexors', { d: 'M80 178L96 187L95 197Z', m: true }],
  ['quads', E(82, 240, 12, 42, 0, true)],
  ['adductors', { d: 'M95 200Q90 224 94 254L99.5 252V200Z', m: true }],
  ['tibialis', E(79, 324, 5, 27, 0, true)],
];

export const BACK: readonly (readonly [string, Shape])[] = [
  ['lats', { d: 'M88 96L69 90Q67 122 76 150L92 162Q89 130 88 96Z', m: true }],
  ['upper_traps', { d: 'M100 50L84 61L69 68L87 75L100 70Z', m: true }],
  ['mid_back', { d: 'M100 72L87 77L89 108L100 126Z', m: true }],
  ['rear_delts', E(63, 82, 10, 11, 0, true)],
  ['rotator_cuff', E(80, 89, 7.5, 6.5, 0, true)],
  ['triceps', E(58, 117, 8, 20, 8, true)],
  ['forearms', E(52, 170, 7.5, 26, 6, true)],
  ['lower_back', { d: 'M100 128L91 121L90 170L100 178Z', m: true }],
  ['glute_med', E(76, 182, 9, 8, 0, true)],
  ['glutes', E(88, 200, 13, 15, 0, true)],
  ['hamstrings', E(84, 252, 12, 34, 0, true)],
  ['calves', E(82, 322, 10, 24, 0, true)],
];

/** The anatomy behind each muscle, shown under its name. */
export const ANATOMY: Readonly<Record<string, string>> = {
  chest: 'Pectoralis major, sternal and clavicular heads',
  front_delts: 'Anterior deltoid',
  side_delts: 'Lateral deltoid',
  rear_delts: 'Posterior deltoid',
  rotator_cuff: 'Infraspinatus, teres minor, supraspinatus',
  upper_traps: 'Upper trapezius',
  mid_back: 'Rhomboids, middle and lower trapezius',
  lats: 'Latissimus dorsi, teres major',
  lower_back: 'Erector spinae, quadratus lumborum',
  biceps: 'Biceps brachii, brachialis',
  triceps: 'Triceps brachii: long, lateral and medial heads',
  forearms: 'Wrist flexors and extensors, brachioradialis',
  abs: 'Rectus abdominis, transverse abdominis',
  obliques: 'External and internal obliques',
  hip_flexors: 'Iliopsoas',
  quads: 'Vastus lateralis, medialis and intermedius; rectus femoris',
  adductors: 'Adductor longus, brevis and magnus; gracilis',
  glutes: 'Gluteus maximus',
  glute_med: 'Gluteus medius and minimus, TFL',
  hamstrings: 'Biceps femoris, semitendinosus, semimembranosus',
  calves: 'Gastrocnemius, soleus',
  tibialis: 'Tibialis anterior',
};

/** One colour per plan day, like bumper plates: red, blue, yellow, green, orange, then purple and teal. */
export const DAY_COLOURS = [
  '#e4002b',
  '#1d5bd6',
  '#e8a800',
  '#12a150',
  '#f06a1d',
  '#8e44ad',
  '#0e9aa7',
];

export const MIRROR = 'matrix(-1 0 0 1 200 0)';
