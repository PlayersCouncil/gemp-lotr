import { CardImageTable, getEarlierImages, getImageUrl } from '../../../cards/card-blueprint';
import { previewTitle } from './errata-messages';
import { ErrataEntry } from './errata-models';

/** The images of an errata'd card (PcErrata.imageUrls, previewArgs, aspectOf). */

/** Decipher scans are 357 x 497 (sites lie on their side): width / height until an image has loaded. */
export const PORTRAIT = 357 / 497;
export const LANDSCAPE = 497 / 357;

/**
 * Which earlier version stands beside the PC's: the card as first printed (revision 0), or the version just before
 * this one. They are the same card unless it was changed more than once (a Decipher erratum before the PC's, or an
 * earlier PC revision).
 */
export type BeforeVersion = 'original' | 'previous';

export interface ErrataImages {
  /** The earlier version's image, or null when there is none to show. */
  readonly before: string | null;
  /** The PC version's image; "" when it has none. */
  readonly after: string;
  /** Which earlier version `before` is. */
  readonly beforeVersion: BeforeVersion;
  /** The card has a previous version that isn't its original, so either can be asked for. */
  readonly hasPrevious: boolean;
}

/**
 * The PC version's image and an earlier version's, from the image table's history of the card (its versions before the
 * one shown, oldest first): the original, or the previous one when `wanted` and the card has one of its own. An
 * erratum with no history stands beside its base card as it is drawn; a revised card with none beside nothing.
 */
export function errataImages(
  table: CardImageTable,
  entry: ErrataEntry,
  wanted: BeforeVersion = 'original',
): ErrataImages {
  const after = getImageUrl(table, entry.id);
  const earlier = getEarlierImages(table, entry.id);
  let original = earlier[0] ?? null;
  let previous: string | null = null;
  for (const image of earlier) {
    previous = image ?? previous;
  }
  if (earlier.length === 0 && entry.kind !== 'revision') {
    original = getImageUrl(table, entry.base) || null;
  }
  const hasPrevious = previous !== null && original !== null && previous !== original;
  const beforeVersion: BeforeVersion = wanted === 'previous' && hasPrevious ? 'previous' : 'original';
  return {
    before: beforeVersion === 'previous' ? previous : (original ?? previous),
    after,
    beforeVersion,
    hasPrevious,
  };
}

/** What the card preview shows for one side: the blueprint, the exact image and the title; null with no image. */
export interface ErrataPreview {
  readonly blueprintId: string;
  readonly imageUrl: string;
  readonly title: string;
}

export function errataPreview(
  table: CardImageTable,
  entry: ErrataEntry,
  side: 'before' | 'after',
  wanted: BeforeVersion = 'original',
): ErrataPreview | null {
  const images = errataImages(table, entry, wanted);
  const before = side === 'before';
  const url = before ? images.before : images.after;
  if (!url) {
    return null;
  }
  return {
    blueprintId: before ? entry.base : entry.id,
    imageUrl: url,
    title: previewTitle(entry.name, before ? images.beforeVersion : 'pc'),
  };
}

/** Width / height of a card's image until it has loaded. */
export function aspectOf(entry: ErrataEntry | null): number {
  return entry?.type === 'Site' ? LANDSCAPE : PORTRAIT;
}
