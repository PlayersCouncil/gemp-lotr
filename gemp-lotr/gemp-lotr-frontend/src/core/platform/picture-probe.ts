import { DOCUMENT } from '@angular/common';
import { inject, Injectable } from '@angular/core';

/** Stops the calls PictureProbe.onReturn started. Calling it again does nothing. */
export type StopWatching = () => void;

/**
 * Asks the network for a picture out of sight, and tells when the player is back: the browser, behind a service, so
 * core can try a picture that didn't load again without drawing anything.
 */
@Injectable({ providedIn: 'root' })
export class PictureProbe {
  private readonly document = inject(DOCUMENT);
  private readonly window = this.document.defaultView;

  /** Whether the picture loads now. A picture that loads stays in the browser's cache, so an `<img>` then shows it. */
  load(url: string): Promise<boolean> {
    const window = this.window;
    if (!window || typeof window.Image !== 'function') {
      return Promise.resolve(false);
    }
    return new Promise((resolve) => {
      const image = new window.Image();
      image.onload = () => resolve(true);
      image.onerror = () => resolve(false);
      image.src = url;
    });
  }

  /** Whether asking now is of no use: nobody is looking at the page, or the browser says it has no connection. */
  get away(): boolean {
    return this.document.visibilityState === 'hidden' || this.window?.navigator.onLine === false;
  }

  /** Calls `back` each time the page is looked at again, and each time the browser says its connection is back. */
  onReturn(back: () => void): StopWatching {
    const window = this.window;
    const seen = () => {
      if (this.document.visibilityState !== 'hidden') {
        back();
      }
    };
    this.document.addEventListener('visibilitychange', seen);
    window?.addEventListener('online', back);
    let watching = true;
    return () => {
      if (watching) {
        watching = false;
        this.document.removeEventListener('visibilitychange', seen);
        window?.removeEventListener('online', back);
      }
    };
  }
}
