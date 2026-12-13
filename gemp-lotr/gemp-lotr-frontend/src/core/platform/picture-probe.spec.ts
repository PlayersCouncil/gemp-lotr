import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { PictureProbe } from './picture-probe';

/** A stand-in for the browser's Image: it loads or fails when the test says so. */
class FakeImage {
  static made: FakeImage[] = [];
  onload: (() => void) | null = null;
  onerror: (() => void) | null = null;
  src = '';
  constructor() {
    FakeImage.made.push(this);
  }
}

/** A stand-in for the page and its window, with their listeners. */
function fakePage() {
  const listeners = new Map<string, Set<() => void>>();
  const target = () => ({
    addEventListener: (type: string, listener: () => void) => {
      listeners.set(type, (listeners.get(type) ?? new Set()).add(listener));
    },
    removeEventListener: (type: string, listener: () => void) => {
      listeners.get(type)?.delete(listener);
    },
  });
  const window = { ...target(), Image: FakeImage, navigator: { onLine: true } };
  const document = { ...target(), visibilityState: 'visible', defaultView: window };
  const fire = (type: string) => [...(listeners.get(type) ?? [])].forEach((listener) => listener());
  const listening = () => [...listeners.values()].reduce((count, set) => count + set.size, 0);
  return { document, window, fire, listening };
}

describe('PictureProbe', () => {
  let page: ReturnType<typeof fakePage>;
  let probe: PictureProbe;

  beforeEach(() => {
    FakeImage.made = [];
    page = fakePage();
    TestBed.configureTestingModule({ providers: [{ provide: DOCUMENT, useValue: page.document }] });
    probe = TestBed.inject(PictureProbe);
  });

  it('asks for the picture with an image of its own, and says whether it loaded', async () => {
    const first = probe.load('a.jpg');
    const second = probe.load('b.jpg');
    expect(FakeImage.made.map((image) => image.src)).toEqual(['a.jpg', 'b.jpg']);
    FakeImage.made[0].onload!();
    FakeImage.made[1].onerror!();
    await expect(first).resolves.toBe(true);
    await expect(second).resolves.toBe(false);
  });

  it('says a picture did not load where there is no browser to ask', async () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [{ provide: DOCUMENT, useValue: { ...page.document, defaultView: null } }],
    });
    await expect(TestBed.inject(PictureProbe).load('a.jpg')).resolves.toBe(false);
  });

  it('is away while the page is hidden, and while the browser has no connection', () => {
    expect(probe.away).toBe(false);
    page.document.visibilityState = 'hidden';
    expect(probe.away).toBe(true);
    page.document.visibilityState = 'visible';
    page.window.navigator.onLine = false;
    expect(probe.away).toBe(true);
    page.window.navigator.onLine = true;
    expect(probe.away).toBe(false);
  });

  it('tells when the page is looked at again and when the connection is back, until told to stop', () => {
    const back = vi.fn();
    const stop = probe.onReturn(back);

    page.document.visibilityState = 'hidden';
    page.fire('visibilitychange');
    expect(back).not.toHaveBeenCalled();
    page.document.visibilityState = 'visible';
    page.fire('visibilitychange');
    expect(back).toHaveBeenCalledTimes(1);
    page.fire('online');
    expect(back).toHaveBeenCalledTimes(2);

    stop();
    stop();
    expect(page.listening()).toBe(0);
    page.fire('visibilitychange');
    page.fire('online');
    expect(back).toHaveBeenCalledTimes(2);
  });
});
