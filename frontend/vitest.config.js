import { defineConfig } from 'vitest/config';

// Test-only config (the dev server keeps running on Vite defaults).
export default defineConfig({
  esbuild: { jsx: 'automatic' },        // JSX in .jsx test/component files without the React plugin
  test: {
    environment: 'jsdom',
    // Node 22+ ships its own global localStorage that shadows jsdom's and is unusable without
    // --localstorage-file; the setup installs an in-memory one so storage-backed UI is testable.
    setupFiles: ['./src/test-setup.js'],
    globals: true,                      // lets testing-library register its afterEach cleanup
    include: ['src/**/*.test.{js,jsx}'],   // .js for plain-module tests (e.g. api/http.test.js)
  },
});
