import { Component, computed, input } from '@angular/core';
import { FilledSlot } from '../../../core/game/table-edit/puzzle-backend';
import { stripHeading } from '../../../core/game/table-edit/puzzle-slots';
import { FitCard } from '../../shared/fit-cards/fit-cards';
import { PuzzleSlotComponent } from './puzzle-slot.component';

/**
 * The room a row of cards keeps for the slots strip (gd-game-cards `strip`): as wide as one upright card of the row's
 * per slot, and three quarters of one more, for the half a card's width it stands off the cards before it and for its
 * own edge and heading (its slots are a little smaller than the row's cards, so this is never too little).
 */
export function stripFit(count: number): FitCard {
  return { horizontal: false, span: count + 0.75 };
}

/**
 * The slots strip: a puzzle's slots that have no place on the table (a place in a draw deck, a pile, on a card, a site
 * not on the adventure path, the opponent's hand), in a bordered box headed "Deck Cards" when every one is a place in a
 * draw deck, "Additional Cards" otherwise, each labelled with where its card goes ("Deck, 3rd"). The person's own
 * support row draws it after its cards and slots, half a card's width from them (gd-game-cards `strip`), as high as
 * the row's cards: its row's fit keeps room for it (stripFit), so its slots and the row's cards shrink or wrap together
 * and never cover one another.
 *
 * DOM contract: `gd-puzzle-strip` holding `section.gd-puzzle-strip` (`aria-labelledby` its heading) with
 * `.gd-puzzle-strip__heading` (its text; the same as `title`) and `.gd-puzzle-strip__slots` holding a `gd-puzzle-slot`
 * per slot, with its place.
 */
@Component({
  selector: 'gd-puzzle-strip',
  styleUrl: './puzzle-strip.component.css',
  imports: [PuzzleSlotComponent],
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

  protected readonly heading = computed(() => stripHeading(this.slots().map((filled) => filled.slot)));
  protected readonly headingId = `gd-puzzle-strip-${++strips}`;
}

let strips = 0;
