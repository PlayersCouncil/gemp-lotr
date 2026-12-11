import { CardImage } from './card-image.service';
import { CardView } from './card-view';

/** What a large card view shows. */
export interface CardDisplayData {
  /** As given, for a card drawn without its picture. */
  blueprintId: string;
  /** What the card is called, where it is known. */
  name: string | null;
  /** "" for a card with no picture. */
  image: string;
  /** The card back, shown when the card is flipped; null when it can't be flipped. */
  back: string | null;
  horizontal: boolean;
  foil: boolean;
  /** RTMD meta-site modifier drawn over the lower part. */
  overlayImage: string | null;
}

/**
 * The large card view from a resolved card image. The standard card back makes every card flippable, as before.
 * `ignoreTengwar` shows a tengwar card's normal image (the hover zoom did that).
 */
export function cardDisplayData(
  image: CardImage,
  overlayImage: string | null,
  ignoreTengwar = false,
  baseImage?: string,
): CardDisplayData {
  const back = image.backSideImageUrl;
  const flippable = !!back && !back.includes('darkcardback') && !back.includes('lightcardback');
  return {
    blueprintId: image.blueprintId,
    name: image.name,
    image: ignoreTengwar && image.tengwar && baseImage ? baseImage : image.imageUrl,
    back: flippable ? back : null,
    horizontal: image.horizontal,
    foil: image.foil,
    overlayImage,
  };
}

/**
 * The large view of a card as its small one draws it: one with an RTMD meta-site's modifier over it shows the picture
 * it is drawn with (the visual card), not its own blueprint's (game.html swaps the card's picture the same way).
 */
export function asDrawn(
  data: CardDisplayData,
  card: { imageUrl: string; overlayImage: string | null },
): CardDisplayData {
  return card.overlayImage ? { ...data, image: card.imageUrl } : data;
}

/**
 * The picture a card's large view (its information, the phone's card sheet) opens on: the page's own picture for the
 * card where it gave one (PC Errata's original of a revised card, an RTMD meta-site's visual card), else the card's.
 * A card drawn face down (a game's hindered card) shows its front, flipping to its back, as game.html's did.
 */
export function largeImage(card: Pick<CardView, 'imageUrl' | 'faceDown'>, image: CardImage): string {
  return card.faceDown ? image.imageUrl : card.imageUrl || image.imageUrl;
}
