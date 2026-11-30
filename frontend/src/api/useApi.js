import { useEffect, useState } from 'react';
import { apiFetch } from './http.js';

/**
 * The one data-fetching hook (spec §5): fetch + loading + error.
 * No aggregation here — endpoint JSON maps straight to component props.
 *
 * `refreshKey` is a caller-owned nonce: bump it to force a re-fetch of the SAME
 * path (e.g. after an in-app create, so the summary views pick up the new row
 * without a page reload). Defaults to 0 for read-only callers that never change.
 */
export function useApi(path, refreshKey = 0) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  useEffect(() => {
    if (!path) return undefined;
    const ctrl = new AbortController();
    setLoading(true);
    setError(null);
    apiFetch(path, { signal: ctrl.signal })
      .then((json) => setData(json))
      .catch((err) => {
        if (err.name !== 'AbortError') setError(err);
      })
      .finally(() => setLoading(false));
    return () => ctrl.abort();
  }, [path, refreshKey]);

  return { data, loading, error };
}
