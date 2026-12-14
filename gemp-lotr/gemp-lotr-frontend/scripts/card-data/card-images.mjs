// Builds the card image table (src/generated/card-images.json): for every blueprint ID the game can show, where its
// picture is on the CDN and which wiki page is the card's.
//
// lotrtcg-card-data says what an ID shows wherever it knows the ID; blueprintMapping.txt and Gemp's own rules fill in
// the rest. What each ID gets, first match first:
//   1. a card of lotrtcg-card-data (the record's `gemp_id`): the picture of the revision Gemp plays it at, and its
//      wiki page;
//   2. a PC erratum (the `gemp_id` of one of a card's revisions): that revision's picture, and the card's wiki page;
//   3. a copy lotrtcg-card-data knows by the copy's own ID (the `gemp_id` of a reprint's record, or of one of a
//      card's `alts`): that printing's picture and page;
//   4. a copy (blueprintMapping.txt) that names its own picture there: that picture, its card's wiki page;
//   5. any other copy: its card's picture and page. An `alts` entry with no picture of its own is such a copy: the
//      card itself under another Gemp ID (Soldier's Cache is the wiki's and Gemp's 18_58, and Gemp's 17_35);
//   6. a card of a set whose pictures are named by the tree's rule alone (GEMP_IMAGES.conventionalSets): that name;
//   7. anything else Gemp defines: no picture. The client draws such a card as a "no image" card with its name, and
//      the build lists them.

/** LOTR-EN01S012.1, HDG-EN30S043.0, LOTR-ENV1U040.0: game, language, set, subset, number, revision. */
const WIKI_ID = /^([A-Z]+)-([A-Z]{2})([0-9A-Z]{2})([A-Z])(\d{3})\.(\d+)$/;
/**
 * The standard-size pictures of the CDN's tree: <tree><standard-size folder>/<language>/<set>/<wiki ID>_card.jpg.
 * A picture sits this many folders deep in the standard-size folder, its file counted.
 */
const PICTURE_DEPTH = 3;
const CARD_FILE_SUFFIX = '_card.jpg';
/** Of a record's `images`, the standard-size picture. */
const STANDARD = '1x';
/** The language code lotrtcg-card-data keeps a card's tengwar printing under. */
const TENGWAR = 'TW';
/**
 * Whose revisions a card of Decipher's has under its own ID: Decipher's errata, and the corrections Gemp plays the
 * card with. The PC's errata of it are blueprints of their own.
 */
const PLAYED_ISSUERS = new Set(['Decipher', 'Gemp']);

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

/** An address of locations.json, ending in a slash: what the paths of the card data follow. */
function address(value, name) {
  if (typeof value !== 'string' || !/^[a-z][a-z0-9+.-]*:\/\/[^/]+/i.test(value)) {
    throw new Error(`The card data's locations.json gives no address for "${name}"`);
  }
  return value.endsWith('/') ? value : `${value}/`;
}

/**
 * The revisions a card has under its own ID, in order. A card of Decipher's has Decipher's and Gemp's, the PC's being
 * blueprints of their own; a card of any other set has every one.
 */
function ownRevisions(card, gemp) {
  const id = splitBlueprintId(card.gemp_id);
  if (!id || !inRanges(id.set, gemp.decipherSets)) {
    return card.revs;
  }
  return card.revs.filter((rev, at) => at === 0 || PLAYED_ISSUERS.has(rev.issuer));
}

/**
 * @param cards        lotrtcg-card-data's card records (every set file's `cards`)
 * @param locations    lotrtcg-card-data's locations.json: the addresses its picture and wiki page paths follow
 * @param definitions  Map of Gemp's blueprint IDs to { title, subtitle } (the card definitions)
 * @param copies       parseMapping's result
 * @param gemp         GEMP_IMAGES (gemp-images.mjs)
 * @returns { table, report }: the table to write, and what the build tells about it
 */
export function buildCardImages({ cards, locations, definitions, copies, gemp }) {
  const tree = address(locations?.images, 'images');
  const wiki = address(locations?.wiki, 'wiki');
  let size = null;
  /**
   * A picture's path in the tree (/1X/EN/01/LOTR-EN01S012.1_card.jpg) as a path under the tree's standard-size
   * folder. That folder's name is learnt from the first path: the card data says where the pictures are, so renaming
   * the folder there needs no change here.
   */
  const picture = (path, what) => {
    const parts = String(path).split('/');
    if (parts.length !== PICTURE_DEPTH + 2 || parts[0] !== '' || parts.slice(1).includes('')) {
      throw new Error(`${what}: ${path} is not a picture's path in the tree (/<size>/<language>/<set>/<file>)`);
    }
    const pathSize = `${parts[1]}/`;
    size ??= pathSize;
    if (pathSize !== size) {
      throw new Error(`${what}: ${path} is not in the standard-size folder (${tree}${size})`);
    }
    return parts.slice(2).join('/');
  };
  /** The standard-size picture of a record's or a revision's `images`, or null when it has none. */
  const pictureOf = (images, what) => (images?.[STANDARD] ? picture(images[STANDARD], what) : null);
  /** A wiki page's path (/Gimli,_Dwarf_of_Erebor_(1U12)) as the page's name. */
  const page = (path, what) => {
    if (typeof path !== 'string' || !path.startsWith('/') || path.length === 1) {
      throw new Error(`${what}: ${path} is not a wiki page's path (/<page>)`);
    }
    return path.slice(1);
  };
  /**
   * What an ID shows of a card, given the revisions the ID has of it, in order: the last one's picture, or the
   * nearest earlier one's when it has none (it changed the text and was never printed), and the card's wiki page.
   * `history` is the pictures of the revisions before the one whose picture is shown (null where the tree has none):
   * what the errata viewer shows as the original and as the previous version. Null for a card shown as first printed.
   */
  const shown = (card, revs) => {
    const pictures = revs.map((rev) => pictureOf(rev.images, `${card.id}.${rev.revision}`));
    const at = pictures.findLastIndex((path) => path !== null);
    return {
      entry: {
        ...(at >= 0 ? { image: pictures[at] } : {}),
        ...(card.wiki ? { wiki: page(card.wiki, card.id) } : {}),
      },
      history: at > 0 ? pictures.slice(0, at) : null,
    };
  };

  const records = new Map(cards.map((card) => [card.id, card]));
  /** What each ID is called: a copy is called as its card. */
  const names = new Map(definitions);
  const entries = new Map();
  /** The IDs that are a card or a PC erratum in lotrtcg-card-data, and those it knows as a copy of one. */
  const ownIds = new Set();
  const listedIds = new Set();
  const report = {
    records: 0,
    namedPictures: 0,
    listedCopies: 0,
    cardsPictures: 0,
    conventional: 0,
    noPicture: [],
    notes: [],
  };
  const own = (id, entry) => {
    if (ownIds.has(id)) {
      report.notes.push(`${id}: the ID of more than one card or revision in lotrtcg-card-data; the first is used`);
      return;
    }
    ownIds.add(id);
    entries.set(id, entry);
    report.records++;
  };

  for (const card of cards) {
    if (!Array.isArray(card.revs) || card.revs.length === 0) {
      throw new Error(`${card.id}: a record with no revisions, so not card data of the layout this build reads`);
    }
    if (card.reprintOf) {
      continue; // a printing of another card: a copy, below
    }
    if (card.gemp_id) {
      const { entry, history } = shown(card, ownRevisions(card, gemp));
      // The standard printing's picture: the card data keeps a language's printings as one, a foil scan where it
      // has no other
      const tengwar = card.lang?.[TENGWAR]?.images?.[STANDARD];
      if (tengwar && wikiIdOf(tengwar)?.subset === 'S') {
        entry.tengwar = picture(tengwar, `${card.id} (Tengwar)`);
      }
      if (history) {
        entry.history = history;
      }
      own(card.gemp_id, entry);
    }
    card.revs.forEach((rev, at) => {
      if (rev.gemp_id) {
        // A PC erratum is the card with every revision up to its own
        const { entry, history } = shown(card, card.revs.slice(0, at + 1));
        own(rev.gemp_id, history ? { ...entry, history } : entry);
      }
    });
  }

  /**
   * Step 3: the printings lotrtcg-card-data knows by an ID of their own. An ID that is also a card's own (a
   * mega-sized printing of the card itself, say) shows the card.
   */
  const list = (id, image, wikiPath, what) => {
    if (!image || ownIds.has(id)) {
      return;
    }
    if (listedIds.has(id)) {
      report.notes.push(`${id}: lotrtcg-card-data lists more than one printing under this ID; the first is used`);
      return;
    }
    listedIds.add(id);
    entries.set(id, { image, ...(wikiPath ? { wiki: page(wikiPath, what) } : {}) });
    report.listedCopies++;
  };
  // Reprints first: a physical printing stands before one that never was
  for (const card of cards) {
    if (card.reprintOf && card.gemp_id) {
      const wikiPath = card.wiki ?? records.get(card.reprintOf)?.wiki;
      list(card.gemp_id, pictureOf(card.revs[0].images, card.id), wikiPath, card.id);
    }
  }
  /** The card itself under another Gemp ID: an `alts` entry with no picture, a copy (step 5) of its card. */
  const sameCard = [];
  const mapped = new Set(copies.map(({ copy }) => copy));
  for (const card of cards) {
    for (const alt of card.alts ?? []) {
      if (!alt.gemp_id) {
        continue;
      }
      const what = `${alt.id ?? card.id} (${alt.gemp_id})`;
      const image = pictureOf(alt.images, what);
      if (image) {
        list(alt.gemp_id, image, alt.wiki ?? card.wiki, what);
      } else if (card.gemp_id && !mapped.has(alt.gemp_id)) {
        sameCard.push({ copy: alt.gemp_id, card: card.gemp_id, picture: null });
      }
    }
  }

  for (const { copy, card, picture: named } of [...copies, ...sameCard]) {
    if (ownIds.has(copy)) {
      report.notes.push(
        `${copy}: mapped to ${card} but also a card of its own in lotrtcg-card-data; the mapping is ignored`,
      );
      continue;
    }
    const of = entries.get(card);
    if (listedIds.has(copy)) {
      const listed = entries.get(copy).image;
      if (named && picturePath(named) !== listed) {
        report.notes.push(
          `${copy}: blueprintMapping.txt names ${named}, lotrtcg-card-data lists ${listed}; the card data's is used`,
        );
      }
    } else if (named) {
      entries.set(copy, { image: picturePath(named), ...(of?.wiki ? { wiki: of.wiki } : {}) });
      report.namedPictures++;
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

  if (cards.length > 0 && !size) {
    throw new Error('The card data names no picture at all');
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

function byBlueprint(a, b) {
  return a.localeCompare(b, 'en', { numeric: true });
}
