// A scripted game (a tutorial, a puzzle, a sandbox) watched by another player, as the tutorial and puzzle checks
// do it (`watch`): the game is a table being played in the Angular hall's Playing Tables, Spectate opens it, the
// spectator is shown the board and nothing of the scenario's own (no bubble, menu, bar or slot, no decision), has no
// field to talk in and is refused by the server if they try, and their coming says nothing in the player's chat.
// See "Watching a scripted game" in README.md.
import { session } from '../local-server/seed.mjs';
import { pairOf } from './players.mjs';

/** The Angular pages' DOM contract as these checks read it. */
export const WATCH_UI = {
  hall: '/gemp-lotr/ng/hall',
  row: (gameId) => `tr.gd-hall-sections__row[data-kind="table"][data-key="table:scripted-${gameId}"]`,
  watch: 'a[data-action="watch"]',
  game: 'gemp-game',
  spectator: 'gemp-game[data-spectator]',
  card: '.gd-game__table [data-card-id]',
  chatLines: '.gd-game-chat__line',
  chatInput: '[data-chat-input]',
  /** What is the player's alone: the scenario's bubble, menu, outline, panels, the puzzle's bar and slots, the sandbox's bar. */
  playersOnly: [
    '.gd-scenario-bubble',
    'nav.gd-scenario-menu',
    '.gd-scenario-outline',
    '.gd-scenario-panel',
    'gd-puzzle-bar',
    '.gd-puzzle-slot',
    'gd-edit-bar',
    'button[data-decision-button]',
  ],
};

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** The watcher of the checks (players.mjs): a session of theirs, for their page and their own calls. */
export async function watcherSession(server, password) {
  const name = pairOf(0).watcher;
  return { name, who: await session(server, name, password) };
}

/** A page logged in through `who`, in a new browser context with `device`'s settings and the theme. */
export async function pageFor(browser, server, who, device, theme) {
  const { hostname } = new URL(server);
  const context = await browser.newContext({ ...device });
  const cookies = who.cookie.split('; ').map((text) => {
    const [name, ...value] = text.split('=');
    return { name, value: value.join('='), domain: hostname, path: '/' };
  });
  await context.addCookies([
    ...cookies,
    { name: 'animation-speed', value: '4', domain: hostname, path: '/' },
    { name: 'gempGameTheme', value: theme, domain: hostname, path: '/' },
  ]);
  return context.newPage();
}

/**
 * The scripted game's row in the hall's Playing Tables, as the watcher's page shows it: its cells' text and where
 * Spectate leads. Null if it never shows.
 */
export async function hallRow(page, server, gameId, max = 15000) {
  if (!page.url().includes(WATCH_UI.hall)) await page.goto(`${server}${WATCH_UI.hall}`);
  const row = page.locator(WATCH_UI.row(gameId));
  try {
    await row.waitFor({ timeout: max });
  } catch {
    return null;
  }
  const cells = (await row.locator('td').allTextContents()).map((text) => text.replace(/\s+/g, ' ').trim());
  const href = await row
    .locator(WATCH_UI.watch)
    .getAttribute('href', { timeout: 1000 })
    .catch(() => null);
  return { cells, href, section: await row.evaluate((el) => el.closest('table')?.dataset['section'] ?? null) };
}

/**
 * What a row should say of a scripted game: Playing Tables, its kind where the format goes, its table info in sections
 * as an ordinary table's ("Puzzle - Decipher Puzzles - Like That Would Happen!": the kind, the campaign if it is in
 * one, the title), the player and then the scripted opponent marked with ~ (so that nobody takes it for a person), and
 * Spectate leading to its game. Problems into `problems`.
 */
export function expectRow(row, { kind, title, campaign = null, player, gameId }, problems) {
  if (!row) {
    problems.push(`the hall shows no table for game ${gameId}`);
    return;
  }
  const [format, tournament, , players] = row.cells;
  if (row.section !== 'playing') problems.push(`the table is in the "${row.section}" section`);
  if (format !== kind) problems.push(`the table's format cell says "${format}", not "${kind}"`);
  const info = [kind, campaign, title].filter(Boolean).join(' - ');
  if (tournament !== info) problems.push(`the table's info is "${tournament}", not "${info}"`);
  const [first, opponent, ...more] = players?.split(', ') ?? [];
  if (first !== player || more.length > 0) problems.push(`the table's players are "${players}"`);
  if (!opponent?.startsWith('~') || opponent.startsWith('~~'))
    problems.push(`the table names the scripted opponent "${opponent}", not marked with one ~`);
  if (!row.href?.endsWith(`gameId=${gameId}`)) problems.push(`Spectate leads to ${row.href}`);
}

/** The scripted opponent as a row of the hall names it ("~Puzzle"); null if it names none. */
export function rowOpponent(row) {
  return row?.cells[3]?.split(', ')[1] ?? null;
}

/** The chat lines a page shows, as text. */
export async function chatLines(page) {
  return (await page.locator(WATCH_UI.chatLines).allTextContents()).map((text) => text.replace(/\s+/g, ' ').trim());
}

/**
 * Opens the game at `href` on the watcher's page and checks what a spectator is shown: the table, nothing of the
 * player's own (but what `allowed` names of WATCH_UI.playersOnly: a held puzzle's slots, which a spectator sees), no field to talk in (once the chat has answered); the server refuses a message from them. Problems
 * into `problems`.
 */
export async function expectSpectator(
  page,
  server,
  who,
  gameId,
  href,
  problems,
  { allowed = [], opponent = null } = {},
) {
  await page.goto(href.startsWith('http') ? href : `${server}${href}`);
  await page.locator(WATCH_UI.spectator).waitFor({ timeout: 20000 });
  await page.locator(WATCH_UI.card).first().waitFor({ timeout: 20000 });
  // (the chat answers once the game is open; the field goes when it says the spectator only reads the room)
  await sleep(1500);
  for (const selector of WATCH_UI.playersOnly.filter((one) => !allowed.includes(one))) {
    if (await page.locator(selector).count()) problems.push(`the spectator is shown ${selector}`);
  }
  if (await page.locator(WATCH_UI.chatInput).count()) problems.push('the spectator has a field to talk in');
  // The scripted opponent goes by the name the names everybody is sent give it, never its account's
  const shown = (await page.locator(WATCH_UI.game).textContent()) ?? '';
  if (shown.includes('~Scenario')) problems.push('the spectator is shown the opponent as "~Scenario"');
  // ...and as the hall's table named it, where they came from
  if (opponent && !shown.includes(opponent)) problems.push(`the spectator is not shown the opponent as "${opponent}"`);
  // (`who.post` throws on a refusal: the call made by hand, to read its status)
  const refused = await fetch(`${server}/gemp-lotr-server/chat/Game${gameId}`, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded', cookie: who.cookie },
    body: new URLSearchParams({ message: 'hello from the stands' }).toString(),
  });
  if (refused.status !== 403)
    problems.push(`the server answered a spectator's message with ${refused.status}, not 403`);
}

/**
 * Says whether the player's page shows any line that names the watcher (a join or leave, or something they said),
 * after the chat has had time to ask again. Problems into `problems`.
 */
export async function expectQuietChat(page, watcher, problems) {
  // (the game page asks for the chat's news every 3 s)
  await sleep(4000);
  const named = (await chatLines(page)).filter((line) => line.includes(watcher));
  if (named.length) problems.push(`the player's chat names the spectator: ${named.join(' | ')}`);
}

/** Waits until the watcher's page is at another game than `gameId` (it followed the table), and answers its id. */
export async function followed(page, gameId, max = 20000) {
  const deadline = Date.now() + max;
  while (Date.now() < deadline) {
    const now = new URL(page.url()).searchParams.get('gameId');
    if (now && now !== gameId) return now;
    await sleep(250);
  }
  return null;
}

/**
 * A held puzzle's slot as a spectator's page shows it: 'empty' (a quiet outline), the blueprint of the card in it, or
 * null where the page has no such slot, or one that is not drawn read-only (`data-watched`).
 */
export async function watchedSlot(page, slot) {
  const box = page.locator(`.gd-puzzle-slot[data-slot="${slot}"][data-watched]`);
  if ((await box.count()) === 0) return null;
  if ((await box.locator('span.gd-open-spot[data-watched]').count()) > 0) return 'empty';
  return box
    .locator('button.gd-card')
    .getAttribute('data-blueprint', { timeout: 1000 })
    .catch(() => null);
}

/** Waits until a spectator's page shows a slot so (watchedSlot); answers what it shows last. */
export async function slotBecomes(page, slot, wanted, max = 15000) {
  const deadline = Date.now() + max;
  let seen = null;
  while (Date.now() < deadline) {
    seen = await watchedSlot(page, slot);
    if (seen === wanted) return seen;
    await sleep(250);
  }
  return seen;
}

/**
 * Says whether a spectator's page shows the table from the person's side, as the person sees it: at a moment that is
 * the person's turn, the turn is the bottom player's (`gemp-game[data-turn=bottom]`). Problems into `problems`.
 */
export async function expectPersonsSide(page, problems, when = '') {
  const turn = await page.locator(WATCH_UI.game).getAttribute('data-turn');
  if (turn !== 'bottom')
    problems.push(`the spectator watches from the other side of the table${when} (data-turn ${turn})`);
}
