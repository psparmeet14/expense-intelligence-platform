import { useEffect, useState } from 'react';
import { apiFetch } from '../api/http.js';
import { useApi } from '../api/useApi.js';
import { isHome, readStored } from './home.js';

/**
 * What the add form needs when the Mac can't be reached (Phase 13.4 part B): the categories, and the
 * owner's usuals. Only these two are ever kept on the device, no figures. Logging out clears them.
 */
export const CATEGORIES = '/api/taxonomy';
export const USUALS = '/api/entries/usuals';
const key = (path) => `eip.kept ${path}`;

function keep(path, data) {
  try { window.localStorage.setItem(key(path), JSON.stringify(data)); } catch { /* then it needs the Mac */ }
}

/** Whether the form can be filled in without the Mac. */
export const canAddAlone = () => readStored(key(CATEGORIES), null) != null;

/** Re-reads both, so they're here before they're needed. Failing is fine: the older ones stay. */
export function refreshKept() {
  if (!isHome()) return;
  [CATEGORIES, USUALS].forEach((path) => apiFetch(path).then((data) => keep(path, data)).catch(() => {}));
}

export function forgetKept() {
  try { [CATEGORIES, USUALS].forEach((path) => window.localStorage.removeItem(key(path))); } catch { /* nothing kept */ }
}

/** useApi's data, starting from the kept copy. */
export function useKept(path) {
  const { data } = useApi(path);
  const [kept] = useState(() => (isHome() ? readStored(key(path), null) : null));
  useEffect(() => { if (data != null && isHome()) keep(path, data); }, [path, data]);
  return data ?? kept;
}
