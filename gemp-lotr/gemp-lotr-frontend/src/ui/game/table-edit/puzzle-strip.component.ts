import { Component, computed, input } from '@angular/core';
import { FilledSlot } from '../../../core/game/table-edit/puzzle-backend';
import { stripHeading } from '../../../core/game/table-edit/puzzle-slots';
import { FitCard } from '../../shared/fit-cards/fit-cards';
import { PuzzleSlotComponent } from './puzzle-slot.component';

/**
 * The space between the strip's slots, and between them and its sides, as a share of a card's width (its stylesheet's
 * --gd-strip-gap, rounded down to a whole pixel there).
 */
export const STRIP_GAP = 0.08;

/**
 * The room a row of cards keeps for the slots strip (gd-game-cards `strip`): as wide as one upright card of the row's
 * per slot, half of one more for the space it stands off the cards before it, and the spaces between its slots and at
 * its sides (STRIP_GAP each), with a twentieth of a card to spare for the rounding of each slot's width.
 */
export function stripFit(count: number): FitCard {
  return { horizontal: false, span: count + 0.5 + (count + 1) * STRIP_GAP + 0.05 };
}

/**
 * The slots strip: a puzzle's slots that have no place on the table (a place in a draw deck, a pile, on a card, a site
 * not on the adventure path, the opponent's hand), in a bordered box headed "Deck Cards" when every one is a place in a
 * draw deck, "Additional Cards" otherwise, each labelled at its head with where its card goes ("Deck, 3rd"). A row of
 * the table draws it after its cards and slots, half a card's width from them (gd-game-cards `strip`: the row the
 * puzzle's `options.additionalCards` names, by default the person's own support row; an empty row as well), its slots
 * as high as the row's cards: the row's fit keeps room for it
 * (stripFit), so its slots and the row's cards shrink or wrap together and never cover one another. Its heading lies
 * on the row's top border, as a fieldset's legend on its border, so that it takes none of the row's height (see the
 * stylesheet for a strip the row wraps to a later line).
 *
 * DOM contract: `gd-puzzle-strip` holding `section.gd-puzzle-strip` (`aria-labelledby` its heading) with
 * `.gd-puzzle-strip__heading` (its text; the same as `title`) and `.gd-puzzle-strip__slots` holding a `gd-puzzle-slot`
 * per slot, with its place.
 */
@Component({
  selector: 'gd-puzzle-strip',
  styleUrl: './puzzle-strip.component.css',
  imports: [PuzzleSlotComponent],
  host: { '[style.--gd-strip-span]': 'span()' },
  template: `
    <section class="gd-puzzle-strip" [attr.aria-labelledby]="headingId">
      <h3 class="gd-puzzle-strip__heading" [id]="headingId" [title]="heading()">{{ heading() }}</h3>
      <div class="gd-puzzle-strip__slots">
        @for (filled of slots(); track filled.slot.id) {
          <gd-puzzle-slot [slot]="filled" [place]="true" />
        }
      </div>
    </section>
  `,
})
export class PuzzleStripComponent {
  /** The slots with no place on the table, in the scenario's order. */
  readonly slots = input.required<readonly FilledSlot[]>();

  /** The room its row keeps for it, in upright cards' widths (stripFit): the stylesheet makes it exactly that wide. */
  protected readonly span = computed(() => stripFit(this.slots().length).span);
  protected readonly heading = computed(() => stripHeading(this.slots().map((filled) => filled.slot)));
  protected readonly headingId = `gd-puzzle-strip-${++strips}`;
}

let strips = 0;
