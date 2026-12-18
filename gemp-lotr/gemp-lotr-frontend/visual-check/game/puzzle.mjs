// The puzzle player's page on the Angular game page: a puzzle opened held with its slots on the table, the slots
// filled from the chooser and the bounded search window (each pick checked by the server), Submit, the game played
// through to its end panel (solved, failed, scored, an unlisted solution), Start again and Change cards, Undo absent
// or present as the file says, the scenario's opening (read over the held board, again from Briefing, not again after
// Submit or Change cards), and the author's "Find… / Use as bound". A real browser plays copies of Decipher's
// puzzles 10, 08 and 03 (the engine's fixtures, gemp-lotr-server/src/test/resources/scenarios/puzzles/), put in the
// player's own scenarios folder under an id starting `check-` and deleted afterwards. See "The puzzle checks" in
// README.md.
//
//   npm run check:game:puzzle                                     every check, in both themes
//   npm run check:game:puzzle -- --only held,solve --theme modern --out report-puzzle
//   GEMP_PUZZLE_PLAYER=GamePlayer2 npm run check:game:puzzle      as another player (default GamePlayer3)
//
// To run it again and again on one server: `npm run check:game -- --only start --sizes 1366x768 --keep`, then
// `node game/puzzle.mjs` with the same options, then `npm run check:game:down`.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchBrowser } from '../browser.mjs';
import { gameCheckServer, SCENARIOS_DIR, startScenario } from './check-server.mjs';
import { session } from '../local-server/seed.mjs';
import { DEVICES } from './device-profiles.mjs';
import {
  expectPersonsSide,
  expectQuietChat,
  expectRow,
  expectSpectator,
  followed,
  hallRow,
  pageFor,
  rowOpponent,
  slotBecomes,
  watcherSession,
} from './watching.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const CHECK_DIR = path.resolve(HERE, '..');
const { server, password } = gameCheckServer();

const argument = (name, fallback) => {
  const at = process.argv.indexOf(`--${name}`);
  return at < 0 ? fallback : process.argv[at + 1];
};
const OUT = path.resolve(CHECK_DIR, argument('out', 'report-puzzle'));
const ONLY = argument('only', '').split(',').filter(Boolean);
const THEMES = argument('theme', 'classic,modern').split(',').filter(Boolean);
const VERBOSE = process.argv.includes('--verbose');
/** The player the checks play as (their own scenarios folder holds the puzzles' copies while a check runs). */
const PLAYER = process.env.GEMP_PUZZLE_PLAYER ?? 'GamePlayer3';
/** Where the server keeps its scenarios (this machine's), and the engine's puzzle fixtures. */
const DATA = SCENARIOS_DIR;
const FIXTURES = path.resolve(CHECK_DIR, '../../gemp-lotr-server/src/test/resources/scenarios/puzzles');

const PUZZLES = {
  10: '10-defending-the-keep.hjson',
  8: '08-ambush-of-the-southrons.hjson',
  3: '03-like-this-would-happen-2b.hjson',
};
/** What the page says under a puzzle's objective while its slots are filled (ScenarioGuide's SUBMIT_LINE). */
const SUBMIT_LINE = 'Click Submit to check your answer.';
const PARAPET = '5_87';
const ARMORY = '5_79';
const ALDOR = '4_262';
/** A Rohan condition of sets 1–6 other than Parapet and Armory: the fifth one the bounded search lists. */
const TRAP = '4_126';
const BE_BACK_SOON = '5_21';
const DEFEND_IT = '4_115';
const STURDY = '1_315';

/** The page's DOM contract for the puzzle page (ui/game/table-edit/puzzle-*, the scenario's menu and panels). */
const ui = {
  path: '/gemp-lotr/ng/game',
  game: 'gemp-game',
  bar: 'gd-puzzle-bar',
  barMode: 'gd-puzzle-bar .gd-edit-bar__mode',
  submit: 'gd-puzzle-bar button[data-puzzle-bar="submit"]',
  change: 'gd-puzzle-bar button[data-puzzle-bar="change"]',
  restart: 'gd-puzzle-bar button[data-scenario-menu="restart"]',
  barProblem: 'gd-puzzle-bar .gd-edit-bar__problem',
  slot: (id) => `.gd-puzzle-slot[data-slot="${id}"]`,
  slotButton: (id) => `.gd-puzzle-slot[data-slot="${id}"] > .gd-puzzle-slot__face > button`,
  slots: '.gd-puzzle-slot',
  strip: 'section.gd-puzzle-strip',
  pathSlot: (number) => `.gd-game__path gd-game-path > gd-puzzle-slot[data-site="${number}"]`,
  pathSites: '.gd-game__path gd-game-path > button.gd-card:not([data-under])',
  spots: 'gd-open-spot button.gd-open-spot',
  chooser: 'gd-puzzle-chooser .gd-edit-chooser',
  chooserItem: (kind, blueprint) =>
    `gd-puzzle-chooser [data-chooser="${kind}"]${blueprint ? `[data-blueprint="${blueprint}"]` : ''}`,
  search: 'dialog[data-dialog="edit-search"][open]',
  searchName: 'dialog[data-dialog="edit-search"][open] .gd-field[data-field="name"] input',
  searchField: (name) => `dialog[data-dialog="edit-search"][open] .gd-field[data-field="${name}"]`,
  searchCultures: 'dialog[data-dialog="edit-search"][open] .gd-cultures',
  searchCard: (blueprint) =>
    `dialog[data-dialog="edit-search"][open] .gd-edit-search__cards button.gd-card[data-blueprint="${blueprint}"]`,
  searchCards: 'dialog[data-dialog="edit-search"][open] .gd-edit-search__cards button.gd-card',
  searchCount: 'dialog[data-dialog="edit-search"][open] .gd-edit-search__count',
  searchBound: 'dialog[data-dialog="edit-search"][open] .gd-edit-search__bound',
  searchProblem: 'dialog[data-dialog="edit-search"][open] .gd-edit-search__problem',
  searchUse: 'dialog[data-dialog="edit-search"][open] button[data-action="use"]',
  searchClose: 'dialog[data-dialog="edit-search"][open] .gd-dialog__close',
  problem: '.gd-edit-problem',
  card: (blueprint) => `.gd-game__table [data-blueprint-id="${blueprint}"]`,
  offered: (blueprint) => `.gd-game__table [data-blueprint-id="${blueprint}"][data-mark]`,
  alert: '[data-game="alert"]',
  decisionButtons: 'button[data-decision-button]',
  decisionButton: (label) => `button[data-decision-button="${label}"]`,
  choice: 'dialog[open] button[data-decision-choice]',
  actionMenu: 'ul.gd-game-menu button[data-action-id]',
  cardInfo: 'dialog.gd-card-info[open]',
  editMenu: '.gd-edit-menu',
  confirm: 'dialog.gd-dialog[open][data-dialog="confirm"]',
  confirmButton: (action) => `dialog.gd-dialog[open][data-dialog="confirm"] button[data-action="${action}"]`,
  panel: '.gd-scenario-panel',
  panelButton: (label) => `.gd-scenario-panel button[data-panel-button="${label}"]`,
  panelScore: '.gd-scenario-panel__score',
  panelUnlisted: '.gd-scenario-panel__unlisted',
  undoButton: 'button[data-undo="last"]',
  tab: (name) => `[data-tab="${name}"]`,
  revert: '[data-button="undoGame"]',
  bubble: 'section.gd-scenario-bubble',
  bubbleTitle: 'section.gd-scenario-bubble .gd-scenario-bubble__title',
  bubbleCount: 'section.gd-scenario-bubble .gd-scenario-bubble__count',
  bubbleNext: 'section.gd-scenario-bubble button[data-scenario="next"]',
  briefing: 'nav.gd-scenario-menu button[data-scenario-menu="briefing"]',
  parked: 'section.gd-scenario-parked',
  parkedFold: 'section.gd-scenario-parked button.gd-scenario-parked__fold',
  bubbleSubmit: 'section.gd-scenario-bubble .gd-scenario-bubble__submit',
  author: 'gd-game-author',
  authorTab: (name) => `gd-game-author [data-tab="${name}"]`,
  authorSlot: (id) => `gd-game-author .gd-author-slot[data-slot="${id}"]`,
  find: (part) => `gd-game-author button[data-action="find"][data-for="${part}"]`,
};

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Waits until `read()` gives something (not null, undefined or false), and returns it; throws saying `what` if not. */
async function until(read, what, max = 15000) {
  const deadline = Date.now() + max;
  for (;;) {
    const value = await Promise.resolve()
      .then(read)
      .catch(() => undefined);
    if (value !== null && value !== undefined && value !== false) return value;
    if (Date.now() > deadline) throw new Error(`waited ${max / 1000}s for ${what}`);
    await sleep(150);
  }
}

/**
 * Puts a copy of a puzzle fixture in the player's own scenarios folder, under an id of the check's (`check-…`),
 * changed by `edit` (its HJSON text in, out); waits until the server offers it, and answers the id `scenarios/start`
 * takes. The copy is deleted when the check is done (`table.cleanup`).
 */
async function bring(table, number, name, edit = (text) => text) {
  const id = `check-puzzle-${name}-${Date.now().toString(36)}`;
  const text = fs.readFileSync(path.join(FIXTURES, PUZZLES[number]), 'utf8');
  const changed = edit(text.replace(/^\tid: .*$/m, `\tid: ${id}`));
  const folder = path.join(DATA, 'users', PLAYER, 'puzzles');
  fs.mkdirSync(folder, { recursive: true });
  const file = path.join(folder, `${id}.hjson`);
  fs.writeFileSync(file, changed);
  table.cleanup.push(() => fs.rmSync(file, { force: true }));
  const full = `${PLAYER}/${id}`;
  await until(
    async () => {
      const listed = await (await table.who.get('/scenarios')).json();
      return listed.scenarios.some((scenario) => scenario.id === full);
    },
    `the server offering ${full}`,
    60000,
  );
  return full;
}

/**
 * Puzzle 03's text with its eight hand slots renamed tale1..tale8 everywhere (the slots, the solutions' picks, the
 * steps) and made places in the draw deck, the 1st to the 8th; with `last`, the eighth goes there instead.
 */
const taleSlots = (last) => (text) => {
  let changed = text.replace(/\bhand([1-8])\b/g, 'tale$1');
  for (let n = 1; n <= 8; n++) {
    const zone =
      n === 8 && last
        ? `{\n\t\t\tzone: ${last}\n\t\t\tlabel: a tale\n\t\t}`
        : `{\n\t\t\tzone: deck\n\t\t\tposition: ${n}\n\t\t\tlabel: a tale\n\t\t}`;
    changed = changed.replace(`\t\ttale${n}: hand\n`, `\t\ttale${n}: ${zone}\n`);
  }
  if (/\btale\d: hand\b/.test(changed))
    throw new Error("puzzle 03's hand slots are no longer written as `hand1: hand`");
  return changed;
};

/**
 * The slots strip in a row of the table (`data-row`), measured: its heading lies on the row's top border when the
 * strip is in the row's first line of cards (the border's line runs behind it; where the row's cards are centred well
 * below the border, between the border and the slots), else at the head of
 * its line, below the cards before it; it covers no card and no slot (a point in each is the card's or the slot's own),
 * nor is covered; the strip is inside the row and the window and lies over none of the row's cards; its slots are as
 * high as the row's cards (a row with none: as its fit would have them), within 2px (in a later line, 9px less, under the heading; in the top row, which has only
 * the page's edge above it, 4px less), each in reach. Answers
 * the row's cards, the strip's slots and the row's last card, as boxes.
 */
async function stripInRow(page, rowName, problems) {
  const geometry = await page.locator(`[data-row="${rowName}"]`).evaluate((row) => {
    const box = (element) => element.getBoundingClientRect().toJSON();
    const reached = (element) => {
      const at = element.getBoundingClientRect();
      const hit = document.elementFromPoint(at.x + at.width / 2, at.y + at.height / 2);
      return element === hit || element.contains(hit);
    };
    const host = row.querySelector('gd-puzzle-strip');
    const heading = host.querySelector('.gd-puzzle-strip__heading');
    const cards = [
      ...document.querySelectorAll(
        '.gd-game__table .gd-game-stack:not([data-puzzle-strip]) button.gd-card, .gd-game__table .gd-game-stack[data-puzzle-slot] .gd-puzzle-slot__face > button',
      ),
    ];
    const own = (element) => row.contains(element) && !host.contains(element);
    return {
      row: box(row),
      line: Number(getComputedStyle(host.closest('.gd-game-stack')).getPropertyValue('--gd-card-line') || 0),
      // (the height the row's fit gives its cards, for a row with none)
      fitted: parseFloat(
        getComputedStyle(row.querySelector('.gd-game-cards__box')).getPropertyValue('--gd-card-height'),
      ),
      // (the space the row's cards are centred in, above them)
      offset:
        parseFloat(getComputedStyle(row.querySelector('.gd-game-cards__box')).getPropertyValue('--gd-card-offset')) ||
        0,
      cards: cards.filter(own).map((card) => ({ ...box(card), reached: reached(card) })),
      // (the cards of every row, and the slots of the rows, for what the heading may cover)
      everyCard: cards.map(box),
      strip: box(host),
      heading: { ...box(heading), reached: reached(heading) },
      slots: [...host.querySelectorAll('.gd-puzzle-slot__face > button')].map((button) => ({
        ...box(button),
        reached: reached(button),
      })),
    };
  });
  const { row, line, fitted, offset, cards, everyCard, strip, heading, slots } = geometry;
  const overlaps = (a, b) => a.x < b.right - 1 && b.x < a.right - 1 && a.y < b.bottom - 1 && b.y < a.bottom - 1;
  const where = (one) => `${Math.round(one.x)},${Math.round(one.y)} ${Math.round(one.width)}x${Math.round(one.height)}`;
  if (cards.some((card) => overlaps(card, strip))) problems.push(`the strip in ${rowName} lies over one of its cards`);
  if (cards.some((card) => !card.reached)) problems.push(`a card of ${rowName} is covered`);
  const inside = (a) => a.x >= row.x - 1 && a.right <= row.right + 1 && a.y >= row.y - 1 && a.bottom <= row.bottom + 1;
  if (!inside(strip)) problems.push(`the strip ${where(strip)} is not inside its row ${rowName} ${where(row)}`);
  if (strip.right > (await page.evaluate(() => innerWidth)))
    problems.push(`the strip in ${rowName} runs off the window`);
  if (slots.some((slot) => !slot.reached)) problems.push(`a slot in the strip in ${rowName} is covered`);
  if (!heading.reached) problems.push(`the strip's heading in ${rowName} is covered`);
  if (heading.y < 0) problems.push(`the strip's heading in ${rowName} runs off the top of the window`);
  if ([...everyCard, ...slots].some((card) => overlaps(card, heading)))
    problems.push(`the strip's heading ${where(heading)} in ${rowName} lies over a card or a slot`);
  if (line === 0 && offset > 15) {
    // (cards centred well below the row's border: the box stays around its slots, its heading in the room above them)
    if (heading.y < row.y - 1 || heading.bottom > Math.min(...slots.map((slot) => slot.y)) + 1)
      problems.push(`the strip's heading ${where(heading)} in ${rowName} is not between its top border and its slots`);
  } else if (line === 0) {
    if (!(heading.y < row.y && heading.bottom > row.y + 1))
      problems.push(
        `the strip's heading ${where(heading)} is not on the top border of ${rowName} (at ${Math.round(row.y)})`,
      );
  } else if (heading.y < strip.y - 4)
    problems.push(`the strip's heading in ${rowName}, in its line ${line}, reaches above it`);
  // (the tallest: a card stacked under another lies on its side)
  const cardHeight = cards.length > 0 ? Math.max(...cards.map((card) => card.height)) : Math.floor(fitted) || null;
  if (cardHeight !== null) {
    const top = rowName === 'support-opponent';
    const expected = line === 0 ? cardHeight - (top ? 4 : 0) : cardHeight - 9;
    const off = slots.filter((slot) => Math.abs(slot.height - expected) > 2);
    if (off.length > 0)
      problems.push(
        `the strip's slots in ${rowName} are ${Math.round(off[0].height)}px high beside its cards' ${Math.round(cardHeight)}px (line ${line})`,
      );
  }
  return { cards, slots, last: cards.filter((card) => card.y < strip.bottom).at(-1) ?? cards.at(-1) };
}

/** The person's page on a puzzle, and what went wrong on it by itself. */
class Seat {
  constructor(check, page, who) {
    this.check = check;
    this.page = page;
    this.who = who;
    this.errors = [];
    this.moves = [];
    this.shots = 0;
    /** Picks the server is expected to refuse (a check that makes a refusal says so). */
    this.refusals = 0;
    page.on('pageerror', (error) => this.errors.push(`page error: ${error.message.split('\n')[0]}`));
    page.on('console', (message) => {
      if (message.type() === 'error' && !/Failed to load resource/.test(message.text())) {
        this.errors.push(`console error: ${message.text().slice(0, 200)}`);
      }
    });
    page.on('response', (response) => {
      const { pathname } = new URL(response.url());
      if (!pathname.includes('/gemp-lotr-server/') || response.status() < 400) return;
      if (pathname.endsWith('/scenarios/start') && response.status() === 400 && this.refusals > 0) {
        this.refusals--;
        return;
      }
      this.errors.push(`HTTP ${response.status()} from ${pathname}`);
    });
    page.on('dialog', (dialog) => {
      this.errors.push(`the browser's own dialog: ${dialog.message()}`);
      dialog.accept();
    });
  }

  gameId() {
    return new URL(this.page.url()).searchParams.get('gameId');
  }

  log(line) {
    this.moves.push(line);
    if (VERBOSE) console.log(`      ${this.check}: ${line}`);
  }

  async shot(step) {
    fs.mkdirSync(OUT, { recursive: true });
    this.shots++;
    const name = `${this.check}-${String(this.shots).padStart(2, '0')}-${step}.png`;
    await this.page.screenshot({ path: path.join(OUT, name) }).catch(() => undefined);
    return name;
  }

  /** Starts a game of the puzzle (with picks: played; without: held) and opens the page on it. */
  async open(id, picks = null) {
    const started = await startScenario(this.who, { id, ...(picks ? { picks: JSON.stringify(picks) } : {}) });
    if (!started.gameId) throw new Error(`scenarios/start ${id} answered ${JSON.stringify(started)}`);
    this.log(`started ${id}: game ${started.gameId} (${started.mode})`);
    await this.page.goto(`${server}${ui.path}?gameId=${started.gameId}`);
    await this.mode(started.mode);
  }

  /** Waits for the puzzle bar to say the mode, and the page to be at rest. */
  async mode(mode) {
    await until(
      async () => (await this.page.locator(ui.bar).getAttribute('data-mode')) === mode,
      `the puzzle bar in ${mode} mode`,
      20000,
    );
    await sleep(400);
  }

  /** Opens a slot's chooser and waits for the server's word on its candidates. */
  async chooser(slot) {
    await this.page.locator(ui.slotButton(slot)).click();
    await this.page.locator(ui.chooser).waitFor();
    await until(
      async () => (await this.page.locator(`${ui.chooser} [data-checking]`).count()) === 0,
      "the chooser's cards checked",
    );
  }

  /** Opens a slot's search window, types a name (if any), and waits for the results. */
  async search(slot, name = null) {
    await this.chooser(slot);
    await this.page.locator(ui.chooserItem('search')).click();
    await this.page.locator(ui.search).waitFor();
    if (name !== null) {
      const field = this.page.locator(ui.searchName);
      await field.fill(name);
      await field.dispatchEvent('change');
    }
    await until(async () => (await this.page.locator(ui.searchCount).textContent())?.trim(), 'the search counted');
    await sleep(300);
  }

  /** Fills a slot from its search window with a card found by a name. */
  async fill(slot, name, blueprint) {
    this.log(`fill ${slot} with ${blueprint} from the search`);
    await this.search(slot, name);
    await this.page.locator(ui.searchCard(blueprint)).click();
    await until(async () => (await this.page.locator(ui.search).count()) === 0, 'the search window closed');
    await this.filled(slot, blueprint);
  }

  /** Waits for a slot to hold a card (null: to be empty). */
  async filled(slot, blueprint) {
    await until(
      async () =>
        blueprint === null
          ? (await this.page.locator(`${ui.slot(slot)}[data-filled]`).count()) === 0
          : (await this.page.locator(`${ui.slot(slot)} button[data-blueprint="${blueprint}"]`).count()) === 1,
      `slot ${slot} ${blueprint === null ? 'empty' : `holding ${blueprint}`}`,
    );
  }

  /** Submit, and waits for the fresh game in play mode. */
  async submit() {
    const before = this.gameId();
    await this.page.locator(ui.submit).click();
    await until(() => this.gameId() !== before, 'a fresh game after Submit', 20000);
    await this.mode('play');
    this.log(`submitted: game ${before} → ${this.gameId()}`);
  }

  /** The scripted game's info event for the game on the page, as the server sends it to the player. */
  async info() {
    const xml = await (await this.who.get(`/game/${this.gameId()}`)).text();
    const said = [...xml.matchAll(/scenario="([^"]*)"/g)]
      .map((match) =>
        JSON.parse(
          match[1]
            .replace(/&quot;/g, '"')
            .replace(/&lt;/g, '<')
            .replace(/&gt;/g, '>')
            .replace(/&apos;/g, "'")
            .replace(/&amp;/g, '&'),
        ),
      )
      .filter((event) => event.type === 'info');
    return said.at(-1) ?? null;
  }

  /** Waits for the game to ask something of the person (or to end): the alert's text, or a dialog. */
  async asked() {
    return until(
      async () => {
        if ((await this.page.locator(ui.panel).count()) > 0) return 'ended';
        if ((await this.page.locator(ui.choice).count()) > 0) return 'choice';
        const alert = (await this.page.locator(ui.alert).textContent())?.trim();
        return alert ? alert : null;
      },
      'a decision or the end',
      20000,
    );
  }

  /**
   * Gives the person's answers as a solution's `answers` write them (`use(x)`, `play(x)`, `choose(x)`, `option(text)`,
   * `assign(a: b, c: d)`, `pass`), each card by its blueprint (`cards`: name → blueprint), on the page as a player
   * would: a click on the card offered, the choice's button, the minion then its character.
   */
  async play(answers, cards) {
    for (const answer of answers) {
      await this.asked();
      this.log(`answer ${answer}`);
      const [, word, inside] = /^(\w+)(?:\((.*)\))?$/.exec(answer.trim()) ?? [];
      if (word === 'pass') {
        await this.page.locator(ui.decisionButton('Pass')).click();
      } else if (word === 'option') {
        await this.page.locator(ui.choice).filter({ hasText: inside }).first().click();
      } else if (word === 'assign') {
        for (const pair of inside.split(',')) {
          const [character, minion] = pair.split(':').map((name) => name.trim());
          await this.page.locator(ui.offered(cards[minion])).first().click();
          await this.page.mouse.move(2, 2);
          await this.page.locator(ui.offered(cards[character])).first().click();
          await this.page.mouse.move(2, 2);
        }
        await this.page.locator(ui.decisionButton('Done')).click();
      } else {
        const blueprint = cards[inside];
        await until(async () => (await this.page.locator(ui.offered(blueprint)).count()) > 0, `${inside} offered`);
        await this.page.locator(ui.offered(blueprint)).first().click();
        await this.page.mouse.move(2, 2);
        // (a card with several actions: the first; a card chosen in a choice that waits for Done: Done)
        await sleep(300);
        if ((await this.page.locator(ui.actionMenu).count()) > 0)
          await this.page.locator(ui.actionMenu).first().click();
        if ((await this.page.locator(`${ui.card(blueprint)}[data-mark="selected"]`).count()) > 0) {
          await this.page.locator(ui.decisionButton('Done')).click();
        }
      }
      await sleep(700);
    }
  }

  /** Passes, and gives each wound or choice to the first card offered, until the end panel. */
  async playOn(max = 40) {
    for (let moves = 0; moves < max; moves++) {
      const asked = await this.asked();
      if (asked === 'ended') return;
      if (asked === 'choice') {
        await this.page.locator(ui.choice).first().click();
      } else if ((await this.page.locator(ui.decisionButton('Pass')).count()) > 0) {
        await this.page.locator(ui.decisionButton('Pass')).click();
      } else if ((await this.page.locator('.gd-game__table [data-mark="selectable"]').count()) > 0) {
        await this.page.locator('.gd-game__table [data-mark="selectable"]').first().click();
        await sleep(300);
        if ((await this.page.locator('.gd-game__table [data-mark="selected"]').count()) > 0) {
          await this.page.locator(ui.decisionButton('Done')).click();
        }
      } else if ((await this.page.locator(ui.decisionButtons).count()) > 0) {
        await this.page.locator(ui.decisionButtons).first().click();
      }
      this.log(`played on at "${asked}"`);
      await sleep(700);
    }
    throw new Error(`no end panel after ${max} moves`);
  }

  /** The end panel: its result, heading, body text and buttons. */
  async ending() {
    const panel = this.page.locator(ui.panel);
    await panel.waitFor({ timeout: 30000 });
    return {
      result: await panel.getAttribute('data-result'),
      heading: (await panel.locator('h2').textContent()).trim(),
      body: (await panel.locator('.gd-scenario-panel__body').textContent()).trim(),
      buttons: (await panel.locator('button[data-panel-button]').allTextContents()).map((text) => text.trim()),
    };
  }
}

/** Puzzle 10's published key, as its solution's answers have it, and its cards. */
const KEY_10 = ['use(condition)', 'option(Make the minion archery total -3)', 'choose(ally)', 'choose(ally)'];
const CARDS_10 = { condition: PARAPET, ally: ALDOR };

/** An opening for puzzle 10: the title and the scene, pointing at Éomer, and then the objective. */
const OPENING_10 = `	opening: [
		{
			header: Defending the Keep
			text: "*A Decipher Playmat Puzzle.* [Read the original](https://example.org/defending-the-keep). Your fellowship holds the Hornburg against three Uruk-hai troops."
			anchor: card:eomer
		}
		{
			header: The objective
			text: "**Choose the condition and the ally that keep every companion alive through this archery phase.**"
		}
	]
`;
const withOpening = (text) => text.replace(/^\tsteps: \[/m, `${OPENING_10}\tsteps: [`);

/** What the bubble says: its heading and its count ("1 / 2"), or null with none up. */
async function bubbleSays(page) {
  if ((await page.locator(ui.bubble).count()) === 0) return null;
  const title =
    (
      await page
        .locator(ui.bubbleTitle)
        .textContent()
        .catch(() => '')
    )?.trim() ?? '';
  const count =
    (
      await page
        .locator(ui.bubbleCount)
        .textContent()
        .catch(() => '')
    )?.trim() ?? '';
  return `${title}${count ? ` (${count.replace(/\s+/g, ' ')})` : ''}`;
}

/**
 * The parked note as the page shows it: null when it is not in the page; else whether it is hidden, folded and
 * placed, its heading and words, and every card, slot, button or counter of the page it lies over.
 */
async function parkedNote(page) {
  return page.evaluate((selector) => {
    const note = document.querySelector(selector);
    if (!note) return null;
    const box = note.getBoundingClientRect();
    const over = [
      ...document.querySelectorAll(
        'gemp-game [data-card-id], gd-puzzle-slot, .gd-puzzle-strip, button, a[href], [data-stat], gd-game-alert',
      ),
    ]
      .filter((element) => !note.contains(element))
      .filter((element) => {
        const its = element.getBoundingClientRect();
        return (
          its.width > 0 &&
          its.height > 0 &&
          its.left < box.right &&
          its.right > box.left &&
          its.top < box.bottom &&
          its.bottom > box.top
        );
      })
      .map((element) => element.getAttribute('data-card-id') ?? element.getAttribute('data-slot') ?? element.tagName);
    // (what it points at: under its arrow's tip, or at the far end of its line)
    const arrow = note.querySelector('.gd-scenario-parked__arrow')?.getBoundingClientRect();
    const line = document.querySelector('svg.gd-scenario-parked__pointer line');
    const tip = arrow
      ? { x: arrow.left + arrow.width / 2, y: arrow.top + 2 }
      : line
        ? { x: Number(line.getAttribute('x2')), y: Number(line.getAttribute('y2')) }
        : null;
    const submit = document.querySelector('gd-puzzle-bar button[data-puzzle-bar="submit"]')?.getBoundingClientRect();
    const near = (rect, point) =>
      !!rect &&
      !!point &&
      point.x >= rect.left - 2 &&
      point.x <= rect.right + 2 &&
      point.y >= rect.top - 16 &&
      point.y <= rect.bottom + 16;
    return {
      pointer: arrow ? 'arrow' : line ? 'line' : null,
      atSubmit: near(submit, tip),
      hidden: note.hidden,
      folded: note.hasAttribute('data-folded'),
      placed: note.hasAttribute('data-placed'),
      title: note.querySelector('.gd-scenario-parked__title')?.textContent?.trim() ?? '',
      body: note.querySelector('.gd-scenario-parked__body')?.textContent?.trim() ?? null,
      foot: note.querySelector('.gd-scenario-parked__foot')?.textContent?.trim() ?? null,
      box: { left: box.left, top: box.top, width: box.width, height: box.height },
      over,
    };
  }, ui.parked);
}

/**
 * The parked note is up, placed, and lies over nothing; where `title` is given, headed so. Answers what parkedNote
 * read, or null.
 */
async function expectParked(page, problems, where, title = null) {
  const note = await until(async () => {
    const read = await parkedNote(page);
    return read?.placed && !read.hidden ? read : null;
  }, `the parked note ${where}`).catch(() => null);
  if (!note) {
    problems.push(`no parked note ${where}`);
    return null;
  }
  if (title !== null && note.title !== title) problems.push(`the parked note ${where} is headed "${note.title}"`);
  if (note.over.length > 0) problems.push(`the parked note ${where} lies over ${note.over.join(', ')}`);
  return note;
}

/**
 * Nothing under the parked note is out of reach: put over a slot of the table, the slot is what is at the middle of
 * its words (the note lets the pointer through), and a click there opens the slot's chooser; the note gives way to
 * the chooser and is back, out of the way again, once it closes.
 */
async function clickThroughParked(page, problems, slot) {
  const at = await page.evaluate(
    ({ note, slot }) => {
      const parked = document.querySelector(note);
      const target = document.querySelector(slot)?.getBoundingClientRect();
      const body = parked?.querySelector('.gd-scenario-parked__body');
      if (!parked || !target || !body) return null;
      // (its words over the slot's middle)
      const words = body.getBoundingClientRect();
      const left =
        parked.getBoundingClientRect().left + (target.left + target.width / 2 - (words.left + words.width / 2));
      const top =
        parked.getBoundingClientRect().top + (target.top + target.height / 2 - (words.top + words.height / 2));
      // (where the page put it, to be put back after the click)
      parked.dataset['checkWas'] = JSON.stringify([
        parked.style.getPropertyValue('--gd-left'),
        parked.style.getPropertyValue('--gd-top'),
      ]);
      parked.style.setProperty('--gd-left', `${left}px`);
      parked.style.setProperty('--gd-top', `${top}px`);
      const x = target.left + target.width / 2;
      const y = target.top + target.height / 2;
      const hit = document.elementFromPoint(x, y);
      return { x, y, onNote: !!hit?.closest('section.gd-scenario-parked'), onSlot: !!hit?.closest('gd-puzzle-slot') };
    },
    { note: ui.parked, slot: `${ui.slot(slot)} > .gd-puzzle-slot__face` },
  );
  if (!at) {
    problems.push('the parked note could not be put over a slot');
    return;
  }
  if (at.onNote || !at.onSlot) problems.push(`a slot under the parked note's words is not what is clicked there`);
  await page.mouse.click(at.x, at.y);
  // (the note back where the page put it: the page places it again only when its place changes)
  await page.evaluate((note) => {
    const parked = document.querySelector(note);
    const [left, top] = JSON.parse(parked.dataset['checkWas']);
    parked.style.setProperty('--gd-left', left);
    parked.style.setProperty('--gd-top', top);
    delete parked.dataset['checkWas'];
  }, ui.parked);
  await page
    .locator(ui.chooser)
    .waitFor({ timeout: 5000 })
    .catch(() => problems.push("a click through the parked note opened no slot's chooser"));
  await sleep(400);
  // (the objective is read while choosing: it stays up, clear of the chooser)
  const beside = await noteBeside(page, ui.chooser);
  if (beside) problems.push(`with the slot's chooser open, ${beside}`);
  await page.keyboard.press('Escape');
  await until(async () => (await page.locator(ui.chooser).count()) === 0, 'the chooser closed');
  await expectParked(page, problems, 'after the chooser closed');
}

/**
 * What is wrong with the parked note beside what is open (`selector`: a chooser, the search window), or null: it is to
 * be on the page (unfolded, or folded to its tab by itself where there is no room) and clear of it; folded by itself
 * it may lie on its edge.
 */
async function noteBeside(page, selector) {
  await sleep(600);
  return page.evaluate(
    ({ note, selector }) => {
      const parked = document.querySelector(note);
      const open = document.querySelector(selector);
      if (!open) return `there is no ${selector}`;
      if (!parked || parked.hidden || !parked.hasAttribute('data-placed')) return 'the parked note is not on the page';
      const a = parked.getBoundingClientRect();
      const b = open.getBoundingClientRect();
      const x = Math.min(a.right, b.right) - Math.max(a.left, b.left);
      const y = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
      const over = x > 0 && y > 0 ? x * y : 0;
      if (over === 0) return null;
      // (its tab over the window's edge, where it folded itself for want of room)
      if (parked.hasAttribute('data-auto-folded') && over < 0.25 * a.width * a.height + 1) return null;
      return `the parked note lies over it (${Math.round(over)} px²${parked.hasAttribute('data-auto-folded') ? ', folded' : ''})`;
    },
    { note: ui.parked, selector },
  );
}

/**
 * A chooser's long list as the page draws it: its rows (headings and cards) each at its whole height and none over the
 * next, the list scrolling inside the chooser, the chooser inside the window, and Search… in view in it.
 */
async function chooserRows(page) {
  return page.evaluate(() => {
    const chooser = document.querySelector('.gd-edit-chooser');
    const list = chooser?.querySelector('gd-chooser-cards');
    if (!chooser || !list) return { problem: 'no chooser with a list of cards' };
    const rows = [...list.children];
    // (the list at its top: a heading that stays at the top as its cards scroll is in its own place then)
    list.scrollTop = 0;
    const boxes = rows.map((row) => row.getBoundingClientRect());
    const squeezed = rows.filter((row) => row.scrollHeight > row.clientHeight + 1 || row.clientHeight < 16).length;
    let overlapping = 0;
    for (let i = 1; i < boxes.length; i++) if (boxes[i].top < boxes[i - 1].bottom - 0.5) overlapping++;
    const c = chooser.getBoundingClientRect();
    const search = chooser.querySelector('[data-chooser="search"]').getBoundingClientRect();
    return {
      rows: rows.length,
      heights: [...new Set(boxes.map((box) => Math.round(box.height)))],
      squeezed,
      overlapping,
      scrolls: list.scrollHeight > list.clientHeight + 1,
      inWindow: c.top >= 0 && c.bottom <= innerHeight + 0.5 && c.left >= 0 && c.right <= innerWidth + 0.5,
      box: `${Math.round(c.left)},${Math.round(c.top)}..${Math.round(c.right)},${Math.round(c.bottom)} of ${innerWidth}x${innerHeight}`,
      searchSeen: search.height > 0 && search.top >= c.top - 0.5 && search.bottom <= c.bottom + 0.5,
    };
  });
}

/** Whether the focused element is in view inside the chooser's list. */
async function focusedInList(page) {
  return page.evaluate(() => {
    const focused = document.activeElement;
    const list = document.querySelector('.gd-edit-chooser gd-chooser-cards');
    if (!focused || !list || !list.contains(focused)) return false;
    const a = focused.getBoundingClientRect();
    const b = list.getBoundingClientRect();
    return a.top >= b.top - 0.5 && a.bottom <= b.bottom + 0.5;
  });
}

const CHECKS = {
  /**
   * Puzzle 10 with an opening: read over the held board by itself (the slots held off meanwhile), Next then Continue,
   * then Choosing; again from Briefing in the menu, and again on a reload; not again after Submit, though Briefing is
   * still there.
   */
  async briefing(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 10, 'briefing', withOpening);
    await seat.open(id);
    const first = await until(() => bubbleSays(page), 'the opening on the held page');
    if (!first.startsWith('Defending the Keep')) problems.push(`the first bubble says "${first}"`);
    if (!/1\s*\/\s*2|1 of 2/.test(first)) problems.push(`the first bubble's count is "${first}"`);
    await seat.shot('briefing-first');
    // Its link is in the scenario's link colour (not the browser's dark blue) and opens in a new tab, the game staying
    const link = page.locator(`${ui.bubble} .gd-scenario-bubble__body a`);
    const drawn = await link.evaluate((a) => ({
      target: a.getAttribute('target'),
      rel: a.getAttribute('rel') ?? '',
      color: getComputedStyle(a).color,
      wanted: getComputedStyle(document.documentElement).getPropertyValue('--theme-game-scenario-link').trim(),
    }));
    const hex = (rgb) =>
      '#' +
      (rgb.match(/\d+/g) ?? [])
        .slice(0, 3)
        .map((n) => Number(n).toString(16).padStart(2, '0'))
        .join('');
    if (drawn.target !== '_blank' || !drawn.rel.includes('noopener'))
      problems.push(`the bubble's link has target "${drawn.target}", rel "${drawn.rel}"`);
    if (hex(drawn.color) !== drawn.wanted.toLowerCase())
      problems.push(`the bubble's link is drawn ${drawn.color}, not the theme's ${drawn.wanted}`);
    const here = page.url();
    const [opened] = await Promise.all([page.context().waitForEvent('page', { timeout: 5000 }), link.click()]);
    await opened.close().catch(() => undefined);
    if (page.url() !== here) problems.push('the link took the page away from the game');
    if (!(await bubbleSays(page))?.startsWith('Defending the Keep')) problems.push('the link took the bubble down');
    // The slots are held off while it is read
    await page.locator(ui.slotButton('condition')).click();
    await sleep(300);
    if ((await page.locator(ui.chooser).count()) > 0) problems.push("a slot's chooser opened under the opening");
    if ((await page.locator(ui.bubbleNext).textContent()).trim() !== 'Next')
      problems.push('the first bubble has no Next');
    await page.locator(ui.bubbleNext).click();
    const last = await until(async () => {
      const says = await bubbleSays(page);
      return says?.startsWith('The objective') ? says : null;
    }, 'the objective');
    if ((await page.locator(ui.bubbleNext).textContent()).trim() !== 'Continue')
      problems.push(`the last bubble's button is not Continue (${last})`);
    // (the page says to Submit under the last message: no author writes it)
    const said = (
      await page
        .locator(ui.bubbleSubmit)
        .textContent()
        .catch(() => null)
    )?.trim();
    if (said !== SUBMIT_LINE) problems.push(`the last bubble says "${said}" under its words, not the Submit line`);
    await seat.shot('briefing-last');
    await page.locator(ui.bubbleNext).click();
    await until(async () => (await page.locator(ui.bubble).count()) === 0, 'the bubble gone');
    if ((await page.locator(ui.barMode).textContent()).trim() !== 'Choosing') problems.push('not Choosing after it');
    // The last message stays parked, out of the way, holding nothing
    const parked = await expectParked(page, problems, 'after the opening', 'The objective');
    if (parked && !parked.body?.startsWith('Choose the condition and the ally'))
      problems.push(`the parked note says "${parked.body}"`);
    if (parked && parked.foot !== SUBMIT_LINE) problems.push(`the parked note's footer is "${parked.foot}"`);
    if (parked && (!parked.pointer || !parked.atSubmit))
      problems.push(`the parked note points ${parked.pointer ? 'elsewhere' : 'nowhere'}, not at Submit`);
    await seat.shot('briefing-parked');
    await clickThroughParked(page, problems, 'condition');
    // The search window open: the objective stays up beside it
    await seat.search('condition');
    const besideSearch = await noteBeside(page, ui.search);
    if (besideSearch) problems.push(`with the search window open, ${besideSearch}`);
    await seat.shot('briefing-parked-search');
    await page.locator(ui.searchClose).click();
    await until(async () => (await page.locator(ui.search).count()) === 0, 'the search window shut');
    await expectParked(page, problems, 'after the search window shut');
    // Again from the menu (the parked note giving way while it is read)
    if ((await page.locator(ui.briefing).count()) !== 1) problems.push('no Briefing in the menu while choosing');
    await seat.shot('briefing-menu');
    await page.locator(ui.briefing).click();
    const again = await until(() => bubbleSays(page), 'the opening from Briefing');
    if (!again.startsWith('Defending the Keep')) problems.push(`Briefing opened "${again}"`);
    const underBriefing = await parkedNote(page);
    if (underBriefing) problems.push('the parked note stayed up while Briefing was read');
    await page.locator(ui.bubbleNext).click();
    await page.locator(ui.bubbleNext).click();
    await until(async () => (await page.locator(ui.bubble).count()) === 0, 'the bubble gone again');
    // Folded to a tab, and so it stays for the sitting (a reload)
    await expectParked(page, problems, 'after Briefing');
    await page.locator(ui.parkedFold).click();
    const folded = await until(async () => {
      const read = await parkedNote(page);
      return read?.folded && read.placed ? read : null;
    }, 'the parked note folded');
    if (folded.body !== null || folded.foot !== null) problems.push('the folded parked note still shows its words');
    if (folded.pointer) problems.push('the folded parked note still points at Submit');
    if (folded.over.length > 0) problems.push(`the folded parked note lies over ${folded.over.join(', ')}`);
    await seat.shot('briefing-parked-folded');
    // A reload is another arrival at the held puzzle
    await page.reload();
    await seat.mode('edit');
    const reloaded = await until(() => bubbleSays(page), 'the opening after a reload');
    if (!reloaded.startsWith('Defending the Keep')) problems.push(`after a reload the bubble says "${reloaded}"`);
    await page.locator(ui.bubbleNext).click();
    await page.locator(ui.bubbleNext).click();
    await until(async () => (await page.locator(ui.bubble).count()) === 0, 'the bubble gone after the reload');
    const kept = await expectParked(page, problems, 'after the reload');
    if (kept && !kept.folded) problems.push('the parked note is not folded after a reload');
    await page.locator(ui.parkedFold).click();
    await until(async () => (await parkedNote(page))?.body?.startsWith('Choose the condition'), 'the note unfolded');
    // Submit: the game built with the picks does not show it by itself; Briefing still reads it
    await seat.fill('condition', 'parapet', PARAPET);
    await seat.fill('ally', 'aldor', ALDOR);
    await seat.submit();
    await sleep(1500);
    const after = await bubbleSays(page);
    if (after?.startsWith('Defending the Keep') || after?.startsWith('The objective'))
      problems.push(`the opening was shown again after Submit ("${after}")`);
    if ((await page.locator(ui.briefing).count()) !== 1) problems.push('no Briefing in the menu while playing');
    // (the objective is still parked in the game built with the picks)
    const inPlay = await expectParked(page, problems, 'in play', 'The objective');
    if (inPlay && (inPlay.foot !== null || inPlay.pointer))
      problems.push(`in play the parked note says "${inPlay.foot}" and points ${inPlay.pointer ?? 'nowhere'}`);
    await seat.shot('briefing-after-submit');
    await page.locator(ui.briefing).click();
    const playing = await until(() => bubbleSays(page), 'the opening from Briefing in play');
    if (!playing.startsWith('Defending the Keep')) problems.push(`Briefing in play opened "${playing}"`);
    await page.locator(ui.bubbleNext).click();
    await page.locator(ui.bubbleNext).click();
    // Change cards: the held puzzle again, its opening not shown by itself
    await seat.playOn().catch(() => undefined);
    if ((await page.locator(ui.panelButton('Change cards')).count()) > 0) {
      const before = seat.gameId();
      await page.locator(ui.panelButton('Change cards')).click();
      await until(() => seat.gameId() !== before, 'the held puzzle after Change cards', 20000);
      await seat.mode('edit');
      await sleep(1500);
      if ((await page.locator(ui.bubble).count()) > 0) problems.push('the opening was shown again after Change cards');
      table.note = 'Change cards checked';
    } else {
      table.note = 'no Change cards on the ending';
    }
  },

  /** Puzzle 10 opened held: its slots on the table, the bar, no decision, Submit off, Undo absent, right-click info. */
  async held(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 10, 'held'));
    await seat.shot('held');
    if ((await page.locator(ui.game).getAttribute('data-edit')) !== 'edit')
      problems.push('the page is not in edit mode');
    if ((await page.locator(ui.barMode).textContent()).trim() !== 'Choosing')
      problems.push('the bar does not say Choosing');
    const slots = await page
      .locator(ui.slots)
      .evaluateAll((all) =>
        all.map((slot) => `${slot.dataset.slot}:${slot.closest('[data-row]')?.getAttribute('data-row')}`),
      );
    if (slots.join() !== 'condition:support-player,ally:support-player')
      problems.push(`the slots are ${slots.join()}, not both in the support row`);
    const labels = await page.locator(`${ui.slots} .gd-puzzle-slot__label`).allTextContents();
    if (labels.map((text) => text.trim()).join('|') !== 'a Rohan condition|a Rohan ally')
      problems.push(`the slots are labelled ${labels.join('|')}`);
    if ((await page.locator(ui.spots).count()) > 0) problems.push("the sandbox's open spots show in a puzzle");
    if ((await page.locator(ui.strip).count()) > 0) problems.push('a slots strip with no slot away from its place');
    if (!(await page.locator(ui.submit).isDisabled())) problems.push('Submit is enabled with the slots empty');
    const title = await page.locator(ui.submit).getAttribute('title');
    if (title !== 'Still empty: a Rohan condition, a Rohan ally') problems.push(`Submit's title is "${title}"`);
    if ((await page.locator(ui.restart).count()) > 0) problems.push('Start again is offered while choosing');
    // Nobody is asked anything: no decision, no buttons, no hand card offered, no bubble
    const alert = (await page.locator(ui.alert).textContent()).trim();
    if (alert !== '') problems.push(`the held puzzle shows a decision: "${alert}"`);
    if ((await page.locator(ui.decisionButtons).count()) > 0) problems.push('the held puzzle shows decision buttons');
    if ((await page.locator('.gd-game__table [data-mark]').count()) > 0)
      problems.push('cards are offered to be played');
    if ((await page.locator('.gd-scenario-bubble').count()) > 0) problems.push('a bubble is up');
    // (no opening: the parked note is the Submit line alone, pointing at Submit)
    const hint = await expectParked(page, problems, 'with no opening');
    if (hint && (hint.body !== null || hint.foot !== SUBMIT_LINE || !hint.atSubmit))
      problems.push(
        `with no opening the parked note says "${hint.body}" / "${hint.foot}", at Submit: ${hint.atSubmit}`,
      );
    // Undo is off in a puzzle (as the file leaves it)
    if ((await page.locator(ui.undoButton).count()) > 0) problems.push('the Undo button shows');
    await page.locator(ui.tab('options')).click();
    if ((await page.locator(ui.revert).count()) > 0) problems.push('Revert is offered in a puzzle');
    // Right-click is a card's details here: the cards are not changed by hand
    await page.locator(ui.card('4_267')).first().click({ button: 'right' });
    await page
      .locator(ui.cardInfo)
      .waitFor()
      .catch(() => problems.push('right-click showed no card information'));
    if ((await page.locator(ui.editMenu).count()) > 0) problems.push("right-click opened the sandbox's card menu");
    await page.keyboard.press('Escape');
    const info = await seat.info();
    if (info?.mode !== 'edit' || info.level !== 'puzzle' || info.slots?.length !== 2)
      problems.push(`the server's info says ${JSON.stringify({ mode: info?.mode, level: info?.level })}`);
  },

  /** The bounded search: its bound shown and fixed; a card outside it is not found, and refused in the server's words. */
  async bound(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 10, 'bound');
    await seat.open(id);
    await seat.search('condition');
    await seat.shot('search');
    const bound = page.locator(ui.searchBound);
    if ((await bound.textContent()).trim() !== 'a Rohan condition') problems.push('the bound is not labelled');
    const filter = await bound.getAttribute('title');
    const titled =
      'Pool: set:1-6\nBound: culture:ROHAN cardtype:CONDITION\nPlace: cardtype:CONDITION,POSSESSION,ARTIFACT,ALLY,FOLLOWER';
    if (filter !== titled) problems.push(`the search's bound is "${filter}"`);
    // The server searches inside the pool and the bound, so the person's fields can only narrow it: only the card
    // type the bound fixes is not offered (a select offering others would only confuse)
    if ((await page.locator(ui.searchField('cardType')).count()) > 0) problems.push('the cardType field is offered');
    for (const field of ['set', 'block']) {
      if ((await page.locator(ui.searchField(field)).count()) === 0) problems.push(`the ${field} field is not offered`);
    }
    const count = (await page.locator(ui.searchCount).textContent()).trim();
    if (!/ of \d+$/.test(count)) problems.push(`the bounded search found "${count}"`);
    // Aldor (a Rohan ally) cannot be found by the condition slot's search
    await page.locator(ui.searchName).fill('aldor');
    await page.locator(ui.searchName).dispatchEvent('change');
    await until(async () => (await page.locator(ui.searchCount).textContent()).trim() === 'No cards', 'no Aldor');
    await seat.shot('aldor-not-found');
    // Sent anyway (the page's own request carrying Aldor, as an old page could): refused in the server's words
    const asked = await (
      await seat.who.post('/scenarios/picks', { id, picks: JSON.stringify({ condition: ALDOR }) })
    ).json();
    const words = asked.picks?.condition?.why;
    if (!words || asked.picks.condition.fits)
      problems.push(`the server took Aldor as a condition (${JSON.stringify(asked)})`);
    await page.locator(ui.searchName).fill('parapet');
    await page.locator(ui.searchName).dispatchEvent('change');
    await page.locator(ui.searchCard(PARAPET)).waitFor();
    await page.route('**/scenarios/picks', (route) => {
      const body = new URLSearchParams(route.request().postData() ?? '');
      body.set('picks', JSON.stringify({ condition: ALDOR }));
      return route.continue({ postData: body.toString() });
    });
    await page.locator(ui.searchCard(PARAPET)).click();
    const said = await until(async () => (await page.locator(ui.searchProblem).textContent())?.trim(), 'the refusal');
    if (said !== words) problems.push(`the search says "${said}", not the server's "${words}"`);
    await seat.shot('refused');
    await page.unroute('**/scenarios/picks');
    if ((await page.locator(`${ui.slot('condition')}[data-filled]`).count()) > 0)
      problems.push('the refused card was put in');
    // The chooser's Recent holds only what the server says the slot takes (Aldor is remembered, not offered here)
    await page.locator(ui.searchClose).click();
    await page.evaluate(
      ([aldor, parapet]) =>
        localStorage.setItem(
          'gemp-edit-recent',
          JSON.stringify([
            { blueprintId: aldor, name: 'Aldor', type: 'ALLY' },
            { blueprintId: parapet, name: 'Parapet', type: 'CONDITION' },
          ]),
        ),
      [ALDOR, PARAPET],
    );
    await page.reload();
    await seat.mode('edit');
    await seat.chooser('condition');
    const recent = await page
      .locator(`${ui.chooser} [data-chooser="recent"]`)
      .evaluateAll((items) => items.map((item) => item.dataset.blueprint));
    if (recent.join() !== PARAPET) problems.push(`the condition slot's Recent offers ${recent.join() || 'nothing'}`);
    await seat.shot('recent-held');
    await page.keyboard.press('Escape');
  },

  /**
   * Each slot's search opens with every filter cleared: the condition's narrowed by a name no Rohan ally has, the ally's
   * opened next shows its cards (Aldor among them) with the name empty; the device's remembered filters (the sandbox's
   * and the authoring tool's) are left as they were.
   */
  async fresh(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 10, 'fresh'));
    await page.evaluate(() => localStorage.setItem('gemp-edit-search', JSON.stringify({ name: 'gandalf' })));
    await seat.search('condition', 'parapet');
    await page.locator(ui.searchCard(PARAPET)).waitFor();
    await seat.shot('first-narrowed');
    await page.locator(ui.searchClose).click();
    await until(async () => (await page.locator(ui.search).count()) === 0, 'the search window closed');
    await seat.search('ally');
    await seat.shot('second-cleared');
    const name = await page.locator(ui.searchName).inputValue();
    if (name !== '') problems.push(`the ally's search opened with the name "${name}" from the condition's`);
    const count = (await page.locator(ui.searchCount).textContent()).trim();
    if (!/ of \d+$/.test(count)) problems.push(`the ally's search found "${count}"`);
    if ((await page.locator(ui.searchCard(ALDOR)).count()) === 0) problems.push("Aldor is not in the ally's search");
    const kept = await page.evaluate(() => localStorage.getItem('gemp-edit-search'));
    if (kept !== JSON.stringify({ name: 'gandalf' })) problems.push(`the remembered filters became ${kept}`);
    table.note = `the ally's search: ${count}`;
  },

  /** Fill from the search, from Recent; replace; empty; Submit only once all are filled; Submit plays with the picks. */
  /**
   * Another player watches the puzzle held for its cards (watching.mjs): a table being played in the hall ("Puzzle",
   * its title, "Choosing cards"), Spectate opens it; the spectator sees the board and none of the player's own (no
   * slot, no bar), has no field to talk in (and the server refuses their message), and their coming says nothing in
   * the player's chat. The player fills the slots and submits: the spectator is taken along to the game built with
   * them.
   */
  async watch(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 10, 'watch'));
    const held = seat.gameId();
    const watcher = await watcherSession(server, password);
    const stands = await pageFor(browser, server, watcher.who, DEVICES.pc, table.theme);
    table.cleanup.push(() => stands.context().close());
    stands.on('pageerror', (error) => problems.push(`spectator's page error: ${error.message.split('\n')[0]}`));
    const shot = (step) => stands.screenshot({ path: path.join(OUT, `${seat.check}-spectator-${step}.png`) });

    const row = await hallRow(stands, server, held);
    await shot('hall');
    expectRow(row, { kind: 'Puzzle', title: 'Defending the Keep', player: PLAYER, gameId: held }, problems);
    if (row && row.cells[2] !== 'Choosing cards') problems.push(`the held puzzle's status says "${row.cells[2]}"`);
    if (!row?.href) return;
    await expectSpectator(stands, server, watcher.who, held, row.href, problems, {
      allowed: ['.gd-puzzle-slot'],
      opponent: rowOpponent(row),
    });
    await expectPersonsSide(stands, problems);
    await shot('watching');
    await expectQuietChat(page, watcher.name, problems);

    // The slots as the solver fills them, read-only: empty, the card once picked, empty again once cleared
    for (const slot of ['ally', 'condition']) {
      const now = await slotBecomes(stands, slot, 'empty');
      if (now !== 'empty') problems.push(`the spectator's ${slot} slot shows ${now}, not an empty slot`);
    }
    await stands.locator('.gd-puzzle-slot[data-slot="ally"] .gd-puzzle-slot__face > *').first().click();
    await sleep(500);
    if (await stands.locator('.gd-edit-chooser, dialog[data-dialog="edit-search"][open]').count())
      problems.push("pressing a slot opened a chooser on the spectator's page");
    await seat.fill('ally', 'aldor', ALDOR);
    const picked = await slotBecomes(stands, 'ally', ALDOR);
    if (picked !== ALDOR) problems.push(`after the solver picked Aldor the spectator's ally slot shows ${picked}`);
    await shot('picked');
    await seat.chooser('ally');
    await page.locator(ui.chooserItem('empty')).click();
    await seat.filled('ally', null);
    const cleared = await slotBecomes(stands, 'ally', 'empty');
    if (cleared !== 'empty') problems.push(`after the solver emptied the ally slot the spectator's shows ${cleared}`);
    await seat.fill('ally', 'aldor', ALDOR);
    await seat.fill('condition', 'parapet', PARAPET);
    await slotBecomes(stands, 'condition', PARAPET);
    await shot('filled');
    // Nothing of what is the solver's alone: its solution, its steps, Submit
    const shown = (await stands.locator('gemp-game').textContent()) ?? '';
    for (const secret of ['the two arrows left go on Aldor', 'published', 'Submit', 'Change cards'])
      if (shown.includes(secret)) problems.push(`the spectator's page shows "${secret}"`);
    await seat.shot('watched');
    await seat.submit();
    const there = await followed(stands, held);
    if (there !== seat.gameId()) problems.push(`after Submit the spectator is at game ${there}, not ${seat.gameId()}`);
    else await stands.locator('gemp-game[data-spectator]').waitFor({ timeout: 15000 });
    await sleep(1500);
    for (const blueprint of [PARAPET, ALDOR]) {
      if ((await stands.locator(ui.card(blueprint)).count()) === 0)
        problems.push(`the spectator does not see ${blueprint} after Submit`);
    }
    await expectPersonsSide(stands, problems, ' after Submit');
    await shot('followed');
    // Change cards: the spectator comes back with the solver to the puzzle held again, the cards just tried in its slots
    // as on the solver's page
    const built = seat.gameId();
    await page.locator(ui.change).click();
    await page
      .locator(ui.confirmButton('ok'))
      .click({ timeout: 5000 })
      .catch(() => undefined);
    await seat.mode('edit');
    const back = await followed(stands, built);
    if (back !== seat.gameId())
      problems.push(`after Change cards the spectator is at game ${back}, not ${seat.gameId()}`);
    await seat.filled('ally', ALDOR);
    await seat.filled('condition', PARAPET);
    for (const [slot, blueprint] of [
      ['ally', ALDOR],
      ['condition', PARAPET],
    ]) {
      const again = await slotBecomes(stands, slot, blueprint);
      if (again !== blueprint) problems.push(`after Change cards the spectator's ${slot} slot shows ${again}`);
    }
    await expectPersonsSide(stands, problems, ' after Change cards');
    await shot('changed');
    table.note = `watched game ${held}, followed to ${there}, then back to ${back}`;
  },

  async fill(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 10, 'fill'));
    await seat.fill('ally', 'aldor', ALDOR);
    if (!(await page.locator(ui.submit).isDisabled())) problems.push('Submit is enabled with a slot empty');
    if ((await page.locator(ui.submit).getAttribute('title')) !== 'Still empty: a Rohan condition')
      problems.push('Submit does not say the condition is missing');
    // Replace: Armory, then Parapet over it
    await seat.fill('condition', 'armory', ARMORY);
    await seat.shot('filled');
    if (await page.locator(ui.submit).isDisabled()) problems.push('Submit is off with every slot filled');
    await seat.fill('condition', 'parapet', PARAPET);
    // Empty the ally, then fill it again from Recent
    await seat.chooser('ally');
    await seat.shot('chooser');
    await page.locator(ui.chooserItem('empty')).click();
    await seat.filled('ally', null);
    if (!(await page.locator(ui.submit).isDisabled())) problems.push('Submit is enabled after emptying a slot');
    await seat.chooser('ally');
    const recent = await page
      .locator(`${ui.chooser} [data-chooser="recent"]`)
      .evaluateAll((items) => items.map((item) => item.dataset.blueprint));
    if (recent.join() !== ALDOR) problems.push(`the ally slot's Recent offers ${recent.join()}, only Aldor fits`);
    await page.locator(ui.chooserItem('recent', ALDOR)).click();
    await seat.filled('ally', ALDOR);
    // The filled card has the page's hover zoom and its details on right-click
    await page.locator(`${ui.slot('ally')} button.gd-card`).click({ button: 'right' });
    await page
      .locator(ui.cardInfo)
      .waitFor()
      .catch(() => problems.push('right-click on a filled slot showed no card information'));
    await page.keyboard.press('Escape');
    await seat.submit();
    await seat.shot('submitted');
    for (const blueprint of [PARAPET, ALDOR]) {
      if ((await page.locator(ui.card(blueprint)).count()) === 0) problems.push(`${blueprint} is not on the table`);
    }
    if ((await page.locator(ui.slots).count()) > 0) problems.push('the slots still show in play');
    const info = await seat.info();
    const picks = Object.fromEntries((info?.slots ?? []).map((slot) => [slot.id, slot.pick]));
    if (picks.condition !== PARAPET || picks.ally !== ALDOR)
      problems.push(`the game was built with ${JSON.stringify(picks)}`);
    if ((await page.locator(ui.barMode).count()) > 0) problems.push('the bar shows a mode in play');
    if (!(await page.locator(ui.change).isVisible())) problems.push('Change cards is not offered in play');
    // Undo stays off in play (the server's policy for a puzzle)
    if ((await page.locator(ui.undoButton).count()) > 0) problems.push('the Undo button shows in play');
  },

  /** The published key played through to "solved"; Play it again keeps the picks; Change cards returns to the slots. */
  async solve(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 10, 'solve');
    await seat.open(id, CARDS_10);
    await seat.play(KEY_10, CARDS_10);
    const end = await seat.ending();
    await seat.shot('solved');
    if (end.result !== 'complete') problems.push(`the key ended ${end.result}`);
    if (!end.body.includes('Every companion came through the archery.'))
      problems.push(`the panel says "${end.body}", not the puzzle's own words`);
    if ((await page.locator(ui.panelScore).count()) > 0) problems.push('an unscored puzzle shows a score');
    if ((await page.locator(ui.panelUnlisted).count()) > 0) problems.push('the published key is said to be unlisted');
    if (end.buttons.join() !== 'Play it again,Change cards,Back to the Game Hall')
      problems.push(`the panel offers ${end.buttons.join(', ')}`);
    // Play it again: the same cards
    let before = seat.gameId();
    await page.locator(ui.panelButton('Play it again')).click();
    await until(() => seat.gameId() !== before, 'a fresh game', 20000);
    await seat.mode('play');
    for (const blueprint of [PARAPET, ALDOR]) {
      if ((await page.locator(ui.card(blueprint)).count()) === 0) problems.push(`Play it again lost ${blueprint}`);
    }
    // Change cards, from the menu: asked first, then held with the cards just tried in their slots, to change one
    before = seat.gameId();
    await page.locator(ui.change).click();
    await page.locator(ui.confirm).waitFor();
    await seat.shot('change-asked');
    await page.locator(ui.confirmButton('ok')).click();
    await until(() => seat.gameId() !== before, 'a held game', 20000);
    await seat.mode('edit');
    if ((await page.locator(ui.slots).count()) !== 2) problems.push('Change cards did not bring the slots back');
    await seat.filled('condition', PARAPET);
    await seat.filled('ally', ALDOR);
    await seat.shot('changed');
    if (await page.locator(ui.submit).isDisabled())
      problems.push('Submit is off with the slots holding the cards tried');
    // ...the server's record of them, which a reload reads again
    await page.reload();
    await seat.mode('edit');
    await seat.filled('condition', PARAPET);
    await seat.filled('ally', ALDOR);
    // Submit with nothing touched: the same game as before
    await seat.submit();
    for (const blueprint of [PARAPET, ALDOR]) {
      if ((await page.locator(ui.card(blueprint)).count()) === 0)
        problems.push(`Submit after Change cards lost ${blueprint}`);
    }
  },

  /** A wrong pick (Armory: a third arrow is left) played through to "failed"; Start again keeps the picks. */
  async fail(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 10, 'fail'), { condition: ARMORY, ally: ALDOR });
    await seat.playOn();
    const end = await seat.ending();
    await seat.shot('failed');
    if (end.result !== 'failed') problems.push(`the wrong pick ended ${end.result}`);
    // (Frodo dies to the third arrow: the game ends by its own rules before the judge, so the stock words for a failure)
    if (end.body === '') problems.push('the panel says nothing');
    table.note = `"${end.body}"`;
    if (end.buttons.join() !== 'Start again,Change cards,Back to the Game Hall')
      problems.push(`the panel offers ${end.buttons.join(', ')}`);
    const before = seat.gameId();
    await page.locator(ui.panelButton('Start again')).click();
    await until(() => seat.gameId() !== before, 'a fresh game', 20000);
    await seat.mode('play');
    if ((await page.locator(ui.card(ARMORY)).count()) === 0) problems.push('Start again lost Armory');
    // Change cards on the end panel of the game started again: held with Armory and Aldor in the slots
    await seat.playOn();
    await seat.ending();
    const ended = seat.gameId();
    await page.locator(ui.panelButton('Change cards')).click();
    await until(() => seat.gameId() !== ended, 'a held game', 20000);
    await seat.mode('edit');
    await seat.filled('condition', ARMORY);
    await seat.filled('ally', ALDOR);
  },

  /** Puzzle 08 with one of its two solutions left out: the other, played, is said to be one the author did not list. */
  async unlisted(table, problems) {
    const { seat } = table;
    const { page } = seat;
    // (the second solution, trap-and-defend-it, taken out of the copy)
    const id = await bring(table, 8, 'unlisted', (text) => {
      const at = text.indexOf('\t\t{\n\t\t\tname: trap-and-defend-it');
      const end = text.indexOf('\n\t\t}\n', at) + 4;
      return text.slice(0, at) + text.slice(end);
    });
    await seat.open(id);
    // The hand slot is a row's (the hand); the support slot comes with tokens, said on it
    const comes = (await page.locator(`${ui.slot('support')} .gd-puzzle-slot__comes`).textContent())?.trim();
    if (comes !== '3 tokens') problems.push(`the support slot says it comes with "${comes}"`);
    const hand = await page.locator(ui.slot('hand')).evaluate((slot) => slot.closest('[data-row]')?.dataset.row);
    if (hand !== 'hand') problems.push(`the hand slot is in ${hand}`);
    await seat.fill('support', 'ithilien trap', TRAP);
    await seat.fill('hand', 'defend it', DEFEND_IT);
    await seat.shot('filled');
    await seat.submit();
    const cards = {
      support: TRAP,
      hand: DEFEND_IT,
      commander: '4_249',
      lancers: '4_217',
      legion: '4_218',
      faramir: '6_121',
      ranger: '4_130',
    };
    await seat.play(['use(support)', 'choose(commander)'], cards);
    // (undo is off in a puzzle: no Undo button, even with choices made)
    if ((await page.locator(ui.undoButton).count()) > 0) problems.push('the Undo button shows in a puzzle');
    await seat.play(
      [
        'choose(commander)',
        'choose(lancers)',
        'play(hand)',
        'choose(faramir)',
        'choose(commander)',
        'assign(faramir: lancers, ranger: legion)',
      ],
      cards,
    );
    await seat.playOn();
    const end = await seat.ending();
    await seat.shot('unlisted');
    if (end.result !== 'complete') problems.push(`the solution ended ${end.result}`);
    const unlisted = (
      await page
        .locator(ui.panelUnlisted)
        .textContent()
        .catch(() => null)
    )?.trim();
    if (unlisted !== 'You found a solution the author did not list.')
      problems.push(`the panel does not say the solution is unlisted (${unlisted})`);
  },

  /** Puzzle 03's score: a short line (the troll on Sméagol, then nothing) to the skirmish; the best and New best. */
  async score(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 3, 'score');
    await seat.open(id);
    // Nine slots: eight in the hand's row, the site on the adventure path in site 2's place (below site 1, where the
    // board's site 2 was), site-shaped and labelled; no slots strip
    if ((await page.locator(`[data-row="hand"] ${ui.slots}`).count()) !== 8)
      problems.push('the hand slots are not in the hand');
    const onPath = page.locator(ui.pathSlot(2));
    if ((await onPath.count()) !== 1) problems.push('the site slot is not on the adventure path');
    else {
      if ((await onPath.evaluate((slot) => slot.style.getPropertyValue('--gd-path-index'))) !== '1')
        problems.push("the site slot is not in site 2's place on the path");
      const sites = await page.locator(ui.pathSites).count();
      if (sites !== 1) problems.push(`the path draws ${sites} sites beside the slot, not site 1 alone`);
      const [above, slot] = [await page.locator(ui.pathSites).first().boundingBox(), await onPath.boundingBox()];
      if (!above || !slot || slot.y < above.y + above.height - 1)
        problems.push(`the site slot (${JSON.stringify(slot)}) is not below site 1 (${JSON.stringify(above)})`);
      if ((await onPath.locator('button.gd-open-spot[data-shape="site"] .gd-open-spot__number').textContent()) !== '2')
        problems.push('the site slot is not a site-shaped open spot numbered 2');
      const label = (await onPath.locator('.gd-puzzle-slot__label').textContent())?.trim();
      if (label !== 'a Two Towers site 2') problems.push(`the site slot is labelled "${label}"`);
    }
    if ((await page.locator(ui.strip).count()) > 0) problems.push('a slots strip with every slot in its place');
    await seat.shot('site-on-path');
    // The site's search is held to site 2 of set 4
    await seat.search('site2');
    const filter = await page.locator(ui.searchBound).getAttribute('title');
    if (filter !== 'Pool: set:1-5\nBound: set:4 cardtype:SITE\nPlace: cardtype:SITE sitenumber:2')
      problems.push(`the site slot's search is "${filter}"`);
    // (every site 2 of set 4: Derndingle and Fangorn Forest, the published answers, among them)
    const found = await page
      .locator(ui.searchCards)
      .evaluateAll((cards) => cards.map((card) => card.dataset.blueprint));
    if (found.length !== 7 || !found.includes('4_330') || !found.includes('4_332'))
      problems.push(`the site search finds ${found.join(', ')}`);
    await seat.shot('site-search');
    await page.locator(ui.searchCard('4_330')).click();
    await seat.filled('site2', '4_330');
    if ((await onPath.locator('button.gd-card[data-blueprint="4_330"]').count()) !== 1)
      problems.push('Derndingle, picked, is not on the path in the slot');
    for (let slot = 1; slot <= 8; slot++) await seat.fill(`hand${slot}`, 'stout and sturdy', STURDY);
    await seat.shot('filled');
    await seat.submit();
    const cards = { troll: '1_165', smeagol: '5_29' };
    const playOut = async () => {
      // (the troll must skirmish Sméagol: the step allows nothing else; then nothing more to the skirmish)
      for (let moves = 0; moves < 30; moves++) {
        const asked = await seat.asked();
        if (asked === 'ended') return;
        if ((await page.locator(ui.offered(cards.troll)).count()) > 0 && /assign/i.test(asked)) {
          await seat.play(['assign(smeagol: troll)'], cards);
        } else if ((await page.locator(ui.decisionButton('Pass')).count()) > 0) {
          await page.locator(ui.decisionButton('Pass')).click();
        } else {
          await seat.playOn(1).catch(() => undefined);
        }
        await sleep(600);
      }
    };
    await playOut();
    let end = await seat.ending();
    await seat.shot('scored');
    if (end.result !== 'complete') problems.push(`the scored line ended ${end.result}`);
    const score = page.locator(ui.panelScore);
    const label = (await score.locator('.gd-scenario-panel__score-label').textContent())?.trim();
    if (label !== "Sméagol's strength") problems.push(`the score is labelled "${label}"`);
    const value = (await score.locator('.gd-scenario-panel__score-value').textContent())?.trim();
    if (!/^\d+$/.test(value ?? '')) problems.push(`the score is "${value}"`);
    if ((await score.locator('.gd-scenario-panel__new-best').count()) !== 1)
      problems.push('the first score is not a new best');
    if ((await score.locator('.gd-scenario-panel__best').textContent())?.trim() !== `Best ${value}`)
      problems.push('the best is not this score');
    if ((await score.getAttribute('title')) !== 'Higher is better')
      problems.push('the score does not say which way is better');
    // Again with the same cards: the same score, the best kept, no New best
    const before = seat.gameId();
    await page.locator(ui.panelButton('Play it again')).click();
    await until(() => seat.gameId() !== before, 'a fresh game', 20000);
    await seat.mode('play');
    await playOut();
    end = await seat.ending();
    await seat.shot('scored-again');
    if ((await score.locator('.gd-scenario-panel__new-best').count()) > 0)
      problems.push('the same score is a new best');
    if ((await score.locator('.gd-scenario-panel__best').textContent())?.trim() !== `Best ${value}`)
      problems.push('the best is not kept');
    const listed = (await (await seat.who.get('/scenarios')).json()).scenarios.find((one) => one.id === id);
    if (String(listed?.progress?.bestScore) !== value)
      problems.push(`GET scenarios says the best is ${listed?.progress?.bestScore}`);
    table.note = `score ${value}`;
  },

  /**
   * Puzzle 03 with its eight hand slots renamed tale1..tale8 and made places in the draw deck (named so that nothing
   * here reads as a hand's slot: a slot in the person's own hand is always the hand row's): the slots strip in the
   * person's own support row, after its fourteen cards (half a card's width off them where it shares their line),
   * headed "Deck Cards", each slot saying its place; its heading on the row's top border (the row's first line) or at
   * the head of its line, over nothing; its slots as high as the row's cards (less the heading in a later line);
   * nothing covers anything, every slot is in the row and in reach, and opens its chooser. With one of them a
   * discard's instead, the strip is headed "Additional Cards".
   */
  async strip(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 3, 'strip', taleSlots(null)));
    await seat.shot('deck-cards');
    const strip = page.locator(`[data-row="support-player"] .gd-game-stack[data-puzzle-strip] ${ui.strip}`);
    if ((await strip.count()) !== 1) throw new Error('no slots strip in the support row');
    const heading = (await strip.locator('.gd-puzzle-strip__heading').textContent())?.trim();
    if (heading !== 'Deck Cards') problems.push(`the strip is headed "${heading}"`);
    const places = await strip
      .locator(ui.slots)
      .evaluateAll((slots) =>
        slots.map((slot) => `${slot.dataset.slot}:${slot.querySelector('.gd-puzzle-slot__place')?.textContent.trim()}`),
      );
    const expected = ['1st', '2nd', '3rd', '4th', '5th', '6th', '7th', '8th'].map((n, i) => `tale${i + 1}:Deck, ${n}`);
    if (places.join() !== expected.join()) problems.push(`the strip holds ${places.join(', ')}`);
    const { cards, slots, last } = await stripInRow(page, 'support-player', problems);
    if (cards.length !== 14) problems.push(`the support row has ${cards.length} cards, not 14`);
    // (on the last card's line: half a card's width after it)
    const width = last ? last.right - last.x : 0;
    const box = await page
      .locator('[data-row="support-player"] gd-puzzle-strip')
      .evaluate((host) => host.getBoundingClientRect().toJSON());
    if (last && box.y < last.bottom - 1) {
      const gap = box.x - last.right;
      if (gap < width * 0.4 || gap > width * 0.6 + 5)
        problems.push(`the strip stands ${Math.round(gap)}px off the last card (${Math.round(width)}px wide)`);
    } else if (last && box.y < last.y) problems.push('the strip is above the last support card');
    await seat.chooser('tale3');
    if ((await page.locator(ui.chooser).getAttribute('data-slot')) !== 'tale3')
      problems.push("the strip's slot did not open its chooser");
    await page.keyboard.press('Escape');
    table.note = `${slots.length} slots ${Math.round(slots[0]?.height ?? 0)}px high beside ${cards.length} cards ${Math.round(last ? last.bottom - last.y : 0)}px high`;
    // One a discard's: "Additional Cards"
    await seat.open(await bring(table, 3, 'strip-discard', taleSlots('discard')));
    const mixed = (await page.locator(`${ui.strip} .gd-puzzle-strip__heading`).textContent())?.trim();
    if (mixed !== 'Additional Cards') problems.push(`with a discard's slot the strip is headed "${mixed}"`);
    const place = (await page.locator(`${ui.strip} ${ui.slot('tale8')} .gd-puzzle-slot__place`).textContent())?.trim();
    if (place !== 'Discard') problems.push(`the discard's slot says "${place}"`);
    await seat.shot('additional-cards');
  },

  /**
   * The same copy of puzzle 03 with `options.additionalCards` naming another row: the minions' (with the Cave Troll in
   * it), then the opponent's support area (empty, and the top row of the table). The strip is in that row and in no
   * other, after its cards, measured as in "strip".
   */
  async 'strip-row'(table, problems) {
    const { seat } = table;
    const { page } = seat;
    for (const [option, row, shot] of [
      ['minions', 'shadow', 'minions'],
      ['opponentSupport', 'support-opponent', 'opponent-support'],
    ]) {
      const withRow = (text) =>
        taleSlots(null)(text).replace(/^\toptions: \{\n/m, `\toptions: {\n\t\tadditionalCards: ${option}\n`);
      await seat.open(await bring(table, 3, `strip-${shot}`, withRow));
      await seat.shot(shot);
      const rows = await page
        .locator(ui.strip)
        .evaluateAll((strips) => strips.map((strip) => strip.closest('[data-row]')?.getAttribute('data-row')));
      if (rows.join() !== row) {
        problems.push(`with additionalCards: ${option} the strip is in ${rows.join(', ') || 'no row'}`);
        continue;
      }
      if ((await page.locator(`[data-row="${row}"] ${ui.strip} ${ui.slots}`).count()) !== 8)
        problems.push(`the strip in ${row} has not the eight slots`);
      const { cards, slots } = await stripInRow(page, row, problems);
      if (row === 'shadow' && cards.length !== 1) problems.push(`the minions' row has ${cards.length} cards, not 1`);
      if (row === 'support-opponent' && cards.length !== 0)
        problems.push(`the opponent's support row has ${cards.length} cards`);
      table.note = `${table.note ?? ''} ${row}: slots ${Math.round(slots[0]?.height ?? 0)}px`.trim();
    }
  },

  /**
   * A copy of puzzle 10 that lets the solver look in the opponent's hand and their own draw deck (`openPiles`), with a
   * slot of a place in that deck and `forbid: shuffle, reveal`: both open from their counters while it is held (the
   * deck with the slot where its card will go) and again in the game built with the picks, which looking ends neither
   * by a shuffle nor by a reveal; the opponent's draw deck stays shut.
   */
  async piles(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 10, 'piles', (text) =>
      text
        .replace(/^\toptions: \{\n/m, '\toptions: {\n\t\topenPiles: opp.hand, self.deck\n')
        .replace(/^\t\tforbid: shuffle$/m, '\t\tforbid: shuffle, reveal')
        .replace(/^(\t\t\tengine: 5_60\n)/m, '$1\t\t\tscout: 1_191\n')
        .replace(/^(\t\t\tpahs2: 1_308\n)/m, '$1\t\t\tdeckTop: 1_311\n\t\t\tdeckLast: 1_314\n')
        .replace(/^(\t\t\thand: pahs1, pahs2, lemenya, twilightWorld\n)/m, '$1\t\t\tdeck: deckTop, deckLast\n')
        .replace(/^(\t\t\tminions: troop1, troop2, troop3\n)/m, '$1\t\t\thand: scout\n')
        .replace(
          /^\tslots: \{\n/m,
          '\tslots: {\n\t\tdeep: {\n\t\t\tzone: deck\n\t\t\tposition: 2\n\t\t\tlabel: a card for the deck\n\t\t}\n',
        )
        // (the published solution fills it too: a solution names a card for every slot)
        .replace(/^(\t\t\t\tally: 4_262\n)/m, '$1\t\t\t\tdeep: 1_308\n'),
    );
    await seat.open(id);
    const opponentsHand = '[data-stat^="hand"][data-pile="hand"]';
    const ownDeck = '[data-stat^="deck"][data-pile="deck"]';
    const pileWindow = (pile) => `dialog[open][data-dialog="pile"] .gd-game-pile[data-pile="${pile}"]`;
    /** The pile's window opened from its counter: what it shows, in order (a card's blueprint, a slot's id). */
    const look = async (counter, pile) => {
      if ((await page.locator(counter).count()) !== 1) {
        problems.push(`no counter opens ${pile} (${counter})`);
        return null;
      }
      if ((await page.locator(counter).getAttribute('data-link')) === null)
        problems.push(`the counter of ${pile} is not a link`);
      await page.locator(counter).click();
      await page.locator(pileWindow(pile)).waitFor({ timeout: 5000 });
      const shown = await until(async () => {
        const items = await page
          .locator(`${pileWindow(pile)} > *`)
          .evaluateAll((all) =>
            all.map(
              (item) =>
                item.getAttribute('data-blueprint-id') ??
                item.querySelector('.gd-puzzle-slot')?.getAttribute('data-slot') ??
                item.tagName.toLowerCase(),
            ),
          );
        return items.length > 0 ? items : null;
      }, `the cards of ${pile}`);
      if ((await page.locator(`${pileWindow(pile)}`).getAttribute('data-source')) !== 'board')
        problems.push(`${pile} is not shown from the server's list`);
      if ((await page.locator(`${pileWindow(pile)} gd-open-spot`).count()) > 0)
        problems.push(`${pile} can be added to`);
      return shown;
    };
    const close = async () => {
      // (the last opened is in front)
      for (const button of (await page.locator('dialog[open][data-dialog="pile"] .gd-dialog__close').all()).reverse())
        await button.click();
      await until(
        async () => (await page.locator('dialog[open][data-dialog="pile"]').count()) === 0,
        'the windows shut',
      );
    };
    // Held: the opponent's hand, and the deck with its slot where its card will go
    const held = await look(opponentsHand, 'hand');
    if (held && held.join() !== '1_191') problems.push(`held, the opponent's hand shows ${held.join()}`);
    const deck = await look(ownDeck, 'deck');
    if (deck && deck.join() !== '1_311,deep,1_314') problems.push(`held, the draw deck shows ${deck.join()}`);
    await seat.shot('piles-held');
    await close();
    if ((await page.locator('[data-stat^="deck"][data-pile]').count()) !== 1)
      problems.push("the opponent's draw deck opens too");
    // In play, the same piles, the deck's card in its place; nothing forbidden has happened
    await seat.fill('condition', 'parapet', PARAPET);
    await seat.fill('ally', 'aldor', ALDOR);
    await seat.fill('deep', 'power according', '1_308');
    await seat.submit();
    const playing = await look(opponentsHand, 'hand');
    if (playing && playing.join() !== '1_191') problems.push(`in play, the opponent's hand shows ${playing.join()}`);
    const played = await look(ownDeck, 'deck');
    if (played && played.join() !== '1_311,1_308,1_314') problems.push(`in play, the draw deck shows ${played.join()}`);
    await seat.shot('piles-play');
    await close();
    await sleep(1000);
    if ((await page.locator(ui.panel).count()) > 0) problems.push('looking ended the game');
    if ((await page.locator(ui.bar).getAttribute('data-mode')) !== 'play') problems.push('the game is not in play');
  },

  /**
   * Puzzle 03, whose hand slots take any card: a slot's chooser lists about twenty cards In this scenario. Each row at
   * its whole height and none over the next, the list scrolling inside the chooser, the chooser in the window, Search…
   * in view; Down through the list keeps the focused card in view. The parked objective stays up, clear of it.
   */
  async chooser(table, problems) {
    const { seat } = table;
    const { page } = seat;
    await seat.open(await bring(table, 3, 'chooser'));
    await seat.chooser('hand1');
    // (placed again once its cards are known: a frame or two)
    await sleep(500);
    const drawn = await chooserRows(page);
    table.note = `${drawn.rows} rows ${drawn.heights?.join('/')}px, scrolls ${drawn.scrolls}`;
    if (drawn.problem) problems.push(drawn.problem);
    else {
      if (drawn.rows < 15) problems.push(`the chooser lists only ${drawn.rows} rows: not a long list`);
      if (drawn.squeezed > 0) problems.push(`${drawn.squeezed} rows of the chooser are squeezed`);
      if (drawn.overlapping > 0) problems.push(`${drawn.overlapping} rows of the chooser lie over the one before`);
      if (!drawn.scrolls) problems.push("the chooser's list does not scroll");
      if (!drawn.inWindow) problems.push(`the chooser runs off the window: ${drawn.box}`);
      if (!drawn.searchSeen) problems.push('Search… is not in view');
    }
    await seat.shot('chooser-long');
    for (let i = 0; i < 18; i++) await page.keyboard.press('ArrowDown');
    if (!(await focusedInList(page))) problems.push('the card the keys moved to is not in view in the list');
    await seat.shot('chooser-scrolled');
    const beside = await noteBeside(page, ui.chooser);
    if (beside) problems.push(`with the chooser open, ${beside}`);
    await page.keyboard.press('Escape');
  },

  /**
   * Puzzle 03 with an opening whose objective lists every restriction (as Decipher's puzzles' do), at 1366x768 and at
   * 1600x900: the parked note at least 360px wide; over a card or a slot only where its words are longer than the room
   * under it, and then no taller than 45% of the window (never more than 70%); its body scrolls past that (a fade
   * while there is more) and the wheel over it brings its last line into view; with a hand slot's chooser open, and
   * then its search window, it is up, unfolded, clear of them.
   */
  async objective(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const rules = Array.from(
      { length: 16 },
      (_, i) => `- Restriction ${i + 1}: something the solver may not do, said at some length as Decipher said it.`,
    );
    const opening = `\topening: [\n\t\t{\n\t\t\theader: The objective\n\t\t\ttext: "**Choose the 8 cards.**\\n\\n${rules.join('\\n')}\\n\\nThe last line of the objective."\n\t\t}\n\t]\n`;
    const id = await bring(table, 3, 'objective', (text) => text.replace(/^\tsteps: \[/m, `${opening}\tsteps: [`));
    for (const size of [
      { width: 1366, height: 768 },
      { width: 1600, height: 900 },
    ]) {
      const at = `${size.width}x${size.height}`;
      await page.setViewportSize(size);
      await seat.open(id);
      await until(() => bubbleSays(page), 'the opening');
      await page.locator(ui.bubbleNext).click();
      await until(async () => (await page.locator(ui.bubble).count()) === 0, 'the opening read');
      const note = await until(async () => {
        const read = await parkedNote(page);
        return read?.placed && !read.hidden ? read : null;
      }, `the parked note at ${at}`);
      if (note.box.width < 360) problems.push(`at ${at} the parked note is ${Math.round(note.box.width)}px wide`);
      // (over a card only where its words are longer than the room under it, and then no taller than 45% of the window)
      const tallest = (what, read) => {
        if (read.box.height > 0.7 * size.height + 1) problems.push(`at ${at} ${what} the note is taller than 70%`);
        if (read.over.length > 0 && read.box.height > 0.45 * size.height + 1)
          problems.push(`at ${at} ${what} the note lies over ${read.over.join(', ')} and is taller than 45%`);
      };
      tallest('alone', note);
      // Its words: all shown, or scrolling to their last line
      const body = `${ui.parked} .gd-scenario-parked__body`;
      const words = await page.locator(body).evaluate((element) => ({
        scrolls: element.scrollHeight > element.clientHeight + 1,
        more: element.hasAttribute('data-more'),
      }));
      table.note = `${table.note ?? ''} ${at}: ${note ? Math.round(note.box.width) : '-'}px wide, scrolls ${words.scrolls}`;
      if (size.height < 800 && !words.scrolls)
        problems.push(`at ${at} sixteen restrictions do not make the note scroll`);
      if (words.scrolls) {
        if (!words.more) problems.push(`at ${at} the note's words scroll with no sign of more`);
        const box = await page.locator(body).boundingBox();
        await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
        await page.mouse.wheel(0, 2000);
        await sleep(500);
      }
      const last = await page.locator(body).evaluate((element) => {
        const lines = element.querySelectorAll('p');
        const line = lines[lines.length - 1].getBoundingClientRect();
        const shown = element.getBoundingClientRect();
        return {
          seen: line.bottom <= shown.bottom + 1 && line.top >= shown.top - 1,
          more: element.hasAttribute('data-more'),
        };
      });
      if (!last.seen) problems.push(`at ${at} the objective's last line cannot be brought into view`);
      if (last.more) problems.push(`at ${at} the note says there is more at the end of its words`);
      await seat.shot(`objective-${at}`);
      // Beside the chooser and the search window, unfolded and over nothing
      await seat.chooser('hand1');
      const besideChooser = await noteBeside(page, ui.chooser);
      if (besideChooser) problems.push(`at ${at} with the chooser open, ${besideChooser}`);
      tallest('with the chooser open', await parkedNote(page));
      await page.locator(ui.chooserItem('search')).click();
      await page.locator(ui.search).waitFor();
      await sleep(800);
      const besideSearch = await noteBeside(page, ui.search);
      if (besideSearch) problems.push(`at ${at} with the search window open, ${besideSearch}`);
      const searching = await parkedNote(page);
      if (searching?.folded) problems.push(`at ${at} the note folded itself beside the search window`);
      tallest('with the search window open', searching);
      await seat.shot(`objective-search-${at}`);
      await page.locator(ui.searchClose).click();
    }
    await page.setViewportSize({ width: 1366, height: 768 });
  },

  /** A puzzle whose file says `undo: on`: the Undo button and Revert are offered in its game. */
  async undo(table, problems) {
    const { seat } = table;
    const { page } = seat;
    const id = await bring(table, 10, 'undo', (text) =>
      text.replace('\t\tautoPass: true\n', '\t\tautoPass: true\n\t\tundo: on\n'),
    );
    await seat.open(id, CARDS_10);
    await page.locator(ui.tab('options')).click();
    await page
      .locator(ui.revert)
      .waitFor({ timeout: 10000 })
      .catch(() => problems.push('Revert is not offered with undo on'));
    await seat.play(KEY_10.slice(0, 2), CARDS_10);
    await seat.asked();
    await page.locator(ui.revert).click();
    await page
      .locator('[data-undo="point"]')
      .first()
      .waitFor({ timeout: 10000 })
      .catch(() => problems.push('the undo list has nothing to go back to with undo on'));
    await seat.shot('undo-on');
  },

  /** The author's Find… beside a slot's bound and the pool: the card search's "Use as bound" sends its filters. */
  async author(table, problems) {
    const { seat, who } = table;
    const { page } = seat;
    const call = async (what, fields) => (await who.post(`/scenarios/author/${what}`, fields)).json();
    await call('close', {}).catch(() => undefined);
    const id = `check-puzzle-author-${Date.now().toString(36)}`;
    const opened = await call('open', { new: 'true', id, title: 'Find', canonical: 'false' });
    const slots = { ally: { zone: 'support', filter: 'culture:ROHAN cardtype:ALLY', label: 'a Rohan ally' } };
    await call('edit', { patch: JSON.stringify({ top: { kind: 'puzzle', pool: 'set:1-6', slots } }) });
    const state = await (await who.get('/scenarios/author/state')).json();
    const gameId = state.gameId ?? opened.gameId;
    await page.goto(`${server}${ui.path}?gameId=${gameId}`);
    await page.locator(ui.author).waitFor({ timeout: 20000 });
    await page.locator(ui.authorTab('board')).click();
    await page.locator(ui.find('ally')).click();
    await page.locator(ui.search).waitFor();
    const field = page.locator(ui.searchField('cardType')).locator('select');
    await field.selectOption('ALLY');
    await page.locator(`dialog[data-dialog="edit-search"][open] label.gd-culture[data-culture="GONDOR"]`).click();
    // (both choices in the filter before it is read: the culture's click arrives a moment after the select's)
    await until(async () => {
      const title = (await page.locator(ui.searchUse).getAttribute('title')) ?? '';
      return title.includes('cardType:ALLY') && title.includes('culture:GONDOR');
    }, 'the filter');
    const filter = await page.locator(ui.searchUse).getAttribute('title');
    await seat.shot('find');
    await page.locator(ui.searchUse).click();
    await until(async () => (await page.locator(ui.search).count()) === 0, 'the search window closed');
    const sent = await until(async () => {
      const now = await (await who.get('/scenarios/author/state')).json();
      return now.draft?.slots?.ally?.filter === filter ? now : null;
    }, `the slot's bound "${filter}" on the server`);
    if (!sent) problems.push('the bound was not sent');
    await seat.shot('used');
    // The pool, from the Scenario tab
    await page.locator(ui.authorTab('scenario')).click();
    await page.locator(ui.find('pool')).click();
    await page.locator(ui.search).waitFor();
    await page
      .locator(ui.searchField('set'))
      .locator('select')
      .selectOption({ index: 2 })
      .catch(() => undefined);
    const pool = await page.locator(ui.searchUse).getAttribute('title');
    await page.locator(ui.searchUse).click();
    await until(async () => {
      const now = await (await who.get('/scenarios/author/state')).json();
      return now.draft?.pool === pool || now.puzzle?.pool === pool;
    }, `the pool "${pool}" on the server`).catch(() => problems.push(`the pool "${pool}" was not sent`));
    table.note = `bound "${filter}", pool "${pool}"`;
    await call('close', {}).catch(() => undefined);
  },
};

let browser;

async function run(name, theme) {
  const check = `${name}-${theme}`;
  const problems = [];
  const started = Date.now();
  const table = { theme, note: '', cleanup: [] };
  try {
    table.who = await session(server, PLAYER, password);
    const { hostname } = new URL(server);
    const context = await browser.newContext({ ...DEVICES.pc });
    const cookies = table.who.cookie.split('; ').map((text) => {
      const [cookie, ...value] = text.split('=');
      return { name: cookie, value: value.join('='), domain: hostname, path: '/' };
    });
    await context.addCookies([
      ...cookies,
      { name: 'animation-speed', value: '4', domain: hostname, path: '/' },
      // No pause between the steps of an answer, nor on the other side's assignments and skirmish (the Angular page's own
      // settings; the legacy page has none)
      { name: 'gempActionPause', value: '0', domain: hostname, path: '/' },
      { name: 'gempTablePause', value: 'false', domain: hostname, path: '/' },
      { name: 'gempGameTheme', value: theme, domain: hostname, path: '/' },
    ]);
    table.seat = new Seat(check, await context.newPage(), table.who);
    await CHECKS[name](table, problems);
  } catch (error) {
    problems.push(error.message.split('\n')[0]);
    await table.seat?.shot('failed');
  }
  if (table.seat) {
    problems.push(...new Set(table.seat.errors));
    const gameId = table.seat.gameId();
    if (gameId) await table.who.post(`/game/${gameId}/concede`, {}).catch(() => undefined);
    await table.seat.page.context().close();
  }
  for (const clean of table.cleanup)
    await Promise.resolve()
      .then(clean)
      .catch(() => undefined);
  const seconds = Math.round((Date.now() - started) / 1000);
  const lines = [
    `${problems.length ? '  ✗' : '  ✓'} ${name} (${theme}, ${seconds}s)${table.note ? ` ${table.note}` : ''}`,
    ...problems.map((problem) => `      ${problem}`),
  ];
  console.log(lines.join('\n'));
  fs.writeFileSync(
    path.join(OUT, `${check}.txt`),
    [...lines, '', 'Moves:', ...(table.seat?.moves ?? [])].join('\n') + '\n',
  );
  return { ok: problems.length === 0, lines };
}

const names = Object.keys(CHECKS).filter((name) => ONLY.length === 0 || ONLY.includes(name));
const unknown = ONLY.filter((name) => !CHECKS[name]);
if (unknown.length) throw new Error(`--only ${unknown.join(',')}: the checks are ${Object.keys(CHECKS).join(', ')}`);
fs.rmSync(OUT, { recursive: true, force: true });
fs.mkdirSync(OUT, { recursive: true });
const runs = names.flatMap((name) => THEMES.map((theme) => [name, theme]));
browser = await launchBrowser();
const results = [];
const began = Date.now();
try {
  for (const [name, theme] of runs) results.push(await run(name, theme));
} finally {
  await browser.close();
}
const ok = results.filter((result) => result.ok).length;
const summary = `${ok} of ${runs.length} puzzle checks passed in ${Math.round((Date.now() - began) / 1000)}s. Screenshots: ${OUT}`;
console.log(summary);
fs.writeFileSync(
  path.join(OUT, 'summary.txt'),
  [...results.flatMap((result) => result.lines), summary].join('\n') + '\n',
);
process.exitCode = ok === runs.length ? 0 : 1;
