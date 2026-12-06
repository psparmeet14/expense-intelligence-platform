import { createContext, useContext, useState } from 'react';

/**
 * Salary privacy (Phase 12): one switch that masks every salary-derived figure on screen — for
 * when someone else can see it. Remembered per device. A display switch, not access control:
 * anyone using the app can flip it back.
 */
const KEY = 'eip.salaryHidden';

// localStorage can throw (private mode, blocked site data) — then the choice lasts this session only.
function readHidden() {
  try { return window.localStorage.getItem(KEY) === '1'; } catch { return false; }
}
function writeHidden(hidden) {
  try { window.localStorage.setItem(KEY, hidden ? '1' : '0'); } catch { /* in-memory only */ }
}

const PrivacyContext = createContext({ salaryHidden: false, toggleSalary: () => {} });

export function PrivacyProvider({ children }) {
  const [salaryHidden, setSalaryHidden] = useState(readHidden);
  function toggleSalary() {
    setSalaryHidden((hidden) => { writeHidden(!hidden); return !hidden; });
  }
  return <PrivacyContext.Provider value={{ salaryHidden, toggleSalary }}>{children}</PrivacyContext.Provider>;
}

export const usePrivacy = () => useContext(PrivacyContext);

/** What a hidden amount renders as. */
export const MASK = '₹ ••••••';
