import { Component, computed, inject } from '@angular/core';
import { ScenarioRoom } from '../../../core/game/scenario/scenario-room';
import { FoundCard } from '../../../core/game/table-edit/card-search';
import { PuzzleBackend } from '../../../core/game/table-edit/puzzle-backend';
import { slotLabel, slotSearch } from '../../../core/game/table-edit/puzzle-slots';
import { RecentCards } from '../../../core/game/table-edit/recent-cards';
import { TableEdit } from '../../../core/game/table-edit/table-edit.service';
import { PuzzleChooserComponent } from './puzzle-chooser.component';
import { PuzzlePopups } from './puzzle-popups';
import { SearchWindowComponent } from './search-window.component';

/**
 * What the puzzle page draws over the table while its slots are being filled: the chooser of a slot, and the search
 * window held to a slot's bound (its label shown, its pool and filter in the label's title; the server searches
 * inside them, so the person's filters can only narrow it: CardSearch, slotSearch), opened with every filter cleared
 * each time (`cleared`: what was set for one slot never hides the cards another takes), and placed to leave the
 * parked objective room at its right (`--gd-note-room`, ScenarioRoom.parkedRoom: the objective is read while cards
 * are chosen). The slots themselves are the
 * table's: its rows' (gd-game-cards), the adventure path's (a site's), and the slots strip in the person's support row
 * (gd-puzzle-strip, the slots with no place on the table). Drawn by gd-table-edit for a puzzle.
 *
 * DOM contract: `gd-puzzle-layer` holding `gd-puzzle-chooser` and `gd-edit-search` (the slot's, `data-for=slot`).
 */
@Component({
  selector: 'gd-puzzle-layer',
  imports: [PuzzleChooserComponent, SearchWindowComponent],
  host: { style: 'display: contents' },
  template: `
    <gd-puzzle-chooser />
    <gd-edit-search
      data-for="slot"
      [style.--gd-note-room]="noteRoom()"
      [open]="searched() !== null"
      [cleared]="true"
      [bound]="bound()"
      [heading]="heading()"
      [said]="said()"
      (chosen)="chosen($event)"
      (closed)="popups.closeSearch()"
    />
  `,
})
export class PuzzleLayerComponent {
  protected readonly popups = inject(PuzzlePopups);
  protected readonly edit = inject(TableEdit);
  private readonly puzzle = inject(PuzzleBackend);
  private readonly recent = inject(RecentCards);
  private readonly room = inject(ScenarioRoom, { optional: true });

  /** The room the window leaves at its right for the parked objective, as a length; null for none. */
  protected readonly noteRoom = computed(() => {
    const room = this.room?.parkedRoom() ?? 0;
    return room > 0 ? `${room}px` : null;
  });

  /** The slot the search window fills, while it is open. */
  protected readonly searched = computed(() => {
    const id = this.popups.search();
    return this.puzzle.slots().find((slot) => slot.id === id) ?? null;
  });
  protected readonly bound = computed(() => {
    const slot = this.searched();
    return slot ? slotSearch(slot) : null;
  });
  protected readonly heading = computed(() => {
    const slot = this.searched();
    return slot ? `Fill: ${slotLabel(slot)}` : 'Search';
  });
  /** A refusal of a card chosen in the window: said in it. */
  protected readonly said = computed(() => (this.searched() ? (this.edit.problem()?.text ?? null) : null));

  /** A card found: put in the slot; the window closes once it is in. */
  protected async chosen(found: FoundCard): Promise<void> {
    const slot = this.searched();
    if (!slot) return;
    if (await this.edit.apply([{ op: 'pick', slot: slot.id, blueprint: found.blueprintId }], null)) {
      this.recent.use({ blueprintId: found.blueprintId, name: found.name, type: found.type });
      this.popups.closeSearch();
    }
  }
}
