// The snapshot of lotrtcg-card-data the card image table is built from: its data/ folder, as published.
//
// The app is built from one build of lotrtcg-card-data, named by its commit (CARD_DATA_COMMIT), whatever
// lotrtcg-card-data publishes after it: newer data is taken by naming its commit here.
//
// A pull fetches version.json, locations.json, sets.json and every set file sets.json names into a new folder that
// then replaces the snapshot, so the snapshot is always one complete build's data. A pull that fails leaves the
// snapshot as it was. The named build's data never changes, so once the snapshot is of that build nothing is asked
// of the network.

import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const FRONTEND_DIR = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
/** Where the snapshot is kept (gitignored). */
export const SNAPSHOT_DIR = resolve(FRONTEND_DIR, '.card-data');
/**
 * The build of lotrtcg-card-data the app is built from: a commit of its main branch. Data of another layout
 * (version.json's schemaVersion) also needs SCHEMA_VERSION changed, and card-images.mjs, which reads it.
 */
export const CARD_DATA_COMMIT = 'd85f32bd6627d4f736fecf047689f1164007d206';
/** That build's data/ folder. GEMP_CARD_DATA_URL names another source (a file: URL for a checkout's data/ folder). */
export const DEFAULT_SOURCE = `https://raw.githubusercontent.com/PlayersCouncil/lotrtcg-card-data/${CARD_DATA_COMMIT}/data/`;
/** The card data's layout this build reads (version.json's schemaVersion). */
export const SCHEMA_VERSION = 4;

const VERSION_FILE = 'version.json';
const SETS_FILE = 'sets.json';
/** Where the wiki's pages and the card pictures are: the addresses the paths in the set files follow. */
const LOCATIONS_FILE = 'locations.json';
/** Written beside the data: the source the snapshot was fetched from. */
const SOURCE_FILE = 'fetched-from.txt';

const REQUEST_TIMEOUT_MS = 20_000;
const REQUESTS_AT_ONCE = 6;

export function cardDataSource(env = process.env) {
  const source = env.GEMP_CARD_DATA_URL || DEFAULT_SOURCE;
  return source.endsWith('/') ? source : `${source}/`;
}

/** A local folder given as the source: its file: URL. */
export function folderSource(folder) {
  return `${pathToFileURL(resolve(folder)).href}/`;
}

async function fetchText(url) {
  if (url.startsWith('file:')) {
    return readFileSync(fileURLToPath(url), 'utf8');
  }
  const response = await fetch(url, { signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS) });
  if (!response.ok) {
    throw new Error(`${url} answered ${response.status}`);
  }
  return response.text();
}

function readJson(file) {
  try {
    return JSON.parse(readFileSync(file, 'utf8'));
  } catch {
    return null;
  }
}

const INCOMPLETE = 'is not one complete build of the card data';

function wrongLayout(version) {
  return `schema version ${version.schemaVersion}; this build reads version ${SCHEMA_VERSION}`;
}

/**
 * What is in the snapshot folder. `version` is its version.json when it is one complete build's data of the layout
 * this build reads, with `cards` (every card record, in set order) and `locations` (locations.json); else null, and
 * `problem` then says what is wrong with what is there (null for nothing there). Every file is read: a snapshot with
 * a file that is missing or cut short is not complete.
 */
function inspect(dir) {
  const version = readJson(join(dir, VERSION_FILE));
  if (!version) {
    return { version: null, problem: existsSync(dir) ? INCOMPLETE : null };
  }
  if (version.schemaVersion !== SCHEMA_VERSION) {
    return { version: null, problem: `is of ${wrongLayout(version)}` };
  }
  const sets = readJson(join(dir, SETS_FILE));
  const locations = readJson(join(dir, LOCATIONS_FILE));
  const files = Array.isArray(sets) ? sets.map((set) => readJson(join(dir, String(set.file)))) : [null];
  if (!locations || !files.every((file) => Array.isArray(file?.cards))) {
    return { version: null, problem: INCOMPLETE };
  }
  return { version, problem: null, cards: files.flatMap((file) => file.cards), locations };
}

/** The snapshot's version.json, or null when there is no complete snapshot this build can read. */
export function snapshotVersion(dir = SNAPSHOT_DIR) {
  return inspect(dir).version;
}

/** The source the snapshot was fetched from, or null. */
function snapshotSource(dir) {
  try {
    return readFileSync(join(dir, SOURCE_FILE), 'utf8').trim() || null;
  } catch {
    return null;
  }
}

/**
 * Brings the snapshot to the source's data. Returns `updated` (new data fetched), `current` (already the source's)
 * or `kept` (the pull failed and the snapshot there is stays in use; `error` says why). With no snapshot this build
 * can read to fall back on, a failed pull throws.
 *
 * The named build (DEFAULT_SOURCE) is fetched once: a snapshot fetched from it is current without asking. Any other
 * source is asked for its version.json each time, but when `offline`, where the snapshot there is will do.
 */
export async function pullSnapshot({
  source = cardDataSource(),
  dir = SNAPSHOT_DIR,
  log = console,
  offline = false,
} = {}) {
  const { version: have } = inspect(dir);
  if (have && (source === DEFAULT_SOURCE ? snapshotSource(dir) === source : offline)) {
    return { status: 'current', version: have };
  }
  try {
    const versionText = await fetchText(new URL(VERSION_FILE, source).href);
    const version = JSON.parse(versionText);
    if (version.schemaVersion !== SCHEMA_VERSION) {
      throw new Error(`the card data is of ${wrongLayout(version)}`);
    }
    if (have && have.contentHash === version.contentHash) {
      writeFileSync(join(dir, SOURCE_FILE), `${source}\n`);
      return { status: 'current', version: have };
    }
    const setsText = await fetchText(new URL(SETS_FILE, source).href);
    const files = [LOCATIONS_FILE, ...JSON.parse(setsText).map((set) => set.file)];
    const texts = new Map([
      [VERSION_FILE, versionText],
      [SETS_FILE, setsText],
    ]);
    const queue = [...files];
    await Promise.all(
      Array.from({ length: REQUESTS_AT_ONCE }, async () => {
        for (let file = queue.shift(); file !== undefined; file = queue.shift()) {
          const text = await fetchText(new URL(file, source).href);
          JSON.parse(text); // a truncated file must not become the snapshot
          texts.set(file, text);
        }
      }),
    );
    texts.set(SOURCE_FILE, `${source}\n`);
    const staging = `${dir}.new`;
    rmSync(staging, { recursive: true, force: true });
    for (const [file, text] of texts) {
      mkdirSync(dirname(join(staging, file)), { recursive: true });
      writeFileSync(join(staging, file), text);
    }
    rmSync(dir, { recursive: true, force: true });
    renameSync(staging, dir);
    return { status: 'updated', version };
  } catch (error) {
    // What is there now: putting the new snapshot in place can fail after the one before it is gone
    const left = inspect(dir);
    if (!left.version) {
      const there = left.problem
        ? `the snapshot in ${dir} ${left.problem}, so there is none to build from`
        : `there is no earlier snapshot in ${dir} to build from`;
      throw new Error(
        `Could not fetch the card data from ${source} and ${there}: ${error.message}. Set GEMP_CARD_DATA_URL to a ` +
          "file: URL of a lotrtcg-card-data checkout's data/ folder to build without the network.",
        { cause: error },
      );
    }
    log.warn(
      `Card data: could not fetch from ${source} (${error.message}); building from the snapshot already here ` +
        `(data built ${left.version.builtAt}).`,
    );
    return { status: 'kept', version: left.version, error };
  }
}

/** The snapshot's data: every card record in set order, and where the wiki and the pictures are (locations.json). */
export function readSnapshot(dir = SNAPSHOT_DIR) {
  const { version, problem, cards, locations } = inspect(dir);
  if (!version) {
    throw new Error(
      problem ? `The card data snapshot in ${dir} ${problem}` : `No complete card data snapshot in ${dir}`,
    );
  }
  return { version, cards, locations };
}
