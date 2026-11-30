// The snapshot of lotrtcg-card-data the card image table is built from: its data/ folder, as published.
//
// A pull asks the source for version.json and, when its contentHash is not the snapshot's, fetches sets.json and every
// set file it names into a new folder that then replaces the snapshot, so the snapshot is always one complete build's
// data. A pull that fails leaves the snapshot as it was.

import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const FRONTEND_DIR = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
/** Where the snapshot is kept (gitignored). */
export const SNAPSHOT_DIR = resolve(FRONTEND_DIR, '.card-data');
/** lotrtcg-card-data's data/ folder on its main branch. GEMP_CARD_DATA_URL names another (a file: URL for a checkout). */
export const DEFAULT_SOURCE = 'https://raw.githubusercontent.com/PlayersCouncil/lotrtcg-card-data/main/data/';
/** The card data's layout this build reads (version.json's schemaVersion). */
export const SCHEMA_VERSION = 2;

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

/** The snapshot's version.json, or null when there is no complete snapshot. */
export function snapshotVersion(dir = SNAPSHOT_DIR) {
  const version = readJson(join(dir, 'version.json'));
  const sets = readJson(join(dir, 'sets.json'));
  if (!version || !Array.isArray(sets) || !sets.every((set) => existsSync(join(dir, set.file)))) {
    return null;
  }
  return version;
}

/**
 * Brings the snapshot up to the source's data. Returns `updated` (new data fetched), `current` (already the
 * source's) or `kept` (the pull failed and the snapshot there is stays in use; `error` says why). With no snapshot to
 * fall back on, a failed pull throws.
 */
export async function pullSnapshot({ source = cardDataSource(), dir = SNAPSHOT_DIR, log = console } = {}) {
  const have = snapshotVersion(dir);
  try {
    const versionText = await fetchText(new URL('version.json', source).href);
    const version = JSON.parse(versionText);
    if (version.schemaVersion !== SCHEMA_VERSION) {
      throw new Error(
        `the card data is schema version ${version.schemaVersion}; this build reads version ${SCHEMA_VERSION}`,
      );
    }
    if (have && have.contentHash === version.contentHash) {
      return { status: 'current', version: have };
    }
    const setsText = await fetchText(new URL('sets.json', source).href);
    const files = JSON.parse(setsText).map((set) => set.file);
    const texts = new Map([
      ['version.json', versionText],
      ['sets.json', setsText],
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
    if (!have) {
      throw new Error(
        `Could not fetch the card data from ${source} and there is no earlier snapshot in ${dir} to build from: ` +
          `${error.message}. Set GEMP_CARD_DATA_URL to a file: URL of a lotrtcg-card-data checkout's data/ folder to ` +
          'build without the network.',
        { cause: error },
      );
    }
    log.warn(`Card data: could not fetch from ${source} (${error.message}); building from the snapshot already here.`);
    return { status: 'kept', version: have, error };
  }
}

/** Every card record of the snapshot, in set order. */
export function readSnapshot(dir = SNAPSHOT_DIR) {
  const version = snapshotVersion(dir);
  if (!version) {
    throw new Error(`No complete card data snapshot in ${dir}`);
  }
  const sets = readJson(join(dir, 'sets.json'));
  const cards = sets.flatMap((set) => readJson(join(dir, set.file)).cards);
  return { version, cards };
}
