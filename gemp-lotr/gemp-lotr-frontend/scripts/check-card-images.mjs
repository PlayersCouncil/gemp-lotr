#!/usr/bin/env node
// Checks the card image table (src/generated/card-images.json) against what the CDN holds: every picture the table
// names (cards, their tengwar printings and earlier versions, the card back, products with a CDN address) must be a
// file of the CDN's own file list. Exits with 1 and names the missing ones otherwise.
//
// Usage: node scripts/check-card-images.mjs [file list URL or file]
//   The file list is the CDN's directory index; GEMP_CDN_FILE_LIST or the argument names another copy of it.

import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const FRONTEND_DIR = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const TABLE_FILE = resolve(FRONTEND_DIR, 'src/generated/card-images.json');
const DEFAULT_FILE_LIST = 'https://files.lotrtcgpc.net/_dirindex/manifest.json';

async function readFileList(source) {
  if (!/^https?:/.test(source)) {
    return JSON.parse(readFileSync(source, 'utf8'));
  }
  const response = await fetch(source, { signal: AbortSignal.timeout(120_000) });
  if (!response.ok) {
    throw new Error(`${source} answered ${response.status}`);
  }
  return response.json();
}

/** Every file of the list, as its path from the CDN's root. */
function filesOf(node, prefix = '', files = new Set()) {
  for (const [name] of node.f ?? []) {
    files.add(prefix + name);
  }
  for (const [name, child] of Object.entries(node.d ?? {})) {
    filesOf(child, `${prefix}${name}/`, files);
  }
  return files;
}

async function main(args) {
  const table = JSON.parse(readFileSync(TABLE_FILE, 'utf8'));
  const files = filesOf((await readFileList(args[0] ?? process.env.GEMP_CDN_FILE_LIST ?? DEFAULT_FILE_LIST)).root);
  const origin = new URL(table.cdn).origin;
  /** What the table names, as [what it is, its address]. */
  const named = [['the card back', table.cdn + table.size + table.back]];
  const address = (picture) => (/^[a-z][a-z0-9+.-]*:/i.test(picture) ? picture : table.cdn + table.size + picture);
  for (const [id, card] of Object.entries(table.cards)) {
    if (card.image) named.push([id, address(card.image)]);
    if (card.tengwar) named.push([`${id} (tengwar)`, address(card.tengwar)]);
    (card.history ?? []).forEach((picture, version) => {
      if (picture) named.push([`${id} (version ${version})`, address(picture)]);
    });
  }
  for (const [name, picture] of Object.entries({ ...table.local, ...table.packs })) {
    if (picture.startsWith(origin)) named.push([name, picture]);
  }
  const missing = named.filter(([, url]) => !files.has(decodeURIComponent(new URL(url).pathname).slice(1)));
  const withoutPicture = Object.entries(table.cards).filter(([, card]) => !card.image);
  console.log(
    `${named.length} pictures named, ${missing.length} not on the CDN; ` +
      `${withoutPicture.length} cards have no picture (drawn as "no image" cards).`,
  );
  for (const [what, url] of missing) console.log(`  missing: ${what}  ${url}`);
  for (const [id] of withoutPicture) console.log(`  no picture: ${id}`);
  process.exit(missing.length > 0 ? 1 : 0);
}

main(process.argv.slice(2)).catch((error) => {
  console.error(error.message);
  process.exit(1);
});
