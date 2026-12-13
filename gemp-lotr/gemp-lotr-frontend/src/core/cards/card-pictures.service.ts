import { DestroyRef, inject, Injectable, signal } from '@angular/core';
import { PictureProbe } from '../platform/picture-probe';
import { type TimerHandle, Timers } from '../platform/timers';

/**
 * How long a picture that didn't load waits before it is asked for again: 30 seconds after it failed, then longer
 * each time it fails again, and every five minutes from the fourth time on. A picture the CDN does not have is so
 * asked for a few times an hour, not twice a minute, for as long as the page is open.
 */
export const PICTURE_RETRY_DELAYS_MS: readonly [number, ...number[]] = [30_000, 60_000, 120_000, 300_000];

/** A picture that didn't load, and where its next try stands. */
interface Retry {
  /** How many times it has been asked for again, and failed. */
  tries: number;
  /** The wait before the next try; null while it is being asked for, or waiting for the player to be back. */
  timer: TimerHandle | null;
  /** Whether it is being asked for right now. */
  asking: boolean;
}

/**
 * Which card pictures can't be shown. A card whose picture is missing is drawn as a "no image" card
 * (NoImageCardComponent) wherever it appears: one the image table has no picture for, and one whose picture didn't
 * load.
 *
 * A picture that didn't load is asked for again out of sight (PictureProbe), after the waits of
 * PICTURE_RETRY_DELAYS_MS, and its cards are drawn with it from the moment it loads: until then they stay "no image"
 * cards, never a picture that comes and goes. Nothing is asked while nobody looks at the page or the browser has no
 * connection; every failed picture is asked for at once when the player is back. A card the image table has no
 * picture for has nothing to ask for.
 */
@Injectable({ providedIn: 'root' })
export class CardPictures {
  private readonly probe = inject(PictureProbe);
  private readonly timers = inject(Timers);
  private readonly failed = signal<ReadonlySet<string>>(new Set());
  private readonly retries = new Map<string, Retry>();
  private closed = false;

  constructor() {
    const stop = this.probe.onReturn(() => this.askAll());
    inject(DestroyRef).onDestroy(() => {
      this.closed = true;
      stop();
      for (const retry of this.retries.values()) {
        this.timers.clear(retry.timer);
      }
      this.retries.clear();
    });
  }

  /** Whether a card with this picture is drawn as a "no image" card: it has none, or it didn't load. */
  missing(url: string | null | undefined): boolean {
    return !url || this.failed().has(url);
  }

  /** The picture didn't load (an `<img>`'s error): its cards are "no image" cards until it loads when asked again. */
  fail(url: string): void {
    if (!url || this.closed || this.failed().has(url)) {
      return;
    }
    this.failed.update((failed) => new Set(failed).add(url));
    const retry: Retry = { tries: 0, timer: null, asking: false };
    this.retries.set(url, retry);
    this.wait(url, retry);
  }

  /** Starts the wait before the picture's next try. */
  private wait(url: string, retry: Retry): void {
    const delay = PICTURE_RETRY_DELAYS_MS[retry.tries] ?? PICTURE_RETRY_DELAYS_MS.at(-1) ?? PICTURE_RETRY_DELAYS_MS[0];
    retry.timer = this.timers.after(delay, () => {
      retry.timer = null;
      this.ask(url, retry);
    });
  }

  /** Asks for the picture now, unless the player is away: it is then asked for when the player is back. */
  private ask(url: string, retry: Retry): void {
    if (retry.asking || this.probe.away) {
      return;
    }
    retry.asking = true;
    void this.probe.load(url).then((loaded) => {
      retry.asking = false;
      if (this.closed || this.retries.get(url) !== retry) {
        return;
      }
      if (loaded) {
        this.retries.delete(url);
        this.failed.update((failed) => {
          const left = new Set(failed);
          left.delete(url);
          return left;
        });
      } else {
        retry.tries++;
        this.wait(url, retry);
      }
    });
  }

  /** The player is back: every failed picture is asked for now, whatever was left of its wait. */
  private askAll(): void {
    for (const [url, retry] of this.retries) {
      if (!retry.asking) {
        this.timers.clear(retry.timer);
        retry.timer = null;
        this.ask(url, retry);
      }
    }
  }
}
