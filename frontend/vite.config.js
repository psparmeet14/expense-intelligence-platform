import { createHash } from 'node:crypto';
import { readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join, relative } from 'node:path';
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

/**
 * The home build (Phase 13.4 part B; VITE_HOME=1): the copy on the owner's Mac and phone. It adds
 * what `home/` holds — name, icon, and the script that opens the app without the Mac.
 */
const HOME_TAGS = [
  ['link', { rel: 'manifest', href: '/manifest.webmanifest' }],
  ['link', { rel: 'apple-touch-icon', href: '/icons/icon-180.png' }],
  ['link', { rel: 'icon', type: 'image/png', href: '/icons/icon-192.png' }],
  ['meta', { name: 'apple-mobile-web-app-title', content: 'Expenses' }],
  ['meta', { name: 'apple-mobile-web-app-capable', content: 'yes' }],
  ['meta', { name: 'apple-mobile-web-app-status-bar-style', content: 'default' }],
  ['meta', { name: 'theme-color', content: '#f9fafc' }],
  ['style', {}, 'body { margin: 0; background: #f9fafc; }'],      // edge to edge, as an app is
].map(([tag, attrs, children]) => ({ tag, attrs, children, injectTo: 'head' }));

function homeBuild() {
  let out;
  return {
    name: 'eip-home',
    configResolved(config) { out = config.build.outDir; },
    transformIndexHtml(html) {
      return {
        // The web font must not hold up the page when the phone has no connection.
        html: html.replace(/(<link href="https:\/\/fonts[^>]*rel="stylesheet")/, '$1 media="print" onload="this.media=\'all\'"')
          .replace('<title>Personal Finance</title>', '<title>Expenses</title>')
          .replace('initial-scale=1.0"', 'initial-scale=1.0, viewport-fit=cover"'),
        tags: HOME_TAGS,
      };
    },
    closeBundle() {   // everything the app opens with, and a version that changes when any of it does
      const files = readdirSync(out, { recursive: true, withFileTypes: true }).filter((f) => f.isFile())
        .map((f) => relative(out, join(f.parentPath, f.name))).filter((f) => f !== 'sw.js').sort();
      const hash = createHash('sha256');
      files.forEach((f) => hash.update(f).update(readFileSync(join(out, f))));
      const urls = files.map((f) => (f === 'index.html' ? '/' : `/${f}`));
      const script = join(out, 'sw.js');
      writeFileSync(script, readFileSync(script, 'utf8').replace('__VERSION__', hash.digest('hex').slice(0, 12))
        .replace('__FILES__', JSON.stringify(urls)));
    },
  };
}

const home = process.env.VITE_HOME === '1';

export default defineConfig({
  plugins: [react(), ...(home ? [homeBuild()] : [])],
  publicDir: home ? 'home' : false,
  server: { port: 5173 },
});
