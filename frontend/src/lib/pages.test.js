import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent } from '@testing-library/react';
import { keepPages } from './pages.js';

/** A new version is on the phone, and the owner comes back to the app. */
describe('showing a new version', () => {
  const registration = { update: vi.fn(() => Promise.resolve()) };
  const comeBack = () => document.dispatchEvent(new Event('visibilitychange'));

  beforeEach(async () => {
    vi.stubEnv('VITE_HOME', '1');
    const worker = Object.assign(new EventTarget(), { controller: {}, register: () => Promise.resolve(registration) });
    Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: worker });
    vi.spyOn(console, 'error').mockImplementation(() => {});      // jsdom can't reload, and says so
    keepPages();
    await Promise.resolve();
    worker.dispatchEvent(new Event('controllerchange'));
    registration.update.mockClear();
  });
  afterEach(() => { delete navigator.serviceWorker; document.body.innerHTML = ''; vi.unstubAllEnvs(); vi.restoreAllMocks(); });

  // Not reloading shows as asking for the next version instead.
  const stayed = () => registration.update.mock.calls.length > 0;

  it('reloads when nothing is half typed', () => {
    document.body.innerHTML = '<form><input></form>';
    comeBack();
    expect(stayed()).toBe(false);
  });

  it.each(['a field', 'a button that fills fields'])('waits while %s was used, on any page', (what) => {
    document.body.innerHTML = '<form><input><button type="button">Fill</button></form>';
    if (what === 'a field') fireEvent.input(document.querySelector('input'), { target: { value: '500' } });
    else fireEvent.click(document.querySelector('button'));
    comeBack();
    expect(stayed()).toBe(true);
  });

  it('reloads once that page was left', () => {
    document.body.innerHTML = '<form><input></form>';
    fireEvent.input(document.querySelector('input'), { target: { value: '500' } });
    document.body.innerHTML = '';
    comeBack();
    expect(stayed()).toBe(false);
  });
});
