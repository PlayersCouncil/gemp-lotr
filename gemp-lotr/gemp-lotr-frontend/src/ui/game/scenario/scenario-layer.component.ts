import { isFlipped } from '../../../core/game/table-edit/table-seat';
import { DOCUMENT } from '@angular/common';
import {
  afterNextRender,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  signal,
  untracked,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { CardViews } from '../../../core/cards/card-views.service';
import {
  around,
  arrowReach,
  gapPixels,
  overlap,
  parkBubble,
  placeBubble,
  Pointer,
  pointerFor,
  Rect,
} from '../../../core/game/scenario/bubble-placement';
import { HighlightStyle, ScenarioMessage, ScenarioZoom } from '../../../core/game/scenario/scenario-events';
import { ScenarioGuide } from '../../../core/game/scenario/scenario-guide.service';
import { cardShape, layoutZoom, ZoomLayout } from '../../../core/game/scenario/zoom-layout';
import { GameSession } from '../../../core/game/session/game-session.service';
import { DragHandlers, PointerDragDirective } from '../../shared/pointer-drag/pointer-drag.directive';
import { CardHintsDirective } from '../table/card-hints.directive';
import {
  AnchorContext,
  cardElement,
  cardRect,
  pageAnchorContext,
  rectAround,
  rectOf,
  resolveAnchor,
} from './scenario-anchors';
import { ScenarioRoom } from '../../../core/game/scenario/scenario-room';

/** An outline round something on the page: what a message is about, or (`next`) what is to be clicked next. */
interface Outline extends Rect {
  look: HighlightStyle | 'next';
}

/** Everything the layer draws that depends on where things are on the page, measured each frame. */
interface Drawn {
  outlines: readonly Outline[];
  /** Where the bubble is; null until it has been measured (it is kept out of sight until then). */
  bubble: { left: number; top: number } | null;
  pointer: Pointer;
  hint: { left: number; top: number } | null;
  zoom: ZoomLayout | null;
  /**
   * The address of the picture the frame shows: the message's own, or the last message's while the new one can't be
   * drawn yet (held at its own shape, without the last message's marks).
   */
  picture: string | null;
  /** The frame is out of sight: its picture can't be drawn yet, and there is none before it to hold meanwhile. */
  loading: boolean;
}

/** A picture to show large: its address, its shape where that is known before it loads (a card's), else null. */
interface Picture {
  url: string;
  shape: number | null;
}

const NOTHING: Drawn = {
  outlines: [],
  bubble: null,
  pointer: { kind: 'none' },
  hint: null,
  zoom: null,
  picture: null,
  loading: false,
};
/** The page's own question dialog (the notifier's), open. */
const PAGE_QUESTION =
  'dialog.gd-dialog[open][data-dialog="alert"], dialog.gd-dialog[open][data-dialog="confirm"], dialog.gd-dialog[open][data-dialog="prompt"]';
/**
 * How long a picture shown large is waited for (ms) before it is shown as it comes: a picture by its address at a
 * card's shape until its own is known.
 */
const PICTURE_WAIT_MS = 1200;
/** How often the parked note is measured again (ms): it moves only when what is on the table does. */
const PARKED_MS = 250;
/** The parked note keeps this far below the scenario's menu (px); and from Submit, its arrow between them. */
const PARKED_GAP = 10;
const PARKED_ARROW_GAP = 14;
/** The narrower widths the parked note tries beside a chooser or a window before it folds itself (px). */
const PARKED_NARROWER = [320, 260, 200] as const;
/**
 * Its height, as shares of the window's: it is as tall as its words up to a cap, past which its body scrolls. The cap
 * is the room under it before it would lie over a card or a slot, but never less than PARKED_HEIGHT_FLOOR (a long
 * objective may lie over cards so far: it lets clicks through, and folds) nor more than PARKED_HEIGHT_MAX.
 */
const PARKED_HEIGHT_FLOOR = 0.45;
const PARKED_HEIGHT_MAX = 0.7;
/** What the parked note lies over nothing of: what the page shows and takes clicks on. */
const PARKED_CLEAR = [
  'gemp-game [data-card-id]',
  'gd-puzzle-slot',
  '.gd-puzzle-strip',
  'gd-open-spot',
  '.gd-game__path',
  '.gd-game__state',
  '.gd-game__stats',
  '.gd-game__alert',
  '.gd-game__tabs',
  '.gd-game__theme',
  '.gd-game__fight',
  '.gd-scenario-menu',
].join(', ');
/**
 * What the parked note lies over far less than any of those, being what the person is working in: a chooser and any
 * window that is open (the slot's search window among them: the objective is read while cards are chosen, Ketura).
 * Where it can't be clear of them it folds to its tab by itself.
 */
const PARKED_MUST_CLEAR = '.gd-edit-chooser, dialog[open]';
/** What the parked note gives way to while it is open: a card's menu, the page's own questions. */
const PARKED_AWAY = `.gd-edit-menu, ${PAGE_QUESTION}`;

/**
 * Where the parked note is drawn: its place (null until measured), whether it is out of sight for now, and how it is
 * joined to Submit while it points there.
 */
interface Parked {
  place: { left: number; top: number } | null;
  away: boolean;
  pointer: Pointer;
}
const NOT_PARKED: Parked = { place: null, away: false, pointer: { kind: 'none' } };

/** An outline stands this far off what it is round (px). */
const OUTLINE_PAD = 4;

const px = (value: number) => `${Math.round(value)}px`;

/**
 * What a scripted game (a scenario) draws over the game page while it is played: the bubble its messages are in,
 * joined to what each is about by an arrow or by lines; outlines round what a message is about and round what is to
 * be clicked next; what it says of a click the step doesn't take; and a card or picture shown large. Everything is
 * placed against what is on the page at that moment, found by the page's DOM contract (scenario-anchors.ts) and
 * measured every frame while anything is up, so it follows cards as they move. The layer lets clicks through; only
 * the bubble takes its own. With nothing to show, nothing is in the page.
 *
 * DOM contract: `gd-game-scenario` holding `.gd-scenario` while anything shows; in it `.gd-scenario-outline`
 * (`data-look`: gold, red, green, blue, next), `svg.gd-scenario-pointer`, `section.gd-scenario-bubble`
 * (`data-headed`, `data-collapsed`, `data-moved`, `data-placed` once it has its place) with
 * `.gd-scenario-bubble__arrow` (`data-edge`), `header.gd-scenario-bubble__head` (`.gd-scenario-bubble__title`,
 * `.gd-scenario-bubble__count`, `button.gd-scenario-bubble__fold`), `.gd-scenario-bubble__body` and
 * `footer.gd-scenario-bubble__foot` holding `button.gd-scenario-button` (`data-scenario`: next, or `data-choice`
 * with the choice's name); `.gd-scenario-hint`; `.gd-scenario-zoom` (`data-blocks` while it takes the pointer) with
 * `.gd-scenario-zoom__frame` (`data-loading` while its picture can't be drawn yet: out of sight) >
 * `img.gd-scenario-zoom__card` (one element per picture), `svg.gd-scenario-zoom__dim`, `.gd-scenario-zoom__mark`.
 * Reading on from one message to the next, everything is measured again before the page is next painted: what both
 * show (the shaded table, the frame, the same picture) stays the same element, and nothing of the last message is
 * seen with the next. A picture is shown once it can be drawn (it has loaded) or has been waited for long enough
 * (PICTURE_WAIT_MS); meanwhile the last message's picture stays in the frame, at its own shape and without its marks,
 * or, with none, the frame is out of sight. A picture by its address has no shape until the browser knows its size:
 * its message waits for that too, as long.
 * `.gd-scenario` has `data-picking` while an author picks something on the table (the bubble fades and lets the
 * pointer through).
 *
 * A puzzle's parked note (ScenarioGuide.parked: its opening's last message, kept to be glanced at) is
 * `section.gd-scenario-parked` (`data-folded` while folded to a tab, `data-auto-folded` while it is folded by itself,
 * `data-placed` once it has its place, `hidden` while it gives way to a card's menu or the page's own questions) with
 * `header.gd-scenario-parked__head` (`.gd-scenario-parked__title`, `button.gd-scenario-parked__fold`) and, unfolded,
 * `.gd-scenario-parked__body` (`data-scrolls` when it is too long to show whole, `data-more` while it has more below
 * what it shows; its height `--gd-body-max`: the note as tall as its words up to the room under it, but at least
 * PARKED_HEIGHT_FLOOR and at most PARKED_HEIGHT_MAX of the window) and
 * `footer.gd-scenario-parked__foot` (the Submit line, while the slots are being filled). It lies over nothing the page
 * shows and takes clicks on, nearest the top right under the scenario's menu (`parkBubble`), measured again every
 * PARKED_MS. A chooser and an open window (a slot's search window) it stays beside, over the table rather than over
 * them, narrower (`--gd-width`) where its own width leaves it no room; where even so it can't be clear of them it
 * folds itself to its tab (over their edge if need be), which its +
 * unfolds over them until they close. It lets clicks through all but its head, its links and its card names, so that a card that comes under
 * it can still be clicked. With the Submit line, unfolded, it points at the menu's Submit (`ui:menu:submit`): right
 * under it, by `.gd-scenario-parked__arrow` (`data-edge=top`), where that lies over nothing; from anywhere else by
 * `svg.gd-scenario-parked__pointer`'s line, unless a window is open (which the line would cross).
 *
 * The last message of the opening, read while the slots are being filled, says the Submit line too
 * (`.gd-scenario-bubble__submit`, after its words: ScenarioGuide.briefingFoot).
 */
@Component({
  selector: 'gd-game-scenario',
  styleUrl: './scenario-layer.component.css',
  // The messages are the server's HTML, which a scoped stylesheet wouldn't reach; every rule starts at .gd-scenario
  encapsulation: ViewEncapsulation.None,
  imports: [PointerDragDirective, CardHintsDirective],
  host: { style: 'display: contents' },
  template: `
    @if (showing() || guide.parked()) {
      <div class="gd-scenario" [attr.data-picking]="guide.picking() ? '' : null">
        @if (drawn().zoom; as zoom) {
          <div class="gd-scenario-zoom" [attr.data-blocks]="zoomBlocks() ? '' : null">
            <div
              class="gd-scenario-zoom__frame"
              [attr.data-loading]="drawn().loading ? '' : null"
              [style.--gd-left]="px(zoom.frame.left)"
              [style.--gd-top]="px(zoom.frame.top)"
              [style.--gd-width]="px(zoom.frame.width)"
              [style.--gd-height]="px(zoom.frame.height)"
            >
              <!-- (another picture, another element: a browser goes on drawing an element's last picture until the
                     next one has come) -->
              @for (picture of framePicture(); track picture) {
                <img
                  class="gd-scenario-zoom__card"
                  alt=""
                  [src]="picture"
                  [style.--gd-left]="px(zoom.card.left)"
                  [style.--gd-top]="px(zoom.card.top)"
                  [style.--gd-width]="px(zoom.card.width)"
                  [style.--gd-height]="px(zoom.card.height)"
                  (load)="pictureLoaded($event)"
                  (error)="pictureFailed($event)"
                />
              }
              @if (zoom.dim; as dim) {
                <svg class="gd-scenario-zoom__dim" aria-hidden="true">
                  <path fill-rule="evenodd" [attr.d]="dim" />
                </svg>
              }
              @for (mark of zoom.marks; track $index) {
                <span
                  class="gd-scenario-zoom__mark"
                  [style.--gd-left]="px(mark.left)"
                  [style.--gd-top]="px(mark.top)"
                  [style.--gd-width]="px(mark.width)"
                  [style.--gd-height]="px(mark.height)"
                ></span>
              }
            </div>
          </div>
        }
        @for (outline of drawn().outlines; track $index) {
          <span
            class="gd-scenario-outline"
            [attr.data-look]="outline.look"
            [style.--gd-left]="px(outline.left)"
            [style.--gd-top]="px(outline.top)"
            [style.--gd-width]="px(outline.width)"
            [style.--gd-height]="px(outline.height)"
          ></span>
        }
        @if (lines(); as lines) {
          <svg class="gd-scenario-pointer" aria-hidden="true">
            @for (line of lines; track $index) {
              <g>
                <line
                  class="gd-scenario-pointer__edge"
                  [attr.x1]="line.x1"
                  [attr.y1]="line.y1"
                  [attr.x2]="line.x2"
                  [attr.y2]="line.y2"
                />
                <line
                  class="gd-scenario-pointer__line"
                  [attr.x1]="line.x1"
                  [attr.y1]="line.y1"
                  [attr.x2]="line.x2"
                  [attr.y2]="line.y2"
                />
                <circle class="gd-scenario-pointer__end" r="4" [attr.cx]="line.x2" [attr.cy]="line.y2" />
              </g>
            }
          </svg>
        }
        @if (guide.message(); as message) {
          <section
            #bubble
            class="gd-scenario-bubble"
            aria-live="polite"
            [attr.data-headed]="message.header ? '' : null"
            [attr.data-collapsed]="collapsed() ? '' : null"
            [attr.data-moved]="moved() ? '' : null"
            [attr.data-placed]="drawn().bubble ? '' : null"
            [style.--gd-left]="px(drawn().bubble?.left ?? 0)"
            [style.--gd-top]="px(drawn().bubble?.top ?? 0)"
          >
            @if (arrow(); as arrow) {
              <span
                class="gd-scenario-bubble__arrow"
                [attr.data-edge]="arrow.edge"
                [style.--gd-along]="px(arrow.along)"
              ></span>
            }
            <header class="gd-scenario-bubble__head" [gdPointerDrag]="drag">
              <span class="gd-scenario-bubble__title">{{ message.header }}</span>
              @if (guide.count(); as count) {
                <span class="gd-scenario-bubble__count">{{ count.at }} / {{ count.of }}</span>
              }
              <button
                type="button"
                class="gd-scenario-bubble__fold"
                [attr.aria-expanded]="!collapsed()"
                [title]="collapsed() ? 'Show this again' : 'Fold this away'"
                (click)="collapsed.set(!collapsed())"
              >
                {{ collapsed() ? '+' : '–' }}
              </button>
            </header>
            <div class="gd-scenario-bubble__body" gdCardHints [innerHTML]="message.html"></div>
            @if (guide.briefingFoot(); as foot) {
              <p class="gd-scenario-bubble__submit">{{ foot }}</p>
            }
            @if (message.choices.length > 0 || guide.nextLabel()) {
              <footer class="gd-scenario-bubble__foot" [attr.data-nudge]="nudge()">
                @for (choice of message.choices; track choice.name) {
                  <button
                    type="button"
                    class="gd-scenario-button"
                    data-main
                    [attr.data-choice]="choice.name"
                    (click)="guide.choose(choice.name)"
                  >
                    {{ choice.label }}
                  </button>
                }
                @if (guide.nextLabel(); as label) {
                  <button
                    type="button"
                    class="gd-scenario-button"
                    data-main
                    data-scenario="next"
                    (click)="guide.next()"
                  >
                    {{ label }}
                  </button>
                }
              </footer>
            }
          </section>
        }
        @if (guide.parked(); as note) {
          <section
            #parkedBox
            class="gd-scenario-parked"
            [attr.aria-label]="note.header ?? 'Submit'"
            [attr.data-folded]="parkedFolded() ? '' : null"
            [attr.data-auto-folded]="autoFolded() ? '' : null"
            [attr.data-placed]="parkedAt().place ? '' : null"
            [hidden]="parkedAt().away"
            [style.--gd-left]="px(parkedAt().place?.left ?? 0)"
            [style.--gd-top]="px(parkedAt().place?.top ?? 0)"
            [style.--gd-width]="parkedWidth() === null ? null : px(parkedWidth()!)"
          >
            @if (parkedAt().pointer; as pointer) {
              @if (pointer.kind === 'arrow') {
                <span
                  class="gd-scenario-parked__arrow"
                  [attr.data-edge]="pointer.edge"
                  [style.--gd-along]="px(pointer.along)"
                ></span>
              }
            }
            <header class="gd-scenario-parked__head">
              <span class="gd-scenario-parked__title">{{ note.header }}</span>
              <button
                type="button"
                class="gd-scenario-parked__fold"
                [attr.aria-expanded]="!parkedFolded()"
                [title]="parkedFolded() ? 'Show this again' : 'Fold this away'"
                (click)="foldParked()"
              >
                {{ parkedFolded() ? '+' : '–' }}
              </button>
            </header>
            @if (!parkedFolded()) {
              @if (note.html) {
                <div
                  #parkedBody
                  class="gd-scenario-parked__body"
                  gdCardHints
                  [attr.data-scrolls]="parkedScrolls() ? '' : null"
                  [attr.data-more]="parkedMore() ? '' : null"
                  [style.--gd-body-max]="parkedBodyMax() === null ? null : px(parkedBodyMax()!)"
                  (scroll)="parkedScrolled()"
                  [innerHTML]="note.html"
                ></div>
              }
              @if (note.submit) {
                <footer class="gd-scenario-parked__foot">{{ note.submit }}</footer>
              }
            }
          </section>
        }
        @if (parkedLines(); as lines) {
          <svg class="gd-scenario-pointer gd-scenario-parked__pointer" aria-hidden="true">
            @for (line of lines; track $index) {
              <line
                class="gd-scenario-pointer__line"
                [attr.x1]="line.x1"
                [attr.y1]="line.y1"
                [attr.x2]="line.x2"
                [attr.y2]="line.y2"
              />
            }
          </svg>
        }
        @if (guide.hint(); as hint) {
          <div
            #hintBox
            class="gd-scenario-hint"
            role="status"
            [attr.data-placed]="drawn().hint ? '' : null"
            [style.--gd-left]="px(drawn().hint?.left ?? 0)"
            [style.--gd-top]="px(drawn().hint?.top ?? 0)"
            [innerHTML]="hint.html"
          ></div>
        }
      </div>
    }
  `,
})
export class ScenarioLayerComponent {
  protected readonly guide = inject(ScenarioGuide);
  private readonly session = inject(GameSession);
  private readonly room = inject(ScenarioRoom);
  private readonly cardInfo = inject(CardInfoService);
  private readonly cardViews = inject(CardViews);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  protected readonly px = px;

  private readonly bubble = viewChild<ElementRef<HTMLElement>>('bubble');
  private readonly hintBox = viewChild<ElementRef<HTMLElement>>('hintBox');
  private readonly parkedBox = viewChild<ElementRef<HTMLElement>>('parkedBox');
  private readonly parkedBody = viewChild<ElementRef<HTMLElement>>('parkedBody');

  /** Where the parked note is (see the DOM contract). */
  protected readonly parkedAt = signal<Parked>(NOT_PARKED);
  /**
   * The parked note has no room beside the chooser or the window open (PARKED_MUST_CLEAR): it is folded to its tab by
   * itself until they close; `openedOver`: its + pressed meanwhile, it is open over them.
   */
  private readonly autoFold = signal<{ folded: boolean; openedOver: boolean; width: number | null }>({
    folded: false,
    openedOver: false,
    width: null,
  });
  /** The width it is drawn at beside what is open, where its own is too wide to be clear of it (null: its own). */
  protected readonly parkedWidth = computed(() =>
    this.parkedFolded() || this.guide.parkedFolded() ? null : this.autoFold().width,
  );
  protected readonly autoFolded = computed(() => this.autoFold().folded && !this.guide.parkedFolded());
  /** Folded, by the person (kept for the sitting) or by itself. */
  protected readonly parkedFolded = computed(() => this.guide.parkedFolded() || this.autoFolded());
  /** The size the note had last unfolded: whether it would fit unfolded is tried at that size while it is folded. */
  private unfoldedSize: { width: number; height: number } | null = null;

  /** The note's fold button: folded by itself, it opens over what is open; else the person's own fold. */
  protected foldParked(): void {
    if (this.autoFolded()) {
      this.autoFold.set({ folded: false, openedOver: true, width: null });
    } else if (this.autoFold().openedOver) {
      this.autoFold.set({ folded: true, openedOver: false, width: null });
    } else {
      this.guide.foldParked(!this.guide.parkedFolded());
    }
  }

  /** The line from the parked note to Submit, where it does not sit right under it. */
  protected readonly parkedLines = computed(() => {
    const at = this.parkedAt();
    return at.pointer.kind === 'lines' && !at.away ? at.pointer.lines : null;
  });
  /** The parked note's message is too long to show whole: it scrolls, and takes the pointer for that. */
  protected readonly parkedScrolls = signal(false);
  /** The body has more below what it shows. */
  protected readonly parkedMore = signal(false);
  /** The height the note's body may take (px; null before it is measured): past it, it scrolls. */
  protected readonly parkedBodyMax = signal<number | null>(null);
  private parkedTimer: ReturnType<typeof setTimeout> | null = null;

  protected readonly drawn = signal<Drawn>(NOTHING);
  private drawnKey = '';
  protected readonly collapsed = signal(false);
  /** Where the player dragged the bubble to, until its message changes. */
  protected readonly moved = signal<{ left: number; top: number } | null>(null);
  /** The shape (width over height) of each picture shown large, or loaded ahead, once the browser knows its size. */
  private readonly shapes = signal<ReadonlyMap<string, number>>(new Map());
  /** Each picture to show large, loading or loaded, by its address: each is loaded once. */
  private readonly loaders = new Map<string, HTMLImageElement>();
  /** The pictures that can be drawn: loaded, or failed (the browser draws a missing one at once). */
  private readonly drawable = signal<ReadonlySet<string>>(new Set());
  /** The pictures waited for long enough: shown as they come. */
  private readonly overdue = signal<ReadonlySet<string>>(new Set());
  private readonly waits = new Set<ReturnType<typeof setTimeout>>();

  /** Whether anything is up: the layer is in the page only then. */
  protected readonly showing = computed(() => {
    const clicks = this.guide.nextClicks();
    return (
      this.guide.message() !== null ||
      this.guide.hint() !== null ||
      clicks.cardIds.length > 0 ||
      clicks.button !== null ||
      clicks.options.length > 0 ||
      clicks.numbers.length > 0
    );
  });

  private readonly zoom = computed(() => this.guide.message()?.zoom ?? null);
  private readonly picture = computed(() => {
    const zoom = this.zoom();
    return zoom ? this.pictureOf(zoom) : null;
  });
  /** Whether the picture shown large is to be shown: it can be drawn, or has been waited for long enough. */
  private readonly pictureDue = computed(() => {
    const picture = this.picture();
    return picture !== null && (this.drawable().has(picture.url) || this.overdue().has(picture.url));
  });
  protected readonly framePicture = computed(() => {
    const picture = this.drawn().picture;
    return picture === null ? [] : [picture];
  });
  /**
   * A card shown large takes the pointer (nothing under it is hovered or clicked) while its message is read; one
   * that stays up while the decision is answered lets clicks through to the table.
   */
  protected readonly zoomBlocks = computed(() => {
    const message = this.guide.message();
    return message !== null && (message.advance === 'next' || message.choices.length > 0);
  });

  protected readonly arrow = computed(() => {
    const pointer = this.drawn().pointer;
    return pointer.kind === 'arrow' && !this.collapsed() ? pointer : null;
  });
  protected readonly lines = computed(() => {
    const pointer = this.drawn().pointer;
    return pointer.kind === 'lines' && !this.collapsed() ? pointer.lines : null;
  });

  /** Each time the player is to read on first, the buttons under the message shake: one of two alike animations. */
  protected readonly nudge = computed(() => (this.guide.nudges() === 0 ? null : this.guide.nudges() % 2));

  private frameRequest: number | null = null;

  constructor() {
    // A new message is whole again, and where the page puts it
    effect(() => {
      this.guide.message();
      untracked(() => {
        this.collapsed.set(false);
        this.moved.set(null);
      });
    });

    // A new message, a new hint, or the shape of the picture shown large found: measured once it is rendered, before
    // the page is painted, so that nothing is seen of the last one and nothing has to be put out of sight meanwhile
    effect(() => {
      this.guide.message();
      this.guide.hint();
      this.zoomShape();
      this.pictureDue();
      untracked(() => afterNextRender({ read: () => this.measureNow() }, { injector: this.injector }));
    });

    // The pictures the step's messages (and the briefing's) show large, loaded ahead: each is up at once, and its shape known
    effect(() => {
      const messages = [...(this.guide.briefing()?.messages ?? []), ...(this.guide.step()?.messages ?? [])];
      untracked(() => {
        for (const message of messages) {
          const picture = message.zoom ? this.pictureOf(message.zoom) : null;
          if (picture) this.load(picture.url);
        }
      });
    });

    // The picture shown large: loaded (if it isn't yet), and waited for only so long
    effect(() => {
      const url = this.picture()?.url ?? null;
      untracked(() => {
        if (url === null) return;
        this.load(url);
        if (this.pictureDue()) return;
        const wait = setTimeout(() => {
          this.waits.delete(wait);
          this.overdue.update((overdue) => new Set(overdue).add(url));
        }, PICTURE_WAIT_MS);
        this.waits.add(wait);
      });
    });

    // Measured every frame while anything is up (what it points at moves: cards are played, rows fill, dialogs open)
    effect(() => {
      if (this.showing()) untracked(() => this.loop());
      else untracked(() => this.forget());
    });

    // The parked note: measured once it is rendered (and when it is folded or unfolded), then every PARKED_MS while
    // it is there
    effect(() => {
      const note = this.guide.parked();
      this.parkedFolded();
      untracked(() => {
        if (!note) {
          this.unpark();
          return;
        }
        afterNextRender({ read: () => this.measureParked() }, { injector: this.injector });
        this.parkLoop();
      });
    });

    // Space or Escape reads on, heard before the page does anything else with the key
    const keyed = (event: KeyboardEvent) => this.keyed(event);
    this.document.addEventListener('keydown', keyed, true);
    inject(DestroyRef).onDestroy(() => {
      this.document.removeEventListener('keydown', keyed, true);
      this.unpark();
      this.stop();
      for (const wait of this.waits) clearTimeout(wait);
    });
  }

  /** Measured now, if anything is up (whatever it trips over, nothing is left drawn for what was there before). */
  private measureNow(): void {
    if (!this.showing()) return;
    try {
      this.measure();
    } catch (error) {
      this.forget();
      throw error;
    }
  }

  private forget(): void {
    this.drawnKey = '';
    this.drawn.set(NOTHING);
  }

  private stop(): void {
    const view = this.document.defaultView;
    if (this.frameRequest !== null && view) view.cancelAnimationFrame(this.frameRequest);
    this.frameRequest = null;
  }

  private loop(): void {
    const view = this.document.defaultView;
    if (this.frameRequest !== null || !view) return;
    const frame = () => {
      this.frameRequest = null;
      if (!this.showing()) return;
      // (whatever a frame trips over, the next one measures again: the page moves on)
      try {
        this.measure();
      } finally {
        this.frameRequest = view.requestAnimationFrame(frame);
      }
    };
    this.frameRequest = view.requestAnimationFrame(frame);
  }

  private context(): AnchorContext {
    return pageAnchorContext(this.document, this.session.model(), {
      // (the briefing's while it is up, else the step's)
      cards: this.guide.cards(),
      parts: this.guide.parts(),
      humanSeat: this.guide.info()?.humanSeat ?? 'freeps',
      humanRole: this.guide.role(),
      flipped: isFlipped(this.guide.info()),
    });
  }

  /** Where everything is now; drawn again only if anything has moved. */
  private measure(): void {
    const view = this.document.defaultView;
    if (!view) return;
    const context = this.context();
    const message = this.guide.message();
    const viewWidth = this.document.documentElement.clientWidth - this.room.reservedRight();
    const viewHeight = this.document.documentElement.clientHeight;
    const bubble = this.bubble()?.nativeElement;
    const zoom = this.zoom();
    const picture = this.picture();
    this.learnShape(picture);
    const shape = this.zoomShape();
    const due = this.pictureDue();

    // The picture shown large; or the last message's held in its frame while this one's can't be drawn yet
    const before = this.drawn();
    const held =
      picture !== null && !due && !before.loading && before.picture !== null && before.picture !== picture.url
        ? before.zoom
        : null;
    const hold = held !== null;
    let zoomLayout: ZoomLayout | null = null;
    let shown: string | null = null;
    if (zoom && picture && bubble) {
      zoomLayout = held
        ? { ...held, dim: null, marks: [], focus: [] }
        : layoutZoom(zoom, shape ?? cardShape(false), bubble.offsetWidth, viewWidth, viewHeight);
      shown = held ? before.picture : picture.url;
    }
    const loading = zoomLayout !== null && !hold && !due;
    // (the message waits for the shape of its picture: placed beside it, it would move)
    const waiting = zoomLayout !== null && !hold && shape === null;

    // Outlines: what the message is about, and what is to be clicked next (not under a card shown large)
    const outlines: Outline[] = [];
    if (!zoomLayout) {
      for (const anchor of message?.highlight ?? []) {
        const rect = resolveAnchor(context, anchor);
        if (rect) outlines.push({ ...pad(rect), look: message?.highlightStyle ?? 'gold' });
      }
      for (const rect of this.nextClickRects()) outlines.push({ ...pad(rect), look: 'next' });
    }

    let place: Drawn['bubble'] = null;
    let pointer: Pointer = { kind: 'none' };
    if (message && bubble && !waiting) {
      const size = { width: bubble.offsetWidth, height: bubble.offsetHeight };
      let anchors = anchorRects(context, message);
      let targets = anchors;
      let side = message.side;
      let keepClear: Rect[];
      let cards: Rect[] = [];
      if (zoomLayout) {
        // Beside the large card, pointing at the part of it in focus; the table underneath doesn't matter
        anchors = [zoomLayout.frame];
        targets = zoomLayout.focus.slice(0, 1);
        side = 'right';
        keepClear = [zoomLayout.frame];
      } else {
        const anchor = around(anchors);
        keepClear = [...anchors, ...outlines];
        for (const avoid of message.avoid) {
          const rect = resolveAnchor(context, avoid);
          if (rect) keepClear.push(rect);
        }
        // The buttons that answer the decision; and a dialog that is open, which is either the decision itself or
        // something the player has just asked to see (a bubble about something in a dialog sits over part of it)
        const buttons = rectAround(this.document.querySelectorAll('gd-game-alert button[data-decision-button]'));
        if (buttons) keepClear.push(buttons);
        // The scenario's own menu, and the theme button beside it in the table's corner
        const corner = rectAround(this.document.querySelectorAll('.gd-scenario-menu, .gd-game__theme'));
        if (corner) keepClear.push(corner);
        for (const dialog of this.document.querySelectorAll('dialog.gd-dialog[open], dialog.gd-card-info[open]')) {
          const rect = rectOf(dialog);
          if (rect && (!anchor || overlap(anchor, rect) === 0)) keepClear.push(rect);
        }
        cards = [...this.document.querySelectorAll('gemp-game [data-card-id]')].flatMap((card) => {
          const rect = rectOf(card);
          return rect ? [rect] : [];
        });
      }
      const moved = this.moved();
      const placed = moved
        ? { ...moved, side: 'none' as const }
        : placeBubble({
            ...size,
            viewWidth,
            viewHeight,
            anchors,
            gap: gapPixels([message.gap, this.guide.info()?.bubbleGap ?? null], viewWidth, viewHeight),
            side,
            keepClear,
            cards,
          });
      place = { left: Math.round(placed.left), top: Math.round(placed.top) };
      const besideOn =
        !moved && placed.side !== 'none' && targets.length === 1 && anchors.length === 1 && targets[0] === anchors[0]
          ? placed.side
          : null;
      pointer = pointerFor({ ...place, ...size }, targets, besideOn, arrowReach(viewWidth, viewHeight));
    }

    const next: Drawn = {
      outlines,
      bubble: place,
      pointer,
      hint: this.hintPlace(context, viewWidth, viewHeight),
      zoom: zoomLayout,
      picture: shown,
      loading,
    };
    const key = JSON.stringify(next, (_, value: unknown) => (typeof value === 'number' ? Math.round(value) : value));
    if (key !== this.drawnKey) {
      this.drawnKey = key;
      this.drawn.set(next);
    }
  }

  private parkLoop(): void {
    if (this.parkedTimer !== null) return;
    const tick = () => {
      this.parkedTimer = null;
      if (!this.guide.parked()) return;
      try {
        this.measureParked();
      } finally {
        this.parkedTimer = setTimeout(tick, PARKED_MS);
      }
    };
    this.parkedTimer = setTimeout(tick, PARKED_MS);
  }

  private unpark(): void {
    if (this.parkedTimer !== null) clearTimeout(this.parkedTimer);
    this.parkedTimer = null;
    if (this.parkedAt() !== NOT_PARKED) this.parkedAt.set(NOT_PARKED);
    if (this.room.parkedRoom() !== 0) this.room.parkedRoom.set(0);
    const auto = this.autoFold();
    if (auto.folded || auto.openedOver || auto.width !== null) {
      this.autoFold.set({ folded: false, openedOver: false, width: null });
    }
  }

  /** Where the parked note goes now (see parkBubble): over nothing, nearest the top right under the menu. */
  private measureParked(): void {
    const box = this.parkedBox()?.nativeElement;
    if (!box || !this.guide.parked()) return;
    const away = this.document.querySelector(PARKED_AWAY) !== null;
    const body = this.parkedBody()?.nativeElement;
    const scrolls = !!body && body.scrollHeight > body.clientHeight + 1;
    if (scrolls !== this.parkedScrolls()) this.parkedScrolls.set(scrolls);
    this.parkedScrolled(body);
    const was = this.parkedAt();
    if (away) {
      if (!was.away) this.parkedAt.set({ ...was, away: true });
      return;
    }
    const viewWidth = this.document.documentElement.clientWidth - this.room.reservedRight();
    const viewHeight = this.document.documentElement.clientHeight;
    const menu = rectOf(this.document.querySelector('.gd-scenario-menu'));
    // (pointing at Submit while it says to press it)
    const note = this.guide.parked();
    const rects = (selector: string) =>
      [...this.document.querySelectorAll(selector)].flatMap((element) => {
        const rect = box.contains(element) ? null : rectOf(element);
        return rect ? [rect] : [];
      });
    const keepClear = rects(PARKED_CLEAR);
    const mustClear = rects(PARKED_MUST_CLEAR);
    const home = {
      right: menu ? menu.left + menu.width : viewWidth,
      top: (menu ? menu.top + menu.height : 0) + PARKED_GAP,
    };
    const park = (size: { width: number; height: number }, target: Rect | null) =>
      parkBubble({ ...size, viewWidth, viewHeight, home, target, gap: PARKED_ARROW_GAP, keepClear, mustClear });
    // Its height (see PARKED_HEIGHT_FLOOR): placed for as much of it as the floor lets it have, the place covering
    // least for that; then as tall as its words, up to the room under that place or the floor, whichever is more
    const frame = body ? box.offsetHeight - body.clientHeight : box.offsetHeight;
    const whole = body ? frame + body.scrollHeight : box.offsetHeight;
    const most = Math.min(viewHeight * PARKED_HEIGHT_MAX, viewHeight - PARKED_GAP * 2);
    const least = Math.min(whole, viewHeight * PARKED_HEIGHT_FLOOR, most);
    // (beside what is open: narrower, where it has no room at its own width; folded by itself, where it has none even
    // so; as it was again once there is room, or that closes)
    const auto = this.autoFold();
    if (!this.guide.parkedFolded()) {
      if (!this.autoFolded() && auto.width === null) this.unfoldedSize = { width: box.offsetWidth, height: least };
      const natural = this.unfoldedSize;
      let width: number | null = null;
      let folded = false;
      if (mustClear.length > 0 && natural !== null && !auto.openedOver) {
        const widths = [null, ...PARKED_NARROWER.filter((narrower) => narrower < natural.width)];
        const at = widths.findIndex(
          (narrower) => park({ ...natural, width: narrower ?? natural.width }, null).over === 0,
        );
        width = at > 0 ? (widths[at] ?? null) : null;
        folded = at < 0;
      }
      const openedOver = auto.openedOver && mustClear.length > 0;
      if (folded !== auto.folded || openedOver !== auto.openedOver || width !== auto.width) {
        this.autoFold.set({ folded, openedOver, width });
        // (measured again at its new size once it is drawn so)
        return;
      }
    }
    const folded = this.parkedFolded();
    const target = note?.submit && !folded ? resolveAnchor(this.context(), 'ui:menu:submit') : null;
    const placed = park({ width: box.offsetWidth, height: folded ? box.offsetHeight : least }, target);
    const place = { left: Math.round(placed.left), top: Math.round(placed.top) };
    let height = box.offsetHeight;
    if (!folded && body) {
      // (the room under it: down to the first thing it is not to lie over, if any is under its top)
      const right = place.left + box.offsetWidth;
      const under = [...keepClear, ...mustClear]
        .filter(
          (rect) => rect.left < right && rect.left + rect.width > place.left && rect.top + rect.height > place.top,
        )
        .map((rect) => rect.top - PARKED_GAP);
      const room = Math.min(viewHeight - PARKED_GAP, ...under) - place.top;
      const cap = Math.min(Math.max(room, least), most, viewHeight - PARKED_GAP - place.top);
      height = Math.max(Math.min(least, viewHeight - PARKED_GAP - place.top), Math.min(whole, cap));
      const bodyMax = Math.round(height - frame);
      if (bodyMax !== this.parkedBodyMax()) this.parkedBodyMax.set(bodyMax);
    }
    const size = { width: box.offsetWidth, height };
    // (a line would cross whatever window is open: only the arrow, right under Submit, points at it then)
    const windowOpen = this.document.querySelector('dialog[open]') !== null;
    const pointed: Pointer = target
      ? pointerFor(
          { ...place, ...size },
          [target],
          placed.side === 'none' ? null : placed.side,
          arrowReach(viewWidth, viewHeight),
        )
      : { kind: 'none' };
    const pointer: Pointer = pointed.kind === 'lines' && windowOpen ? { kind: 'none' } : pointed;
    const next: Parked = { place, away: false, pointer };
    if (JSON.stringify(next) !== JSON.stringify(was)) this.parkedAt.set(next);
    // (the room a puzzle slot's search window leaves at its right for the note: see ScenarioRoom.parkedRoom)
    const room = this.guide.parkedFolded() || !this.unfoldedSize ? 0 : this.unfoldedSize.width + PARKED_GAP * 2;
    if (room !== this.room.parkedRoom()) this.room.parkedRoom.set(room);
  }

  /** Whether the note's body has more below what it shows (a fade at its foot says so). */
  protected parkedScrolled(body: HTMLElement | undefined = this.parkedBody()?.nativeElement): void {
    const more = !!body && body.scrollTop + body.clientHeight < body.scrollHeight - 1;
    if (more !== this.parkedMore()) this.parkedMore.set(more);
  }

  /**
   * What is to be clicked next, where it is on the page. Nothing while the page asks its own question (an alert, a
   * confirm, a prompt: "a minion has not been assigned, proceed?"), which lies over the table and is answered first.
   */
  private nextClickRects(): Rect[] {
    if (this.document.querySelector(PAGE_QUESTION)) return [];
    const clicks = this.guide.nextClicks();
    const elements: (Element | null)[] = clicks.cardIds.map((cardId) => cardElement(this.document, cardId));
    if (clicks.button !== null) {
      elements.push(...this.document.querySelectorAll(`button[data-decision-button="${clicks.button}"]`));
    }
    for (const option of clicks.options) {
      elements.push(...this.document.querySelectorAll(`button[data-decision-choice="${option}"]`));
    }
    elements.push(...this.numberClicks(clicks.numbers));
    return elements.flatMap((element) => {
      const rect = cardRect(element);
      return rect ? [rect] : [];
    });
  }

  /**
   * Where a number is asked for (the spinner of the decision's dialog): its arrow towards the nearest number the step
   * takes, or OK once the number shown is one.
   */
  private numberClicks(numbers: readonly number[]): Element[] {
    const shown = this.document.querySelector('output[data-decision="integer"]');
    if (numbers.length === 0 || !shown) return [];
    const value = Number.parseInt(shown.textContent, 10);
    if (numbers.includes(value)) return [...this.document.querySelectorAll('button[data-decision-button="OK"]')];
    const nearest = [...numbers].sort((a, b) => Math.abs(a - value) - Math.abs(b - value))[0] ?? value;
    const arrow = this.document.querySelector(
      `button[data-decision="integer-${Number.isNaN(value) || nearest > value ? 'up' : 'down'}"]`,
    );
    return arrow ? [arrow] : [];
  }

  /** Beside what was clicked: above it, or below if there is no room above; in the window. */
  private hintPlace(context: AnchorContext, viewWidth: number, viewHeight: number): Drawn['hint'] {
    const hint = this.guide.hint();
    const box = this.hintBox()?.nativeElement;
    if (!hint || !box) return null;
    const clicked =
      hint.cardId !== null
        ? cardElement(context.root, hint.cardId)
        : hint.button !== null
          ? context.root.querySelector(`button[data-decision-button="${hint.button}"]`)
          : hint.option !== null
            ? context.root.querySelector(`button[data-decision-choice="${hint.option}"]`)
            : null;
    const at = cardRect(clicked);
    const width = box.offsetWidth;
    const height = box.offsetHeight;
    let left = at ? at.left + at.width / 2 - width / 2 : viewWidth / 2 - width / 2;
    let top = at ? at.top - height - 10 : 80;
    if (at && top < 6) top = at.top + at.height + 10;
    left = Math.max(6, Math.min(left, viewWidth - width - 6));
    top = Math.max(6, Math.min(top, viewHeight - height - 6));
    return { left, top };
  }

  /** The bubble dragged by its head stays where it is put (until its message changes). */
  protected readonly drag = (event: PointerEvent): DragHandlers | null => {
    const bubble = this.bubble()?.nativeElement;
    if (!bubble || (event.target instanceof Element && event.target.closest('button'))) return null;
    const box = bubble.getBoundingClientRect();
    const dx = event.clientX - box.left;
    const dy = event.clientY - box.top;
    // (it stays on the screen, where it can be taken hold of again)
    const page = this.document.documentElement;
    const move = (moved: PointerEvent) =>
      this.moved.set({
        left: Math.max(0, Math.min(moved.clientX - dx, page.clientWidth - box.width)),
        top: Math.max(0, Math.min(moved.clientY - dy, page.clientHeight - box.height)),
      });
    return { move, end: move };
  };

  /**
   * The picture a message shows large: a card's (its shape is the card's, upright or on its side, whatever its
   * picture's own) or one by its address (its shape is known once it has loaded); null with neither.
   */
  private pictureOf(zoom: ScenarioZoom): Picture | null {
    if (zoom.image !== null) return { url: zoom.image, shape: null };
    if (zoom.blueprint === null) return null;
    const view = this.cardViews.create({ ref: { zoomed: true }, blueprintId: zoom.blueprint, zone: 'SPECIAL' });
    return { url: view.imageUrl, shape: cardShape(view.horizontal) };
  }

  /**
   * The shape of the picture shown large: a card's; one by its address once the browser knows its size, or a card's
   * once it has been waited for long enough. Null while it isn't known (or nothing is shown large).
   */
  private readonly zoomShape = computed(() => {
    const picture = this.picture();
    if (!picture) return null;
    return (
      picture.shape ?? this.shapes().get(picture.url) ?? (this.overdue().has(picture.url) ? cardShape(false) : null)
    );
  });

  private load(url: string): void {
    if (this.loaders.has(url)) return;
    const image = this.document.createElement('img');
    image.addEventListener('load', () => this.loaded(image, url), { once: true });
    image.addEventListener('error', () => this.failed(url), { once: true });
    image.src = url;
    this.loaders.set(url, image);
  }

  /**
   * The size of a picture by its address is known before it has all come (once its head has): its shape is taken
   * then, so that its message needn't wait for the rest.
   */
  private learnShape(picture: Picture | null): void {
    if (picture?.shape !== null || this.shapes().has(picture.url)) return;
    const image = this.loaders.get(picture.url);
    if (image?.naturalWidth && image.naturalHeight) {
      this.shapeOf(picture.url, image.naturalWidth / image.naturalHeight);
    }
  }

  protected pictureLoaded(event: Event): void {
    const image = event.target as HTMLImageElement;
    const url = image.getAttribute('src');
    if (url !== null) this.loaded(image, url);
  }

  protected pictureFailed(event: Event): void {
    const url = (event.target as HTMLImageElement).getAttribute('src');
    if (url !== null) this.failed(url);
  }

  private loaded(image: HTMLImageElement, url: string): void {
    if (image.naturalWidth > 0 && image.naturalHeight > 0) {
      this.shapeOf(url, image.naturalWidth / image.naturalHeight);
      this.drawable.update((drawable) => (drawable.has(url) ? drawable : new Set(drawable).add(url)));
    } else {
      this.failed(url);
    }
  }

  /** A picture that can't be loaded is shown (as the browser shows one that is missing), at its shape if known. */
  private failed(url: string): void {
    if (!this.shapes().has(url)) this.shapeOf(url, cardShape(false));
    this.drawable.update((drawable) => (drawable.has(url) ? drawable : new Set(drawable).add(url)));
  }

  private shapeOf(url: string, shape: number): void {
    if (this.shapes().get(url) !== shape) this.shapes.update((shapes) => new Map(shapes).set(url, shape));
  }

  /**
   * Space or Escape presses the message's button (whatever it says), unless the key is meant for something else:
   * typed into a field, or Escape for the card's information that is open.
   */
  private keyed(event: KeyboardEvent): void {
    if (
      (event.key !== ' ' && event.key !== 'Escape') ||
      event.repeat ||
      event.ctrlKey ||
      event.altKey ||
      event.metaKey
    ) {
      return;
    }
    // (nor while its author is picking something on the table: there Escape is the picking's)
    if (!this.guide.playing() || this.guide.picking() || this.guide.nextLabel() === null || this.collapsed()) return;
    // (nor while the message waits for its picture, out of sight: it can't be read yet)
    if (this.drawn().bubble === null) return;
    const target = event.target instanceof HTMLElement ? event.target : null;
    if (target?.closest('input, textarea, select, [contenteditable], [data-own-keys]')) return;
    if (event.key === 'Escape' && this.cardInfo.isOpen()) return;
    // (a button that has the focus isn't pressed by the key as well)
    if (this.document.activeElement instanceof HTMLElement) this.document.activeElement.blur();
    event.preventDefault();
    event.stopPropagation();
    this.guide.next();
  }
}

function pad(rect: Rect): Rect {
  return {
    left: rect.left - OUTLINE_PAD,
    top: rect.top - OUTLINE_PAD,
    width: rect.width + OUTLINE_PAD * 2,
    height: rect.height + OUTLINE_PAD * 2,
  };
}

/** The things a message points at that are on the screen (a row of the table: where its cards are). */
function anchorRects(context: AnchorContext, message: ScenarioMessage): Rect[] {
  return message.anchors.flatMap((anchor) => {
    const rect = resolveAnchor(context, anchor, true);
    return rect ? [rect] : [];
  });
}
