// Calvori v1.0: the colour pairs the app uses must stay readable (WCAG AA).
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const css = readFileSync(new URL("../src/index.css", import.meta.url), "utf8");
const token = (name) => {
  const hex = css.match(new RegExp(`--${name}:\\s*(#[0-9a-fA-F]{6})`));
  assert.ok(hex, `--${name} is not a hex colour in index.css`);
  return hex[1];
};
const light = (hex) =>
  [1, 3, 5]
    .map((i) => parseInt(hex.slice(i, i + 2), 16) / 255)
    .map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
    .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i], 0);
const ratio = (a, b) => {
  const [hi, lo] = [light(a), light(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
};

const text = [
  ["foreground", "background"], ["foreground", "card"], ["foreground", "accent"],
  ["muted-foreground", "background"], ["muted-foreground", "card"],
  ["primary", "background"], ["primary-foreground", "primary"],
  ["primary-foreground", "destructive"], ["primary-foreground", "success"],
  ["primary-foreground", "warning"], ["primary-foreground", "unknown"],
  ["destructive", "card"], ["success", "card"], ["warning", "card"],
];

for (const [fg, bg] of text) {
  test(`${fg} on ${bg} is at least 4.5:1`, () => {
    const got = ratio(token(fg), token(bg));
    assert.ok(got >= 4.5, `${got.toFixed(2)}:1`);
  });
}
