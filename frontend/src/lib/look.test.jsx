import { readFileSync } from 'node:fs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen } from '@testing-library/react';
import AccountMenu from '../components/AccountMenu.jsx';
import { chooseLook, startLook } from './look.js';

const look = () => document.documentElement.dataset.look;
let device;

/** A device in dark mode or not, that can change its mind. */
function onDevice(dark) {
  const tells = new Set();
  device = { matches: dark, addEventListener: (_, f) => tells.add(f), removeEventListener: (_, f) => tells.delete(f) };
  device.turn = (to) => { device.matches = to; tells.forEach((f) => f()); };
  window.matchMedia = vi.fn(() => device);
}
/** What index.html does before anything is drawn. */
function headScript() {
  const html = readFileSync('index.html', 'utf8');
  // eslint-disable-next-line no-new-func
  new Function(html.match(/<script>([\s\S]*?)<\/script>/)[1])();
}
const openMenu = (props) => {
  render(<AccountMenu username="owner" onLogout={vi.fn()} {...props} />);
  fireEvent.click(screen.getByRole('button'));
};

beforeEach(() => {
  window.localStorage.clear();
  document.head.innerHTML = '<meta name="theme-color" content="#F9FAFC">';
  onDevice(false);
  startLook();
});
afterEach(() => { vi.restoreAllMocks(); delete window.matchMedia; });

describe('the look', () => {
  it('is Classic until another is picked', () => {
    expect(look()).toBe('classic');
    openMenu();
    expect(screen.getAllByRole('menuitemradio').map((b) => b.getAttribute('aria-checked'))).toEqual(['true', 'false', 'false', 'false']);
  });

  it('changes at once, stays open to try another, and is remembered', () => {
    openMenu();
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Dark' }));
    expect(look()).toBe('dark');
    expect(screen.getByRole('menuitemradio', { name: 'Dark' }).getAttribute('aria-checked')).toBe('true');
    fireEvent.click(screen.getByRole('menuitemradio', { name: 'Sky blue' }));
    expect(look()).toBe('sky');

    document.documentElement.dataset.look = '';
    startLook();                                        // the next time the app is opened
    expect(look()).toBe('sky');
  });

  it('Automatic follows the device, while the app is open too', () => {
    act(() => chooseLook('auto'));
    expect(look()).toBe('sky');
    device.turn(true);
    expect(look()).toBe('dark');
    device.turn(false);
    expect(look()).toBe('sky');

    act(() => chooseLook('classic'));
    device.turn(true);
    expect(look()).toBe('classic');                     // a look you picked stays
  });

  it('blocked storage: it still changes, until the app is closed', () => {
    const real = Object.getOwnPropertyDescriptor(window, 'localStorage');
    const refuse = () => { throw new Error('blocked'); };
    Object.defineProperty(window, 'localStorage', { configurable: true, value: { getItem: refuse, setItem: refuse } });
    try {
      startLook();
      expect(look()).toBe('classic');
      act(() => chooseLook('dark'));
      expect(look()).toBe('dark');
      headScript();
      expect(look()).toBe('classic');
    } finally {
      Object.defineProperty(window, 'localStorage', real);
    }
  });

  it.each([null, 'classic', 'sky', 'dark', 'auto', 'no such look'])('the page opens in the look the app then shows (%s)', (stored) => {
    if (stored) window.localStorage.setItem('eip.look', stored);
    [true, false].forEach((dark) => {
      onDevice(dark);
      document.documentElement.dataset.look = '';
      headScript();
      const first = look();
      startLook();
      expect(first).toBe(look());
      expect(first).toMatch(/^(classic|sky|dark)$/);
    });
  });

  it('is there without a sign-in too, where there is nobody to log out', () => {
    openMenu({ onLogout: undefined });
    expect(screen.getAllByRole('menuitemradio')).toHaveLength(4);
    expect(screen.queryByText(/Logged in as|Log out/)).toBeNull();
  });
});
