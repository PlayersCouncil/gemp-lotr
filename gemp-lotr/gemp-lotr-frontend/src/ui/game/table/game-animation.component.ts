import { DOCUMENT } from '@angular/common';
import {
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  untracked,
  viewChild,
  ViewEncapsulation,
} from '@angular/core';
import { CardHover } from '../../../core/cards/card-hover.service';
import { CardView } from '../../../core/cards/card-view';
import { CardViews } from '../../../core/cards/card-views.service';
import { GameAnimation } from '../../../core/game/session/event-pacing';
import { GameSession } from '../../../core/game/session/game-session.service';
import { GameCardRef } from '../../../core/game/table/game-card-views';
import { CompactLayout } from '../../../core/platform/compact-layout.service';
import { pageRight } from '../../shared/page-room';

export interface Box {
  left: number;
  top: number;
  width: number;
  height: number;
}

/**
 * Where the picture of a card affecting another starts (gameAnimations.js cardAffectsCard): over the card affected, in
 * its own shape. Of the other orientation (a site over a companion, a character over a site of the adventure path), it
 * is that card's box turned a quarter about its middle: as wide as the card is high, and as high as it is wide. The
 * card's orientation is read from its box as drawn, so a card lying on its side (stacked) counts as landscape.
 */
export function affectingBox(target: Box, horizontal: boolean): Box {
  if (target.width > target.height === horizontal) return target;
  return {
    left: target.left + (target.width - target.height) / 2,
    top: target.top + (target.height - target.width) / 2,
    width: target.height,
    height: target.width,
  };
}

/** A card drawn only for an animation (a played event, a card affecting others), where it starts. */
interface Shown {
  image: string;
  from: Box;
}

const CARD_SCALE = 350 / 490;

/**
 * Plays the animation of the event that holds the page (gameAnimations.js), for as long as the session holds it:
 * a card put into play comes from the middle of the table to its place, removed cards fade, flipped cards turn over,
 * an activated card's frame flashes, a played event is shown in the middle of the table, a card affecting others
 * spreads out from each of them. Not scoped: it also styles the cards it moves (rules start at `gemp-game`). The cards
 * it puts into play, fades and turns over aren't zoomed while it plays (CardHover.animating).
 *
 * In the phone layout (CompactLayout) a card put into play isn't moved itself: its row is a scroller that would clip
 * it. Its picture is shown over everything instead, as big as the screen lets it be, and fades; the card then pulses in
 * its row, scrolled sideways into view (the owner, 2026-11-16). Played events are sized to fit the screen too.
 *
 * DOM contract: `gd-game-animation` holding `.gd-game-animation__card` (a `div` holding `img.gd-game-animation__image`,
 * framed as a card) for each card drawn only for the animation; a card flashing has `data-activated` (with `--gd-animation-duration`), a card arriving in the phone
 * layout `data-arrived`.
 */
@Component({
  selector: 'gd-game-animation',
  styleUrl: './game-animation.component.css',
  encapsulation: ViewEncapsulation.None,
  host: { style: 'display: contents' },
  template: `
    <div #layer class="gd-game-animation" [attr.data-empty]="shown().length === 0 ? '' : null">
      @for (card of shown(); track $index) {
        <div class="gd-game-animation__card">
          <img class="gd-game-animation__image" [src]="card.image" alt="" draggable="false" />
        </div>
      }
    </div>
  `,
})
export class GameAnimationComponent {
  private readonly session = inject(GameSession);
  private readonly views = inject(CardViews);
  private readonly document = inject(DOCUMENT);
  private readonly layer = viewChild.required<ElementRef<HTMLElement>>('layer');
  /** The phone layout: cards put into play are shown over everything rather than moved in their row. */
  private readonly phone = inject(CompactLayout).gameActive;

  /** The cards the current animation draws by itself. */
  protected readonly shown = computed<Shown[]>(() => {
    const current = this.session.animation();
    const animation = current?.animation;
    if (animation?.kind === 'event') {
      const image = this.image(animation.blueprintId);
      return [{ image, from: { left: 0, top: 0, width: 0, height: 0 } }];
    }
    if (animation?.kind === 'put' && this.phone()) {
      const card = this.session.model().cards[animation.cardId];
      return card ? [{ image: this.image(card.blueprintId), from: { left: 0, top: 0, width: 0, height: 0 } }] : [];
    }
    if (animation?.kind === 'affect') {
      const card = this.views.create({ ref: null, blueprintId: animation.blueprintId, zone: 'ANIMATION' });
      return animation.cardIds.flatMap((id) => {
        const target = this.cardElement(id);
        return target ? [{ image: card.imageUrl, from: affectingBox(this.box(target), card.horizontal) }] : [];
      });
    }
    return [];
  });

  /** Timers still to run (an activated card's flash, a card arriving): cleared when the page closes. */
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();

  /** The cards of the page the current animation moves, fades or turns over. */
  private readonly moved = computed<ReadonlySet<string>>(() => {
    const animation = this.session.animation()?.animation;
    switch (animation?.kind) {
      case 'put':
        return new Set([animation.cardId]);
      case 'remove':
      case 'flip':
        return new Set(animation.cardIds);
      default:
        return new Set();
    }
  });

  constructor() {
    const hover = inject(CardHover);
    inject(DestroyRef).onDestroy(() => {
      for (const timer of this.timers) clearTimeout(timer);
      this.timers.clear();
      this.unturn(undefined);
      hover.animating.set(() => false);
    });
    effect(() => {
      const moved = this.moved();
      hover.animating.set((card: CardView) => {
        const cardId = (card.ref as Partial<GameCardRef> | null)?.cardId;
        return cardId !== undefined && moved.has(cardId);
      });
    });
    effect(() => {
      const current = this.session.animation();
      // After the event's change is drawn (a card put into play is in its place)
      untracked(() => {
        const window = this.document.defaultView;
        // jsdom has no animations: the page is only held
        if (!window || typeof window.Element.prototype.animate !== 'function') return;
        window.requestAnimationFrame(() => {
          const now = this.session.animation();
          // Over already (a very short one): nothing to play
          if (current && now === current) this.play(current.animation, current.duration);
          this.unturn(now?.animation);
        });
      });
    });
  }

  /**
   * A card's first half of a turn, held narrow until its second half starts: the card's new face is drawn between the
   * two, and shows at full width for a frame unless the card is kept narrow (as legacy's width animation left it).
   */
  private readonly turning = new Map<string, { half: Animation; card: HTMLElement }>();

  /** Lets the cards turned half over open again, but those the animation now playing turns. */
  private unturn(now: GameAnimation | undefined): void {
    for (const [id, { half }] of this.turning) {
      if (now?.kind === 'flip' && now.cardIds.includes(id)) continue;
      half.cancel();
      this.turning.delete(id);
    }
  }

  private play(animation: GameAnimation, duration: number): void {
    switch (animation.kind) {
      case 'put': {
        const card = this.cardElement(animation.cardId);
        if (this.phone()) this.showPlayed(card, duration);
        else if (card) this.flyIn(card, duration);
        break;
      }
      case 'remove':
        for (const id of animation.cardIds) {
          this.cardElement(id)?.animate([{ opacity: 1 }, { opacity: 0 }], {
            duration,
            easing: 'cubic-bezier(0.165, 0.84, 0.44, 1)',
            fill: 'forwards',
          });
        }
        break;
      case 'flip':
        for (const id of animation.cardIds) {
          // Narrowing to its left edge and back, eased as jQuery's swing (gameAnimations.js animated the card's
          // width). Added to the card's own transform, so a card lying on its side (stacked) narrows on its side
          const at = (scale: number) => ({ transform: `translateX(-50%) scaleX(${scale}) translateX(50%)` });
          // (a card held narrow has no width: it isn't found as drawn)
          const held = this.turning.get(id);
          const card = (held?.card.isConnected ? held.card : null) ?? this.cardElement(id);
          const half = card?.animate(animation.phase === 'out' ? [at(1), at(0)] : [at(0), at(1)], {
            duration,
            easing: 'cubic-bezier(0.37, 0, 0.63, 1)',
            composite: 'add',
            fill: animation.phase === 'out' ? 'forwards' : 'none',
          });
          // The first half stays narrow until the second starts (unturn lets it go if none comes)
          held?.half.cancel();
          this.turning.delete(id);
          if (animation.phase === 'out' && card && half) this.turning.set(id, { half, card });
        }
        break;
      case 'activate': {
        const card = this.cardElement(animation.cardId);
        if (card) {
          card.style.setProperty('--gd-animation-duration', `${duration}ms`);
          card.setAttribute('data-activated', '');
          this.later(() => card.removeAttribute('data-activated'), duration);
        }
        break;
      }
      case 'event':
        this.showEvent(duration);
        break;
      case 'affect':
        this.spread(duration);
        break;
      case 'decision':
        break;
    }
  }

  /**
   * From the middle of the table at half size, to full size; a while there; then to its place. The flight moves and
   * sizes the card's untransformed box, as gameAnimations.js moved and sized the card's div, and keeps the card's own
   * transform after it: a stacked card flies in lying on its side, as it will lie, and lands exactly in its place.
   */
  private flyIn(card: HTMLElement, duration: number): void {
    const style = this.document.defaultView?.getComputedStyle(card);
    const own = style?.transform && style.transform !== 'none' ? style.transform : null;
    const to = own ? this.untransformedBox(card) : this.box(card);
    const [ox = to.width / 2, oy = to.height / 2] = (style?.transformOrigin ?? '')
      .split(' ')
      .map(parseFloat)
      .filter((value) => !Number.isNaN(value));
    // The card's own transform, about its own origin (the flight's origin is the top left corner)
    const lying = own ? ` translate(${ox}px, ${oy}px) ${own} translate(${-ox}px, ${-oy}px)` : '';
    const { width, height } = this.table();
    const cardHeight = height / 2;
    const cardWidth = (cardHeight * to.width) / to.height;
    const half: Box = {
      left: width / 2 - cardWidth / 4,
      top: (height * 3) / 8,
      width: cardWidth / 2,
      height: cardHeight / 2,
    };
    const full: Box = { left: width / 2 - cardWidth / 2, top: height / 4, width: cardWidth, height: cardHeight };
    const at = (box: Box | null, opacity: number, offset: number): Keyframe => ({
      transform: box || own ? this.transform(to, box ?? to) + lying : 'none',
      transformOrigin: 'top left',
      opacity,
      zIndex: 100,
      offset,
    });
    card.animate([at(half, 0, 0), at(full, 1, 1 / 8), at(full, 1, 6 / 8), at(null, 1, 1)], { duration });
  }

  /**
   * The phone layout: a card put into play, its picture over everything in the middle, whole (at most 60% of the
   * screen's height and 80% of its width), growing in and fading out; then the card itself pulses in its row, which
   * scrolls sideways to show it (its row stays where the player scrolled the table).
   */
  private showPlayed(card: HTMLElement | null, duration: number): void {
    const image = this.layer().nativeElement.querySelector<HTMLElement>('.gd-game-animation__card');
    if (image) {
      const ratio = card ? card.offsetWidth / card.offsetHeight : CARD_SCALE;
      const full = this.fitted(ratio);
      this.place(image, full);
      image.animate(
        [
          { transform: this.transform(full, this.halved(full)), opacity: 0, offset: 0 },
          { transform: 'none', opacity: 1, offset: 1 / 8 },
          { transform: 'none', opacity: 1, offset: 5 / 8 },
          { transform: 'none', opacity: 0, offset: 6 / 8 },
          { transform: 'none', opacity: 0, offset: 1 },
        ],
        { duration, fill: 'forwards' },
      );
    }
    if (!card) return;
    this.later(
      () => {
        const row = card.closest<HTMLElement>('.gd-phone-cards__scroll');
        if (
          row &&
          (card.offsetLeft < row.scrollLeft || card.offsetLeft + card.offsetWidth > row.scrollLeft + row.clientWidth)
        ) {
          row.scrollTo({ left: Math.max(0, card.offsetLeft - 12), behavior: 'smooth' });
        }
        card.style.setProperty('--gd-animation-duration', `${duration / 4}ms`);
        card.setAttribute('data-arrived', '');
        this.later(() => card.removeAttribute('data-arrived'), duration / 4);
      },
      (duration * 6) / 8,
    );
  }

  /** The biggest box of this width-to-height ratio that fits the phone's screen, in its middle. */
  private fitted(ratio: number): Box {
    const { width, height } = this.table();
    const cardHeight = Math.min(height * 0.6, (width * 0.8) / ratio);
    const cardWidth = cardHeight * ratio;
    return { left: (width - cardWidth) / 2, top: (height - cardHeight) / 2, width: cardWidth, height: cardHeight };
  }

  private halved(full: Box): Box {
    return {
      left: full.left + full.width / 4,
      top: full.top + full.height / 4,
      width: full.width / 2,
      height: full.height / 2,
    };
  }

  /** The played event, half the table high in its middle: growing in, shown a while, fading out (easeOutQuart). */
  private showEvent(duration: number): void {
    const image = this.layer().nativeElement.querySelector<HTMLElement>('.gd-game-animation__card');
    if (!image) return;
    const { width, height } = this.table();
    const cardHeight = height / 2;
    const cardWidth = cardHeight * CARD_SCALE;
    // In the phone layout, as big as fits the screen
    const full: Box = this.phone()
      ? this.fitted(CARD_SCALE)
      : { left: width / 2 - cardWidth / 2, top: height / 4, width: cardWidth, height: cardHeight };
    const half: Box = this.phone()
      ? this.halved(full)
      : {
          left: width / 2 - cardWidth / 4,
          top: (height * 3) / 8,
          width: cardWidth / 2,
          height: cardHeight / 2,
        };
    this.place(image, full);
    image.animate(
      [
        { transform: this.transform(full, half), opacity: 0, offset: 0 },
        { transform: 'none', opacity: 1, offset: 1 / 8 },
        { transform: 'none', opacity: 1, offset: 6 / 8, easing: 'cubic-bezier(0.165, 0.84, 0.44, 1)' },
        { transform: 'none', opacity: 0, offset: 1 },
      ],
      { duration, fill: 'forwards' },
    );
  }

  /** Over each affected card (affectingBox), growing to twice its size around its middle while fading out. */
  private spread(duration: number): void {
    const images = this.layer().nativeElement.querySelectorAll<HTMLElement>('.gd-game-animation__card');
    this.shown().forEach((shown, i) => {
      const image = images[i];
      if (!image) return;
      const from = shown.from;
      this.place(image, from);
      const to: Box = {
        left: from.left - from.width / 2,
        top: from.top - from.height / 2,
        width: from.width * 2,
        height: from.height * 2,
      };
      image.animate(
        [
          { transform: 'none', opacity: 1 },
          { transform: this.transform(from, to), opacity: 0 },
        ],
        { duration, easing: 'cubic-bezier(0.895, 0.03, 0.685, 0.22)', fill: 'forwards' },
      );
    });
  }

  private place(element: HTMLElement, box: Box): void {
    element.style.setProperty('--gd-animation-left', `${box.left}px`);
    element.style.setProperty('--gd-animation-top', `${box.top}px`);
    element.style.setProperty('--gd-animation-width', `${box.width}px`);
    element.style.setProperty('--gd-animation-height', `${box.height}px`);
  }

  /** Runs `job` after `ms`, unless the page closes first. */
  private later(job: () => void, ms: number): void {
    const timer = setTimeout(() => {
      this.timers.delete(timer);
      job();
    }, ms);
    this.timers.add(timer);
  }

  /** The transform that draws an element placed at `from` at `to` (from its top left corner). */
  private transform(from: Box, to: Box): string {
    const dx = to.left - from.left;
    const dy = to.top - from.top;
    return `translate(${dx}px, ${dy}px) scale(${to.width / from.width}, ${to.height / from.height})`;
  }

  private table(): { width: number; height: number } {
    const window = this.document.defaultView;
    // (what the page leaves of the window, beside a docked panel: see page-room.ts)
    return { width: (window?.innerWidth ?? 0) - pageRight(this.document), height: window?.innerHeight ?? 0 };
  }

  /** Where an element with a transform of its own would be without it. */
  private untransformedBox(element: HTMLElement): Box {
    const inline = element.style.transform;
    element.style.transform = 'none';
    const box = this.box(element);
    element.style.transform = inline;
    return box;
  }

  private box(element: Element): Box {
    const rect = element.getBoundingClientRect();
    return { left: rect.left, top: rect.top, width: rect.width, height: rect.height };
  }

  private cardElement(cardId: string): HTMLElement | null {
    const all = this.document.querySelectorAll<HTMLElement>(`gemp-game [data-card-id="${CSS.escape(cardId)}"]`);
    return (
      Array.from(all)
        .filter((element) => element.getBoundingClientRect().width > 0)
        .at(-1) ?? null
    );
  }

  private image(blueprintId: string): string {
    return this.views.create({ ref: null, blueprintId, zone: 'ANIMATION' }).imageUrl;
  }
}
