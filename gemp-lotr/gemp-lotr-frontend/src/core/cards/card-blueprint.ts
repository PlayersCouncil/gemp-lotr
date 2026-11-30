import { siteImage } from '../platform/app-paths';

/**
 * Blueprint IDs and where a card's picture is.
 *
 * Every card's picture and wiki page come from the card image table (card-data.ts): built before each build from
 * lotrtcg-card-data, so from the wiki, with Gemp's own pictures (products, the Future Prize). Nothing here works a
 * picture's address out from a card's number. Which cards lie on their side is still told by number, as the legacy
 * Card.js told it.
 *
 * Blueprint ID markers: "*" = foil, "^" = alternate image, "T" after the card number = tengwar, e.g. "1_2*", "1_2T".
 */

/** One card of the image table. Every field is left out when there is nothing to say. */
export interface CardImageEntry {
  /** Its picture: a path under the CDN's standard-size folder, or a whole address. */
  readonly image?: string;
  /** Its page on the wiki: the page's name in an address. */
  readonly wiki?: string;
  /** The picture of its tengwar printing. */
  readonly tengwar?: string;
  /** The picture is an errata'd printing of a card Decipher printed: drawn with the errata marker. */
  readonly errata?: boolean;
  /** The pictures of its earlier versions, oldest first (null where there is none): the errata viewer's "before". */
  readonly history?: readonly (string | null)[];
  /** What it is called, for a card with no wiki page to tell (one without a picture is drawn with its name). */
  readonly name?: string;
}

/** src/generated/card-images.json (scripts/card-data/card-images.mjs builds it). */
export interface CardImageTable {
  /** The CDN's picture tree, and its standard-size folder in it. */
  readonly cdn: string;
  readonly size: string;
  /** The wiki's pages. */
  readonly wiki: string;
  /** The back every card shares. */
  readonly back: string;
  readonly cards: Readonly<Record<string, CardImageEntry>>;
  /** Cards whose picture Gemp serves itself. */
  readonly local: Readonly<Record<string, string>>;
  /** Booster and starter product pictures, by product name. */
  readonly packs: Readonly<Record<string, string>>;
}

/** Absolute here: the legacy relative "images/..." would resolve against the Angular app's base URL. */
const FUTURE_PRIZE_IMAGE = siteImage('future_prize.jpg');
export const RULES_IMAGE = siteImage('rules.jpg');
/** Set 404 holds the "Future Prize" placeholders handed out for promised prizes: one picture for all of them. */
const FUTURE_PRIZE_SET = 404;

/** Set and card number: the whole numbers around the first "_" (NaN where there is none). */
export function parseBlueprint(blueprintId: string): { setNo: number; cardNo: number } {
  const separator = blueprintId.indexOf('_');
  const setPart = separator >= 0 ? blueprintId.substring(0, separator) : '';
  return { setNo: parseInt(setPart, 10), cardNo: parseInt(blueprintId.substring(separator + 1), 10) };
}

/** Removes the foil, alternate-image and tengwar markers. */
export function stripBlueprintId(blueprintId: string): string {
  return blueprintId
    .replace('*', '')
    .replace('^', '')
    .replace(/(_\d+)T/, '$1');
}

export function isFoil(blueprintId: string): boolean {
  return blueprintId.includes('*', 2);
}

export function isTengwar(blueprintId: string): boolean {
  return /(_\d+)T/.test(blueprintId);
}

function own<T>(table: Readonly<Record<string, T>>, key: string): T | null {
  return Object.hasOwn(table, key) ? (table[key] ?? null) : null;
}

/** The table's card for a blueprint ID without markers, or null when it has none. */
export function cardEntry(table: CardImageTable, bareBlueprint: string): CardImageEntry | null {
  return own(table.cards, bareBlueprint);
}

export function isPack(table: CardImageTable, blueprintId: string): boolean {
  return own(table.packs, blueprintId) !== null;
}

/** Set 404 "Future Prize" placeholders, shown in collections but never addable to a deck. */
export function isPlaceholder(blueprintId: string | null): boolean {
  if (blueprintId == null) {
    return false;
  }
  const separator = blueprintId.indexOf('_');
  return separator > 0 && parseInt(blueprintId.substring(0, separator), 10) === FUTURE_PRIZE_SET;
}

/** A picture of the table as an address: one given as a path is under the CDN's standard-size folder. */
export function pictureUrl(table: CardImageTable, picture: string): string {
  return /^(?:[a-z][a-z0-9+.-]*:|\/)/i.test(picture) ? picture : `${table.cdn}${table.size}${picture}`;
}

/**
 * The picture of a card or product, for a blueprint ID without markers; "" when it has none (it is then drawn as a
 * "no image" card: NoImageCardComponent). `tengwar` asks for the tengwar printing's, where the card has one.
 */
export function getImageUrl(table: CardImageTable, bareBlueprint: string, tengwar = false): string {
  const fixed = own(table.local, bareBlueprint) ?? own(table.packs, bareBlueprint);
  if (fixed !== null) {
    return pictureUrl(table, fixed);
  }
  if (parseBlueprint(bareBlueprint).setNo === FUTURE_PRIZE_SET) {
    return FUTURE_PRIZE_IMAGE;
  }
  const entry = cardEntry(table, bareBlueprint);
  const picture = (tengwar ? entry?.tengwar : null) ?? entry?.image;
  return picture ? pictureUrl(table, picture) : '';
}

/** The card's page on the wiki, or null when it has none. */
export function getWikiUrl(table: CardImageTable, bareBlueprint: string): string | null {
  const page = cardEntry(table, bareBlueprint)?.wiki;
  return page ? table.wiki + page : null;
}

/** "Gimli,_Dwarf_of_Erebor_(1U12)", "What_Are_They%3F_(1C119)": the page's name without its collector's info. */
const WIKI_PAGE_NAME = /^(.*?)(?:_\([^()]*\))?$/;

/**
 * What the card is called, as far as the table tells: its name, or its wiki page's (which is written without accents);
 * null when it tells neither. For a card drawn without its picture.
 */
export function getCardName(table: CardImageTable, bareBlueprint: string): string | null {
  const entry = cardEntry(table, bareBlueprint);
  if (entry?.name) {
    return entry.name;
  }
  const page = entry?.wiki ? WIKI_PAGE_NAME.exec(entry.wiki)?.[1] : null;
  if (!page) {
    return null;
  }
  try {
    return decodeURIComponent(page).replaceAll('_', ' ');
  } catch {
    return page.replaceAll('_', ' ');
  }
}

/** Whether the card's picture is an errata'd printing (drawn with the errata marker). */
export function isErrata(table: CardImageTable, bareBlueprint: string): boolean {
  return cardEntry(table, bareBlueprint)?.errata === true;
}

/** The pictures of the card's earlier versions as addresses, oldest first; empty for a card that has none. */
export function getEarlierImages(table: CardImageTable, bareBlueprint: string): readonly (string | null)[] {
  const history = cardEntry(table, bareBlueprint)?.history ?? [];
  return history.map((picture) => (picture ? pictureUrl(table, picture) : null));
}

/** Every card shares the standard back. */
export function getBackSideUrl(table: CardImageTable): string {
  return pictureUrl(table, table.back);
}

/** Zones that always show a card upright. */
function isZoneNeverHorizontal(zone: string | null | undefined): boolean {
  return (
    zone === 'DECK' ||
    zone === 'TOP_OF_DISCARD' ||
    zone === 'TOP_OF_REMOVED' ||
    zone === 'STACKED' ||
    zone === 'STACKED_FACE_DOWN'
  );
}

const between = (value: number, min: number, max: number): boolean => value >= min && value <= max;

/** Sites and other landscape cards, by set and number. */
export function isBlueprintHorizontal(blueprintId: string): boolean {
  const { setNo, cardNo } = parseBlueprint(blueprintId);
  switch (setNo) {
    case 0:
      return cardNo === 1 || cardNo === 4 || cardNo === 6 || cardNo === 8;
    case 1:
    case 51:
    case 71:
      return between(cardNo, 319, 363) || cardNo === 367;
    case 2:
    case 52:
    case 72:
    case 3:
    case 53:
    case 73:
    case 6:
    case 56:
    case 76:
      return between(cardNo, 115, 120);
    case 4:
    case 54:
    case 74:
      return between(cardNo, 323, 363);
    case 5:
    case 55:
    case 75:
      return between(cardNo, 118, 120);
    case 7:
    case 57:
    case 77:
      return between(cardNo, 329, 363);
    case 8:
    case 58:
    case 78:
    case 10:
    case 60:
    case 80:
      return between(cardNo, 117, 120);
    case 11:
    case 61:
    case 81:
      return between(cardNo, 227, 266);
    case 12:
    case 62:
    case 82:
    case 13:
    case 63:
    case 83:
      return between(cardNo, 185, 194);
    case 15:
    case 65:
    case 85:
      return between(cardNo, 187, 194) || cardNo === 210;
    case 17:
    case 67:
    case 87:
      return between(cardNo, 145, 148);
    case 18:
    case 68:
    case 88:
      return between(cardNo, 134, 140) || cardNo === 151;
    case 20:
      return between(cardNo, 416, 469);
    case 30:
      return between(cardNo, 49, 65);
    case 31:
      return between(cardNo, 44, 47);
    case 32:
      return between(cardNo, 46, 49);
    case 33:
      return between(cardNo, 55, 58);
    case 40:
      return between(cardNo, 273, 309);
    case 100:
    case 150:
      return cardNo === 1;
    case 101:
    case 151:
      return between(cardNo, 57, 64);
    case 102:
      return between(cardNo, 67, 73);
    case 103:
      return between(cardNo, 121, 130);
    default:
      return false;
  }
}

export function isHorizontal(blueprintId: string, zone?: string | null): boolean {
  return !isZoneNeverHorizontal(zone) && isBlueprintHorizontal(blueprintId);
}
