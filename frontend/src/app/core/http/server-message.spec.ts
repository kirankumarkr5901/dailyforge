import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { SAVE_FAILED, errorMessage, serverMessage } from './server-message';

describe('server messages', () => {
  const refused = new HttpErrorResponse({ status: 409, error: { code: 'CONFLICT', message: 'Already claimed.' } });
  const offline = new HttpErrorResponse({ status: 0, error: null });

  it("uses the server's message when there is one", () => {
    expect(serverMessage(refused)).toBe('Already claimed.');
    expect(errorMessage(refused, 'Nope')).toBe('Already claimed.');
  });

  it('falls back otherwise', () => {
    expect(serverMessage(offline)).toBeNull();
    expect(errorMessage(offline)).toBe(SAVE_FAILED);
    expect(errorMessage(new Error('x'), 'Nope')).toBe('Nope');
    expect(errorMessage(new HttpErrorResponse({ status: 400, error: { message: '' } }), 'Nope')).toBe('Nope');
  });
});
