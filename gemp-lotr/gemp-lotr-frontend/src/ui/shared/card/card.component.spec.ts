import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CardActions } from '../../../core/cards/card-actions';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { CardView } from '../../../core/cards/card-view';
import { CardHover } from '../../../core/cards/card-hover.service';
import { CardPictures } from '../../../core/cards/card-pictures.service';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { CardComponent, DRAG_UP_FOR_INFO, LONG_PRESS_MS } from './card.component';
import { CardGestures, CardGesturePlace } from './card-gestures';
import { instanceOf } from '../../../testing/matchers';
import type { Mock, MockInstance } from 'vitest';

const CARD: CardView = {
  blueprintId: '1_2',
  zone: 'COLLECTION',
  ref: { pageOwn: 'whatever the page put here' },
  role: 'card',
  imageUrl: 'https://cdn.test/wiki/1X/EN/01/LOTR-EN01S002.0_card.jpg',
  horizontal: false,
  errata: false,
  foilImage: null,
  border: true,
  count: 3,
  overlayImage: null,
};

@Component({
  imports: [CardComponent],
  template: `<button [gdCard]="card()"></button>`,
})
class Host {
  readonly card = signal<CardView>(CARD);
}

/** jsdom has no PointerEvent: a MouseEvent with the pointer fields. */
function pointer(type: string, init: { x?: number; y?: number; pointerType?: string; button?: number } = {}): Event {
  const event = new MouseEvent(type, {
    bubbles: true,
    clientX: init.x ?? 0,
    clientY: init.y ?? 0,
    button: init.button ?? 0,
  });
  Object.assign(event, { pointerType: init.pointerType ?? 'mouse', pointerId: 1 });
  return event;
}

/** The page's say in the gesture for its own menu, while a test gives one (CardGestures). */
let hook: ((card: CardView, place: CardGesturePlace) => boolean) | null = null;

describe('CardComponent', () => {
  let actions: {
    activate: Mock<CardActions['activate']>;
    showInfo: MockInstance<CardInfoService['show']>;
    showDraggedInfo: MockInstance<CardInfoService['showDragged']>;
  };

  beforeEach(() => {
    const activate = vi.fn<CardActions['activate']>();
    TestBed.configureTestingModule({
      providers: [
        ...provideTestCardInteractions(),
        { provide: CardActions, useValue: { activate } },
        {
          provide: CardGestures,
          useValue: { menu: (card: CardView, place: CardGesturePlace) => hook?.(card, place) ?? false },
        },
      ],
    });
    const info = TestBed.inject(CardInfoService);
    actions = { activate, showInfo: vi.spyOn(info, 'show'), showDraggedInfo: vi.spyOn(info, 'showDragged') };
  });

  afterEach(() => {
    vi.useRealTimers();
    hook = null;
  });

  async function render(card: Partial<CardView> = {}) {
    const fixture = TestBed.createComponent(Host);
    fixture.componentInstance.card.set({ ...CARD, ...card });
    await fixture.whenStable();
    const el = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button')!;
    return { fixture, el };
  }

  describe('DOM contract', () => {
    it('is a native button with the card image, its role, orientation and count', async () => {
      const { el } = await render();
      expect(el.type).toBe('button');
      expect(el.className).toBe('gd-card');
      expect(el.dataset['role']).toBe('card');
      expect(el.dataset['orientation']).toBe('vertical');
      expect(el.querySelector<HTMLImageElement>('img.gd-card__image')!.src).toBe(CARD.imageUrl);
      expect(el.querySelector('.gd-card__count')!.textContent).toBe('3');
      expect(el.getAttribute('aria-label')).toBe('1_2 (3)');
      for (const attribute of ['data-errata', 'data-foil', 'data-borderless', 'data-tap-once']) {
        expect(el.hasAttribute(attribute), attribute).toBe(false);
      }
      expect(el.querySelector('.gd-card__errata, .gd-card__foil, .gd-card__overlay')).toBeNull();
      // No inline styles: its stylesheet draws it
      expect(el.getAttribute('style')).toBeNull();
    });

    it('draws a card that has no picture as a "no image" card with its name and blueprint ID', async () => {
      const { el } = await render({ blueprintId: '9_99*', imageUrl: '', name: 'Nameless Thing, Of the Deep' });
      expect(el.querySelector('img.gd-card__image')).toBeNull();
      const face = el.querySelector('gd-no-image-card.gd-card__image')!;
      expect(face.querySelector('.gd-no-image-card__label')!.textContent).toBe('No image');
      expect(face.querySelector('.gd-no-image-card__name')!.textContent).toBe('Nameless Thing, Of the Deep');
      expect(face.querySelector('.gd-no-image-card__id')!.textContent).toBe('9_99*');
    });

    it('draws a card whose picture does not load the same way, wherever that picture is shown', async () => {
      const { fixture, el } = await render({ name: 'The One Ring, The Ruling Ring' });
      el.querySelector('img.gd-card__image')!.dispatchEvent(new Event('error'));
      await fixture.whenStable();
      expect(el.querySelector('img.gd-card__image')).toBeNull();
      expect(el.querySelector('gd-no-image-card .gd-no-image-card__id')!.textContent).toBe('1_2');
      // Another card with the same picture doesn't ask for it again
      const again = await render();
      expect(again.el.querySelector('img.gd-card__image')).toBeNull();
      expect(again.el.querySelector('.gd-no-image-card__name')).toBeNull();
      expect(TestBed.inject(CardPictures).missing(CARD.imageUrl)).toBe(true);
    });

    it('shows the layers that apply', async () => {
      const { el } = await render({
        role: 'pack',
        horizontal: true,
        errata: true,
        foilImage: '/gemp-lotr/images/holo.jpg',
        border: false,
        count: null,
        overlayImage: 'https://example.com/modifier.jpg',
      });
      expect(el.dataset['role']).toBe('pack');
      expect(el.dataset['orientation']).toBe('horizontal');
      expect(el.hasAttribute('data-errata')).toBe(true);
      expect(el.hasAttribute('data-foil')).toBe(true);
      expect(el.hasAttribute('data-borderless')).toBe(true);
      // A double tap opens one pack (SecondTapGuard)
      expect(el.hasAttribute('data-tap-once')).toBe(true);
      expect(el.querySelector('.gd-card__errata')).not.toBeNull();
      expect(el.querySelector<HTMLImageElement>('.gd-card__foil')!.src).toContain('holo.jpg');
      expect(el.querySelector<HTMLImageElement>('.gd-card__overlay')!.src).toBe('https://example.com/modifier.jpg');
      // The modifier's strip lies under the errata marker and the foil layer, as game.html appended them
      expect(
        Array.from(el.children)
          .map((child) => child.className)
          .filter((name) => name.startsWith('gd-card__')),
      ).toEqual(['gd-card__image', 'gd-card__overlay', 'gd-card__errata', 'gd-card__foil']);
      expect(el.querySelector('.gd-card__count')).toBeNull();
      expect(el.getAttribute('aria-label')).toBe('1_2');
    });
  });

  describe('gestures', () => {
    it('click (or Enter/Space, which click a button) activates the card', async () => {
      const { el } = await render();
      el.click();
      expect(actions.activate).toHaveBeenCalledWith(CARD.ref, instanceOf(MouseEvent));
      expect(actions.showInfo).not.toHaveBeenCalled();
    });

    it('shift-click shows the details', async () => {
      const { el } = await render();
      el.dispatchEvent(new MouseEvent('click', { bubbles: true, shiftKey: true }));
      expect(actions.showInfo).toHaveBeenCalledWith(CARD);
      expect(actions.activate).not.toHaveBeenCalled();
    });

    it('right-click (or the context-menu key) shows the details, without the browser menu', async () => {
      const { el } = await render();
      const event = new MouseEvent('contextmenu', { bubbles: true, cancelable: true });
      el.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
      expect(actions.showInfo).toHaveBeenCalledWith(CARD);
    });

    it('a long press on a touch screen shows the details, and the click that ends it does nothing else', async () => {
      const { el } = await render();
      vi.useFakeTimers();
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 50 }));
      vi.advanceTimersByTime(LONG_PRESS_MS - 1);
      expect(actions.showDraggedInfo).not.toHaveBeenCalled();
      vi.advanceTimersByTime(1);
      // As a gesture: the release mustn't close it, wherever it lands (the dialog may now be over the card)
      expect(actions.showDraggedInfo).toHaveBeenCalledWith(CARD);
      el.dispatchEvent(pointer('pointerup', { pointerType: 'touch', x: 50, y: 50 }));
      const contextMenu = new MouseEvent('contextmenu', { bubbles: true, cancelable: true });
      el.dispatchEvent(contextMenu);
      el.click();
      expect(actions.showDraggedInfo).toHaveBeenCalledTimes(1);
      expect(actions.showInfo).not.toHaveBeenCalled();
      expect(actions.activate).not.toHaveBeenCalled();
      // The next tap is a normal one again
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch' }));
      el.dispatchEvent(pointer('pointerup', { pointerType: 'touch' }));
      el.click();
      expect(actions.activate).toHaveBeenCalledTimes(1);
    });

    it('a touch that moves (a scroll) or ends early is no long press', async () => {
      const { el } = await render();
      vi.useFakeTimers();
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 50 }));
      el.dispatchEvent(pointer('pointermove', { pointerType: 'touch', x: 50, y: 70 }));
      vi.advanceTimersByTime(LONG_PRESS_MS * 2);
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 50 }));
      el.dispatchEvent(pointer('pointerup', { pointerType: 'touch', x: 50, y: 50 }));
      vi.advanceTimersByTime(LONG_PRESS_MS * 2);
      expect(actions.showInfo).not.toHaveBeenCalled();
    });

    it('dragging a card upwards with the mouse shows the details (the legacy gesture)', async () => {
      const { el } = await render();
      el.dispatchEvent(pointer('pointerdown', { x: 50, y: 100 }));
      el.dispatchEvent(pointer('pointerup', { x: 50, y: 100 - DRAG_UP_FOR_INFO + 1 }));
      el.click();
      expect(actions.showInfo).not.toHaveBeenCalled();
      expect(actions.activate).toHaveBeenCalledTimes(1);

      el.dispatchEvent(pointer('pointerdown', { x: 50, y: 100 }));
      el.dispatchEvent(pointer('pointerup', { x: 50, y: 100 - DRAG_UP_FOR_INFO }));
      expect(actions.showDraggedInfo).toHaveBeenCalledWith(CARD);
      el.click();
      expect(actions.showInfo).not.toHaveBeenCalled();
      expect(actions.activate).toHaveBeenCalledTimes(1);
    });

    it('a press with the main button leaves the keyboard focus where it was', async () => {
      const { el } = await render();
      const other = document.body.appendChild(document.createElement('button'));
      other.focus();
      const press = new MouseEvent('mousedown', { bubbles: true, cancelable: true, button: 0 });
      el.dispatchEvent(press);
      expect(press.defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(other);
      other.remove();
    });

    it('a press with another button takes the keyboard focus away, without taking it', async () => {
      const { el } = await render();
      const other = document.body.appendChild(document.createElement('button'));
      other.focus();
      el.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true, button: 2 }));
      expect(document.activeElement).toBe(document.body);
      other.remove();
    });

    it('cannot be dragged as an image', async () => {
      const { el } = await render();
      const event = new Event('dragstart', { bubbles: true, cancelable: true });
      el.querySelector('img')!.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
    });
  });

  describe("a page's own menu (CardGestures)", () => {
    let taken: { card: CardView; place: CardGesturePlace }[];
    let takes: boolean;

    beforeEach(() => {
      taken = [];
      takes = true;
      hook = (card, place) => {
        taken.push({ card, place });
        return takes;
      };
    });

    it('takes a right-click, with the card and the pointer, instead of the details', async () => {
      const { el } = await render();
      el.dispatchEvent(pointer('pointerdown', { button: 2, x: 30, y: 40 }));
      const event = new MouseEvent('contextmenu', {
        bubbles: true,
        cancelable: true,
        button: 2,
        clientX: 30,
        clientY: 40,
      });
      el.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
      expect(taken).toEqual([{ card: CARD, place: { element: el, point: { x: 30, y: 40 } } }]);
      expect(actions.showInfo).not.toHaveBeenCalled();
      // Shift-click is always the details
      el.dispatchEvent(new MouseEvent('click', { bubbles: true, shiftKey: true }));
      expect(actions.showInfo).toHaveBeenCalledWith(CARD);
    });

    it('takes the context-menu key with no pointer, and a long press where it was pressed', async () => {
      const { el } = await render();
      el.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }));
      expect(taken[0]?.place.point).toBeNull();
      vi.useFakeTimers();
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 60 }));
      vi.advanceTimersByTime(LONG_PRESS_MS);
      expect(taken[1]?.place.point).toEqual({ x: 50, y: 60 });
      expect(actions.showDraggedInfo).not.toHaveBeenCalled();
    });

    it('takes the context-menu key with no pointer after a press the browser took away (a scroll)', async () => {
      const { el } = await render();
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 60 }));
      el.dispatchEvent(pointer('pointercancel', { pointerType: 'touch', x: 50, y: 90 }));
      el.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }));
      expect(taken).toEqual([{ card: CARD, place: { element: el, point: null } }]);
    });

    it('shows the details as always when the page does not take the gesture', async () => {
      takes = false;
      const { el } = await render();
      el.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }));
      expect(actions.showInfo).toHaveBeenCalledWith(CARD);
      vi.useFakeTimers();
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'touch', x: 50, y: 60 }));
      vi.advanceTimersByTime(LONG_PRESS_MS);
      expect(actions.showDraggedInfo).toHaveBeenCalledWith(CARD);
    });
  });

  describe('hover (for the hover zoom)', () => {
    it('reports the mouse coming onto it, with where it is, leaving it and pressing on it', async () => {
      const { fixture, el } = await render();
      const hover = TestBed.inject(CardHover);
      vi.spyOn(el, 'getBoundingClientRect').mockReturnValue({
        left: 1,
        top: 2,
        right: 3,
        bottom: 4,
      } as DOMRect);
      el.dispatchEvent(pointer('pointerenter'));
      expect(hover.hovered()?.card).toEqual(CARD);
      expect(hover.hovered()?.measure()).toEqual({ left: 1, top: 2, right: 3, bottom: 4 });
      const presses = hover.presses();
      el.dispatchEvent(pointer('pointerdown'));
      expect(hover.presses()).toBe(presses + 1);
      el.dispatchEvent(pointer('pointerleave'));
      expect(hover.hovered()).toBeNull();

      // A card taken away while hovered (e.g. clicked out of the deck) is no longer hovered
      el.dispatchEvent(pointer('pointerenter'));
      fixture.destroy();
      expect(hover.hovered()).toBeNull();
    });

    it('rounds the edges it reports for a card the theme puts on whole pixels', async () => {
      const box = { left: 1, top: 2.4, right: 3, bottom: 4.6 } as DOMRect;
      const hover = TestBed.inject(CardHover);

      const plain = (await render()).el;
      vi.spyOn(plain, 'getBoundingClientRect').mockReturnValue(box);
      plain.dispatchEvent(pointer('pointerenter'));
      expect(hover.hovered()?.measure()).toEqual({ left: 1, top: 2.4, right: 3, bottom: 4.6 });

      const rounded = (await render({ wholePixels: true })).el;
      vi.spyOn(rounded, 'getBoundingClientRect').mockReturnValue(box);
      rounded.dispatchEvent(pointer('pointerenter'));
      expect(hover.hovered()?.measure()).toEqual({ left: 1, top: 2, right: 3, bottom: 5 });
    });

    it('ignores touch and pen, which do not hover', async () => {
      const { el } = await render();
      const hover = TestBed.inject(CardHover);
      el.dispatchEvent(pointer('pointerenter', { pointerType: 'touch' }));
      el.dispatchEvent(pointer('pointerdown', { pointerType: 'pen' }));
      expect(hover.hovered()).toBeNull();
      expect(hover.presses()).toBe(0);
      vi.useFakeTimers();
    });
  });
});
