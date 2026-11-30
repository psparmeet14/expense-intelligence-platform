import { defineConfig } from 'vitest/config';

// Test-only config (the dev server keeps running on Vite defaults).
export default defineConfig({
  esbuild: { jsx: 'automatic' },        // JSX in .jsx test/component files without the React plugin
  test: {
    environment: 'jsdom',
    globals: true,                      // lets testing-library register its afterEach cleanup
    include: ['src/**/*.test.{js,jsx}'],   // .js for plain-module tests (e.g. api/http.test.js)
  },
});
