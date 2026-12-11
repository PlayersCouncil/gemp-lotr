import { Injectable, signal } from '@angular/core';
import { CardView } from './card-view';

/** Where a hovered card is on the screen (its bounding box, in viewport px). */
export interface CardBox {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

export interface HoveredCard {
  card: CardView;
  /**
   * Where it is on the screen now: measured when its zoom shows, half a second after the mouse came onto it (its row may
   * have moved meanwhile), as the legacy AutoZoom measured it.
   */
  measure: () => CardBox;
  /** Whatever reported it (the card component): its card view can be recomputed while it is hovered. */
  source: object;
}

/**
 * What the mouse is doing to the cards, for whatever shows a hovered card large (the auto-zoom): each card reports
 * the mouse coming onto it, leaving it and pressing a button on it, and the page says which cards it is animating.
 * Only the mouse: touch and pen don't hover.
 */
@Injectable()
export class CardHover {
  /** The card under the mouse, or null. */
  readonly hovered = signal<HoveredCard | null>(null);
  /** Counts mouse presses on cards. */
  readonly presses = signal(0);
  /**
   * Whether a card is being animated by its page (moved, faded, turned over): set by the page while it plays. Such a
   * card isn't zoomed: the mouse coming onto it starts nothing, and a zoom of it goes (the legacy `card-animating`).
   */
  readonly animating = signal<(card: CardView) => boolean>(() => false);

  enter(source: object, card: CardView, measure: () => CardBox): void {
    this.hovered.set({ card, measure, source });
  }

  leave(source: object): void {
    if (this.hovered()?.source === source) {
      this.hovered.set(null);
    }
  }

  press(): void {
    this.presses.update((n) => n + 1);
  }
}
