import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CardInfoService } from '../../../core/cards/card-info.service';
import { CardView } from '../../../core/cards/card-view';
import { CardViews } from '../../../core/cards/card-views.service';
import { ScenarioInfo, ScenarioMessage, ScenarioZoom } from '../../../core/game/scenario/scenario-events';
import {
  GuideHint,
  NextClicks,
  ParkedNote,
  ScenarioGuide,
  SUBMIT_LINE,
} from '../../../core/game/scenario/scenario-guide.service';
import { ScenarioRoom } from '../../../core/game/scenario/scenario-room';
import { GameSession } from '../../../core/game/session/game-session.service';
import { GameCardViews } from '../../../core/game/table/game-card-views';
import { emptyGame, GameModel } from '../../../core/game/state/game-model';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { ScenarioLayerComponent } from './scenario-layer.component';

const INFO = { type: 'info', id: 'basics-01', humanSeat: 'freeps', bubbleGap: null } as ScenarioInfo;

const message = (extra: Partial<ScenarioMessage> = {}): ScenarioMessage => ({
  index: 0,
  header: 'Frodo',
  html: '<p>This is <b>Frodo</b>.</p>',
  anchors: ['card:frodo'],
  gap: null,
  highlight: [],
  highlightStyle: 'gold',
  avoid: [],
  side: 'auto',
  advance: 'next',
  advanceCard: null,
  choices: [],
  on: null,
  zoom: null,
  ...extra,
});

const NO_CLICKS: NextClicks = { cardIds: [], button: null, options: [], numbers: [] };

/**
 * The page the layer draws over, by its DOM contract; each element on the screen where its `data-box` says
 * ("left,top,width,height") in a 1280 by 800 window.
 */
const PAGE = `
  <button data-card-id="7" data-box="500,400,100,140"></button>
  <button data-card-id="8" data-box="620,400,100,140"></button>
  <button data-card-id="9" data-box="500,30,100,140"></button>
  <div class="gd-game__path"><button data-card-id="30" data-box="0,0,50,70"></button></div>
  <div data-game="twilight" data-box="1200,20,40,40"></div>
  <gd-game-alert data-box="1050,560,200,120">
    <button data-decision-button="Done" data-box="1100,600,60,24"></button>
  </gd-game-alert>
  <button data-decision-choice="1" data-box="1100,650,60,24"></button>
  <dialog class="gd-dialog" open data-box="100,100,200,200"></dialog>
  <input class="typing" />
`;

/** How big the layer's own boxes are (jsdom lays nothing out). */
const SIZES: Record<string, [number, number]> = {
  'gd-scenario-bubble': [300, 120],
  'gd-scenario-hint': [200, 40],
  'gd-scenario-parked': [270, 100],
};

describe('ScenarioLayerComponent', () => {
  let fixture: ComponentFixture<ScenarioLayerComponent>;
  let el: HTMLElement;
  let page: HTMLElement;
  let frames: Map<number, FrameRequestCallback>;
  let lastFrame = 0;
  const saved = {
    frame: window.requestAnimationFrame,
    cancel: window.cancelAnimationFrame,
    offsetWidth: Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetWidth'),
    offsetHeight: Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetHeight'),
  };

  const guide = {
    message: signal<ScenarioMessage | null>(null),
    hint: signal<GuideHint | null>(null),
    nextClicks: signal<NextClicks>(NO_CLICKS),
    info: signal<ScenarioInfo | null>(INFO),
    role: signal<'freeps' | 'shadow'>('freeps'),
    step: signal<{ cards: Record<string, string>; parts: Record<string, number[]> } | null>(null),
    count: signal<{ at: number; of: number } | null>(null),
    nextLabel: signal<string | null>('Next'),
    nudges: signal(0),
    playing: signal(true),
    picking: signal(false),
    next: vi.fn(),
    choose: vi.fn(),
    briefing: signal<{ messages: ScenarioMessage[] } | null>(null),
    briefingFoot: signal<string | null>(null),
    parked: signal<ParkedNote | null>(null),
    parkedFolded: signal(false),
    foldParked: vi.fn((folded: boolean) => guide.parkedFolded.set(folded)),
    // (the step's, as the guide has them while no briefing is up)
    cards: () => guide.step()?.cards ?? {},
    parts: () => guide.step()?.parts ?? {},
  };
  const model = signal<GameModel>(emptyGame());
  let room: ScenarioRoom;

  /** The bubble's box: where the layer put it. */
  const placed = (element: HTMLElement): [number, number] => [
    Number.parseFloat(element.style.getPropertyValue('--gd-left')) || 0,
    Number.parseFloat(element.style.getPropertyValue('--gd-top')) || 0,
  ];

  beforeEach(() => {
    frames = new Map();
    window.requestAnimationFrame = (callback) => {
      frames.set(++lastFrame, callback);
      return lastFrame;
    };
    window.cancelAnimationFrame = (id) => frames.delete(id);
    const size = (index: 0 | 1) =>
      function (this: HTMLElement) {
        const known = Object.entries(SIZES).find(([name]) => this.classList.contains(name));
        // (drawn narrower by the layer: as wide as it says)
        const width = Number.parseFloat(this.style.getPropertyValue('--gd-width'));
        if (known && index === 0 && !Number.isNaN(width)) return width;
        return known ? known[1][index] : 0;
      };
    Object.defineProperty(HTMLElement.prototype, 'offsetWidth', { configurable: true, get: size(0) });
    Object.defineProperty(HTMLElement.prototype, 'offsetHeight', { configurable: true, get: size(1) });
    Object.defineProperty(document.documentElement, 'clientWidth', { configurable: true, get: () => 1280 });
    Object.defineProperty(document.documentElement, 'clientHeight', { configurable: true, get: () => 800 });
    vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) {
      let [left = 0, top = 0, width = 0, height = 0] = (this.getAttribute('data-box') ?? '').split(',').map(Number);
      if (this instanceof HTMLElement) {
        const known = Object.entries(SIZES).find(([name]) => this.classList.contains(name));
        if (known) [left, top, width, height] = [...placed(this), ...known[1]];
      }
      return { left, top, width, height, right: left + width, bottom: top + height, x: left, y: top } as DOMRect;
    });

    page = document.createElement('gemp-game');
    page.innerHTML = PAGE;
    document.body.append(page);

    guide.message.set(null);
    guide.hint.set(null);
    guide.nextClicks.set(NO_CLICKS);
    guide.info.set(INFO);
    guide.role.set('freeps');
    guide.step.set({ cards: { frodo: '7', sam: '8', gandalf: '9' }, parts: {} });
    guide.count.set(null);
    guide.nextLabel.set('Next');
    guide.nudges.set(0);
    guide.playing.set(true);
    guide.next.mockClear();
    guide.choose.mockClear();
    guide.briefingFoot.set(null);
    guide.parked.set(null);
    guide.parkedFolded.set(false);
    guide.foldParked.mockClear();
    model.set({
      ...emptyGame(),
      participantId: 'asdf',
      players: ['asdf', '~Scenario'],
      cards: { '30': { id: '30', zone: 'ADVENTURE_PATH', index: 1 } } as unknown as GameModel['cards'],
    });

    TestBed.configureTestingModule({
      providers: [
        ...provideTestCardInteractions(),
        // (the card names in a message show the card as the game does: a meta-site as one)
        GameCardViews,
        ScenarioRoom,
        { provide: ScenarioGuide, useValue: guide },
        { provide: GameSession, useValue: { model } },
      ],
    });
    room = TestBed.inject(ScenarioRoom);
    fixture = TestBed.createComponent(ScenarioLayerComponent);
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    page.remove();
    window.requestAnimationFrame = saved.frame;
    window.cancelAnimationFrame = saved.cancel;
    for (const name of ['offsetWidth', 'offsetHeight'] as const) {
      const descriptor = saved[name];
      if (descriptor) Object.defineProperty(HTMLElement.prototype, name, descriptor);
    }
    delete (document.documentElement as { clientWidth?: number }).clientWidth;
    delete (document.documentElement as { clientHeight?: number }).clientHeight;
    vi.restoreAllMocks();
  });

  /** The next frame: everything measured again, and drawn. */
  function frame() {
    fixture.detectChanges();
    const due = [...frames.values()];
    frames.clear();
    for (const callback of due) callback(0);
    fixture.detectChanges();
  }
  const bubble = () => el.querySelector<HTMLElement>('section.gd-scenario-bubble');
  const outlines = () =>
    [...el.querySelectorAll<HTMLElement>('.gd-scenario-outline')].map(
      (outline) =>
        `${outline.dataset['look']} ${['left', 'top', 'width', 'height'].map((side) => outline.style.getPropertyValue(`--gd-${side}`)).join(' ')}`,
    );
  const press = (key: string, init: KeyboardEventInit = {}, target: EventTarget = document.body) => {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
    target.dispatchEvent(event);
    return event;
  };

  it('is not in the page while nothing is up, and measures nothing', () => {
    expect(el.querySelector('.gd-scenario')).toBeNull();
    expect(frames.size).toBe(0);
  });

  it('puts the message beside what it is about, with an arrow, and outlines what it highlights', () => {
    guide.message.set(message({ highlight: ['card:frodo', 'card:nobody'], avoid: ['ui:twilightPool', 'ui:gone'] }));
    guide.count.set({ at: 1, of: 3 });
    fixture.detectChanges();
    // Measured as soon as it is rendered, before the page is painted (it is kept out of sight until then)
    expect(bubble()?.hasAttribute('data-placed')).toBe(true);
    expect(bubble()?.hasAttribute('data-headed')).toBe(true);
    expect(el.querySelector('.gd-scenario-bubble__title')?.textContent).toBe('Frodo');
    expect(el.querySelector('.gd-scenario-bubble__count')?.textContent).toBe('1 / 3');
    expect(el.querySelector('.gd-scenario-bubble__body')?.innerHTML).toBe('<p>This is <b>Frodo</b>.</p>');
    frame();
    expect(bubble()?.hasAttribute('data-placed')).toBe(true);
    // Above Frodo, level with his middle, the stock gap away
    expect(placed(bubble()!)).toEqual([400, 266]);
    const arrow = el.querySelector<HTMLElement>('.gd-scenario-bubble__arrow');
    expect(arrow?.dataset['edge']).toBe('bottom');
    expect(arrow?.style.getPropertyValue('--gd-along')).toBe('150px');
    expect(el.querySelector('svg.gd-scenario-pointer')).toBeNull();
    expect(outlines()).toEqual(['gold 496px 396px 108px 148px']);
    // Measured again each frame; drawn again only when something moved
    const before = el.querySelector('.gd-scenario-outline');
    frame();
    expect(el.querySelector('.gd-scenario-outline')).toBe(before);
    page.querySelector('[data-card-id="7"]')?.setAttribute('data-box', '500,420,100,140');
    frame();
    expect(outlines()).toEqual(['gold 496px 416px 108px 148px']);
  });

  it("outlines a skirmish's own side by the role the person plays now, not by their seat", () => {
    page.insertAdjacentHTML(
      'beforeend',
      `<section class="gd-game__fight" data-fight="skirmish" data-box="300,200,300,150">
        <span class="gd-game__strength" data-side="free-peoples" data-box="390,300,20,20"></span>
        <span class="gd-game__strength" data-side="shadow" data-box="470,300,20,20"></span>
      </section>`,
    );
    guide.message.set(message({ anchors: [], highlight: ['ui:skirmish:selfStrength'] }));
    frame();
    expect(outlines()).toEqual(['gold 386px 296px 28px 28px']);
    // (the opponent's turn of a two-sided game: the person is the Shadow player, from the same seat)
    guide.role.set('shadow');
    frame();
    expect(outlines()).toEqual(['gold 466px 296px 28px 28px']);
  });

  it("outlines nothing to click while the page's own question is open over the table", () => {
    guide.nextClicks.set({ ...NO_CLICKS, button: 'Done' });
    page.insertAdjacentHTML('beforeend', '<dialog class="gd-dialog" open data-dialog="confirm"></dialog>');
    frame();
    expect(outlines()).toEqual([]);
    page.querySelector('[data-dialog="confirm"]')?.remove();
    frame();
    expect(outlines()).toEqual(['next 1096px 596px 68px 32px']);
  });

  it('points at the way to the number a step takes, then at OK', () => {
    page.insertAdjacentHTML(
      'beforeend',
      `<button data-decision="integer-down" data-box="900,300,20,20"></button>
      <output data-decision="integer" data-box="930,300,20,20">0</output>
      <button data-decision="integer-up" data-box="960,300,20,20"></button>
      <button data-decision-button="OK" data-box="930,340,40,20"></button>`,
    );
    guide.nextClicks.set({ ...NO_CLICKS, numbers: [1] });
    frame();
    expect(outlines()).toEqual(['next 956px 296px 28px 28px']);
    page.querySelector('output')!.textContent = '3';
    frame();
    expect(outlines()).toEqual(['next 896px 296px 28px 28px']);
    page.querySelector('output')!.textContent = '1';
    frame();
    expect(outlines()).toEqual(['next 926px 336px 48px 28px']);
    // (no number asked for on the page: nothing to point at)
    page.querySelector('output')!.remove();
    frame();
    expect(outlines()).toEqual([]);
  });

  it('presses Next, or one of the choices a message ends in', () => {
    guide.message.set(message({ choices: [{ name: 'yes', label: 'Yes please' }] }));
    fixture.detectChanges();
    const choice = el.querySelector<HTMLButtonElement>('[data-choice="yes"]');
    expect(choice?.textContent.trim()).toBe('Yes please');
    choice?.click();
    expect(guide.choose).toHaveBeenCalledWith('yes');
    el.querySelector<HTMLButtonElement>('[data-scenario="next"]')?.click();
    expect(guide.next).toHaveBeenCalled();
    // No button at all: no footer
    guide.message.set(message({ header: null }));
    guide.nextLabel.set(null);
    fixture.detectChanges();
    expect(el.querySelector('.gd-scenario-bubble__foot')).toBeNull();
    expect(bubble()?.hasAttribute('data-headed')).toBe(false);
  });

  it('shakes the buttons each time the player has to read on first', () => {
    guide.message.set(message());
    fixture.detectChanges();
    const foot = () => el.querySelector<HTMLElement>('.gd-scenario-bubble__foot');
    expect(foot()?.hasAttribute('data-nudge')).toBe(false);
    guide.nudges.set(1);
    fixture.detectChanges();
    expect(foot()?.dataset['nudge']).toBe('1');
    guide.nudges.set(2);
    fixture.detectChanges();
    expect(foot()?.dataset['nudge']).toBe('0');
  });

  it('outlines what is to be clicked next: cards, the button, the choice', () => {
    guide.nextClicks.set({ cardIds: ['8', '99'], button: 'Done', options: [1], numbers: [] });
    frame();
    expect(bubble()).toBeNull();
    expect(outlines()).toEqual([
      'next 616px 396px 108px 148px',
      'next 1096px 596px 68px 32px',
      'next 1096px 646px 68px 32px',
    ]);
    // Nothing more to click: gone
    guide.nextClicks.set(NO_CLICKS);
    fixture.detectChanges();
    expect(el.querySelector('.gd-scenario')).toBeNull();
    frame();
    expect(frames.size).toBe(0);
  });

  it('draws a line to each of several things it is about, and none for a message about nothing', () => {
    guide.message.set(message({ anchors: ['card:frodo', 'card:gandalf'] }));
    frame();
    expect(el.querySelectorAll('svg.gd-scenario-pointer .gd-scenario-pointer__line')).toHaveLength(2);
    expect(el.querySelector('.gd-scenario-bubble__arrow')).toBeNull();

    guide.message.set(message({ anchors: [] }));
    frame();
    expect(el.querySelector('svg.gd-scenario-pointer')).toBeNull();
    expect(el.querySelector('.gd-scenario-bubble__arrow')).toBeNull();
    // Near the middle of the window
    expect(placed(bubble()!)[0]).toBe(490);
  });

  it('keeps to the room a panel at the right leaves, at the distance the scenario sets', () => {
    room.reservedRight.set(400);
    guide.info.set({ ...INFO, bubbleGap: '40px' });
    guide.message.set(message({ anchors: [] }));
    frame();
    expect(placed(bubble()!)[0]).toBeLessThanOrEqual(1280 - 400 - 300 - 8);
    guide.message.set(message({ side: 'below' }));
    frame();
    expect(placed(bubble()!)).toEqual([400, 580]);
  });

  it('draws the next message where it goes before the page is seen, with nothing left over from the last', () => {
    guide.message.set(message({ highlight: ['card:frodo'] }));
    guide.hint.set({ html: 'Not that one', cardId: '7', button: null, option: null } as GuideHint);
    frame();
    guide.message.set(message({ anchors: ['card:gandalf'], highlight: ['card:sam'] }));
    guide.hint.set({ html: 'Nor that', cardId: '9', button: null, option: null } as GuideHint);
    fixture.detectChanges();
    const next = {
      placed: bubble()?.hasAttribute('data-placed'),
      at: placed(bubble()!),
      outlines: outlines(),
      hint: placed(el.querySelector<HTMLElement>('.gd-scenario-hint')!),
    };
    expect(next.placed).toBe(true);
    expect(next.outlines).toEqual(['gold 616px 396px 108px 148px']);
    frame();
    expect({
      placed: bubble()?.hasAttribute('data-placed'),
      at: placed(bubble()!),
      outlines: outlines(),
      hint: placed(el.querySelector<HTMLElement>('.gd-scenario-hint')!),
    }).toEqual(next);
  });

  it('folds away and opens again, without its arrow while folded; a new message comes whole', () => {
    guide.message.set(message());
    frame();
    const fold = el.querySelector<HTMLButtonElement>('.gd-scenario-bubble__fold');
    expect(fold?.getAttribute('aria-expanded')).toBe('true');
    expect(fold?.title).toBe('Fold this away');
    fold?.click();
    fixture.detectChanges();
    expect(bubble()?.hasAttribute('data-collapsed')).toBe(true);
    expect(fold?.getAttribute('aria-expanded')).toBe('false');
    expect(fold?.title).toBe('Show this again');
    expect(el.querySelector('.gd-scenario-bubble__arrow')).toBeNull();
    // Folded, the keys don't read on
    press(' ');
    expect(guide.next).not.toHaveBeenCalled();
    guide.message.set(message({ header: 'Sam', anchors: ['card:sam'] }));
    fixture.detectChanges();
    expect(bubble()?.hasAttribute('data-collapsed')).toBe(false);
  });

  it('stays where it is dragged by its head (with a line to what it is about), until its message changes', () => {
    guide.message.set(message());
    frame();
    const head = el.querySelector<HTMLElement>('.gd-scenario-bubble__head')!;
    const pointer = (type: string, x: number, y: number, on: Element = head) => {
      const event = new MouseEvent(type, { clientX: x, clientY: y, bubbles: true, cancelable: true, button: 0 });
      Object.defineProperty(event, 'pointerId', { value: 1 });
      on.dispatchEvent(event);
    };
    // Pressing the fold button is no drag
    pointer('pointerdown', 410, 270, el.querySelector('.gd-scenario-bubble__fold')!);
    pointer('pointermove', 100, 100);
    frame();
    expect(bubble()?.hasAttribute('data-moved')).toBe(false);
    pointer('pointerdown', 410, 270);
    pointer('pointermove', 110, 120);
    pointer('pointerup', 160, 170);
    frame();
    expect(bubble()?.hasAttribute('data-moved')).toBe(true);
    expect(placed(bubble()!)).toEqual([150, 166]);
    expect(el.querySelector('.gd-scenario-bubble__arrow')).toBeNull();
    expect(el.querySelectorAll('.gd-scenario-pointer__line')).toHaveLength(1);
    guide.message.set(message({ header: 'Again' }));
    frame();
    expect(bubble()?.hasAttribute('data-moved')).toBe(false);
    expect(placed(bubble()!)).toEqual([400, 266]);
  });

  it('reads on with Space or Escape, unless the key is meant for something else', () => {
    guide.message.set(message());
    fixture.detectChanges();
    const button = el.querySelector<HTMLButtonElement>('[data-scenario="next"]')!;
    button.focus();
    const space = press(' ');
    expect(guide.next).toHaveBeenCalledTimes(1);
    expect(space.defaultPrevented).toBe(true);
    // (the focused button isn't pressed by the key as well)
    expect(document.activeElement).not.toBe(button);
    press('Escape');
    expect(guide.next).toHaveBeenCalledTimes(2);
    press('Enter');
    press(' ', { repeat: true });
    press(' ', { ctrlKey: true });
    press(' ', { altKey: true });
    press(' ', { metaKey: true });
    press(' ', {}, page.querySelector('input.typing')!);
    expect(guide.next).toHaveBeenCalledTimes(2);
    // Escape for the card's information that is open
    TestBed.inject(CardInfoService).show({ ref: null } as CardView);
    press('Escape');
    expect(guide.next).toHaveBeenCalledTimes(2);
    press(' ');
    expect(guide.next).toHaveBeenCalledTimes(3);
    // Nothing to press, or a replay
    guide.nextLabel.set(null);
    press(' ');
    guide.nextLabel.set('Next');
    guide.playing.set(false);
    press(' ');
    expect(guide.next).toHaveBeenCalledTimes(3);
    // An author picking something on the table (the bubble fades meanwhile)
    guide.playing.set(true);
    guide.picking.set(true);
    fixture.detectChanges();
    expect(el.querySelector('.gd-scenario')?.hasAttribute('data-picking')).toBe(true);
    press('Escape');
    expect(guide.next).toHaveBeenCalledTimes(3);
    guide.picking.set(false);
    // Gone with the page
    guide.playing.set(true);
    fixture.destroy();
    press(' ');
    expect(guide.next).toHaveBeenCalledTimes(3);
  });

  describe('a hint', () => {
    const hint = (extra: Partial<GuideHint>): GuideHint => ({
      html: '<p>Not now.</p>',
      cardId: null,
      button: null,
      option: null,
      ...extra,
    });
    const hintAt = () => {
      frame();
      const box = el.querySelector<HTMLElement>('.gd-scenario-hint')!;
      expect(box.hasAttribute('data-placed')).toBe(true);
      return placed(box);
    };

    it('is said above the card clicked, or below it where there is no room above', () => {
      guide.hint.set(hint({ cardId: '8' }));
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario-hint')?.innerHTML).toBe('<p>Not now.</p>');
      expect(hintAt()).toEqual([570, 350]);
      guide.hint.set(hint({ cardId: '9' }));
      expect(hintAt()).toEqual([450, 180]);
    });

    it('is said at the button or the choice clicked, or near the top when it was neither', () => {
      guide.hint.set(hint({ button: 'Done' }));
      expect(hintAt()).toEqual([1030, 550]);
      guide.hint.set(hint({ option: 1 }));
      expect(hintAt()).toEqual([1030, 600]);
      guide.hint.set(hint({}));
      expect(hintAt()).toEqual([540, 80]);
      // A card no longer there: as though it were neither
      guide.hint.set(hint({ cardId: '99' }));
      expect(hintAt()).toEqual([540, 80]);
    });
  });

  describe('a card shown large', () => {
    const zoom = (extra: Partial<ScenarioZoom> = {}): ScenarioZoom => ({
      blueprint: '1_290',
      image: null,
      magnify: 2,
      focus: [{ name: 'strength', rect: [5, 60, 12, 10] }],
      ...extra,
    });

    it('is drawn with what is in focus outlined, the bubble beside it pointing at that part, the table left out', () => {
      guide.message.set(message({ zoom: zoom(), highlight: ['card:frodo'] }));
      guide.nextClicks.set({ cardIds: ['8'], button: null, options: [], numbers: [] });
      frame();
      const shown = el.querySelector<HTMLElement>('.gd-scenario-zoom');
      // Read before going on: it takes the pointer
      expect(shown?.hasAttribute('data-blocks')).toBe(true);
      const picture = el.querySelector<HTMLImageElement>('img.gd-scenario-zoom__card');
      const card = TestBed.inject(CardViews).create({ ref: null, blueprintId: '1_290', zone: 'SPECIAL' });
      expect(picture?.getAttribute('src')).toBe(card.imageUrl);
      expect(el.querySelector('.gd-scenario-zoom__dim path')?.getAttribute('d')).toMatch(/^M0 0H/);
      expect(el.querySelectorAll('.gd-scenario-zoom__mark')).toHaveLength(1);
      // No outlines over it
      expect(outlines()).toEqual([]);
      const frameBox = el.querySelector<HTMLElement>('.gd-scenario-zoom__frame')!;
      const [frameLeft] = placed(frameBox);
      const frameWidth = Number.parseFloat(frameBox.style.getPropertyValue('--gd-width'));
      // Beside it, on its right
      expect(placed(bubble()!)[0]).toBeGreaterThanOrEqual(Math.round(frameLeft + frameWidth));
    });

    it('lets clicks through while the decision is answered under it; shows a picture by its address', () => {
      guide.message.set(
        message({ advance: 'decision', zoom: zoom({ blueprint: null, image: '/x/map.png', focus: [] }) }),
      );
      frame();
      expect(el.querySelector('.gd-scenario-zoom')?.hasAttribute('data-blocks')).toBe(false);
      expect(el.querySelector('img.gd-scenario-zoom__card')?.getAttribute('src')).toBe('/x/map.png');
      expect(el.querySelector('.gd-scenario-zoom__dim')).toBeNull();
      expect(el.querySelector('.gd-scenario-pointer, .gd-scenario-bubble__arrow')).toBeNull();
    });

    describe('from one message to the next', () => {
      /** Everything the zoom draws, as it is on the page. */
      const drawing = () => {
        const box = (element: Element | null) =>
          element instanceof HTMLElement
            ? ['left', 'top', 'width', 'height'].map((side) => element.style.getPropertyValue(`--gd-${side}`)).join(' ')
            : null;
        return {
          frame: box(el.querySelector('.gd-scenario-zoom__frame')),
          card: box(el.querySelector('.gd-scenario-zoom__card')),
          src: el.querySelector('img.gd-scenario-zoom__card')?.getAttribute('src') ?? null,
          loading: el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading') ?? null,
          dim: el.querySelector('.gd-scenario-zoom__dim path')?.getAttribute('d') ?? null,
          marks: [...el.querySelectorAll('.gd-scenario-zoom__mark')].map(box),
          bubble: bubble()?.hasAttribute('data-placed') ? placed(bubble()!) : null,
          outlines: outlines(),
        };
      };
      /** Read on, and the page as the browser next paints it: rendered, with no frame measured in between. */
      const readOn = (next: ScenarioMessage | null) => {
        guide.message.set(next);
        fixture.detectChanges();
        return drawing();
      };
      /** Where everything ends up once the layer has measured again. */
      const settled = () => {
        frame();
        return drawing();
      };
      /** Every picture element the layer makes (those it loads pictures in, and those it shows). */
      let images: HTMLImageElement[];
      beforeEach(() => {
        images = [];
        const create = document.createElement.bind(document);
        vi.spyOn(document, 'createElement').mockImplementation((name: string, options?: ElementCreationOptions) => {
          const element = create(name, options);
          if (element instanceof HTMLImageElement) images.push(element);
          return element;
        });
      });
      /** The browser knows a picture's size (`load`: it has all come), in every element that loads it. */
      const arrive = (url: string, width = 357, height = 497, load = true) => {
        const all = [...images, ...el.querySelectorAll<HTMLImageElement>('img.gd-scenario-zoom__card')];
        for (const image of new Set(all)) {
          if (image.getAttribute('src') !== url) continue;
          Object.defineProperties(image, {
            naturalWidth: { configurable: true, value: width },
            naturalHeight: { configurable: true, value: height },
          });
          if (load) image.dispatchEvent(new Event('load'));
        }
      };
      const cardUrl = (blueprintId: string) =>
        TestBed.inject(CardViews).create({ ref: null, blueprintId, zone: 'SPECIAL' }).imageUrl;
      const size = (box: string | null) => {
        const [, , width = 0, height = 0] = (box ?? '').split(' ').map((value) => Number.parseFloat(value));
        return { width, height };
      };

      it('keeps the same picture up, the same elements, with what differs drawn before the page is seen', () => {
        guide.message.set(message({ zoom: zoom() }));
        frame();
        const shown = el.querySelector('.gd-scenario-zoom');
        const picture = el.querySelector('img.gd-scenario-zoom__card');
        const before = drawing();
        const after = readOn(
          message({ header: 'Cost', zoom: zoom({ focus: [{ name: 'cost', rect: [3, 3, 12, 10] }] }) }),
        );
        expect(el.querySelector('.gd-scenario-zoom')).toBe(shown);
        expect(el.querySelector('img.gd-scenario-zoom__card')).toBe(picture);
        expect(after.src).toBe(before.src);
        expect(after.frame).toBe(before.frame);
        expect(after.marks).not.toEqual(before.marks);
        expect(after.bubble).not.toBeNull();
        expect(settled()).toEqual(after);
      });

      it('holds the last picture, at its own shape and without its marks, until the next can be drawn', () => {
        guide.message.set(message({ zoom: zoom() }));
        frame();
        arrive(cardUrl('1_290'));
        const frodo = settled();
        expect(frodo.loading).toBe(false);
        const shown = el.querySelector('.gd-scenario-zoom__frame');
        const held = el.querySelector('img.gd-scenario-zoom__card');
        // (a site lies on its side: its picture hasn't come yet)
        const waiting = readOn(message({ zoom: zoom({ blueprint: '1_319', focus: [] }) }));
        expect(el.querySelector('.gd-scenario-zoom__frame')).toBe(shown);
        expect(el.querySelector('img.gd-scenario-zoom__card')).toBe(held);
        expect(el.querySelectorAll('img.gd-scenario-zoom__card')).toHaveLength(1);
        expect(waiting).toEqual({ ...frodo, marks: [], dim: null, bubble: waiting.bubble });
        expect(waiting.bubble).not.toBeNull();
        expect(settled()).toEqual(waiting);
        // Come: drawn in its own element, at its own shape, in the same frame
        arrive(cardUrl('1_319'), 497, 357);
        fixture.detectChanges();
        const site = drawing();
        expect(el.querySelector('.gd-scenario-zoom__frame')).toBe(shown);
        expect(el.querySelector('img.gd-scenario-zoom__card')).not.toBe(held);
        expect(site.src).toBe(cardUrl('1_319'));
        expect(site.loading).toBe(false);
        expect(size(site.frame).width).toBeGreaterThan(size(site.frame).height);
        expect(settled()).toEqual(site);
        // One that has come before is shown at once
        expect(readOn(message({ zoom: zoom() }))).toEqual(frodo);
      });

      it('shows a card first shown large once its picture can be drawn, its message at once', () => {
        const first = readOn(message({ zoom: zoom() }));
        expect(first.loading).toBe(true);
        expect(first.bubble).not.toBeNull();
        arrive(cardUrl('1_290'));
        fixture.detectChanges();
        expect(drawing()).toEqual({ ...first, loading: false });
      });

      it('waits only so long for a picture: then shows it as it comes, a free one at the shape of a card', () => {
        vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
        try {
          guide.message.set(message({ zoom: zoom() }));
          frame();
          arrive(cardUrl('1_290'));
          frame();
          readOn(message({ zoom: zoom({ blueprint: '1_319', focus: [] }) }));
          expect(drawing().src).toBe(cardUrl('1_290'));
          vi.advanceTimersByTime(1200);
          fixture.detectChanges();
          expect(drawing().src).toBe(cardUrl('1_319'));
          expect(drawing().loading).toBe(false);

          // A picture by its address: its message waits for its shape, and isn't read on meanwhile
          const map = zoom({ blueprint: null, image: '/x/slow.png', focus: [] });
          const waiting = readOn(message({ header: 'Map', zoom: map }));
          expect(waiting.bubble).not.toBeNull();
          readOn(null);
          const first = readOn(message({ header: 'Map', zoom: map }));
          expect(first.bubble).toBeNull();
          expect(first.loading).toBe(true);
          press(' ');
          expect(guide.next).not.toHaveBeenCalled();
          vi.advanceTimersByTime(1200);
          fixture.detectChanges();
          const late = drawing();
          expect(late.bubble).not.toBeNull();
          expect(late.loading).toBe(false);
          expect(size(late.frame).width / size(late.frame).height).toBeCloseTo(357 / 497, 1);
          press(' ');
          expect(guide.next).toHaveBeenCalledTimes(1);
          // Its own shape, once known
          arrive('/x/slow.png', 600, 300);
          fixture.detectChanges();
          expect(size(drawing().frame).width).toBe(size(drawing().frame).height * 2);
        } finally {
          vi.useRealTimers();
        }
      });

      it("takes a free picture's shape as soon as its size is known, before it has all come", () => {
        readOn(message({ zoom: zoom({ blueprint: null, image: '/x/map.png', focus: [] }) }));
        expect(drawing().bubble).toBeNull();
        arrive('/x/map.png', 600, 300, false);
        const sized = settled();
        expect(sized.bubble).not.toBeNull();
        expect(sized.loading).toBe(true);
        expect(size(sized.frame).width).toBe(size(sized.frame).height * 2);
        arrive('/x/map.png', 600, 300);
        fixture.detectChanges();
        expect(drawing()).toEqual({ ...sized, loading: false });
        // A picture that then loads without a size keeps the shape it had
        arrive('/x/map.png', 0, 0);
        expect(settled()).toEqual({ ...sized, loading: false });
      });

      it('goes, or comes, once and in its place; the first message of a step too', () => {
        const first = readOn(message({ zoom: zoom() }));
        expect(first.frame).not.toBeNull();
        expect(first.bubble).not.toBeNull();
        expect(settled()).toEqual(first);
        const without = readOn(message({ anchors: ['card:sam'], highlight: ['card:sam'] }));
        expect(without.frame).toBeNull();
        expect(el.querySelector('.gd-scenario-zoom')).toBeNull();
        expect(without.outlines).toEqual(['gold 616px 396px 108px 148px']);
        expect(without.bubble).not.toBeNull();
        expect(settled()).toEqual(without);
        const again = readOn(message({ highlight: ['card:frodo'], zoom: zoom() }));
        expect(again).toEqual(first);
        expect(settled()).toEqual(again);
      });

      it("takes a card's shape from the card, whatever its picture turns out to be", () => {
        guide.message.set(message({ zoom: zoom() }));
        frame();
        const before = drawing();
        arrive(cardUrl('1_290'), 400, 400);
        expect(settled()).toEqual({ ...before, loading: false });
      });

      it("holds a picture whose shape isn't known yet out of sight, with its message, until it has loaded", () => {
        const map = zoom({ blueprint: null, image: '/x/map.png', focus: [] });
        const waiting = readOn(message({ zoom: map }));
        // The table is shaded; the picture loads where it can't be seen, and the message waits for it
        expect(el.querySelector('.gd-scenario-zoom')).not.toBeNull();
        expect(el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading')).toBe(true);
        expect(waiting.bubble).toBeNull();
        const picture = el.querySelector<HTMLImageElement>('img.gd-scenario-zoom__card')!;
        Object.defineProperties(picture, { naturalWidth: { value: 600 }, naturalHeight: { value: 300 } });
        picture.dispatchEvent(new Event('load'));
        fixture.detectChanges();
        const loaded = drawing();
        expect(el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading')).toBe(false);
        const [, , width, height] = (loaded.frame ?? '').split(' ').map((value) => Number.parseFloat(value));
        expect(width).toBe((height ?? 0) * 2);
        expect(loaded.bubble).not.toBeNull();
        // Known from then on: shown at once
        readOn(message({ zoom: zoom({ blueprint: '1_290' }) }));
        expect(readOn(message({ header: 'Map', zoom: map }))).toEqual({ ...loaded, bubble: loaded.bubble });
        expect(el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading')).toBe(false);
      });

      it("is drawn at its loaded shape at once when the step's pictures were loaded ahead", () => {
        const map = zoom({ blueprint: null, image: '/x/map.png', focus: [] });
        guide.step.set({
          cards: { frodo: '7', sam: '8', gandalf: '9' },
          parts: {},
          messages: [message(), message({ zoom: map })],
        } as never);
        fixture.detectChanges();
        expect(images.some((image) => image.getAttribute('src') === '/x/map.png')).toBe(true);
        arrive('/x/map.png', 300, 600);
        const shown = readOn(message({ zoom: map }));
        expect(el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading')).toBe(false);
        const [, , width, height] = (shown.frame ?? '').split(' ').map((value) => Number.parseFloat(value));
        expect(width * 2).toBe(height);
        expect(shown.bubble).not.toBeNull();
      });

      it('shows a picture that will not load at the shape of a card, rather than holding its message', () => {
        readOn(message({ zoom: zoom({ blueprint: null, image: '/x/gone.png', focus: [] }) }));
        el.querySelector('img.gd-scenario-zoom__card')?.dispatchEvent(new Event('error'));
        fixture.detectChanges();
        expect(el.querySelector('.gd-scenario-zoom__frame')?.hasAttribute('data-loading')).toBe(false);
        expect(drawing().bubble).not.toBeNull();
      });
    });

    it('is not drawn without a card or a picture to show', () => {
      guide.message.set(message({ zoom: zoom({ blueprint: null }) }));
      frame();
      expect(el.querySelector('.gd-scenario-zoom')).toBeNull();
      expect(bubble()).not.toBeNull();
    });
  });

  describe("a puzzle's parked objective", () => {
    const NOTE: ParkedNote = { header: 'Objective', html: '<p>Win <a href="x">this</a>.</p>', submit: SUBMIT_LINE };
    const parked = () => el.querySelector<HTMLElement>('section.gd-scenario-parked');
    const card = (box: string) => {
      const added = document.createElement('button');
      added.setAttribute('data-card-id', '11');
      added.setAttribute('data-box', box);
      page.append(added);
      return added;
    };

    beforeEach(() => {
      const menu = document.createElement('nav');
      menu.className = 'gd-scenario-menu';
      menu.setAttribute('data-box', '1100,8,170,24');
      page.append(menu);
    });

    it('is drawn under the menu at the right, over no card, and measured again as the table changes', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      const moving = card('1150,50,60,80');
      guide.parked.set(NOTE);
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario')).not.toBeNull();
      expect(parked()?.hasAttribute('data-placed')).toBe(true);
      expect(el.querySelector('.gd-scenario-parked__title')?.textContent).toBe('Objective');
      expect(el.querySelector('.gd-scenario-parked__body')?.innerHTML).toBe('<p>Win <a href="x">this</a>.</p>');
      expect(el.querySelector('.gd-scenario-parked__foot')?.textContent?.trim()).toBe(SUBMIT_LINE);
      // (its top right under the menu's right end would lie over card 11: left of it, as near as clears it)
      expect(placed(parked()!)).toEqual([880, 42]);
      // Nothing of the frame loop: it is measured every so often, not every frame
      expect(frames.size).toBe(0);
      moving.setAttribute('data-box', '700,600,60,80');
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(placed(parked()!)).toEqual([1000, 42]);
      vi.useRealTimers();
    });

    it('is as tall as its words up to the room under it or 45% of the window, its body scrolling the rest with a fade', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      // (a body of 600px of words, shown as tall as it may be; the note its body and 40px of head and foot)
      const bodyShown = (body: HTMLElement) =>
        Math.min(600, Number.parseFloat(body.style.getPropertyValue('--gd-body-max')) || 300);
      const height = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'offsetHeight')!.get as (
        this: HTMLElement,
      ) => number;
      Object.defineProperty(HTMLElement.prototype, 'offsetHeight', {
        configurable: true,
        get(this: HTMLElement) {
          const body = this.querySelector<HTMLElement>(':scope > .gd-scenario-parked__body');
          return this.classList.contains('gd-scenario-parked') && body ? 40 + bodyShown(body) : height.call(this);
        },
      });
      Object.defineProperty(HTMLElement.prototype, 'clientHeight', {
        configurable: true,
        get(this: HTMLElement) {
          return this.classList.contains('gd-scenario-parked__body') ? bodyShown(this) : 0;
        },
      });
      Object.defineProperty(HTMLElement.prototype, 'scrollHeight', {
        configurable: true,
        get(this: HTMLElement) {
          return this.classList.contains('gd-scenario-parked__body') ? 600 : 0;
        },
      });
      const below = card('1150,500,60,80');
      guide.parked.set(NOTE);
      const settle = () => {
        for (let i = 0; i < 3; i++) {
          vi.advanceTimersByTime(260);
          fixture.detectChanges();
        }
      };
      fixture.detectChanges();
      settle();
      const body = el.querySelector<HTMLElement>('.gd-scenario-parked__body')!;
      // (from its top at 42 down to 10px above the card at 500: more than the floor, 45% of 800)
      expect(placed(parked()!)).toEqual([1000, 42]);
      expect(body.style.getPropertyValue('--gd-body-max')).toBe('408px');
      expect(body.hasAttribute('data-scrolls')).toBe(true);
      expect(body.hasAttribute('data-more')).toBe(true);
      expect(room.parkedRoom()).toBe(270 + 20);
      // With rows of cards across the table leaving it no room as tall as the floor, it is that tall, over a row
      below.remove();
      card('0,250,1280,60');
      const lower = card('0,520,1280,60');
      lower.setAttribute('data-card-id', '12');
      settle();
      expect(body.style.getPropertyValue('--gd-body-max')).toBe(`${360 - 40}px`);
      for (const name of ['clientHeight', 'scrollHeight'] as const) Reflect.deleteProperty(HTMLElement.prototype, name);
      guide.parked.set(null);
      fixture.detectChanges();
      expect(room.parkedRoom()).toBe(0);
      vi.useRealTimers();
    });

    it('folds to its head and unfolds by its button', () => {
      guide.parked.set(NOTE);
      fixture.detectChanges();
      const fold = el.querySelector<HTMLButtonElement>('button.gd-scenario-parked__fold')!;
      expect(fold.getAttribute('aria-expanded')).toBe('true');
      fold.click();
      fixture.detectChanges();
      expect(guide.foldParked).toHaveBeenCalledWith(true);
      expect(parked()?.hasAttribute('data-folded')).toBe(true);
      expect(el.querySelector('.gd-scenario-parked__body')).toBeNull();
      expect(el.querySelector('.gd-scenario-parked__foot')).toBeNull();
      fold.click();
      fixture.detectChanges();
      expect(guide.foldParked).toHaveBeenLastCalledWith(false);
      expect(el.querySelector('.gd-scenario-parked__body')).not.toBeNull();
    });

    it("stays up beside a slot's chooser, clear of it", () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      page.querySelector('dialog')?.remove();
      guide.parked.set(NOTE);
      fixture.detectChanges();
      expect(placed(parked()!)).toEqual([1000, 42]);
      const chooser = document.createElement('div');
      chooser.className = 'gd-edit-chooser';
      chooser.setAttribute('data-box', '950,30,300,200');
      page.append(chooser);
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(parked()?.hidden).toBe(false);
      expect(parked()?.hasAttribute('data-folded')).toBe(false);
      const [left, top] = placed(parked()!);
      const clear = left + 270 <= 950 || left >= 1250 || top >= 230 || top + 100 <= 30;
      expect(clear, `${left},${top}`).toBe(true);
      chooser.remove();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(placed(parked()!)).toEqual([1000, 42]);
      vi.useRealTimers();
    });

    it('goes narrower beside a window that leaves too little room for its own width, and back once it closes', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      page.querySelector('dialog')?.remove();
      guide.parked.set(NOTE);
      fixture.detectChanges();
      const search = document.createElement('dialog');
      search.setAttribute('open', '');
      search.setAttribute('data-box', '0,0,1010,800');
      page.append(search);
      for (let i = 0; i < 2; i++) {
        vi.advanceTimersByTime(260);
        fixture.detectChanges();
      }
      expect(parked()?.hasAttribute('data-folded')).toBe(false);
      expect(parked()?.style.getPropertyValue('--gd-width')).toBe('260px');
      expect(placed(parked()!)[0]).toBeGreaterThanOrEqual(1010);
      search.remove();
      for (let i = 0; i < 2; i++) {
        vi.advanceTimersByTime(260);
        fixture.detectChanges();
      }
      expect(parked()?.style.getPropertyValue('--gd-width')).toBe('');
      vi.useRealTimers();
    });

    it('folds itself to its tab where a window leaves it no room, opens over it on +, and unfolds when it closes', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      page.querySelector('dialog')?.remove();
      guide.parked.set(NOTE);
      fixture.detectChanges();
      const search = document.createElement('dialog');
      search.setAttribute('open', '');
      search.setAttribute('data-dialog', 'edit-search');
      search.setAttribute('data-box', '0,0,1280,800');
      page.append(search);
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      // (never gone: its tab, over the window)
      expect(parked()?.hidden).toBe(false);
      expect(parked()?.hasAttribute('data-auto-folded')).toBe(true);
      expect(parked()?.hasAttribute('data-folded')).toBe(true);
      expect(el.querySelector('.gd-scenario-parked__body')).toBeNull();
      // (the person's own choice is not touched)
      expect(guide.foldParked).not.toHaveBeenCalled();
      el.querySelector<HTMLButtonElement>('button.gd-scenario-parked__fold')!.click();
      fixture.detectChanges();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(parked()?.hasAttribute('data-folded')).toBe(false);
      expect(el.querySelector('.gd-scenario-parked__body')).not.toBeNull();
      expect(guide.foldParked).not.toHaveBeenCalled();
      search.remove();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(parked()?.hasAttribute('data-folded')).toBe(false);
      expect(placed(parked()!)).toEqual([1000, 42]);
      vi.useRealTimers();
    });

    it('gives way to a card menu while it is open, and comes back after', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      guide.parked.set(NOTE);
      fixture.detectChanges();
      const menu = document.createElement('div');
      menu.className = 'gd-edit-menu';
      page.append(menu);
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(parked()?.hidden).toBe(true);
      menu.remove();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(parked()?.hidden).toBe(false);
      vi.useRealTimers();
    });

    it('points at Submit while it says to press it: right under it with an arrow, else by a line', () => {
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      // (no window open to begin with)
      page.querySelector('dialog')?.remove();
      const bar = document.createElement('gd-puzzle-bar');
      bar.innerHTML = '<button data-puzzle-bar="submit" data-box="1150,10,50,20"></button>';
      page.querySelector('.gd-scenario-menu')?.append(bar);
      guide.parked.set(NOTE);
      fixture.detectChanges();
      // (as near under its middle as the window lets it be, its arrow up at Submit's middle)
      expect(placed(parked()!)).toEqual([1002, 44]);
      const arrow = () => el.querySelector<HTMLElement>('.gd-scenario-parked__arrow');
      expect(arrow()?.dataset['edge']).toBe('top');
      expect(arrow()?.style.getPropertyValue('--gd-along')).toBe('173px');
      expect(el.querySelector('svg.gd-scenario-parked__pointer')).toBeNull();
      // Under Submit is taken: elsewhere, with a line to it
      card('960,40,320,60');
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(arrow()).toBeNull();
      expect(el.querySelectorAll('svg.gd-scenario-parked__pointer line')).toHaveLength(1);
      // (not across a window that is open)
      const open = document.createElement('dialog');
      open.setAttribute('open', '');
      page.append(open);
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(el.querySelector('svg.gd-scenario-parked__pointer')).toBeNull();
      open.remove();
      vi.advanceTimersByTime(260);
      fixture.detectChanges();
      expect(el.querySelectorAll('svg.gd-scenario-parked__pointer line')).toHaveLength(1);
      // Folded, it points at nothing
      guide.parkedFolded.set(true);
      fixture.detectChanges();
      expect(arrow()).toBeNull();
      expect(el.querySelector('svg.gd-scenario-parked__pointer')).toBeNull();
      // In play there is no Submit line, and nothing to point at
      guide.parkedFolded.set(false);
      guide.parked.set({ ...NOTE, submit: null });
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario-parked__foot')).toBeNull();
      expect(arrow()).toBeNull();
      expect(el.querySelector('svg.gd-scenario-parked__pointer')).toBeNull();
      vi.useRealTimers();
    });

    it("says the Submit line under the opening's last message while the slots are being filled", () => {
      guide.message.set(message({ anchors: [] }));
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario-bubble__submit')).toBeNull();
      guide.briefingFoot.set(SUBMIT_LINE);
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario-bubble__submit')?.textContent?.trim()).toBe(SUBMIT_LINE);
    });

    it('is the Submit line alone where the puzzle has no opening, and gone when the guide has nothing parked', () => {
      guide.parked.set({ header: null, html: '', submit: SUBMIT_LINE });
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario-parked__body')).toBeNull();
      expect(el.querySelector('.gd-scenario-parked__foot')?.textContent?.trim()).toBe(SUBMIT_LINE);
      guide.parked.set(null);
      fixture.detectChanges();
      expect(el.querySelector('.gd-scenario')).toBeNull();
    });
  });

  it('stops measuring when it is taken off the page', () => {
    guide.message.set(message());
    frame();
    expect(frames.size).toBe(1);
    fixture.destroy();
    expect(frames.size).toBe(0);
  });
});
