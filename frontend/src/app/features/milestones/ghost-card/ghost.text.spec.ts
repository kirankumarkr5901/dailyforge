import { Ghost } from '../../../core/milestone/milestone.api';
import { ghostGap, ghostNumber, ghostSummary } from './ghost.text';

const GHOST: Ghost = {
  monthStart: '2026-12-01',
  lastMonthStart: '2026-11-01',
  day: 22,
  lines: [
    { key: 'activeDays', label: 'Active days', unit: '', now: 18, then: 15 },
    { key: 'workouts', label: 'Workouts', unit: '', now: 9, then: 10 },
    { key: 'runKm', label: 'Run distance', unit: 'km', now: 21.5, then: 18 },
    { key: 'points', label: 'Points earned', unit: 'pts', now: 2400, then: 2400 },
  ],
  ahead: 2,
};

describe('ghost text', () => {
  it('folds to how many numbers are ahead', () => {
    expect(ghostSummary(GHOST)).toBe('Ahead on 2 of 4');
  });

  it('says ahead, behind or level, with the unit', () => {
    expect(ghostGap(GHOST.lines[0])).toBe('Ahead by 3');
    expect(ghostGap(GHOST.lines[1])).toBe('Behind by 1');
    expect(ghostGap(GHOST.lines[2])).toBe('Ahead by 3.5 km');
    expect(ghostGap(GHOST.lines[3])).toBe('Level');
  });

  it('groups big numbers the Indian way', () => {
    expect(ghostNumber(125000)).toBe('1,25,000');
  });
});
