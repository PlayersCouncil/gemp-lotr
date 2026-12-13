import { Component, input } from '@angular/core';

/** What the card says in place of its picture. */
export const NO_IMAGE_LABEL = 'No image';

/**
 * A card drawn without its picture (it has none, or it hasn't loaded yet: CardPictures, which keeps trying it): a card face that says so, with the
 * card's name where it is known and its blueprint ID, as text that can be selected and copied. Never the card back,
 * which would read as a face-down card. Put in the place of the card's `<img>`, with the image's class, so it is sized
 * and placed as the picture is; its text scales with it.
 *
 * DOM contract: `gd-no-image-card` holding `.gd-no-image-card__face` with `.gd-no-image-card__label`,
 * `.gd-no-image-card__name` (when the name is known) and `.gd-no-image-card__id`.
 */
@Component({
  selector: 'gd-no-image-card',
  styleUrl: './no-image-card.component.css',
  template: `
    <span class="gd-no-image-card__face">
      <span class="gd-no-image-card__label">{{ label }}</span>
      @if (name(); as name) {
        <span class="gd-no-image-card__name">{{ name }}</span>
      }
      <span class="gd-no-image-card__id">{{ blueprintId() }}</span>
    </span>
  `,
})
export class NoImageCardComponent {
  /** The card's blueprint ID, as the game names it ("1_12", "1_12*"). */
  readonly blueprintId = input.required<string>();
  /** "Title, Subtitle", or null when it isn't known. */
  readonly name = input<string | null>(null);
  protected readonly label = NO_IMAGE_LABEL;
}
