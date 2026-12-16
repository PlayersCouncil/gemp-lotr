// The game check's server as the checks that play on it find it: where it is and its players' password, and the
// folder it keeps players' own scenarios in. local.mjs starts the server and writes the first down while it is up.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const CHECK_DIR = path.resolve(HERE, '..');

/** What the game check's server is started from and leaves behind (not committed; emptied when it starts). */
export const GAME_STATE_DIR = path.join(CHECK_DIR, '.local-server', 'game');
/** Where the server is and its players' password, while it is up. */
export const LOGIN_FILE = path.join(GAME_STATE_DIR, 'login.json');
/**
 * The players' own scenarios as the server has them: its scenarios folder is this one (../local-server/
 * game-scenarios.yml), so a check puts a scenario there for the server to offer, and finds there what the server
 * saved. GEMP_SCENARIOS names the folder of a server started some other way.
 */
export const SCENARIOS_DIR = process.env.GEMP_SCENARIOS ?? path.join(GAME_STATE_DIR, 'scenarios');

/** The server that is up: `{ server, password }`. Ends the run with what to do when none is. */
export function gameCheckServer() {
  if (!fs.existsSync(LOGIN_FILE)) {
    console.error(
      'No game check server is up. Run this check by its npm script (npm run check:game:undo and the like), which ' +
        'starts one and stops it afterwards; or keep one up with `npm run check:game -- --only start --sizes ' +
        '1366x768 --keep` and run the script itself (node game/undo.mjs).',
    );
    process.exit(2);
  }
  return JSON.parse(fs.readFileSync(LOGIN_FILE, 'utf8'));
}

/**
 * Starts a scripted game (`POST /scenarios/start` with `fields`) and answers what the server says of it. The server
 * plays every scenario through in the background before it lets one be started (after it comes up, and again when a
 * file changes), and answers 409 "still being checked" until then: a check that has just put a file in place, or
 * that is the first to ask of a server just started, waits for that here instead of failing on it.
 */
export async function startScenario(who, fields, patience = 90000) {
  const end = Date.now() + patience;
  for (;;) {
    try {
      return await (await who.post('/scenarios/start', fields)).json();
    } catch (error) {
      if (!/still being checked/.test(String(error?.message)) || Date.now() > end) throw error;
      await new Promise((done) => setTimeout(done, 500));
    }
  }
}
