import { DestroyRef, Directive, inject } from '@angular/core';
import { CardView } from '../../../core/cards/card-view';
import { CardViews } from '../../../core/cards/card-views.service';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { GameCardViews } from '../../../core/game/table/game-card-views';
import { CardNameHover } from './card-name-hover';

/**
 * Card names in the server's texts (`.cardHint` with the card's blueprint in `value`, a game message, a decision's
 * text) show the card's information when clicked, as on the legacy page (without the game's modifiers: it's a card's
 * name, not a card on the table). A meta-site the game names is shown as one, as on the table. The mouse resting on a
 * name zooms the card as resting on a card does (CardNameHover), beside the whole line the name is in (its parent
 * element), as autoZoomHandler.js placed it so as to cover less of the text.
 */
@Directive({
  selector: '[gdCardHints]',
  host: {
    '(click)': 'clicked($event)',
    '(pointerover)': 'over($event)',
    '(pointerout)': 'out($event)',
    '(pointerdown)': 'pressed($event)',
  },
})
export class CardHintsDirective {
  private readonly info = inject(CardInfoService);
  private readonly views = inject(CardViews);
  private readonly gameViews = inject(GameCardViews);
  private readonly names = new CardNameHover();
  /** The name under the mouse (it is its own source for CardHover). */
  private hovered: Element | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.left());
  }

  protected clicked(event: MouseEvent): void {
    const hint = this.hintAt(event.target);
    if (!hint) return;
    event.stopPropagation();
    this.info.show(this.view(hint));
  }

  protected over(event: PointerEvent): void {
    const hint = this.hintAt(event.target);
    if (hint === this.hovered) return;
    this.left();
    if (!hint || CardNameHover.own.has(hint)) return;
    this.hovered = hint;
    this.names.enter(hint, event, this.view(hint), hint.parentElement ?? hint);
  }

  protected out(event: PointerEvent): void {
    const to = event.relatedTarget;
    if (this.hovered && !(to instanceof Node && this.hovered.contains(to))) this.left();
  }

  protected pressed(event: PointerEvent): void {
    if (this.hintAt(event.target)) this.names.press(event);
  }

  private left(): void {
    if (this.hovered) this.names.leave(this.hovered);
    this.hovered = null;
  }

  private hintAt(target: EventTarget | null): Element | null {
    const hint = target instanceof Element ? target.closest('.cardHint') : null;
    return hint?.getAttribute('value') ? hint : null;
  }

  private view(hint: Element): CardView {
    return this.gameViews.asMetaSite(
      this.views.create({
        ref: { hint: true, testingText: hint.getAttribute('data-testingText') },
        blueprintId: hint.getAttribute('value') ?? '',
        zone: 'SPECIAL',
      }),
    );
  }
}
