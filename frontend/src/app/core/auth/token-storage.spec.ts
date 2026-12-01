import { TokenStorage } from './token-storage';

describe('TokenStorage', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.clear();
  });

  it('keeps the session for this visit when the browser blocks storage', () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    const storage = new TokenStorage();
    storage.write({ accessToken: 'a', refreshToken: 'r' });
    expect(storage.read()).toEqual({ accessToken: 'a', refreshToken: 'r' });
    storage.clear();
    expect(storage.read()).toBeNull();
  });
});
