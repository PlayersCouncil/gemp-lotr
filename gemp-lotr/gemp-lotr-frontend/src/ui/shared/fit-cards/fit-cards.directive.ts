import { DOCUMENT } from '@angular/common';
import {
  afterNextRender,
  afterRenderEffect,
  DestroyRef,
  Directive,
  ElementRef,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { ThemeService } from '../../../core/platform/theme.service';
import { FitCard, fitCards, parseFit, parsePx, rowLayout, rowSnaps } from './fit-cards';

/** Set on the host: the row height the cards should take (the theme sizes the cards with it). */
export const CARD_HEIGHT_PROPERTY = '--gd-card-height';
/** Set on the host: the space above the rows when they are centred (see CardFitResult.offset); a theme may use it. */
const CARD_OFFSET_PROPERTY = '--gd-card-offset';
/** Set on each card of the box with `rows`: how far its row moves to start on a whole pixel. */
const CARD_SNAP_PROPERTY = '--gd-card-snap';
/**
 * Set on each card of the box with `rows`: the row of cards it is in, 0 for the first (what stands at a row's head
 * may reach above it, into the box's edge, only in the first).
 */
const CARD_LINE_PROPERTY = '--gd-card-line';
/** What is set on each card of the box. */
const CHILD_PROPERTIES = [CARD_SNAP_PROPERTY, CARD_LINE_PROPERTY];
/** Set on the host with `gdFitCardsOnPagePixels`: how far the cards move left to start on a whole pixel of the page. */
const CARD_SNAP_X_PROPERTY = '--gd-card-snap-x';

/**
 * Sizes a box of cards: whenever the box resizes or its cards change, works out the row height at which the cards fit
 * (fitCards) and sets it on the box as `--gd-card-height`, with `--gd-card-offset` (the space above the rows when
 * centred, as the legacy groups placed them) and, with `rows`, on each card `--gd-card-snap` and `--gd-card-line`. On a resize this happens at once, in the observer's callback, so the
 * browser doesn't paint the box at a size its cards weren't fitted to, unless the fit resizes the box itself (see
 * applyBeforePaint). The theme decides the rest, through custom properties
 * on the box: `--gd-card-max-height` (largest row height, default 200px), `--gd-card-gap` (space between cards, default
 * 5px), `--gd-card-fit` (`contain`, the default; `rows`, the classic layout; or `none` for always the largest and
 * scrolling) and `--gd-card-label` (with `contain`: room for a line of text under each row, default 0). Read again when the theme changes. `gdFitCardsScale` scales the largest row height (default 1).
 *
 * Usage: `<div class="gd-collection__cards" [gdFitCards]="cards">` with one FitCard per card in the box (whether it
 * is landscape, and the copies drawn behind it).
 */
@Directive({ selector: '[gdFitCards]' })
export class FitCardsDirective {
  /** One entry per card (or stack of copies) in the box. */
  readonly gdFitCards = input.required<readonly FitCard[]>();
  /** Scales the theme's largest row height (`--gd-card-max-height`): a card size the player chose. */
  readonly gdFitCardsScale = input(1);
  /**
   * The box itself may start on a fraction of a pixel (a share of the window): with `rows`, each card then goes on a
   * whole pixel of the page, rounded down, as the legacy groups placed them. The value is anything that changes when
   * the box may have moved without changing its size (it is measured again then); null leaves the cards where the
   * box puts them.
   */
  readonly gdFitCardsOnPagePixels = input<unknown>(null);
  /**
   * Some legacy groups were sized from an element's height in whole pixels (jQuery's height(), from offsetHeight): the
   * box's height plus this much was that element's, rounded. Null: the box's own height.
   */
  readonly gdFitCardsRoundedFrom = input<number | null>(null);

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly window = inject(DOCUMENT).defaultView;
  private readonly size = signal<{ width: number; height: number } | null>(null);
  private readonly theme = inject(ThemeService).theme;

  constructor() {
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      const ResizeObserverClass = this.window?.ResizeObserver;
      if (!ResizeObserverClass) {
        return;
      }
      const observer = new ResizeObserverClass((entries) => {
        const box = entries.at(-1)?.contentRect;
        if (box) {
          this.size.set({ width: box.width, height: box.height });
          untracked(() => this.applyBeforePaint());
        }
      });
      observer.observe(this.host);
      destroyRef.onDestroy(() => observer.disconnect());
    });
    // After rendering: the cards' own positions are set on the elements, which must be there
    afterRenderEffect({ write: () => this.apply() });
  }

  /**
   * The fit applied within the observer's callback, which the browser runs after layout and just before it paints:
   * the next render comes a frame later, so a box just made would be painted once with its cards unfitted (at their
   * own size), and a box the layout resized once with its old fit. Where the fit resizes the box itself (a box as
   * high as its cards, a scrollbar coming or going), what was there is put back and the next render applies it:
   * resizing an observed box from its own observation leaves the browser a notification it cannot deliver
   * ("ResizeObserver loop completed with undelivered notifications").
   */
  private applyBeforePaint(): void {
    const before = this.boxSize();
    const host = [CARD_HEIGHT_PROPERTY, CARD_OFFSET_PROPERTY, CARD_SNAP_X_PROPERTY].map(
      (name) => [name, this.host.style.getPropertyValue(name)] as const,
    );
    const children = Array.from(this.host.children, (child) =>
      CHILD_PROPERTIES.map((name) => (child as HTMLElement).style.getPropertyValue(name)),
    );
    this.apply();
    if (this.boxSize() === before) {
      return;
    }
    host.forEach(([name, value]) => setStyle(this.host, name, value));
    Array.from(this.host.children).forEach((child, i) =>
      CHILD_PROPERTIES.forEach((name, j) => setStyle(child as HTMLElement, name, children[i]?.[j] ?? '')),
    );
  }

  /** The box's size as its observer sees it: its border box, and its inside without a scrollbar. */
  private boxSize(): string {
    const box = this.host.getBoundingClientRect();
    return `${box.width} ${box.height} ${this.host.clientWidth} ${this.host.clientHeight}`;
  }

  private apply(): void {
    const size = this.size();
    const cards = this.gdFitCards();
    const scale = this.gdFitCardsScale();
    // Another theme may set other sizes
    this.theme();
    if (!size || !this.window) {
      return;
    }
    const style = this.window.getComputedStyle(this.host);
    const gap = parsePx(style.getPropertyValue('--gd-card-gap'), 5);
    const fit = parseFit(style.getPropertyValue('--gd-card-fit'));
    const around = this.gdFitCardsRoundedFrom();
    const boxHeight = around === null ? size.height : Math.round(size.height + around) - around;
    const { height, offset } = fitCards({
      width: size.width,
      height: boxHeight,
      cards,
      gap,
      maxHeight: parsePx(style.getPropertyValue('--gd-card-max-height'), 200) * scale,
      fit,
      label: parsePx(style.getPropertyValue('--gd-card-label'), 0),
    });
    setStyle(this.host, CARD_HEIGHT_PROPERTY, `${height}px`);
    setStyle(this.host, CARD_OFFSET_PROPERTY, `${offset}px`);
    let origin = 0;
    if (fit === 'rows' && this.gdFitCardsOnPagePixels() !== null) {
      const box = this.host.getBoundingClientRect();
      origin = box.top + this.host.clientTop + parsePx(style.paddingTop, 0) + offset;
      origin -= Math.floor(origin);
      const left = box.left + this.host.clientLeft + parsePx(style.paddingLeft, 0);
      setStyle(this.host, CARD_SNAP_X_PROPERTY, `${Math.floor(left) - left}px`);
    } else {
      setStyle(this.host, CARD_SNAP_X_PROPERTY, '');
    }
    const snaps = fit === 'rows' ? rowSnaps(cards, height, size.width, gap, origin) : [];
    const lines = fit === 'rows' ? rowLayout(cards, height, size.width, gap).map(({ row }) => row) : [];
    Array.from(this.host.children).forEach((child, i) => {
      setStyle(child as HTMLElement, CARD_SNAP_PROPERTY, `${snaps[i] ?? 0}px`);
      setStyle(child as HTMLElement, CARD_LINE_PROPERTY, fit === 'rows' ? String(lines[i] ?? 0) : '');
    });
  }
}

/**
 * Sets a custom property on an element (removes it for ''), only where it changes: a fit applied again with the same
 * values (the next render after a resize fitted in the observer's callback) then changes nothing.
 */
function setStyle(element: HTMLElement, name: string, value: string): void {
  if (element.style.getPropertyValue(name) === value) {
    return;
  }
  if (value === '') {
    element.style.removeProperty(name);
  } else {
    element.style.setProperty(name, value);
  }
}
