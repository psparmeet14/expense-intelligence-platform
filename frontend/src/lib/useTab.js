import { useCallback, useEffect, useState } from 'react';

/** The four places (Phase 13.2), in tab-bar order. */
export const TABS = [
  { id: 'home', label: 'Home' },
  { id: 'activity', label: 'Activity' },
  { id: 'plan', label: 'Plan' },
  { id: 'insights', label: 'Insights' },
];
const IDS = TABS.map((t) => t.id);

function fromHash() {
  const id = window.location.hash.replace(/^#/, '');
  return IDS.includes(id) ? id : 'home';
}

/**
 * The open tab, kept in the address (#home, #activity, #plan, #insights) so refresh and the back
 * button keep your place. Plain location.hash — no routing library. Anything else means Home.
 */
export function useTab() {
  const [tab, setTabState] = useState(fromHash);

  useEffect(() => {
    const onHash = () => setTabState(fromHash());
    window.addEventListener('hashchange', onHash);
    return () => window.removeEventListener('hashchange', onHash);
  }, []);

  const setTab = useCallback((id) => {
    if (!IDS.includes(id)) return;
    if (window.location.hash !== `#${id}`) window.location.hash = id;   // a history entry: back returns
    setTabState(id);
    const scroller = document.scrollingElement || document.documentElement;
    if (scroller) scroller.scrollTop = 0;
  }, []);

  return [tab, setTab];
}
