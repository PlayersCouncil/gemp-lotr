import { Injectable, signal } from '@angular/core';

/**
 * Which card pictures can't be shown. A card whose picture is missing is drawn as a "no image" card
 * (NoImageCardComponent) wherever it appears: one the image table has no picture for, and one whose picture didn't
 * load. A picture that failed stays failed until the page is loaded again, so a card isn't asked for over and over.
 */
@Injectable({ providedIn: 'root' })
export class CardPictures {
  private readonly failed = signal<ReadonlySet<string>>(new Set());

  /** Whether a card with this picture is drawn as a "no image" card: it has none, or it didn't load. */
  missing(url: string | null | undefined): boolean {
    return !url || this.failed().has(url);
  }

  /** The picture didn't load (an `<img>`'s error). */
  fail(url: string): void {
    if (url && !this.failed().has(url)) {
      this.failed.update((failed) => new Set(failed).add(url));
    }
  }
}
