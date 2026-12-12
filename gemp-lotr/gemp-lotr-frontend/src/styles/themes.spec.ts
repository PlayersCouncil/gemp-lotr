import { readdirSync, readFileSync, statSync } from 'node:fs';
import { join, relative, resolve, sep } from 'node:path';

/**
 * The themes are values only, and players can switch between them at any time: so every theme must give every value
 * the stylesheets use, and set no value they don't. Classic (on :root) gives them all; another theme
 * (`:root[data-theme=...]`) changes some and keeps classic's for the rest.
 */
const SRC_DIR = resolve(process.cwd(), 'src');
const THEMES_CSS = readFileSync(join(SRC_DIR, 'styles/themes.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');

/** Values classic leaves unset on purpose (the browser's default, as on the legacy page); a theme may set them. */
const UNSET_IN_CLASSIC = ['--theme-font-page', '--theme-other-icon-filter'];

function stylesheets(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? stylesheets(path) : path.endsWith('.css') ? [path] : [];
  });
}

/** The values a block of declarations sets. */
const declared = (block: string) => new Set([...block.matchAll(/(--theme-[\w-]+)\s*:/g)].map((match) => match[1]));

/** Each `selector { ... }` block of themes.css (nested in @media or not), by its selector. */
function blocks(): { selector: string; body: string }[] {
  return [...THEMES_CSS.matchAll(/([^{}@]+)\{([^{}]*)\}/g)].map((match) => ({
    selector: match[1].trim(),
    body: match[2],
  }));
}

describe('themes', () => {
  const all = blocks();
  const classic = declared(
    all
      .filter(({ selector }) => selector === ':root')
      .map(({ body }) => body)
      .join(''),
  );
  const used = new Map<string, string[]>();
  for (const file of [...stylesheets(join(SRC_DIR, 'ui')), ...stylesheets(join(SRC_DIR, 'styles'))]) {
    const name = relative(SRC_DIR, file).split(sep).join('/');
    for (const [, value] of readFileSync(file, 'utf8').matchAll(/var\((--theme-[\w-]+)/g)) {
      used.set(value, [...(used.get(value) ?? []), name]);
    }
  }

  it('finds the classic values and the stylesheets that use them', () => {
    expect(classic.size).toBeGreaterThanOrEqual(30);
    expect(used.size).toBeGreaterThanOrEqual(30);
  });

  it('gives in classic every value the stylesheets use (unless left unset on purpose)', () => {
    const missing = [...used.keys()].filter((value) => !classic.has(value) && !UNSET_IN_CLASSIC.includes(value));
    expect(missing).toEqual([]);
    expect(UNSET_IN_CLASSIC.filter((value) => classic.has(value))).toEqual([]);
  });

  it('sets only values that are used, in every theme', () => {
    const themes = all.filter(({ selector }) => selector.startsWith(':root'));
    expect(themes.some(({ selector }) => selector === ":root[data-theme='modern']")).toBe(true);
    const unused = themes.flatMap(({ selector, body }) =>
      [...declared(body)]
        .filter((value) => !used.has(value) && !themes.some((theme) => theme.body.includes(`var(${value})`)))
        .map((value) => `${selector}: ${value}`),
    );
    expect(unused).toEqual([]);
  });

  it("is chosen only by data-theme on <html>: a theme's values are on :root, nowhere else", () => {
    const selectors = [...new Set(all.map(({ selector }) => selector))];
    expect(selectors.every((selector) => /^:root(\[data-theme='[a-z]+'\])?$/.test(selector))).toBe(true);
  });
});

/**
 * Ketura (2026-12-12): the numbers on and about the cards are drawn in the legacy page's font in every theme, which
 * suits the cards' own printed numbers; a theme's text font would stand out on them and move them off centre.
 */
describe('the game numbers', () => {
  const NUMBERS: [file: string, selector: string][] = [
    ['ui/game/table/game-card-layers.component.css', '.gd-game-number {'],
    ['ui/game/game-page.component.css', '.gd-game__strength,\n.gd-game__damage {'],
    ['ui/game/panel/game-state-panel.component.css', '.gd-game-counter {'],
    ['ui/game/panel/game-state-panel.component.css', '.gd-game-state__twilight {'],
    ['ui/game/panel/game-stats-bar.component.css', '.gd-game-stats__item {'],
    ['ui/game/phone/phone-table.component.css', '.gd-phone-zone__count {'],
    ['ui/game/phone/phone-table.component.css', '.gd-phone-site__no {'],
    ['ui/game/phone/phone-table.component.css', '.gd-phone-site__marker {'],
    ['ui/game/phone/phone-table.component.css', '.gd-phone-strength {'],
    ['ui/game/phone/phone-hand.component.css', '.gd-phone-hand__count {'],
    ['ui/game/phone/phone-status.component.css', '.gd-phone-status__twilight {'],
    ['ui/game/phone/phone-status.component.css', '.gd-phone-player__no {'],
    ['ui/game/phone/phone-status.component.css', '.gd-phone-player__counts {'],
  ];

  /** The declarations of the first rule whose selector starts with `selector`. */
  function rule(file: string, selector: string): string {
    const css = readFileSync(join(SRC_DIR, file), 'utf8');
    // (at a line's start: not a rule that only ends with it)
    const at = css.startsWith(selector) ? 0 : css.indexOf(`\n${selector}`);
    expect(at, `${file}: ${selector}`).toBeGreaterThanOrEqual(0);
    const open = css.indexOf('{', at);
    return css.slice(open + 1, css.indexOf('}', open));
  }

  it('draws each in the font of --theme-game-number-font', () => {
    const others = NUMBERS.filter(
      ([file, selector]) => !/font-family:\s*var\(--theme-game-number-font\)/.test(rule(file, selector)),
    );
    expect(others).toEqual([]);
  });

  it("gives every theme classic's font for them: the legacy page's serif", () => {
    expect(THEMES_CSS).toMatch(/:root\s*\{[^}]*--theme-game-number-font:\s*serif;/);
    expect(THEMES_CSS.match(/--theme-game-number-font\s*:/g)).toHaveLength(1);
    expect(THEMES_CSS).toMatch(/--theme-game-badge-font:\s*var\(--theme-game-number-font\);/);
  });
});

/** Ketura (2026-12-12): the modern chat's thumb was drawn in its track's colour, so where the chat stood was unreadable. */
describe("the game chat's scrollbar", () => {
  /** A theme's value, as written. */
  function value(selector: string, name: string): string {
    const body = blocks()
      .filter((block) => block.selector === selector)
      .map((block) => block.body)
      .join('');
    return new RegExp(`${name}:\\s*([^;]+);`).exec(body)?.[1].trim() ?? '';
  }
  /** WCAG's relative luminance of #rrggbb. */
  function luminance(hex: string): number {
    const [r, g, b] = [1, 3, 5].map((i) => {
      const c = parseInt(hex.slice(i, i + 2), 16) / 255;
      return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  }
  const contrast = (a: string, b: string) => {
    const [high, low] = [luminance(a), luminance(b)].sort((x, y) => y - x);
    return (high + 0.05) / (low + 0.05);
  };
  const MODERN = ":root[data-theme='modern']";

  it('shows a thumb that stands out from its track in the modern theme (3:1 at least), the same in both kinds', () => {
    const [thumb, track] = value(MODERN, '--theme-game-chat-scrollbar-color').split(/\s+/);
    expect(contrast(thumb, track)).toBeGreaterThanOrEqual(3);
    expect(value(MODERN, '--theme-game-chat-scrollbar-thumb')).toBe(thumb);
    expect(value(MODERN, '--theme-game-chat-scrollbar-track')).toBe(track);
    for (const state of ['hover', 'active']) {
      expect(contrast(value(MODERN, `--theme-game-chat-scrollbar-thumb-${state}`), track)).toBeGreaterThan(
        contrast(thumb, track),
      );
    }
  });

  it("keeps classic's as every other box's", () => {
    expect(value(':root', '--theme-game-chat-scrollbar-color')).toBe(
      'var(--theme-game-ui-scrollbar-track) var(--theme-game-ui-scrollbar-button)',
    );
    expect(value(':root', '--theme-game-chat-scrollbar-track')).toBe('var(--theme-game-ui-scrollbar-button)');
  });
});
