import { Component, computed, inject, input } from '@angular/core';
import { CardPictures } from '../../../../core/cards/card-pictures.service';
import { CardViews } from '../../../../core/cards/card-views.service';
import { Sheet } from '../../../../core/game/phone/sheet';
import { GameSession } from '../../../../core/game/session/game-session.service';
import { GameCardViews } from '../../../../core/game/table/game-card-views';
import { NoImageCardComponent } from '../../../shared/no-image-card/no-image-card.component';
import { PhoneCardsComponent } from '../phone-cards.component';

/**
 * A card's details in the phone layout's sheet: its picture, big, and the cards under it (attached, stacked), whose
 * details open over it.
 *
 * DOM contract: `img.gd-phone-detail__image` (`data-horizontal`), and the cards under it in `gd-phone-cards`.
 */
@Component({
  selector: 'gd-phone-card-sheet',
  styleUrl: './phone-card-sheet.component.css',
  imports: [NoImageCardComponent, PhoneCardsComponent],
  template: `
    @if (detail(); as d) {
      @if (pictures.missing(d.image)) {
        <gd-no-image-card
          class="gd-phone-detail__image"
          [attr.data-horizontal]="d.horizontal ? '' : null"
          [blueprintId]="d.blueprintId"
          [name]="d.name"
        />
      } @else {
        <img
          class="gd-phone-detail__image"
          [attr.data-horizontal]="d.horizontal ? '' : null"
          [src]="d.image"
          alt=""
          draggable="false"
          (error)="pictures.fail(d.image)"
        />
      }
      @if (d.under.length > 0) {
        <h3>Under it ({{ d.under.length }})</h3>
        <gd-phone-cards class="gd-phone-sheet__cards" [cards]="d.under" />
      }
    }
  `,
})
export class PhoneCardSheetComponent {
  readonly sheet = input.required<Extract<Sheet, { kind: 'card' }>>();

  protected readonly pictures = inject(CardPictures);
  private readonly session = inject(GameSession);
  private readonly gameViews = inject(GameCardViews);
  private readonly cardViews = inject(CardViews);

  protected readonly detail = computed(() => {
    const sheet = this.sheet();
    const model = this.session.model();
    const card = sheet.cardId === null ? undefined : model.cards[sheet.cardId];
    const view = card
      ? this.gameViews.of(card)
      : this.cardViews.create({ ref: { hint: true }, blueprintId: sheet.blueprintId, zone: 'SPECIAL' });
    const under = card
      ? model.cardOrder
          .flatMap((id) => model.cards[id] ?? [])
          .filter((c) => c.attachedTo === card.id || c.stackedOn === card.id)
          .map((c) => ({ card: c, under: [] }))
      : [];
    return {
      image: view.imageUrl,
      blueprintId: view.blueprintId,
      name: view.name ?? null,
      horizontal: view.horizontal,
      under,
    };
  });
}
