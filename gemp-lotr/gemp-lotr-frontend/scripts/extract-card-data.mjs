#!/usr/bin/env node
// Makes the two generated files the app imports (src/generated/, gitignored):
//
//   card-images.json  every card's picture on the CDN and its wiki page, built from a snapshot of lotrtcg-card-data
//                     (scripts/card-data/snapshot.mjs), the card definitions, blueprintMapping.txt and Gemp's own
//                     pictures (scripts/card-data/gemp-images.mjs); see scripts/card-data/card-images.mjs
//   card-sides.json   the Shadow cards' blueprint ids, from the card definitions
//
// Run by npm before build, start, watch, test, lint and typecheck; so also from Maven and docker/frontend-watch.sh.
// The snapshot is of the build of lotrtcg-card-data that snapshot.mjs names, fetched once. A fetch that fails is
// reported and the build goes on from what is already here: the snapshot there is or, when that cannot be read
// either, the card image table of the build before. Only with neither does it stop.
//
// Usage: node scripts/extract-card-data.mjs [--no-pull] [--check]
//   --no-pull  with another source than the named build (GEMP_CARD_DATA_URL): build from the snapshot there is, and
//              ask the source only when there is none
//   --check    writes nothing and fetches nothing; exits with 1 if a generated file is missing or out of date

import { existsSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { buildCardImages, parseMapping } from './card-data/card-images.mjs';
import { GEMP_IMAGES } from './card-data/gemp-images.mjs';
import { pullSnapshot, readSnapshot, snapshotVersion } from './card-data/snapshot.mjs';

const FRONTEND_DIR = resolve(dirname(fileURLToPath(import.meta.url)), '..');
/** Every card's picture and wiki page. Also copied into the built app (angular.json), where the server reads it. */
export const IMAGES_FILE = resolve(FRONTEND_DIR, 'src/generated/card-images.json');
/** The server's card definitions (HJSON), where each card's name and side are written. */
export const CARD_DEFINITIONS_DIR = resolve(FRONTEND_DIR, '../gemp-lotr-cards/src/main/resources');
/** The Shadow cards' blueprint ids, which the game's phone layout sorts after the Free Peoples ones. */
export const SIDES_FILE = resolve(FRONTEND_DIR, 'src/generated/card-sides.json');

/**
 * The cultures and their side, as the server's Culture enum: a card's culture decides its side
 * (CultureFieldProcessor), but Gollum's, whose cards say their side themselves.
 */
const SHADOW_CULTURES = new Set([
  'dunland',
  'isengard',
  'men',
  'moria',
  'orc',
  'raider',
  'sauron',
  'uruk-hai',
  'wraith',
  'ringwraith',
  'fallen realms',
  'gundabad',
  'mirkwood',
  'smaug',
  'spider',
  'troll',
]);
const FREE_CULTURES = new Set(['dwarven', 'elven', 'gandalf', 'gondor', 'rohan', 'shire', 'esgaroth']);

/**
 * The blueprint ids of the Shadow cards, from the card definitions, with the server's rule for a card's side (the side
 * the deck builder's Side filter shows): its culture's side, or, for Gollum and cards without a culture, its `side`.
 * Promos mapped to a card in blueprintMapping.txt take its side. game/card-sides.mjs (visual-check)
 * compares the result with the server's.
 */
export function extractShadowCards(definitionsDir = CARD_DEFINITIONS_DIR) {
  const cards = readDefinitions(definitionsDir);
  const shadow = new Set();
  for (const [id, { culture, side }] of cards) {
    const byCulture =
      culture === null || culture === 'gollum'
        ? null
        : SHADOW_CULTURES.has(culture)
          ? 'shadow'
          : FREE_CULTURES.has(culture)
            ? 'free'
            : null;
    if ((byCulture ?? side) === 'shadow') shadow.add(id);
  }
  for (const line of readFileSync(join(definitionsDir, 'blueprintMapping.txt'), 'utf8').split(/\r?\n/)) {
    const [from, to] = line.split(',').map((id) => id?.trim());
    if (from && to && !from.startsWith('#') && shadow.has(to)) shadow.add(from);
  }
  return [...shadow].sort((a, b) => a.localeCompare(b, 'en', { numeric: true }));
}

/** Every card the definitions (HJSON) hold, by blueprint id: its title, subtitle, culture and own side, as written. */
export function readDefinitions(definitionsDir = CARD_DEFINITIONS_DIR) {
  const walk = (dir) =>
    readdirSync(dir, { withFileTypes: true }).flatMap((entry) =>
      entry.isDirectory() ? walk(join(dir, entry.name)) : entry.name.endsWith('.hjson') ? [join(dir, entry.name)] : [],
    );
  const files = walk(join(definitionsDir, 'cards')).sort();
  if (files.length === 0) throw new Error(`No card definitions under ${definitionsDir}/cards`);
  const cards = new Map();
  for (const file of files) readCards(readFileSync(file, 'utf8'), cards);
  return cards;
}

/**
 * Reads the cards of one definitions file (HJSON) into `cards`: each card's name, culture and side, its own fields only
 * (one level inside it; deeper ones are a filter's or an effect's). Follows the braces rather than the indentation,
 * which differs between files; a quoteless value runs to the end of its line, so braces in a card's text don't count.
 */
function readCards(source, cards) {
  let depth = 0;
  let card = null;
  let inText = false;
  for (const raw of source.split(/\r?\n/)) {
    if (inText) {
      if (raw.includes("'''")) inText = false;
      continue;
    }
    const line = raw
      .replace(/\/\*.*?\*\//g, '')
      .replace(/^\s*(?:\/\/|#).*$/, '')
      .trim();
    if (line === '') continue;
    const field = line.match(/^"?([\w.-]+)"?\s*:\s*(.*)$/);
    if (field) {
      const [, key, value] = field;
      if (value.startsWith("'''") && !value.slice(3).includes("'''")) {
        inText = true;
        continue;
      }
      if (value.startsWith('{') || value.startsWith('[')) {
        if (depth === 1 && value.startsWith('{') && /^[0-9]+_[0-9A-Za-z.]+$/.test(key)) {
          card = { title: null, subtitle: null, culture: null, side: null };
          cards.set(key, card);
        }
        depth += count(value, '{[') - count(value, '}]');
      } else if (depth === 2 && card !== null && (key === 'culture' || key === 'side')) {
        card[key] = value.replace(/^"|"$/g, '').trim().toLowerCase().replace(/_/g, ' ');
      } else if (depth === 2 && card !== null && (key === 'title' || key === 'subtitle')) {
        card[key] = plainText(value) || null;
      }
      continue;
    }
    // A line of braces, or an array's item: an object in it opens with a brace
    if (/^[{}[\],\s]+$/.test(line) || line.startsWith('{')) {
      depth += count(line, '{[') - count(line, '}]');
      if (depth < 2) card = depth === 1 ? null : card;
    }
  }
}

/** A definition's value as text: without the quotes it may be written in. */
function plainText(value) {
  const text = value.trim();
  const quoted = /^"(.*)"$/.exec(text) ?? /^'(.*)'$/.exec(text);
  return quoted ? quoted[1].replace(/\\(["'\\])/g, '$1') : text;
}

function count(text, characters) {
  return [...text].filter((c) => characters.includes(c)).length;
}

export function renderCardSides(shadow) {
  return JSON.stringify({ shadow }) + '\n';
}

export function renderCardImages(table) {
  return JSON.stringify(table, null, 1) + '\n';
}

/** The card image table from the snapshot there is, and what the build tells about it. */
export function extractCardImages(snapshotDir, definitionsDir = CARD_DEFINITIONS_DIR) {
  const { cards, locations } = readSnapshot(snapshotDir);
  return buildCardImages({
    cards,
    locations,
    definitions: readDefinitions(definitionsDir),
    copies: parseMapping(readFileSync(join(definitionsDir, 'blueprintMapping.txt'), 'utf8')),
    gemp: GEMP_IMAGES,
  });
}

/** How many cards without a picture the build names before it only counts them. */
const NAMED_WITHOUT_PICTURE = 30;

function tell(report, version) {
  const listed = Object.entries({
    'from lotrtcg-card-data': report.records + report.listedCopies,
    'named in blueprintMapping.txt': report.namedPictures,
    "copies with their card's picture": report.cardsPictures,
    'named by the set': report.conventional,
  })
    .map(([what, count]) => `${count} ${what}`)
    .join(', ');
  console.log(`Card images (card data built ${version.builtAt}): ${listed}.`);
  for (const note of report.notes) console.warn(`Card images: ${note}`);
  if (report.noPicture.length > 0) {
    const named = report.noPicture.slice(0, NAMED_WITHOUT_PICTURE).join(', ');
    const more = report.noPicture.length - NAMED_WITHOUT_PICTURE;
    console.warn(
      `Card images: ${report.noPicture.length} cards have no picture and are drawn as "no image" cards: ${named}` +
        (more > 0 ? `, and ${more} more` : ''),
    );
  }
}

/**
 * Brings the snapshot to the card data the build names (pullSnapshot's options). False when that fails with no
 * snapshot to build from, yet a card image table of an earlier build is there: that table then stays as it is, with
 * a warning, so that card data which cannot be had does not stop a build that had it before. With no such table
 * either, the failure is thrown.
 */
export async function bringCardData({ imagesFile = IMAGES_FILE, log = console, ...pull } = {}) {
  try {
    const pulled = await pullSnapshot({ log, ...pull });
    if (pulled.status === 'updated') log.log(`Card data: fetched the data built ${pulled.version.builtAt}.`);
    return true;
  } catch (error) {
    if (!existsSync(imagesFile)) throw error;
    log.warn(`Card data: ${error.message}`);
    log.warn(
      `Card images: WARNING: ${imagesFile} is left as the build before made it. Cards and pictures newer than ` +
        'that build are missing from it until the card data can be fetched.',
    );
    return false;
  }
}

async function main(args) {
  const check = args.includes('--check');
  // Without card data to build the table from (bringCardData), the one already built stays as it is
  const cardData = check || (await bringCardData({ offline: args.includes('--no-pull') }));
  const images = cardData ? extractCardImages() : null;
  let changed = false;
  for (const [file, json] of [
    ...(images ? [[IMAGES_FILE, renderCardImages(images.table)]] : []),
    [SIDES_FILE, renderCardSides(extractShadowCards())],
  ]) {
    let current = null;
    try {
      current = readFileSync(file, 'utf8');
    } catch {
      // missing: written below, or reported by --check
    }
    if (check) {
      if (current !== json) {
        console.error(`${file} is out of date; run: node scripts/extract-card-data.mjs`);
        process.exit(1);
      }
      continue;
    }
    if (current !== json) {
      mkdirSync(dirname(file), { recursive: true });
      writeFileSync(file, json);
      console.log(`Card data written to ${file}`);
      changed = changed || file === IMAGES_FILE;
    }
  }
  if (changed) tell(images.report, snapshotVersion());
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).catch((error) => {
    console.error(error.message);
    process.exit(1);
  });
}
