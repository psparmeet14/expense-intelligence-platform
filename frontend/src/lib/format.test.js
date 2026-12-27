import { describe, it, expect } from 'vitest';
import { defaultMonth, localDay } from './format.js';

describe('defaultMonth — the month the Overview opens on', () => {
  const today = new Date(2026, 0, 3);   // 3 Jan 2026

  it('the current month, even when a later month has pre-filled entries', () => {
    expect(defaultMonth(['2025-11', '2025-12', '2026-01', '2026-02'], today)).toBe('2026-01');
  });

  it('else the latest month up to today (server and browser clocks a few hours apart)', () => {
    expect(defaultMonth(['2025-11', '2025-12', '2026-02'], today)).toBe('2025-12');
  });

  it('else the earliest month on the list', () => {
    expect(defaultMonth(['2026-03', '2026-04'], today)).toBe('2026-03');
  });
});

describe("localDay — the device's own date", () => {
  it('today, and yesterday across a month end', () => {
    const now = new Date(2026, 0, 1, 2, 0);   // 2 am, 1 Jan 2026
    expect(localDay(0, now)).toBe('2026-01-01');
    expect(localDay(1, now)).toBe('2025-12-31');
  });
});
