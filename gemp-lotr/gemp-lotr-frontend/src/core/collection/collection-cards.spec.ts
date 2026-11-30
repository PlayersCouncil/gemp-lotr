import { TestBed } from '@angular/core/testing';
import { CardViews } from '../cards/card-views.service';
import { FoilSetting } from '../platform/foil-setting';
import { collectionCards } from './collection-cards';
import { testPicture } from '../../testing/card-images';

describe('collectionCards', () => {
  beforeEach(() =>
    TestBed.configureTestingModule({
      providers: [CardViews, { provide: FoilSetting, useValue: { overlayImage: () => '/gemp-lotr/images/holo.jpg' } }],
    }),
  );

  const options = () => ({
    views: TestBed.inject(CardViews),
    available: (_: string, count: number) => count - 1,
  });

  it('is empty before a page has loaded', () => {
    expect(collectionCards(null, options())).toEqual([]);
  });

  it('puts packs first and gives each item its role, image, border and count', () => {
    const cards = collectionCards(
      {
        total: 5,
        items: [
          { kind: 'card', blueprintId: '1_2*', count: 3, side: 'FREE_PEOPLE', group: 'fp' },
          { kind: 'pack', blueprintId: 'FotR - Booster', count: 2, selection: null },
          { kind: 'card', blueprintId: '404_1', count: 1, side: null, group: null },
          { kind: 'card', blueprintId: '1_319', count: 1, side: null, group: null },
          { kind: 'pack', blueprintId: '(S)FotR - Starter', count: 1, selection: ['1_1'] },
        ],
      },
      options(),
    );
    expect(cards.map((card) => [card.role, card.ref.blueprintId, card.count, card.border])).toEqual([
      ['pack', 'FotR - Booster', 2, false],
      ['selection', '(S)FotR - Starter', 1, false],
      ['card', '1_2*', 2, true],
      ['placeholder', '404_1', 1, true],
      ['card', '1_319', 0, true],
    ]);
    expect(cards.map((card) => card.ref.kind === 'collection' && card.ref.role)).toEqual([
      'pack',
      'selection',
      'card',
      'placeholder',
      'card',
    ]);
    expect(cards[2].foilImage).toBe('/gemp-lotr/images/holo.jpg');
    expect(cards[2].imageUrl).toBe(testPicture('EN/01/LOTR-EN01S002.0_card.jpg'));
    expect(cards[3].foilImage).toBeNull();
    expect(cards[4].horizontal).toBe(true);
  });
});
