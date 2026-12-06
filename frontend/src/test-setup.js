// Test-only (vitest setupFiles). See vitest.config.js for why: give the jsdom environment a
// working localStorage when Node's built-in one is present but unusable.
function usable(storage) {
  try { return typeof storage?.getItem === 'function'; } catch { return false; }
}

if (!usable(globalThis.localStorage)) {
  const data = new Map();
  const storage = {
    getItem: (k) => (data.has(String(k)) ? data.get(String(k)) : null),
    setItem: (k, v) => { data.set(String(k), String(v)); },
    removeItem: (k) => { data.delete(String(k)); },
    clear: () => { data.clear(); },
    key: (i) => [...data.keys()][i] ?? null,
    get length() { return data.size; },
  };
  Object.defineProperty(globalThis, 'localStorage', { value: storage, configurable: true, writable: true });
}
