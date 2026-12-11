import { siteImage } from '../../../core/platform/app-paths';
import { DOCUMENT } from '@angular/common';
import {
  afterRenderEffect,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { stripBlueprintId } from '../../../core/cards/card-blueprint';
import { asDrawn, cardDisplayData } from '../../../core/cards/card-display';
import { CardImageService } from '../../../core/cards/card-image.service';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { CardPictures } from '../../../core/cards/card-pictures.service';
import { AutoZoomSetting } from '../../../core/platform/auto-zoom-setting';
import { CardBox, CardHover, HoveredCard } from '../../../core/cards/card-hover.service';
import { CardView } from '../../../core/cards/card-view';
import { NoImageCardComponent } from '../no-image-card/no-image-card.component';
import { pageRight } from '../page-room';
import { zoomPlacement } from './zoom-placement';

/** The mouse has to rest this long on a card before its zoom shows (AutoZoom.HoverDelay). */
export const HOVER_DELAY_MS = 500;
/** After leaving a zoomed card, the next card zooms at once for this long (AutoZoom.HoverCooldown). */
export const HOVER_COOLDOWN_MS = 500;

/** Card backs (the face-down blueprints) aren't zoomed. */
const NO_ZOOM = new Set(['-1_1', '-1_2']);

/**
 * The hover zoom: resting the mouse on a card for half a second shows it large beside it; moving on
 * to another card soon after shows that one at once. Pressing a mouse button hides it; Shift flips a card that has a
 * back. Off when the toolbar's magnifier is off (AutoZoomSetting), on touch devices, while the card information is
 * open and for a card its page is animating (CardHover.animating). It ignores the mouse.
 *
 * DOM contract: `div.gd-zoom` (`aria-hidden`, `hidden` when nothing is zoomed) with `--gd-zoom-left`, `--gd-zoom-top`,
 * `--gd-zoom-width` and `--gd-zoom-height` (px: where it goes, and its size), `data-orientation`, `data-flipped`
 * (back) and `data-foil`, holding `img.gd-zoom__image`, then `img.gd-zoom__overlay` and `img.gd-zoom__foil` when
 * they apply. The theme positions it (fixed) and draws its frame. It is a popover, so that it shows above modal dialogs.
 */
@Component({
  selector: 'gd-auto-zoom',
  styleUrl: './auto-zoom.component.css',
  imports: [NoImageCardComponent],
  host: { style: 'display: contents' },
  template: `
    <div
      #panel
      class="gd-zoom"
      [attr.popover]="topLayer() ? 'manual' : null"
      [attr.data-in-page]="topLayer() ? null : ''"
      aria-hidden="true"
      [hidden]="!zoom()"
      [attr.data-orientation]="zoom()?.data?.horizontal ? 'horizontal' : 'vertical'"
      [attr.data-flipped]="flipped() ? 'back' : null"
      [attr.data-foil]="zoom()?.data?.foil ? '' : null"
      [style.--gd-zoom-left.px]="zoom()?.place?.left"
      [style.--gd-zoom-top.px]="zoom()?.place?.top"
      [style.--gd-zoom-width.px]="zoom()?.place?.width"
      [style.--gd-zoom-height.px]="zoom()?.place?.height"
    >
      @if (zoom(); as z) {
        @let picture = flipped() && z.data.back ? z.data.back : z.data.image;
        @if (pictures.missing(picture)) {
          <gd-no-image-card class="gd-zoom__image" [blueprintId]="z.data.blueprintId" [name]="z.data.name" />
        } @else {
          <img class="gd-zoom__image" [src]="picture" alt="" (error)="pictures.fail(picture)" />
        }
        @if (z.data.overlayImage; as overlay) {
          <img class="gd-zoom__overlay" [src]="overlay" alt="" />
        }
        @if (z.data.foil) {
          <img class="gd-zoom__foil" [src]="holoImage" alt="" />
        }
      }
    </div>
  `,
})
export class AutoZoomComponent {
  /**
   * In the browser's top layer (a popover), above modal dialogs; a page whose dialogs under it are never modal may keep
   * it in the page instead, where its pictures are drawn as on the page (the legacy game page's).
   */
  readonly topLayer = input(true);
  /**
   * Whether Shift flips the zoomed card. The legacy game page never did (its key handler got jQuery 1.6's event, which
   * has no `key`), so the classic game page turns it off.
   */
  readonly flipOnShift = input(true);
  protected readonly holoImage = siteImage('holo.jpg');
  private readonly setting = inject(AutoZoomSetting);
  private readonly hover = inject(CardHover);
  private readonly images = inject(CardImageService);
  protected readonly pictures = inject(CardPictures);
  private readonly info = inject(CardInfoService);
  private readonly window = inject(DOCUMENT).defaultView;
  private readonly panel = viewChild.required<ElementRef<HTMLElement>>('panel');

  /** The hovered card being shown large, and where it was on the screen when it was shown. */
  private readonly shown = signal<{ card: CardView; box: CardBox } | null>(null);
  private hoverTimer: ReturnType<typeof setTimeout> | null = null;
  private cooldownTimer: ReturnType<typeof setTimeout> | null = null;
  /** Within the cooldown after a zoom: the next card zooms at once. */
  private hoverValid = false;

  protected readonly zoom = computed(() => {
    const shown = this.shown();
    if (!shown || !this.window) {
      return null;
    }
    const card = shown.card;
    const image = this.images.resolve(card.blueprintId, card.zone);
    if (NO_ZOOM.has(image.bareBlueprint)) {
      return null;
    }
    const data = asDrawn(
      cardDisplayData(image, card.overlayImage, true, this.images.imageUrl(stripBlueprintId(card.blueprintId))),
      card,
    );
    return {
      data,
      // (in what the page leaves of the window: see page-room.ts)
      place: zoomPlacement(
        data.horizontal,
        shown.box,
        this.window.innerWidth - pageRight(this.window.document),
        this.window.innerHeight,
      ),
    };
  });

  /** Shift flips the zoomed card to its back; a newly zoomed card starts face up. */
  protected readonly flipped = linkedSignal({ source: this.shown, computation: () => false });

  constructor() {
    const destroyRef = inject(DestroyRef);
    destroyRef.onDestroy(() => {
      this.abortHoverTimer();
      this.abortCooldownTimer();
    });

    // Only the mouse coming onto a card starts a zoom: a card it was already on stays as it is when the zoom becomes
    // allowed again (the card information closed by keyboard, the magnifier turned on, the card's animation over), as
    // on the legacy page
    let previous: HoveredCard | null = null;
    effect(() => {
      const hovered = this.hover.hovered();
      const allowed =
        this.setting.available &&
        this.setting.enabled() &&
        this.info.card() === null &&
        !(hovered && this.hover.animating()(hovered.card));
      untracked(() => {
        const entered = hovered !== previous;
        previous = hovered;
        if (!hovered || !allowed) {
          this.cardLeft(hovered === null);
        } else if (entered) {
          this.cardEntered(hovered);
        }
      });
    });

    // In the browser's top layer, or a modal dialog would cover it
    afterRenderEffect(() => {
      const panel = this.panel().nativeElement;
      const showing = this.zoom() !== null;
      // jsdom has no popovers
      if (!this.topLayer() || typeof panel.showPopover !== 'function') {
        return;
      }
      const open = panel.matches(':popover-open');
      if (showing && !open) {
        panel.showPopover();
      } else if (!showing && open) {
        panel.hidePopover();
      }
    });

    let presses = this.hover.presses();
    effect(() => {
      const count = this.hover.presses();
      if (count !== presses) {
        presses = count;
        untracked(() => this.pressed());
      }
    });

    // Shift is read from the page while a card is zoomed (the mouse is on a card, which doesn't have the focus)
    effect((onCleanup) => {
      if (!this.flipOnShift() || !this.zoom()?.data.back || !this.window) {
        return;
      }
      const window = this.window;
      const keyDown = (event: KeyboardEvent) => {
        if (event.key === 'Shift' && !event.repeat) {
          this.flipped.update((flipped) => !flipped);
        }
      };
      window.addEventListener('keydown', keyDown);
      onCleanup(() => window.removeEventListener('keydown', keyDown));
    });
  }

  private cardEntered(hovered: HoveredCard): void {
    this.abortCooldownTimer();
    if (this.hoverValid) {
      this.show(hovered);
    } else {
      this.shown.set(null);
      this.abortHoverTimer();
      this.hoverTimer = setTimeout(() => {
        this.hoverTimer = null;
        this.hoverValid = true;
        this.show(this.hover.hovered());
      }, HOVER_DELAY_MS);
    }
  }

  /** Shows a hovered card, placed from where it is now. */
  private show(hovered: HoveredCard | null): void {
    this.shown.set(hovered && { card: hovered.card, box: hovered.measure() });
  }

  /** The mouse left the card (or the zoom was turned off, or the card information opened). */
  private cardLeft(mouseLeft: boolean): void {
    this.shown.set(null);
    if (this.hoverTimer) {
      this.abortHoverTimer();
    } else if (mouseLeft && this.hoverValid && !this.cooldownTimer) {
      this.startCooldownTimer();
    }
  }

  private pressed(): void {
    this.abortHoverTimer();
    this.startCooldownTimer();
    this.shown.set(null);
  }

  private abortHoverTimer(): void {
    if (this.hoverTimer) {
      clearTimeout(this.hoverTimer);
    }
    this.hoverTimer = null;
  }

  private startCooldownTimer(): void {
    this.abortCooldownTimer();
    this.cooldownTimer = setTimeout(() => {
      this.cooldownTimer = null;
      this.hoverValid = false;
    }, HOVER_COOLDOWN_MS);
  }

  private abortCooldownTimer(): void {
    if (this.cooldownTimer) {
      clearTimeout(this.cooldownTimer);
    }
    this.cooldownTimer = null;
  }
}
