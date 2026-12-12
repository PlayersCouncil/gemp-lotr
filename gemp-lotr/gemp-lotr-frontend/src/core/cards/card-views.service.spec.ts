import { TestBed } from '@angular/core/testing';
import { FoilSetting } from '../platform/foil-setting';
import { CardImageService } from './card-image.service';
import { CardViews } from './card-views.service';
import { testPicture } from '../../testing/card-images';

describe('CardViews', () => {
  let foil: string | null = 'foil.png';
  beforeEach(() => {
    foil = 'foil.png';
    TestBed.configureTestingModule({
      providers: [CardViews, { provide: FoilSetting, useValue: { overlayImage: () => foil } }],
    });
  });

  const views = () => TestBed.inject(CardViews);

  it('takes what it can from the blueprint and keeps what the page gave', () => {
    const ref = { mine: true };
    expect(views().create({ ref, blueprintId: '1_2', zone: 'FREE_PEOPLE' })).toEqual({
      blueprintId: '1_2',
      zone: 'FREE_PEOPLE',
      ref,
      role: 'card',
      imageUrl: testPicture('EN/01/LOTR-EN01S002.0_card.jpg'),
      name: 'The One Ring, The Ruling Ring',
      horizontal: false,
      errata: false,
      foilImage: null,
      border: true,
      count: null,
      overlayImage: null,
      wholePixels: false,
    });
  });

  it("draws a foil with the player's foil layer, unless told not to", () => {
    expect(views().create({ ref: null, blueprintId: '1_2*', zone: null }).foilImage).toBe('foil.png');
    expect(views().create({ ref: null, blueprintId: '1_2*', zone: null, noFoil: true }).foilImage).toBeNull();
  });

  it('reads the foil setting as each card is drawn: a card drawn after it changes uses the new one', () => {
    const before = views().create({ ref: null, blueprintId: '1_2*', zone: null });
    foil = null;
    expect(views().create({ ref: null, blueprintId: '1_2*', zone: null }).foilImage).toBeNull();
    expect(before.foilImage).toBe('foil.png');
  });

  it('marks errata unless told not to', () => {
    expect(views().create({ ref: null, blueprintId: '51_2', zone: null }).errata).toBe(true);
    expect(views().create({ ref: null, blueprintId: '51_2', zone: null, noErrata: true }).errata).toBe(false);
  });

  it('gives packs no border unless told to, and resolves the overlay', () => {
    const pack = { ref: null, blueprintId: 'FotR - Booster', zone: 'pack' };
    expect(views().create(pack).border).toBe(false);
    expect(views().create({ ...pack, border: true }).border).toBe(true);
    expect(
      views().create({ ref: null, blueprintId: '1_319', zone: 'deck', overlayBlueprintId: '90_1' }).overlayImage,
    ).toBe(TestBed.inject(CardImageService).imageUrl('90_1'));
  });
});
