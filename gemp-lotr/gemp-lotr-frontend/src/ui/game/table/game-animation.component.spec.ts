import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { CardHover } from '../../../core/cards/card-hover.service';
import { CardView } from '../../../core/cards/card-view';
import { CardViews } from '../../../core/cards/card-views.service';
import { GameAnimation } from '../../../core/game/session/event-pacing';
import { GameSession } from '../../../core/game/session/game-session.service';
import { affectingBox, GameAnimationComponent } from './game-animation.component';
import type { Mock } from 'vitest';

describe('GameAnimationComponent', () => {
  const animation = signal<{ animation: GameAnimation; duration: number } | null>(null);
  let animate: Mock<Element['animate']>;
  let page: HTMLElement;
  let saved: { animate: unknown; frame: typeof window.requestAnimationFrame };

  /** A card of the page, drawn `width` wide (jsdom draws nothing). */
  const card = (id: string, width = 50) => {
    const element = document.createElement('button');
    element.dataset['cardId'] = id;
    element.getBoundingClientRect = () => ({ left: 10, top: 20, width, height: 70 }) as DOMRect;
    page.append(element);
    return element;
  };

  beforeEach(() => {
    vi.useFakeTimers();
    animate = vi.fn<Element['animate']>(() => ({ cancel: vi.fn() }) as unknown as Animation);
    saved = { animate: (Element.prototype as { animate?: unknown }).animate, frame: window.requestAnimationFrame };
    (Element.prototype as { animate?: unknown }).animate = animate;
    window.requestAnimationFrame = (callback) => {
      callback(0);
      return 0;
    };
    page = document.createElement('gemp-game');
    document.body.append(page);
    animation.set(null);
    TestBed.configureTestingModule({
      providers: [{ provide: GameSession, useValue: { animation } }, CardViews, CardHover],
    });
  });

  afterEach(() => {
    (Element.prototype as { animate?: unknown }).animate = saved.animate;
    window.requestAnimationFrame = saved.frame;
    page.remove();
    vi.useRealTimers();
  });

  const play = (next: GameAnimation, duration = 100) => {
    animation.set({ animation: next, duration });
    TestBed.tick();
  };

  function render() {
    const fixture = TestBed.createComponent(GameAnimationComponent);
    page.append(fixture.nativeElement as HTMLElement);
    fixture.detectChanges();
    return fixture;
  }

  it('flies a card put into play in from the middle of the table, the last one drawn of its copies', () => {
    card('1', 0);
    const shown = card('1');
    render();
    play({ kind: 'put', cardId: '1' });
    expect(animate).toHaveBeenCalledTimes(1);
    expect(animate.mock.contexts[0]).toBe(shown);
    const [frames, options] = animate.mock.calls[0] as [Keyframe[], KeyframeAnimationOptions];
    expect(frames).toHaveLength(4);
    expect(frames[0]).toMatchObject({ opacity: 0, offset: 0, transformOrigin: 'top left' });
    expect(frames[3]).toMatchObject({ transform: 'none', offset: 1 });
    expect(options).toEqual({ duration: 100 });
    // A card not drawn: nothing to move
    play({ kind: 'put', cardId: '9' });
    expect(animate).toHaveBeenCalledTimes(1);
  });

  it('flies a card lying on its side (stacked) in on its side, and lands it as it lies', () => {
    const shown = card('1');
    const real = window.getComputedStyle.bind(window);
    const computed = vi
      .spyOn(window, 'getComputedStyle')
      .mockImplementation((element, pseudo) =>
        element === shown
          ? ({ transform: 'matrix(0, -1, 1, 0, 7, 0)', transformOrigin: '25px 35px' } as CSSStyleDeclaration)
          : real(element, pseudo),
      );
    render();
    play({ kind: 'put', cardId: '1' });
    computed.mockRestore();
    // Measured without its own transform (and given it back)
    expect(shown.style.transform).toBe('');
    const [frames] = animate.mock.calls[0] as [Keyframe[]];
    const lying = ' translate(25px, 35px) matrix(0, -1, 1, 0, 7, 0) translate(-25px, -35px)';
    for (const frame of frames) expect(String(frame['transform']).endsWith(lying)).toBe(true);
    expect(frames[3]).toMatchObject({ transform: `translate(0px, 0px) scale(1, 1)${lying}`, offset: 1 });
  });

  it('fades removed cards, turns flipped ones over in two halves, flashes an activated one', () => {
    const a = card('1');
    card('2');
    render();
    play({ kind: 'remove', cardIds: ['1', '2', '9'] });
    expect(animate).toHaveBeenCalledTimes(2);
    expect(animate.mock.calls[0]?.[1]).toMatchObject({ fill: 'forwards', duration: 100 });
    play({ kind: 'flip', cardIds: ['1'], phase: 'out' });
    const out = animate.mock.results[2]?.value as { cancel: Mock };
    // Held narrow, the card has no width: it is still the card turned
    a.getBoundingClientRect = () => ({ left: 10, top: 20, width: 0, height: 70 }) as DOMRect;
    play({ kind: 'flip', cardIds: ['1'], phase: 'in' });
    expect(animate.mock.contexts[3]).toBe(a);
    a.getBoundingClientRect = () => ({ left: 10, top: 20, width: 50, height: 70 }) as DOMRect;
    const at = (scale: number) => ({ transform: `translateX(-50%) scaleX(${scale}) translateX(50%)` });
    expect(animate.mock.calls[2]?.[0]).toEqual([at(1), at(0)]);
    expect(animate.mock.calls[3]?.[0]).toEqual([at(0), at(1)]);
    // To its left edge, as jQuery's swing; after the card's own transform (a stacked card narrows on its side)
    const swing = { duration: 100, easing: 'cubic-bezier(0.37, 0, 0.63, 1)', composite: 'add' };
    expect(animate.mock.calls[2]?.[1]).toEqual({ ...swing, fill: 'forwards' });
    expect(animate.mock.calls[3]?.[1]).toEqual({ ...swing, fill: 'none' });
    // The first half keeps the card narrow until the second has started
    expect(out.cancel).toHaveBeenCalledTimes(1);
    expect(animate.mock.invocationCallOrder[3]).toBeLessThan(out.cancel.mock.invocationCallOrder[0]!);
    play({ kind: 'activate', cardId: '1' }, 300);
    expect(a.hasAttribute('data-activated')).toBe(true);
    expect(a.style.getPropertyValue('--gd-animation-duration')).toBe('300ms');
    vi.advanceTimersByTime(300);
    expect(a.hasAttribute('data-activated')).toBe(false);
    play({ kind: 'activate', cardId: '9' });
    play({ kind: 'decision' });
    expect(animate).toHaveBeenCalledTimes(4);
  });

  it('shows a played event in the middle of the table, and a card spreading out over each card it affects', () => {
    card('1');
    const fixture = render();
    play({ kind: 'event', blueprintId: '1_7', testingText: null });
    fixture.detectChanges();
    const images = () =>
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('.gd-game-animation__card');
    expect(images()).toHaveLength(1);
    // A frame over the picture (drawn by the box's ::after)
    expect(images()[0]?.querySelector('img.gd-game-animation__image')).not.toBeNull();
    play({ kind: 'event', blueprintId: '1_7', testingText: null });
    expect(animate.mock.contexts.at(-1)).toBe(images()[0]);
    expect(images()[0]?.style.getPropertyValue('--gd-animation-height')).toBe(`${window.innerHeight / 2}px`);
    // Fading out as gameAnimations.js did (easeOutQuart)
    const [shown] = animate.mock.calls.at(-1) as [Keyframe[]];
    expect(shown[2]).toMatchObject({ offset: 6 / 8, easing: 'cubic-bezier(0.165, 0.84, 0.44, 1)' });

    play({ kind: 'affect', blueprintId: '1_8', cardIds: ['1', '9'] });
    fixture.detectChanges();
    expect(images()).toHaveLength(1);
    play({ kind: 'affect', blueprintId: '1_8', cardIds: ['1', '9'] });
    expect(images()[0]?.style.getPropertyValue('--gd-animation-left')).toBe('10px');
    const [frames] = animate.mock.calls.at(-1) as [Keyframe[]];
    expect(frames[1]).toMatchObject({ opacity: 0, transform: 'translate(-25px, -35px) scale(2, 2)' });
    animation.set(null);
    fixture.detectChanges();
    expect(images()).toHaveLength(0);
  });

  it('starts a card affecting others in its own shape, turned a quarter over a card of the other orientation', () => {
    const upright = { left: 10, top: 20, width: 50, height: 70 };
    const landscape = { left: 100, top: 200, width: 70, height: 50 };
    // The same orientation: the card's own box
    expect(affectingBox(upright, false)).toEqual(upright);
    expect(affectingBox(landscape, true)).toEqual(landscape);
    // A site over a companion, a character over a site of the adventure path: the same middle, the sides swapped
    expect(affectingBox(upright, true)).toEqual({ left: 0, top: 30, width: 70, height: 50 });
    expect(affectingBox(landscape, false)).toEqual({ left: 110, top: 190, width: 50, height: 70 });
  });

  it('draws a site affecting an upright card landscape, over it (a sanctuary healing)', () => {
    card('1');
    const fixture = render();
    play({ kind: 'affect', blueprintId: '1_349', cardIds: ['1'] });
    fixture.detectChanges();
    play({ kind: 'affect', blueprintId: '1_349', cardIds: ['1'] });
    const image = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.gd-game-animation__card')!;
    const at = (name: string) => image.style.getPropertyValue(`--gd-animation-${name}`);
    expect([at('left'), at('top'), at('width'), at('height')]).toEqual(['0px', '30px', '70px', '50px']);
    const [frames] = animate.mock.calls.at(-1) as [Keyframe[]];
    expect(frames[1]).toMatchObject({ opacity: 0, transform: 'translate(-35px, -25px) scale(2, 2)' });
  });

  it('keeps the zoom off the cards it puts into play, fades and turns over, while it plays (CardHover)', () => {
    const fixture = render();
    const hover = TestBed.inject(CardHover);
    const view = (ref: unknown) => ({ ref }) as CardView;
    const animating = (cardId: string) => hover.animating()(view({ cardId }));
    play({ kind: 'put', cardId: '1' });
    expect(animating('1')).toBe(true);
    expect(animating('2')).toBe(false);
    expect(hover.animating()(view({ hint: true }))).toBe(false);
    play({ kind: 'remove', cardIds: ['2', '3'] });
    expect([animating('1'), animating('2'), animating('3')]).toEqual([false, true, true]);
    play({ kind: 'flip', cardIds: ['4'], phase: 'out' });
    expect(animating('4')).toBe(true);
    // Not a card it moves: an activated card flashes, a card affecting others is drawn by itself
    play({ kind: 'activate', cardId: '5' });
    expect(animating('5')).toBe(false);
    play({ kind: 'affect', blueprintId: '1_8', cardIds: ['6'] });
    expect(animating('6')).toBe(false);
    play({ kind: 'put', cardId: '7' });
    animation.set(null);
    TestBed.tick();
    expect(animating('7')).toBe(false);
    play({ kind: 'put', cardId: '7' });
    fixture.destroy();
    expect(animating('7')).toBe(false);
  });

  it('lets a card turned half over open again when its second half never comes', () => {
    card('1');
    card('2');
    render();
    play({ kind: 'flip', cardIds: ['1', '2'], phase: 'out' });
    const halves = animate.mock.results.map((result) => result.value as { cancel: Mock });
    // Still turning (the same cards): kept narrow
    play({ kind: 'flip', cardIds: ['1', '2'], phase: 'out' });
    expect(halves.map((half) => half.cancel.mock.calls.length)).toEqual([1, 1]);
    const again = animate.mock.results.slice(2).map((result) => result.value as { cancel: Mock });
    animation.set(null);
    TestBed.tick();
    expect(again.map((half) => half.cancel.mock.calls.length)).toEqual([1, 1]);
  });

  it('plays nothing that is over before the next frame, nor without animations (jsdom)', () => {
    card('1');
    let later: FrameRequestCallback = () => undefined;
    window.requestAnimationFrame = (callback) => {
      later = callback;
      return 0;
    };
    render();
    play({ kind: 'put', cardId: '1' });
    animation.set(null);
    later(0);
    expect(animate).not.toHaveBeenCalled();
    (Element.prototype as { animate?: unknown }).animate = undefined;
    play({ kind: 'put', cardId: '1' });
    later(0);
    expect(animate).not.toHaveBeenCalled();
  });
});
