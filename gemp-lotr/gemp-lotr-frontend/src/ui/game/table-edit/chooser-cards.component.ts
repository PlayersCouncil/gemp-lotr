import { Component, input, output } from '@angular/core';
import { CardHoverDirective } from '../authoring/widgets/card-hover.directive';

/** A card a chooser lists: its blueprint and its name. */
export interface ChooserCard {
  blueprintId: string;
  name: string | null;
}

/**
 * The cards an open spot's or a slot's chooser offers (ChooserComponent, PuzzleChooserComponent): Recent and In this
 * scenario, each headed, in a list of their own that scrolls inside the chooser while the chooser's head and its
 * Search… stay where they are, so that a scenario with many cards neither squeezes its rows nor pushes Search… out of
 * reach. Every row keeps its whole height; a section's heading stays at the top of the list while its cards scroll
 * under it. A card named is shown large while the mouse rests on it.
 *
 * DOM contract: `gd-chooser-cards` (`.gd-edit-chooser__list`, while it has a card) holding
 * `.gd-edit-chooser__heading`s and `button.gd-edit-chooser__item[role=menuitem]`: `[data-chooser=recent]` and
 * `[data-chooser=scenario]`, each with `data-blueprint`.
 */
@Component({
  selector: 'gd-chooser-cards',
  styleUrls: ['./chooser.component.css', './chooser-cards.component.css'],
  imports: [CardHoverDirective],
  host: { '[class.gd-edit-chooser__list]': 'recent().length + inGame().length > 0' },
  template: `
    @if (recent().length > 0) {
      <div class="gd-edit-chooser__heading" data-section="recent">Recent</div>
      @for (card of recent(); track card.blueprintId) {
        <button
          type="button"
          role="menuitem"
          class="gd-edit-chooser__item"
          data-chooser="recent"
          [attr.data-blueprint]="card.blueprintId"
          [gdCardHover]="card.blueprintId"
          [disabled]="disabled()"
          (click)="chosen.emit(card)"
        >
          {{ card.name }}
        </button>
      }
    }
    @if (inGame().length > 0) {
      <div class="gd-edit-chooser__heading" data-section="scenario">In this scenario</div>
      @for (card of inGame(); track card.blueprintId) {
        <button
          type="button"
          role="menuitem"
          class="gd-edit-chooser__item"
          data-chooser="scenario"
          [attr.data-blueprint]="card.blueprintId"
          [gdCardHover]="card.blueprintId"
          [disabled]="disabled()"
          (click)="chosen.emit(card)"
        >
          {{ card.name }}
        </button>
      }
    }
  `,
})
export class ChooserCardsComponent<T extends ChooserCard = ChooserCard> {
  readonly recent = input<readonly T[]>([]);
  readonly inGame = input<readonly T[]>([]);
  readonly disabled = input(false);
  /** A card pressed, as it was given. */
  readonly chosen = output<T>();
}
