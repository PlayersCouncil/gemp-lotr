import { DestroyRef, Directive, ElementRef, inject, input } from '@angular/core';
import { CardViews } from '../../../../core/cards/card-views.service';
import { CardNameHover } from '../../table/card-name-hover';

/**
 * A card named in the panel (by its blueprint, `gdCardHover="1_72"`) shown large while the mouse rests on it, as the
 * page's hover zoom shows the table's cards (CardNameHover, shared with the card names in the server's texts, which
 * leave it be). Clicking one that is a `.cardHint` opens its information: the page's `gdCardHints`, on whatever holds
 * it. Without the page's hover zoom (a test) it does nothing.
 *
 * DOM contract: none of its own.
 */
@Directive({
  selector: '[gdCardHover]',
  host: {
    '(pointerenter)': 'entered($event)',
    '(pointerleave)': 'left()',
    '(pointerdown)': 'names.press($event)',
  },
})
export class CardHoverDirective {
  readonly blueprintId = input.required<string>({ alias: 'gdCardHover' });

  protected readonly names = new CardNameHover();
  private readonly views = inject(CardViews, { optional: true });
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;

  constructor() {
    CardNameHover.own.add(this.host);
    inject(DestroyRef).onDestroy(() => this.left());
  }

  protected entered(event: PointerEvent): void {
    if (!this.views || this.blueprintId() === '') return;
    const card = this.views.create({ ref: { hint: true }, blueprintId: this.blueprintId(), zone: 'SPECIAL' });
    this.names.enter(this, event, card, this.host);
  }

  protected left(): void {
    this.names.leave(this);
  }
}
