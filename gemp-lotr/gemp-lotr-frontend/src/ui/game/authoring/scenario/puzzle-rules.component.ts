import { Component, computed, inject, input, signal } from '@angular/core';
import { DraftState } from '../../../../core/game/authoring/authoring-state';
import { Authoring } from '../../../../core/game/authoring/authoring.service';
import {
  additionalCardsOptions,
  FORBID_LABELS,
  filterValue,
  OPEN_PILE_LABELS,
  optionsWithAdditionalCards,
  optionsWithOpenPile,
  puzzleLike,
  rulesWithForbid,
} from '../../../../core/game/authoring/puzzle-settings';
import { AuthorSelectComponent } from '../widgets/author-select.component';
import { AuthorCheckComponent } from '../widgets/author-check.component';
import { AuthorFieldComponent } from '../widgets/author-field.component';
import { FilterFieldComponent } from '../widgets/filter-field.component';
import { FindBoundComponent } from '../board/find-bound.component';
import { sendTop } from './top';

/**
 * The Scenario tab's rules that puzzles brought (ep-notes.md P10, P2): what the player may not do (`rules.forbid`: a
 * tick each, as the server names them; doing it fails the puzzle), and, for a puzzle, its pool (`pool`: the deck
 * builder's filter every slot's card has to pass), with how many cards it finds or why the server refused it, and the
 * row of the table that shows the slots with no place on it while the solver picks (`options.additionalCards`: the
 * server's choices, as the solver sees the table; the support area, the default, is the key left out); and the hidden
 * piles the player may look in, while the slots are filled and in play (`options.openPiles`: a tick each, as the server
 * names them; none, the default, is the key left out). Forbid sends the whole of `rules`, the row and the piles the
 * whole of `options`; the pool is a part of its own.
 *
 * DOM contract: `.gd-author-scenario__ticks[data-part=forbid]` with a `gd-author-check[data-forbid]` per choice; for
 * a puzzle, `gd-author-filter` (data-part=pool) in a `gd-author-field`, with `gd-author-find-bound` (Find…: the card
 * search, whose "Use as bound" sends its filters as the pool); then, from a server that says the choices,
 * `gd-author-select[data-part=additional-cards]` in a `gd-author-field`, with `.gd-author-note[data-part=
 * additional-unsaid]` while the file does not say; and, from a server that says the piles,
 * `.gd-author-scenario__ticks[data-part=open-piles]` with a `gd-author-check[data-open-pile]` per pile.
 */
@Component({
  selector: 'gd-game-author-scenario-puzzle-rules',
  imports: [
    AuthorCheckComponent,
    AuthorFieldComponent,
    AuthorSelectComponent,
    FilterFieldComponent,
    FindBoundComponent,
  ],
  template: `
    @if (state().puzzle; as puzzle) {
      <div class="gd-author-scenario__ticks" data-part="forbid">
        <span class="gd-author-label" title="What the player may not do: doing it ends the scenario, failed"
          >Forbid</span
        >
        @for (what of puzzle.forbidChoices; track what) {
          <gd-author-check
            [attr.data-forbid]="what"
            [label]="labels[what]?.[0] ?? what"
            [hint]="labels[what]?.[1] ?? ''"
            [checked]="puzzle.forbid.includes(what)"
            (changed)="forbid(what, $event)"
          />
        }
      </div>
      @if (shown()) {
        <gd-author-field
          label="Pool"
          hint="The deck builder's filter every slot's card has to pass, such as set:1-6 for a puzzle of July 2003. Empty: any card."
        >
          <gd-author-filter
            part="pool"
            key="puzzle.pool"
            label="Pool"
            hint="A deck builder filter: set:1-6 side:FREE_PEOPLE culture:ROHAN cardtype:CONDITION…"
            placeholder="any card"
            [value]="puzzle.pool ?? ''"
            [refused]="refused()"
            (sent)="pool($event)"
          />
          <gd-author-find-bound part="pool" what="pool" (used)="pool($event)" />
        </gd-author-field>
        @if (puzzle.additionalCards; as row) {
          <gd-author-field label="Additional cards" [hint]="rowHint">
            <gd-author-select
              data-part="additional-cards"
              label="Additional cards"
              [hint]="rowHint"
              [options]="rowOptions()"
              [value]="row.value"
              (changed)="additionalCards($event)"
            />
            @if (!row.said) {
              <span
                class="gd-author-note"
                data-part="additional-unsaid"
                title="The file does not say: your support area"
                >(default)</span
              >
            }
          </gd-author-field>
        }
        @if (puzzle.openPiles; as piles) {
          <div class="gd-author-scenario__ticks" data-part="open-piles">
            <span
              class="gd-author-label"
              title="The hidden piles the player may look in, from their counters, while choosing the cards and while playing. Looking shuffles nothing and reveals nothing."
              >Player sees</span
            >
            @for (what of piles.choices; track what) {
              <gd-author-check
                [attr.data-open-pile]="what"
                [label]="pileLabels[what]?.[0] ?? what"
                [hint]="pileLabels[what]?.[1] ?? ''"
                [checked]="piles.value.includes(what)"
                (changed)="openPile(what, $event)"
              />
            }
          </div>
        }
      }
    }
  `,
})
export class PuzzleRulesComponent {
  private readonly authoring = inject(Authoring);
  readonly state = input.required<DraftState>();
  protected readonly labels = FORBID_LABELS;
  protected readonly pileLabels = OPEN_PILE_LABELS;
  protected readonly shown = computed(() => puzzleLike(this.state().draft));
  protected readonly rowHint =
    'Where the slots with no place on the table (a place in a draw deck, a pile, on a card, the opponent’s hand) are shown while the player picks: in a box after the cards of this row';
  protected readonly rowOptions = computed(() =>
    additionalCardsOptions(this.state().puzzle?.additionalCards?.choices ?? []),
  );
  /** Why the pool sent last was refused (null once one goes through). */
  protected readonly refused = signal<string | null>(null);

  protected forbid(what: string, on: boolean): void {
    const state = this.state();
    const puzzle = state.puzzle;
    if (!puzzle) return;
    void sendTop(this.authoring, 'rules', rulesWithForbid(state.draft, puzzle.forbidChoices, puzzle.forbid, what, on));
  }

  /** The row of the slots with no place on the table: the whole of `options` sent. */
  protected additionalCards(choice: string): void {
    void sendTop(this.authoring, 'options', optionsWithAdditionalCards(this.state().draft, choice));
  }

  /** A hidden pile the player may look in, or not: the whole of `options` sent. */
  protected openPile(what: string, on: boolean): void {
    const piles = this.state().puzzle?.openPiles;
    if (!piles) return;
    void sendTop(
      this.authoring,
      'options',
      optionsWithOpenPile(this.state().draft, piles.choices, piles.value, what, on),
    );
  }

  protected async pool(typed: string): Promise<void> {
    const done = await sendTop(this.authoring, 'pool', filterValue(typed));
    this.refused.set(done === null ? (this.authoring.problem() ?? 'Refused') : null);
  }
}
