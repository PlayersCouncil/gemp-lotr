import { inject, Injectable } from '@angular/core';
import {
  getBackSideUrl,
  getCardName,
  getImageUrl,
  getWikiUrl,
  isErrata,
  isFoil,
  isHorizontal,
  isPack,
  isPlaceholder,
  isTengwar,
  parseBlueprint,
  RULES_IMAGE,
  stripBlueprintId,
} from './card-blueprint';
import { CARD_IMAGE_TABLE } from './card-data';

/** How to display one card. */
export interface CardImage {
  /** As given, including markers such as "*" (foil). */
  blueprintId: string;
  /** Without markers. */
  bareBlueprint: string;
  foil: boolean;
  tengwar: boolean;
  /** "" for a card with no picture: it is drawn as a "no image" card with `name` and its blueprint ID. */
  imageUrl: string;
  backSideImageUrl: string;
  /** Shown with the errata marker (PC errata sets 50-89, or an errata'd printing of a Decipher card). */
  errata: boolean;
  /** Landscape card (e.g. a site), unless the zone always shows cards upright. */
  horizontal: boolean;
  pack: boolean;
  /** Set 404 "Future Prize": visible in collections but never addable to a deck. */
  placeholder: boolean;
  /** The card's page on the wiki, or null when it has none. */
  wikiUrl: string | null;
  /** What the card is called ("Gimli, Dwarf of Erebor"), or null when the image table doesn't tell. */
  name: string | null;
}

/** First and last of the PC errata sets (a set's errata are its number + 50, playtest errata + 70). */
const ERRATA_SETS = { first: 50, last: 89 };

/** Resolves card images from blueprint IDs, using the card image table. */
@Injectable({ providedIn: 'root' })
export class CardImageService {
  private readonly table = inject(CARD_IMAGE_TABLE);
  private readonly cache = new Map<string, CardImage>();

  /** `zone` only affects `horizontal`. */
  resolve(blueprintId: string, zone?: string | null): CardImage {
    const key = `${blueprintId}\u0000${zone ?? ''}`;
    let image = this.cache.get(key);
    if (!image) {
      image = this.compute(blueprintId, zone);
      this.cache.set(key, image);
    }
    return image;
  }

  imageUrl(blueprintId: string): string {
    return this.resolve(blueprintId).imageUrl;
  }

  private compute(blueprintId: string, zone: string | null | undefined): CardImage {
    const table = this.table;
    const bareBlueprint = stripBlueprintId(blueprintId);
    const tengwar = isTengwar(blueprintId);
    const { setNo } = parseBlueprint(blueprintId);

    const common = {
      blueprintId,
      bareBlueprint,
      foil: isFoil(blueprintId),
      tengwar,
      pack: isPack(table, blueprintId),
      placeholder: isPlaceholder(blueprintId),
      wikiUrl: getWikiUrl(table, bareBlueprint),
      name: getCardName(table, bareBlueprint),
    };

    if (bareBlueprint === 'rules') {
      return { ...common, imageUrl: RULES_IMAGE, backSideImageUrl: '', errata: false, horizontal: false };
    }

    return {
      ...common,
      imageUrl: getImageUrl(table, bareBlueprint, tengwar),
      backSideImageUrl: getBackSideUrl(table),
      errata: (setNo >= ERRATA_SETS.first && setNo <= ERRATA_SETS.last) || isErrata(table, bareBlueprint),
      horizontal: isHorizontal(bareBlueprint, zone),
    };
  }
}
