import { readServerResponse } from '../../../../testing/files';
import { TEST_CARD_IMAGES as table, testPicture } from '../../../../testing/card-images';
import { parseErrataCatalog } from './errata-catalog';
import { aspectOf, errataImages, errataPreview, LANDSCAPE, PORTRAIT } from './errata-images';
import { parseJson } from '../../../api/json';

describe('errata images', () => {
  const { entries } = parseErrataCatalog(parseJson(readServerResponse('errata.json')));
  const [gandalf, elf, playtest, site, , wraith, pipe] = entries;

  it('shows an errata beside its original (imageUrls)', () => {
    expect(errataImages(table, gandalf!)).toEqual({
      after: testPicture('EN/01/LOTR-EN01S045.1_card.jpg'),
      before: testPicture('EN/01/LOTR-EN01S045.0_card.jpg'),
      beforeVersion: 'original',
      hasPrevious: false,
    });
  });

  it('shows a card changed more than once beside its original or the version before, as asked', () => {
    expect(errataImages(table, elf!)).toEqual({
      after: testPicture('EN/01/LOTR-EN01S100.2_card.jpg'),
      before: testPicture('EN/01/LOTR-EN01S100.0_card.jpg'),
      beforeVersion: 'original',
      hasPrevious: true,
    });
    expect(errataImages(table, elf!, 'previous')).toMatchObject({
      before: testPicture('EN/01/LOTR-EN01S100.1_card.jpg'),
      beforeVersion: 'previous',
    });
  });

  it('shows the original when a card with only one earlier version is asked for its previous one', () => {
    expect(errataImages(table, gandalf!, 'previous')).toMatchObject({
      before: testPicture('EN/01/LOTR-EN01S045.0_card.jpg'),
      beforeVersion: 'original',
    });
  });

  it('shows an errata without a history beside its base card as it is drawn', () => {
    // the playtest errata of 1_100 has no picture of its own
    expect(errataImages(table, playtest!)).toEqual({
      after: '',
      before: testPicture('EN/01/LOTR-EN01S100.1_card.jpg'),
      beforeVersion: 'original',
      hasPrevious: false,
    });
  });

  it('finds a revised V-set card’s first image in its history, or none', () => {
    expect(errataImages(table, wraith!)).toMatchObject({
      after: testPicture('EN/V3/LOTR-ENV3S019.1_card.jpg'),
      before: testPicture('EN/V3/LOTR-ENV3S019.0_card.jpg'),
    });
    expect(errataImages(table, pipe!).before).toBeNull();
  });

  it('opens either side in the card preview, with its title (previewArgs)', () => {
    expect(errataPreview(table, gandalf!, 'before')).toEqual({
      blueprintId: '1_45',
      imageUrl: testPicture('EN/01/LOTR-EN01S045.0_card.jpg'),
      title: 'Gandalf, The Grey Wizard (original)',
    });
    expect(errataPreview(table, gandalf!, 'after')?.title).toBe('Gandalf, The Grey Wizard (PC errata)');
    expect(errataPreview(table, elf!, 'before', 'previous')).toMatchObject({
      imageUrl: testPicture('EN/01/LOTR-EN01S100.1_card.jpg'),
      title: 'Lórien Elf (previous version)',
    });
    expect(errataPreview(table, pipe!, 'before')).toBeNull();
  });

  it('takes sites as landscape until their image says otherwise', () => {
    expect(aspectOf(site!)).toBe(LANDSCAPE);
    expect(aspectOf(gandalf!)).toBe(PORTRAIT);
    expect(aspectOf(null)).toBe(PORTRAIT);
  });
});
