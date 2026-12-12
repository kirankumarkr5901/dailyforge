import { readCollapsed, withCollapsed, writeCollapsed } from './collapsed-today';

describe('collapsed-today', () => {
  it('adds a key for today and drops entries from other days', () => {
    const map = { quote: '2026-12-11', forecast: '2026-12-12' };
    expect(withCollapsed(map, 'dare', '2026-12-12', true)).toEqual({ forecast: '2026-12-12', dare: '2026-12-12' });
  });

  it('removes a key when opened again', () => {
    expect(withCollapsed({ quote: '2026-12-12' }, 'quote', '2026-12-12', false)).toEqual({});
  });

  it('reads nothing from missing, broken or odd storage', () => {
    expect(readCollapsed(null)).toEqual({});
    expect(readCollapsed({ getItem: () => null })).toEqual({});
    expect(readCollapsed({ getItem: () => '{oops' })).toEqual({});
    expect(readCollapsed({ getItem: () => '[1,2]' })).toEqual({});
  });

  it('round-trips through storage', () => {
    let stored = '';
    writeCollapsed({ setItem: (_k, v) => (stored = v) }, { quote: '2026-12-12' });
    expect(readCollapsed({ getItem: () => stored })).toEqual({ quote: '2026-12-12' });
  });
});
