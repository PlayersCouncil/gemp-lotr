// Builds the card image table (src/generated/card-images.json): for every blueprint ID the game can show, where its
// picture is on the CDN and which wiki page is the card's.
//
// What each ID gets, first match first:
//   1. a card or errata record of lotrtcg-card-data: the picture and wiki page it gives for that ID;
//   2. a copy (blueprintMapping.txt) that names its own picture there: that picture, its card's wiki page;
//   3. a copy lotrtcg-card-data lists a picture for (an "alt" of its card under the copy's ID): that picture and page;
//   4. any other copy: its card's picture and page;
//   5. a card of a set whose pictures are named by the tree's rule alone (GEMP_IMAGES.conventionalSets): that name;
//   6. anything else Gemp defines: no picture. The client draws such a card as a "no image" card with its name, and
//      the build lists them.

/** LOTR-EN01S012.1, HDG-EN30S043.0, LOTR-ENV1U040.0: game, language, set, subset, number, revision. */
const WIKI_ID = /^([A-Z]+)-([A-Z]{2})([0-9A-Z]{2})([A-Z])(\d{3})\.(\d+)$/;
/**
 * The standard-size pictures of the CDN's tree: <tree><standard-size folder>/<language>/<set>/<wiki ID>_card.jpg.
 * A picture sits this many folders deep in the standard-size folder, its file counted.
 */
const PICTURE_DEPTH = 3;
const CARD_FILE_SUFFIX = '_card.jpg';
const TENGWAR = 'TW';

export function parseWikiId(wikiId) {
  const match = WIKI_ID.exec(wikiId);
  if (!match) {
    return null;
  }
  const [, game, language, set, subset, number, revision] = match;
  return { game, language, set, subset, number: Number(number), revision: Number(revision) };
}

/** Where the tree keeps a card's standard-size picture, under its standard-size folder: EN/01/LOTR-EN01S012.1_card.jpg */
export function picturePath(wikiId) {
  const id = parseWikiId(wikiId);
  if (!id) {
    throw new Error(`"${wikiId}" is not a wiki card ID (LOTR-EN01S012.0)`);
  }
  return `${id.language}/${id.set}/${wikiId}${CARD_FILE_SUFFIX}`;
}

/** The wiki ID a picture path is the file of, or null for a file of another name. */
function wikiIdOf(path) {
  const file = path.slice(path.lastIndexOf('/') + 1);
  return file.endsWith(CARD_FILE_SUFFIX) ? parseWikiId(file.slice(0, -CARD_FILE_SUFFIX.length)) : null;
}

/**
 * Whether a picture is an errata'd printing of a card Decipher printed: the standard picture of a Decipher set's card
 * at a later revision (Decipher's own errata, or a correction Gemp plays it with). Such a card is drawn with the
 * errata marker. A PC erratum is its own blueprint (sets 50 and up), marked by its set; a full-art or tournament
 * picture numbers its variants with the revision and is no errata.
 */
function isErrataPicture(path, decipherSets) {
  const id = wikiIdOf(path);
  if (!id || id.game !== 'LOTR' || id.subset !== 'S' || id.revision === 0 || !/^\d\d$/.test(id.set)) {
    return false;
  }
  return inRanges(Number(id.set), decipherSets);
}

function inRanges(number, ranges) {
  return ranges.some(([low, high]) => number >= low && number <= high);
}

export function splitBlueprintId(blueprintId) {
  const match = /^(\d+)_(\d+)$/.exec(blueprintId);
  return match ? { set: Number(match[1]), number: Number(match[2]) } : null;
}

/** blueprintMapping.txt: each copy, the card it is a copy of, and the wiki ID of its own picture if it names one. */
export function parseMapping(text) {
  const copies = [];
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    if (line === '' || line.startsWith('#')) {
      continue;
    }
    const [copy, card, picture] = line.split(',').map((part) => part.trim());
    if (copy && card) {
      copies.push({ copy, card, picture: picture || null });
    }
  }
  return copies;
}

function fullName(definition) {
  if (!definition?.title) {
    return null;
  }
  return definition.subtitle ? `${definition.title}, ${definition.subtitle}` : definition.title;
}

/**
 * @param cards        lotrtcg-card-data's card records (every set file's `cards`)
 * @param definitions  Map of Gemp's blueprint IDs to { title, subtitle } (the card definitions)
 * @param copies       parseMapping's result
 * @param gemp         GEMP_IMAGES (gemp-images.mjs)
 * @returns { table, report }: the table to write, and what the build tells about it
 */
export function buildCardImages({ cards, definitions, copies, gemp }) {
  let tree = null;
  let size = null;
  let wiki = null;
  /**
   * A CDN address as a path under the tree's standard-size folder. The tree and that folder's name are learnt from
   * the first address: the card data says where the pictures are, so renaming the folder there needs no change here.
   */
  const picture = (url, what) => {
    const parts = url.split('/');
    const urlTree = `${parts.slice(0, -PICTURE_DEPTH - 1).join('/')}/`;
    const urlSize = `${parts.at(-PICTURE_DEPTH - 1)}/`;
    if (!/^[a-z][a-z0-9+.-]*:\/\/[^/]+\//i.test(urlTree) || parts.slice(-PICTURE_DEPTH - 1).includes('')) {
      throw new Error(`${what}: ${url} is not a picture in a tree (<tree>/<size>/<language>/<set>/<file>)`);
    }
    tree ??= urlTree;
    size ??= urlSize;
    if (urlTree !== tree) {
      throw new Error(`${what}: ${url} is not under ${tree}`);
    }
    if (urlSize !== size) {
      throw new Error(`${what}: ${url} is not in the standard-size folder (${tree}${size})`);
    }
    return parts.slice(-PICTURE_DEPTH).join('/');
  };
  /** A wiki page address as the page's name in it; the wiki is learnt from the first one. */
  const page = (url, what) => {
    const at = url.lastIndexOf('/wiki/') + '/wiki/'.length;
    wiki ??= url.slice(0, at);
    if (!url.startsWith(wiki)) {
      throw new Error(`${what}: ${url} is not a page of ${wiki}`);
    }
    return url.slice(wiki.length);
  };

  const records = new Map(cards.map((card) => [card.id, card]));
  /** What each ID is called: a copy is called as its card. */
  const names = new Map(definitions);
  const entries = new Map();
  const report = {
    records: 0,
    namedPictures: 0,
    listedCopies: 0,
    cardsPictures: 0,
    conventional: 0,
    noPicture: [],
    notes: [],
  };

  for (const card of cards) {
    const entry = {};
    const url = card.images?.['1x'];
    if (url) {
      entry.image = picture(url, card.id);
    }
    if (card.wikiUrl) {
      entry.wiki = page(card.wikiUrl, card.id);
    }
    const tengwar = (card.translations ?? []).find(
      (printing) => printing.language === TENGWAR && printing.subset === 'S' && printing.images?.['1x'],
    );
    if (tengwar) {
      entry.tengwar = picture(tengwar.images['1x'], `${card.id} (Tengwar)`);
    }
    const history = earlierPictures(card, records, picture);
    if (history) {
      entry.history = history;
    }
    entries.set(card.id, entry);
    report.records++;
  }

  /** Step 3's pictures: what lotrtcg-card-data lists under a copy's own ID (its standard printing, if it lists several). */
  const listed = new Map();
  const listedStandard = new Set();
  for (const card of cards) {
    for (const alt of card.alts ?? []) {
      const url = alt.images?.['1x'];
      if (alt.gempId === card.id || !url) {
        continue;
      }
      const standard = alt.subset === 'S';
      if (listed.has(alt.gempId) && (!standard || listedStandard.has(alt.gempId))) {
        if (standard) {
          report.notes.push(`${alt.gempId}: lotrtcg-card-data lists more than one standard picture; the first is used`);
        }
        continue;
      }
      const wikiPage = alt.wikiUrl ?? card.wikiUrl;
      listed.set(alt.gempId, {
        image: picture(url, alt.gempId),
        ...(wikiPage ? { wiki: page(wikiPage, alt.gempId) } : {}),
      });
      if (standard) {
        listedStandard.add(alt.gempId);
      }
    }
  }

  for (const { copy, card, picture: named } of copies) {
    if (entries.has(copy)) {
      report.notes.push(
        `${copy}: mapped to ${card} but also a card of its own in lotrtcg-card-data; the mapping is ignored`,
      );
      continue;
    }
    const of = entries.get(card);
    if (named) {
      entries.set(copy, { image: picturePath(named), ...(of?.wiki ? { wiki: of.wiki } : {}) });
      report.namedPictures++;
    } else if (listed.has(copy)) {
      entries.set(copy, listed.get(copy));
      report.listedCopies++;
    } else if (of) {
      // Its card's own picture, drawn as the card is (a tengwar copy of it too)
      entries.set(copy, {
        ...(of.image ? { image: of.image } : {}),
        ...(of.wiki ? { wiki: of.wiki } : {}),
        ...(of.tengwar ? { tengwar: of.tengwar } : {}),
      });
      report.cardsPictures++;
    } else {
      entries.set(copy, {});
    }
    if (!names.has(copy) && names.has(card)) {
      names.set(copy, names.get(card));
    }
  }

  for (const id of names.keys()) {
    if (entries.has(id)) {
      continue;
    }
    const parts = splitBlueprintId(id);
    if (parts && inRanges(parts.set, gemp.conventionalSets)) {
      const set = String(parts.set).padStart(2, '0');
      const number = String(parts.number).padStart(3, '0');
      entries.set(id, { image: picturePath(`LOTR-EN${set}S${number}.0`) });
      report.conventional++;
    } else {
      entries.set(id, {});
    }
  }

  const table = {};
  const ids = [...entries.keys()].sort(byBlueprint);
  for (const id of ids) {
    const entry = entries.get(id);
    const parts = splitBlueprintId(id);
    if (parts && inRanges(parts.set, gemp.unlistedSets)) {
      continue;
    }
    if (Object.hasOwn(gemp.local, id)) {
      continue; // Gemp's own picture (GEMP_IMAGES.local)
    }
    if (entry.image && isErrataPicture(entry.image, gemp.decipherSets)) {
      entry.errata = true;
    }
    // The name a card with no picture is drawn with; one with a wiki page is named by the page
    const name = entry.wiki ? null : fullName(names.get(id));
    if (name) {
      entry.name = name;
    }
    if (!entry.image) {
      report.noPicture.push(id);
    }
    table[id] = entry;
  }

  if (cards.length > 0 && (!tree || !wiki)) {
    throw new Error('The card data names no picture or no wiki page at all');
  }
  return {
    table: {
      cdn: tree,
      size,
      wiki,
      back: picturePath(gemp.cardBack),
      cards: table,
      local: gemp.local,
      packs: gemp.packs,
    },
    report,
  };
}

/**
 * The pictures of the versions before the one a record shows, by revision (null where the tree has none): what the
 * errata viewer shows as the original and as the previous version. Null for a card shown at revision 0. A PC erratum's
 * versions are its original card's.
 */
function earlierPictures(card, records, picture) {
  const shown = card.images?.['1x'];
  const versions = (card.kind === 'errata' ? records.get(card.errataOf)?.versions : card.versions) ?? [];
  const at = versions.findIndex((version) => version.images?.['1x'] === shown);
  if (!shown || at <= 0) {
    return null;
  }
  return versions.slice(0, at).map((version) => {
    const url = version.images?.['1x'];
    return url ? picture(url, version.wikiId) : null;
  });
}

function byBlueprint(a, b) {
  return a.localeCompare(b, 'en', { numeric: true });
}
