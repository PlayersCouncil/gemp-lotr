import { TestBed } from '@angular/core/testing';
import { PictureProbe } from '../platform/picture-probe';
import { CardPictures, PICTURE_RETRY_DELAYS_MS } from './card-pictures.service';

/** A stand-in for the browser: each picture asked for is answered when the test says so. */
class FakeProbe {
  away = false;
  /** The pictures asked for, in order. */
  readonly asked: string[] = [];
  watching = 0;
  private readonly answers = new Map<string, (loaded: boolean) => void>();
  private back: (() => void) | null = null;

  load(url: string): Promise<boolean> {
    this.asked.push(url);
    return new Promise((resolve) => this.answers.set(url, resolve));
  }

  onReturn(back: () => void): () => void {
    this.back = back;
    this.watching++;
    return () => {
      this.back = null;
      this.watching--;
    };
  }

  /** The picture asked for loads, or fails again. */
  async answer(url: string, loaded: boolean): Promise<void> {
    this.answers.get(url)!(loaded);
    this.answers.delete(url);
    await vi.advanceTimersByTimeAsync(0);
  }

  /** The player looks at the page again, or the connection is back. */
  returns(): void {
    this.back?.();
  }
}

describe('CardPictures', () => {
  let pictures: CardPictures;
  let probe: FakeProbe;
  const [FIRST, SECOND, THIRD, LAST] = PICTURE_RETRY_DELAYS_MS;

  beforeEach(() => {
    vi.useFakeTimers();
    probe = new FakeProbe();
    TestBed.configureTestingModule({ providers: [{ provide: PictureProbe, useValue: probe }] });
    pictures = TestBed.inject(CardPictures);
  });

  afterEach(() => vi.useRealTimers());

  it('counts a card with no picture, and one whose picture failed, as missing', () => {
    expect(pictures.missing('')).toBe(true);
    expect(pictures.missing(null)).toBe(true);
    expect(pictures.missing('a.jpg')).toBe(false);
    pictures.fail('a.jpg');
    pictures.fail('a.jpg');
    pictures.fail('');
    expect(pictures.missing('a.jpg')).toBe(true);
    expect(pictures.missing('b.jpg')).toBe(false);
  });

  it('waits 30 seconds, then a quarter of an hour in all before it settles at every five minutes', () => {
    expect(PICTURE_RETRY_DELAYS_MS).toEqual([30_000, 60_000, 120_000, 300_000]);
  });

  it('asks for a failed picture again after the first wait, and shows it from the moment it loads', async () => {
    pictures.fail('a.jpg');
    await vi.advanceTimersByTimeAsync(FIRST - 1);
    expect(probe.asked).toEqual([]);
    await vi.advanceTimersByTimeAsync(1);
    expect(probe.asked).toEqual(['a.jpg']);
    // Still a "no image" card while it is being asked for: nothing comes and goes
    expect(pictures.missing('a.jpg')).toBe(true);

    await probe.answer('a.jpg', true);
    expect(pictures.missing('a.jpg')).toBe(false);
    // And it is left alone from then on
    await vi.advanceTimersByTimeAsync(10 * LAST);
    expect(probe.asked).toEqual(['a.jpg']);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('waits longer each time a picture fails again, then asks every five minutes', async () => {
    pictures.fail('gone.jpg');
    await vi.advanceTimersByTimeAsync(FIRST);
    expect(probe.asked).toHaveLength(1);
    await probe.answer('gone.jpg', false);
    expect(pictures.missing('gone.jpg')).toBe(true);

    await vi.advanceTimersByTimeAsync(SECOND - 1);
    expect(probe.asked).toHaveLength(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(probe.asked).toHaveLength(2);
    await probe.answer('gone.jpg', false);

    await vi.advanceTimersByTimeAsync(THIRD);
    expect(probe.asked).toHaveLength(3);
    await probe.answer('gone.jpg', false);

    for (const asked of [4, 5, 6]) {
      await vi.advanceTimersByTimeAsync(LAST - 1);
      expect(probe.asked).toHaveLength(asked - 1);
      await vi.advanceTimersByTimeAsync(1);
      expect(probe.asked).toHaveLength(asked);
      await probe.answer('gone.jpg', false);
    }
    expect(pictures.missing('gone.jpg')).toBe(true);
  });

  it('asks once for a picture however many of its cards failed, and never for a card with no picture', async () => {
    pictures.fail('a.jpg');
    pictures.fail('a.jpg');
    pictures.fail('');
    await vi.advanceTimersByTimeAsync(FIRST / 2);
    pictures.fail('a.jpg');
    await vi.advanceTimersByTimeAsync(FIRST / 2);
    expect(probe.asked).toEqual(['a.jpg']);
    // An answer that is slow in coming is waited for, not asked for again
    await vi.advanceTimersByTimeAsync(10 * LAST);
    expect(probe.asked).toEqual(['a.jpg']);
  });

  it('keeps each picture to its own waits', async () => {
    pictures.fail('a.jpg');
    await vi.advanceTimersByTimeAsync(FIRST - 10_000);
    pictures.fail('b.jpg');
    await vi.advanceTimersByTimeAsync(10_000);
    expect(probe.asked).toEqual(['a.jpg']);
    await probe.answer('a.jpg', true);
    await vi.advanceTimersByTimeAsync(FIRST - 10_000);
    expect(probe.asked).toEqual(['a.jpg', 'b.jpg']);
    expect(pictures.missing('a.jpg')).toBe(false);
    expect(pictures.missing('b.jpg')).toBe(true);
  });

  it('asks nothing while the player is away, and asks for every failed picture at once when the player is back', async () => {
    pictures.fail('a.jpg');
    pictures.fail('b.jpg');
    probe.away = true;
    await vi.advanceTimersByTimeAsync(10 * LAST);
    expect(probe.asked).toEqual([]);
    expect(vi.getTimerCount()).toBe(0);

    probe.away = false;
    probe.returns();
    expect(probe.asked).toEqual(['a.jpg', 'b.jpg']);
    await probe.answer('a.jpg', true);
    await probe.answer('b.jpg', false);
    expect(pictures.missing('a.jpg')).toBe(false);
    // The one that failed again goes on with its waits, where it had got to
    await vi.advanceTimersByTimeAsync(SECOND - 1);
    expect(probe.asked).toHaveLength(2);
    await vi.advanceTimersByTimeAsync(1);
    expect(probe.asked).toEqual(['a.jpg', 'b.jpg', 'b.jpg']);
  });

  it('asks at once when the player is back before a wait is over, and not a second time when the wait would have ended', async () => {
    pictures.fail('a.jpg');
    await vi.advanceTimersByTimeAsync(FIRST / 3);
    probe.returns();
    expect(probe.asked).toEqual(['a.jpg']);
    await vi.advanceTimersByTimeAsync(FIRST);
    expect(probe.asked).toEqual(['a.jpg']);
    // Coming back again while it is being asked for asks nothing more
    probe.returns();
    expect(probe.asked).toEqual(['a.jpg']);
  });

  it('stays quiet when the player is back and the browser still has no connection', async () => {
    pictures.fail('a.jpg');
    probe.away = true;
    probe.returns();
    expect(probe.asked).toEqual([]);
    probe.away = false;
    probe.returns();
    expect(probe.asked).toEqual(['a.jpg']);
  });

  it('starts from the first wait when a picture that had loaded fails again', async () => {
    pictures.fail('a.jpg');
    await vi.advanceTimersByTimeAsync(FIRST);
    await probe.answer('a.jpg', false);
    await vi.advanceTimersByTimeAsync(SECOND);
    await probe.answer('a.jpg', true);
    expect(pictures.missing('a.jpg')).toBe(false);

    pictures.fail('a.jpg');
    expect(pictures.missing('a.jpg')).toBe(true);
    await vi.advanceTimersByTimeAsync(FIRST);
    expect(probe.asked).toEqual(['a.jpg', 'a.jpg', 'a.jpg']);
  });

  it('asks for nothing more once the app is closed, and takes a late answer for nothing', async () => {
    pictures.fail('a.jpg');
    pictures.fail('b.jpg');
    await vi.advanceTimersByTimeAsync(FIRST / 2);
    probe.returns();
    expect(probe.asked).toEqual(['a.jpg', 'b.jpg']);
    pictures.fail('c.jpg');
    expect(probe.watching).toBe(1);

    TestBed.resetTestingModule();
    expect(probe.watching).toBe(0);
    expect(vi.getTimerCount()).toBe(0);
    await probe.answer('a.jpg', false);
    await probe.answer('b.jpg', true);
    await vi.advanceTimersByTimeAsync(10 * LAST);
    expect(probe.asked).toEqual(['a.jpg', 'b.jpg']);
    expect(pictures.missing('b.jpg')).toBe(true);
    pictures.fail('d.jpg');
    expect(pictures.missing('d.jpg')).toBe(false);
  });
});
