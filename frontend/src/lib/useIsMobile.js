import { useEffect, useState } from 'react';

/** Single source of truth for the mobile layout fork. */
export const MOBILE_BP = 767;   // phones and portrait tablets (Phase 13.2: the tab bar starts below 768 px)

const QUERY = `(max-width: ${MOBILE_BP}px)`;

// jsdom (vitest) has no matchMedia — the guard makes tests render the DESKTOP tree,
// which is exactly what the existing component tests were written against.
const supported = () =>
  typeof window !== 'undefined' && typeof window.matchMedia === 'function';

/**
 * True below MOBILE_BP. Used only where a layout genuinely forks (App overview grid,
 * BudgetVsActual rows, ReviewQueue table-vs-cards) — everything else stays fluid CSS.
 */
export function useIsMobile() {
  const [isMobile, setIsMobile] = useState(() => (supported() ? window.matchMedia(QUERY).matches : false));

  useEffect(() => {
    if (!supported()) return undefined;
    const mql = window.matchMedia(QUERY);
    const onChange = (e) => setIsMobile(e.matches);
    mql.addEventListener('change', onChange);
    return () => mql.removeEventListener('change', onChange);
  }, []);

  return isMobile;
}
