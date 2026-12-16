import { Component, computed, DestroyRef, ElementRef, inject, input, signal } from '@angular/core';
import { GameCardViews } from '../../../core/game/table/game-card-views';
import { attachedToSite, TableChild, TableSite } from '../../../core/game/table/game-table';
import { CardComponent } from '../../shared/card/card.component';
import { FilledSlot } from '../../../core/game/table-edit/puzzle-backend';
import { PuzzleSlotComponent } from '../table-edit/puzzle-slot.component';
import { SiteSpotComponent } from '../table-edit/site-spot.component';
import { GameCardLayersComponent } from './game-card-layers.component';
import { GameCardDirective } from './game-card.directive';
import { pathLayout } from './adventure-path-layout';

/**
 * The adventure path (the legacy AdvPathCardGroup): the sites in play one under the other in their order, each with
 * a marker per player standing on it (the player's number; lit for the player whose turn it is), and the cards attached
 * to a site (Saruman's Snows: attachedToSite) upright behind it, showing above and below it (pathLayout). No card
 * stacks on a site on the path (only on a controlled one, which lies in a support row).
 *
 * While the path is changed by hand (a sandbox stopped), the site not laid yet has an open spot after the sites
 * (`spot`: its number), counted with them. While a puzzle's slots are filled, a slot for a site (`slots`) is drawn in
 * place of the site of its number that the board shows until one is picked (gd-puzzle-slot, as a site: its open spot
 * or the card picked, its label, its chooser), where the open spot would be placed at that index.
 *
 * DOM contract: `gd-game-path` with `--gd-path-count` (the number of sites, and the open spot), holding one
 * `button.gd-card` per site with `--gd-path-index` (from 0) and, once the path is measured, `--gd-path-top`, each
 * after a `button.gd-card[data-under=attached]` per card attached to it (the same index, `--gd-attached-at`: its share
 * of the way across, and once measured `--gd-path-top` and `--gd-path-left`); a site with a puzzle's slot is
 * `gd-puzzle-slot.gd-game-path__spot` (`data-site`: its number; the same two) in place of its `button.gd-card`; then
 * `gd-site-spot.gd-game-path__spot` (the same two) while there is an open spot.
 */
@Component({
  selector: 'gd-game-path',
  styleUrl: './adventure-path.component.css',
  imports: [CardComponent, GameCardDirective, GameCardLayersComponent, SiteSpotComponent, PuzzleSlotComponent],
  host: { '[style.--gd-path-count]': 'count()' },
  template: `
    @for (site of sites(); track site.card.id; let index = $index) {
      @for (child of attached()[index]; track child.card.id; let at = $index; let count = $count) {
        <button
          [gdCard]="views.of(child.card)"
          [gdGameCard]="child.card"
          [under]="'attached'"
          [style.--gd-path-index]="index"
          [style.--gd-attached-at]="count === 1 ? 0.5 : at / (count - 1)"
          [style.--gd-path-top.px]="places()[index]?.attachedTop ?? null"
          [style.--gd-path-left.px]="places()[index]?.attachedLefts?.[at] ?? null"
        >
          <gd-game-card-layers [card]="child.card" />
        </button>
      }
      @if (slotAt().get(site.card.index ?? 0); as filled) {
        <gd-puzzle-slot
          class="gd-game-path__spot"
          [slot]="filled"
          [site]="true"
          [attr.data-site]="site.card.index"
          [style.--gd-path-index]="index"
          [style.--gd-path-top.px]="places()[index]?.top ?? null"
        />
      } @else {
        <button
          [gdCard]="views.of(site.card)"
          [gdGameCard]="site.card"
          [style.--gd-path-index]="index"
          [style.--gd-path-top.px]="places()[index]?.top ?? null"
        >
          <gd-game-card-layers [card]="site.card" [tokens]="markers(site)" />
        </button>
      }
    }
    @if (spot(); as number) {
      <gd-site-spot
        class="gd-game-path__spot"
        [number]="number"
        [style.--gd-path-index]="sites().length"
        [style.--gd-path-top.px]="places()[sites().length]?.top ?? null"
      />
    }
  `,
})
export class AdventurePathComponent {
  readonly sites = input.required<readonly TableSite[]>();
  /** The number of the site the path's open spot lays (a sandbox stopped), or null for none. */
  readonly spot = input<number | null>(null);
  /** A puzzle's slots for sites on the path, while they are filled: each drawn in place of the site of its number. */
  readonly slots = input<readonly FilledSlot[]>([]);
  /** The slots by their site's number. */
  protected readonly slotAt = computed(
    () =>
      new Map<number, FilledSlot>(
        this.slots().flatMap((filled) =>
          filled.slot.siteNumber === null ? [] : [[filled.slot.siteNumber, filled] as const],
        ),
      ),
  );
  /** What the path holds: its sites, and the open spot. */
  protected readonly count = computed(() => this.sites().length + (this.spot() === null ? 0 : 1));

  protected readonly views = inject(GameCardViews);

  /** The cards attached to each site (attachedToSite). */
  protected readonly attached = computed<readonly (readonly TableChild[])[]>(() => this.sites().map(attachedToSite));

  /** The path's size, once the browser has laid it out (none in jsdom: the CSS places the sites then). */
  private readonly box = signal<{ width: number; height: number } | null>(null);

  /**
   * Where each site and its attached cards go: as the legacy group added them up, one site and one gap at a time in
   * floating point, each rounded down (CSS can only multiply, which lands a pixel lower for some heights, e.g. six
   * sites in 533px).
   */
  protected readonly places = computed(() => {
    const box = this.box();
    if (!box) return [];
    const attached = this.attached().map((cards) => cards.length);
    return pathLayout(box.width, box.height, this.spot() === null ? attached : [...attached, 0]);
  });

  constructor() {
    if (typeof ResizeObserver === 'undefined') return;
    const observer = new ResizeObserver(([entry]) => {
      if (entry) this.box.set({ width: entry.contentRect.width, height: entry.contentRect.height });
    });
    observer.observe(inject<ElementRef<HTMLElement>>(ElementRef).nativeElement);
    inject(DestroyRef).onDestroy(() => observer.disconnect());
  }

  /** The players on a site as tokens: "1-a" for player 1 on their turn, "2-i" for player 2 waiting. */
  protected markers(site: TableSite): Record<string, number> {
    return Object.fromEntries(site.players.map(({ number, current }) => [`${number}-${current ? 'a' : 'i'}`, 1]));
  }
}
