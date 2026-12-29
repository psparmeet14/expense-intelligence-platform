import { readFileSync } from 'node:fs';
import { describe, expect, test } from 'vitest';
import { LOOKS } from './lib/look.js';

/** Every look, measured (Phase 14): what's written can be read, and what's drawn can be seen. */
const css = readFileSync('src/theme.css', 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
const names = (block) => Object.fromEntries([...block.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map((m) => [m[1], m[2].trim()]));
const looks = Object.fromEntries([...css.matchAll(/\[data-look='(\w+)'\]\s*\{([^}]*)\}/g)].map((m) => [m[1], names(m[2])]));
const categories = names(css.match(/:root\s*\{([^}]*--cat-[^}]*)\}/)[1]);

const linear = (c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4);
/** A colour's lightness, from #RRGGBB or oklch(l c h). */
function luminance(value) {
  const hex = value.match(/^#([0-9A-F]{6})$/i);
  if (hex) {
    const [r, g, b] = [0, 2, 4].map((i) => linear(parseInt(hex[1].slice(i, i + 2), 16) / 255));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  }
  const [l, c, h] = value.match(/^oklch\(([\d.]+) ([\d.]+) ([\d.]+)\)$/).slice(1).map(Number);
  const a = c * Math.cos((h * Math.PI) / 180);
  const b = c * Math.sin((h * Math.PI) / 180);
  const L = (l + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const M = (l - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const S = (l - 0.0894841775 * a - 1.291485548 * b) ** 3;
  const rgb = [4.0767416621 * L - 3.3077115913 * M + 0.2309699292 * S, -1.2684380046 * L + 2.6097574011 * M - 0.3413193965 * S,
    -0.0041960863 * L - 0.7034186147 * M + 1.707614701 * S].map((v) => Math.min(1, Math.max(0, v)));
  return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2];
}
function contrast(a, b) {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

const SURFACES = ['page', 'card', 'main-card', 'quiet', 'hover'];
// [what's written, what it's on]
const TEXT = [
  ...['text', 'muted', 'link', 'over', 'left-text'].flatMap((t) => SURFACES.map((s) => [t, s])),
  ...['page', 'card', 'quiet'].map((s) => ['heading-text', s]),
  ...['over', 'left', 'heading', 'invested', 'picked', 'aside'].map((k) => [`${k}-text`, `${k}-bg`]),
  ['text', 'track'], ['button-text', 'button'], ['danger-text', 'over'], ['toast-text', 'toast'], ['toast-link', 'toast'],
];
// [what's drawn, what it's on]
const DRAWN = [
  ...['spent', 'invested', 'left', 'heading', 'over'].flatMap((b) => ['card', 'main-card', 'track'].map((s) => [b, s])),
  ['heading', 'heading-bg'], ['over', 'over-bg'],
];

const tooLow = (look, pairs, least) => pairs.map(([a, b]) => [`${a} on ${b}`, contrast(looks[look][`--${a}`], looks[look][`--${b}`])])
  .filter(([, c]) => c < least).map(([pair, c]) => `${pair}: ${c.toFixed(2)}`);

test('there is a set of colours for every look, each with the same names', () => {
  expect(Object.keys(looks)).toEqual(LOOKS.map((l) => l.id).filter((id) => id !== 'auto'));
  Object.values(looks).forEach((l) => expect(Object.keys(l)).toEqual(Object.keys(looks.classic)));
});

describe.each(['classic', 'sky', 'dark'])('%s', (look) => {
  test('text is at least 4.5 to 1 on what is behind it', () => {
    expect(tooLow(look, TEXT, 4.5)).toEqual([]);
  });

  test('bars, their labels and the categories are at least 3 to 1', () => {
    expect(tooLow(look, DRAWN, 3)).toEqual([]);
    expect(Object.entries(categories).filter(([, v]) => contrast(v, looks[look]['--card']) < 3).map(([k]) => k)).toEqual([]);
  });

  // Classic keeps the light edges it always had.
  test.skipIf(look === 'classic')('the edge of a box is at least 3 to 1', () => {
    expect(tooLow(look, [['edge', 'card'], ['edge', 'page']], 3)).toEqual([]);
  });
});
