import { inject } from '@angular/core';
import { CardHover } from '../../../core/cards/card-hover.service';
import { CardView } from '../../../core/cards/card-view';

/**
 * The mouse on a card named on the page rather than drawn (a card's name in the server's texts, a card in a panel's
 * list), reported to the page's hover zoom (CardHover) as a drawn card reports itself: only the mouse; a press hides the
 * zoom. Placed beside `at`, measured when the zoom shows. Without the page's hover zoom (a test) it does nothing. Made
 * in an injection context (a directive's field).
 */
export class CardNameHover {
  /** Elements that report their own hover (`gdCardHover`): the names in a text (`gdCardHints`) leave them be. */
  static readonly own = new WeakSet<Element>();

  private readonly hover = inject(CardHover, { optional: true });

  enter(source: object, event: PointerEvent, card: CardView, at: Element): void {
    if (event.pointerType !== 'mouse' || !this.hover) return;
    this.hover.enter(source, card, () => {
      const { left, top, right, bottom } = at.getBoundingClientRect();
      return { left, top, right, bottom };
    });
  }

  leave(source: object): void {
    this.hover?.leave(source);
  }

  press(event: PointerEvent): void {
    if (event.pointerType === 'mouse') this.hover?.press();
  }
}
