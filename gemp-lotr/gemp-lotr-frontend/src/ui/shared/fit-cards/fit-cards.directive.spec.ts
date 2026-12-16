import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FitCard } from './fit-cards';
import { CARD_HEIGHT_PROPERTY, FitCardsDirective } from './fit-cards.directive';

/** A stand-in for the browser's ResizeObserver: the test says when and to what size the box resizes. */
class FakeResizeObserver {
  static instances: FakeResizeObserver[] = [];
  observed: Element[] = [];
  disconnected = false;

  constructor(private readonly callback: ResizeObserverCallback) {
    FakeResizeObserver.instances.push(this);
  }

  observe(element: Element): void {
    this.observed.push(element);
  }

  disconnect(): void {
    this.disconnected = true;
  }

  resize(width: number, height: number): void {
    const entry = { contentRect: { width, height } } as ResizeObserverEntry;
    this.callback([entry], this as unknown as ResizeObserver);
  }
}

@Component({
  imports: [FitCardsDirective],
  template: `<div
    class="box"
    [gdFitCards]="cards()"
    [gdFitCardsScale]="scale()"
    [gdFitCardsOnPagePixels]="placed()"
    [gdFitCardsRoundedFrom]="rounded()"
  >
    <span></span><span></span>
  </div>`,
})
class Host {
  readonly scale = signal(1);
  readonly placed = signal<unknown>(null);
  readonly rounded = signal<number | null>(null);
  readonly cards = signal<readonly FitCard[]>(Array.from({ length: 12 }, () => ({ horizontal: false })));
}

describe('FitCardsDirective', () => {
  let properties: Record<string, string>;

  beforeEach(() => {
    FakeResizeObserver.instances = [];
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
    properties = {
      '--gd-card-max-height': '200px',
      '--gd-card-gap': '5px',
      '--gd-card-fit': 'contain',
    };
    const real = window.getComputedStyle.bind(window);
    vi.spyOn(window, 'getComputedStyle').mockImplementation((element) => {
      const style = real(element);
      return {
        ...style,
        getPropertyValue: (name: string) => properties[name] ?? '',
      } as CSSStyleDeclaration;
    });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  async function render() {
    const fixture = TestBed.createComponent(Host);
    await fixture.whenStable();
    const box = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.box')!;
    const [observer] = FakeResizeObserver.instances;
    return { fixture, box, observer };
  }

  const cardHeight = (box: HTMLElement) => box.style.getPropertyValue(CARD_HEIGHT_PROPERTY);

  it('observes its box and sets nothing before the first size is known', async () => {
    const { box, observer } = await render();
    expect(observer.observed).toEqual([box]);
    expect(cardHeight(box)).toBe('');
  });

  it("sets --gd-card-height from the box's size and the theme's properties", async () => {
    const { fixture, box, observer } = await render();
    observer.resize(372, 472);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('125px');

    properties['--gd-card-fit'] = 'rows';
    observer.resize(372, 472);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('114.25px');

    properties['--gd-card-max-height'] = '90px';
    observer.resize(1000, 472);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('90px');
  });

  it('fits the box within the resize itself, before Angular renders again', async () => {
    // The browser paints right after its ResizeObserver callbacks: a fit left to the next render would be painted a
    // frame late, a new box's cards at no size at all
    const { box, observer } = await render();
    observer.resize(372, 472);
    expect(cardHeight(box)).toBe('125px');
    observer.resize(1000, 472);
    expect(cardHeight(box)).toBe('200px');
  });

  it('leaves a box that the fit itself resizes to the next render, never resizing it within its own resize', async () => {
    // A box as high as its cards: the fit changes the size its observer has just reported
    const { fixture, box, observer } = await render();
    vi.spyOn(box, 'getBoundingClientRect').mockImplementation(
      () => ({ width: 372, height: 2 * (parseFloat(cardHeight(box)) || 200) }) as DOMRect,
    );
    observer.resize(372, 400);
    expect(cardHeight(box)).toBe('');
    expect((box.children[0] as HTMLElement).style.getPropertyValue('--gd-card-snap')).toBe('');
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('125px');
    // A scrollbar coming or going changes the inside alone
    let inside = 372;
    vi.spyOn(box, 'getBoundingClientRect').mockImplementation(() => ({ width: 372, height: 400 }) as DOMRect);
    vi.spyOn(box, 'clientWidth', 'get').mockImplementation(() => inside);
    vi.spyOn(box.style, 'setProperty').mockImplementation(function (this: CSSStyleDeclaration, ...args) {
      inside = 357;
      return CSSStyleDeclaration.prototype.setProperty.apply(this, args);
    });
    observer.resize(1000, 400);
    expect(cardHeight(box)).toBe('125px');
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('197px');
  });

  it('writes nothing when the fit is applied again with the same values', async () => {
    const { fixture, box, observer } = await render();
    observer.resize(372, 472);
    await fixture.whenStable();
    const writes = vi.spyOn(box.style, 'setProperty');
    const removes = vi.spyOn(box.style, 'removeProperty');
    observer.resize(372, 472);
    await fixture.whenStable();
    expect(writes).not.toHaveBeenCalled();
    expect(removes).not.toHaveBeenCalled();
  });

  it('scales the largest row height by gdFitCardsScale, and sizes again when it changes', async () => {
    properties['--gd-card-fit'] = 'none';
    properties['--gd-card-max-height'] = '150px';
    const { fixture, box, observer } = await render();
    observer.resize(372, 472);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('150px');
    fixture.componentInstance.scale.set(1.5);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('225px');
  });

  it('sizes again when the cards change', async () => {
    const { fixture, box, observer } = await render();
    observer.resize(372, 472);
    await fixture.whenStable();
    fixture.componentInstance.cards.set([{ horizontal: false }, { horizontal: false }]);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('200px');
  });

  it('uses the defaults when the theme sets nothing', async () => {
    properties = {};
    const { fixture, box, observer } = await render();
    observer.resize(372, 472);
    await fixture.whenStable();
    expect(cardHeight(box)).toBe('125px');
  });

  it('stops observing when destroyed', async () => {
    const { fixture, observer } = await render();
    fixture.destroy();
    expect(observer.disconnected).toBe(true);
  });

  it("puts the cards on the page's whole pixels when asked, measuring the box again when it may have moved", async () => {
    properties['--gd-card-fit'] = 'rows';
    const { fixture, box, observer } = await render();
    let left = 10.25;
    vi.spyOn(box, 'getBoundingClientRect').mockImplementation(() => ({ left, top: 20.5 }) as DOMRect);
    observer.resize(372, 472);
    await fixture.whenStable();
    // Not asked: the cards stay where the box puts them
    expect(box.style.getPropertyValue('--gd-card-snap-x')).toBe('');
    expect((box.children[0] as HTMLElement).style.getPropertyValue('--gd-card-snap')).toBe('0px');

    fixture.componentInstance.placed.set('a');
    await fixture.whenStable();
    expect(box.style.getPropertyValue('--gd-card-snap-x')).toBe('-0.25px');
    expect((box.children[0] as HTMLElement).style.getPropertyValue('--gd-card-snap')).toBe('-0.5px');

    left = 10.75;
    fixture.componentInstance.placed.set('b');
    await fixture.whenStable();
    expect(box.style.getPropertyValue('--gd-card-snap-x')).toBe('-0.75px');

    fixture.componentInstance.placed.set(null);
    await fixture.whenStable();
    expect(box.style.getPropertyValue('--gd-card-snap-x')).toBe('');
  });

  it('says with `rows` which row of cards each card is in, the first 0', async () => {
    properties['--gd-card-fit'] = 'rows';
    const { fixture, box, observer } = await render();
    // (two landscape cards in a box too narrow for both side by side: one row each)
    fixture.componentInstance.cards.set([{ horizontal: true }, { horizontal: true }]);
    observer.resize(150, 300);
    await fixture.whenStable();
    const lines = () =>
      Array.from(box.children, (child) => (child as HTMLElement).style.getPropertyValue('--gd-card-line'));
    expect(lines()).toEqual(['0', '1']);
    // (side by side in a wide box)
    observer.resize(1000, 300);
    await fixture.whenStable();
    expect(lines()).toEqual(['0', '0']);
    // Not with another fit
    properties['--gd-card-fit'] = 'contain';
    observer.resize(150, 300);
    await fixture.whenStable();
    expect(lines()).toEqual(['', '']);
  });

  it("sizes from an element's height rounded to a whole pixel, when the legacy group did", async () => {
    properties['--gd-card-fit'] = 'rows';
    const { fixture, box, observer } = await render();
    observer.resize(372, 472.4);
    await fixture.whenStable();
    const exact = cardHeight(box);
    // 472.4 + 10.3 = 482.7 rounds to 483: the box is taken as 472.7px high
    fixture.componentInstance.rounded.set(10.3);
    observer.resize(372, 472.4);
    await fixture.whenStable();
    expect(cardHeight(box)).not.toBe(exact);
  });
});
