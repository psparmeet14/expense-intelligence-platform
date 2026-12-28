import { readFileSync, readdirSync } from 'node:fs';
import { expect, test } from 'vitest';

/** One set of colours and text sizes for the whole app (Phase 14), or a look would miss a spot. */
const SRC = 'src/';
const files = readdirSync(SRC, { recursive: true }).filter((f) => /\.jsx?$/.test(f) && !/\.test\.|^testing\//.test(f));
const lines = files.flatMap((f) => readFileSync(SRC + f, 'utf8').split('\n').map((text, i) => ({ at: `${f}:${i + 1}`, text })));
const css = readFileSync(`${SRC}theme.css`, 'utf8');
const SIZES = ['12', '13', '14', '16', '18', '22', '32'];

test('no component writes a colour of its own', () => {
  const own = /oklch\(|rgba?\(|hsla?\(|#[0-9a-f]{3,8}\b|(?:color|background|fill|stroke)\w*(?:: |=)['"](?:white|black|gr[ae]y|red|green|blue|orange)\b/i;
  expect(lines.filter((l) => own.test(l.text)).map((l) => l.at)).toEqual([]);
});

test('every colour a component names is in theme.css', () => {
  const named = lines.flatMap((l) => [...l.text.matchAll(/var\((--[\w-]+)\)/g)].map((m) => m[1]));
  expect(named.length).toBeGreaterThan(50);
  expect([...new Set(named)].filter((n) => !css.includes(`${n}:`))).toEqual([]);
});

test('text comes in seven sizes, none under 12', () => {
  const sizes = lines.flatMap((l) => [...l.text.matchAll(/fontSize: ([^,}]+)/g)].flatMap((m) => (m[1].match(/\d[\d.]*/g) ?? []).map((n) => ({ at: l.at, n }))));
  expect(sizes.length).toBeGreaterThan(50);
  expect(sizes.filter((s) => !SIZES.includes(s.n)).map((s) => `${s.at} ${s.n}`)).toEqual([]);
});
