import { DOCUMENT } from '@angular/common';
import { inject, Injectable, signal } from '@angular/core';
import { FoilPresentation, foilOverlayImage, readFoilPresentation } from '../cards/foil-presentation';
import { writeCookie } from './cookies';

/**
 * The player's foil setting, kept in the cookie the legacy page's game settings use ("foilPresentation"). Read from the
 * cookie once; a change made here applies at once to every view that reads it.
 */
@Injectable({ providedIn: 'root' })
export class FoilSetting {
  private readonly document = inject(DOCUMENT);

  /** How foil cards are drawn. */
  readonly presentation = signal<FoilPresentation>(readFoilPresentation(this.document.cookie));

  /** The image drawn over a foil card now, or null when foils are shown plain. */
  overlayImage(): string | null {
    return foilOverlayImage(this.presentation());
  }

  set(presentation: FoilPresentation): void {
    this.presentation.set(presentation);
    writeCookie(this.document, 'foilPresentation', presentation);
  }
}
