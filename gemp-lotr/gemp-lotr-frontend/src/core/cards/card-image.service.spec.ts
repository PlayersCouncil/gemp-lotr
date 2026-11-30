import { TestBed } from '@angular/core/testing';
import { TEST_WIKI, testPicture } from '../../testing/card-images';
import { CardImageService } from './card-image.service';

/** Against the test card image table (src/testing/card-images.ts). */
describe('CardImageService', () => {
  let service: CardImageService;

  beforeEach(() => {
    service = TestBed.inject(CardImageService);
  });

  it("takes a card's picture and wiki page from the image table", () => {
    const image = service.resolve('1_2');
    expect(image.imageUrl).toBe(testPicture('EN/01/LOTR-EN01S002.0_card.jpg'));
    expect(image.backSideImageUrl).toBe(testPicture('EN/00/LOTR-EN00S000.0_card.jpg'));
    expect(image).toMatchObject({ foil: false, tengwar: false, errata: false, horizontal: false });
    expect(image.wikiUrl).toBe(`${TEST_WIKI}The_One_Ring,_The_Ruling_Ring_(1C2)`);
    expect(image.name).toBe('The One Ring, The Ruling Ring');
  });

  it('understands foil and tengwar markers', () => {
    expect(service.resolve('1_2*')).toMatchObject({ foil: true, bareBlueprint: '1_2' });
    expect(service.resolve('1_2T')).toMatchObject({
      tengwar: true,
      bareBlueprint: '1_2',
      imageUrl: testPicture('TW/01/LOTR-TW01S002.0_card.jpg'),
    });
  });

  it("shows a tengwar card without a tengwar picture as the card's own", () => {
    expect(service.resolve('1_1T')).toMatchObject({
      tengwar: true,
      imageUrl: testPicture('EN/01/LOTR-EN01S001.0_card.jpg'),
    });
  });

  it('marks errata sets and the cards the table says are errata printings', () => {
    expect(service.resolve('1_3')).toMatchObject({
      errata: true,
      imageUrl: testPicture('EN/01/LOTR-EN01S003.1_card.jpg'),
    });
    expect(service.resolve('51_45').errata).toBe(true);
    // a revised V-set card is no errata of a printed card
    expect(service.resolve('103_19').errata).toBe(false);
  });

  it('gives every card with a wiki page its link, a promo its card’s', () => {
    expect(service.resolve('30_1')).toMatchObject({
      imageUrl: testPicture('EN/30/HDG-EN30S001.0_card.jpg'),
      wikiUrl: `${TEST_WIKI}Ancestral_Knowledge_(30HDG1)`,
    });
    expect(service.resolve('1_366')).toMatchObject({
      imageUrl: testPicture('EN/01/LOTR-EN01U298.0_card.jpg'),
      wikiUrl: `${TEST_WIKI}Hobbit_Stealth_(1C298)`,
    });
    expect(service.resolve('90_1')).toMatchObject({ wikiUrl: null, name: 'The Shire' });
  });

  it('names a card from its wiki page, as the wiki writes it', () => {
    expect(service.resolve('1_1').name).toBe("The One Ring, Isildur's Bane");
    expect(service.resolve('101_5').name).toBe("Bilbo's Pipe");
  });

  it('has no picture for a card the table has none for, only its name', () => {
    expect(service.resolve('9_99')).toMatchObject({ imageUrl: '', name: 'Nameless Thing, Of the Deep', wikiUrl: null });
    expect(service.resolve('19_999')).toMatchObject({ imageUrl: '', name: null, wikiUrl: null });
  });

  it('shows sites horizontally except in zones that keep cards upright', () => {
    expect(service.resolve('1_319').horizontal).toBe(true);
    expect(service.resolve('1_319', 'DECK').horizontal).toBe(false);
  });

  it('draws every Future Prize (set 404) the same', () => {
    expect(service.resolve('404_1')).toMatchObject({
      placeholder: true,
      imageUrl: '/gemp-lotr/images/future_prize.jpg',
    });
  });

  it("resolves product pictures and Gemp's own, a whole address as it is", () => {
    expect(service.resolve('(S)FotR - Starter')).toMatchObject({
      pack: true,
      imageUrl: '/gemp-lotr/images/boosters/fotr_starter_selection.png',
    });
    expect(service.resolve('2024 World Championship Invitation').imageUrl).toBe(
      'https://cdn.test/wiki/other/2024-wc-invite.jpg',
    );
    expect(service.resolve('gl_theOneRing').imageUrl).toBe('/gemp-lotr/images/cards/gl_theOneRing.png');
  });

  it('shows the rules card without a back', () => {
    expect(service.resolve('rules')).toMatchObject({ imageUrl: '/gemp-lotr/images/rules.jpg', backSideImageUrl: '' });
  });
});
