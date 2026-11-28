/** Test-only: a small card image table, so no spec depends on what lotrtcg-card-data holds today. */
import { CardImageTable } from '../core/cards/card-blueprint';

export const TEST_CDN = 'https://cdn.test/wiki/';
export const TEST_WIKI = 'https://wiki.test/wiki/';

/** The address the test table gives a picture path. */
export function testPicture(path: string): string {
  return `${TEST_CDN}original/${path}`;
}

/**
 * - 1_1, 1_2: plain Decipher cards (1_2 with a tengwar printing); 1_45 and 1_100 too, with PC errata 51_45 (first
 *   revision) and 51_100 (after a Decipher erratum, so with a previous version that isn't the original);
 * - 1_3: shown as Decipher's own erratum, so drawn with the errata marker;
 * - 1_319, 2_120: sites; 52_120: a site's PC erratum;
 * - 1_366: a promo with its own picture and its card's wiki page;
 * - 30_1: a Hobbit Draft Game card; 90_1, 91_1: Race to Mount Doom cards (no wiki page, so named);
 * - 103_19: a V-set card revised once; 101_5: one whose earlier picture isn't known;
 * - 9_99: a card with no picture.
 */
export const TEST_CARD_IMAGES: CardImageTable = {
  cdn: TEST_CDN,
  size: 'original/',
  wiki: TEST_WIKI,
  back: 'EN/00/LOTR-EN00S000.0_card.jpg',
  cards: {
    '1_1': { image: 'EN/01/LOTR-EN01S001.0_card.jpg', wiki: 'The_One_Ring,_Isildur%27s_Bane_(1R1)' },
    '1_2': {
      image: 'EN/01/LOTR-EN01S002.0_card.jpg',
      wiki: 'The_One_Ring,_The_Ruling_Ring_(1C2)',
      tengwar: 'TW/01/LOTR-TW01S002.0_card.jpg',
    },
    '1_3': {
      image: 'EN/01/LOTR-EN01S003.1_card.jpg',
      wiki: 'Axe_Strike_(1C3)',
      history: ['EN/01/LOTR-EN01S003.0_card.jpg'],
      errata: true,
    },
    '1_7': { image: 'EN/01/LOTR-EN01S007.0_card.jpg', wiki: 'Dwarf_Guard_(1C7)' },
    '1_12': { image: 'EN/01/LOTR-EN01S012.1_card.jpg', wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)', errata: true },
    '1_13': { image: 'EN/01/LOTR-EN01S013.0_card.jpg', wiki: 'Gimli,_Son_of_Gloin_(1R13)' },
    '1_45': { image: 'EN/01/LOTR-EN01S045.0_card.jpg', wiki: 'Gandalf,_The_Grey_Wizard_(1R45)' },
    '1_100': {
      image: 'EN/01/LOTR-EN01S100.1_card.jpg',
      wiki: 'Lorien_Elf_(1C100)',
      history: ['EN/01/LOTR-EN01S100.0_card.jpg'],
      errata: true,
    },
    '1_290': { image: 'EN/01/LOTR-EN01S290.0_card.jpg', wiki: 'Frodo,_Son_of_Drogo_(1R290)' },
    '1_319': { image: 'EN/01/LOTR-EN01S319.0_card.jpg', wiki: 'Bag_End_(1U319)' },
    '1_366': { image: 'EN/01/LOTR-EN01U298.0_card.jpg', wiki: 'Hobbit_Stealth_(1C298)' },
    '2_120': { image: 'EN/02/LOTR-EN02S120.0_card.jpg', wiki: 'Dwarrowdelf_Chamber_(2U120)' },
    '9_99': { name: 'Nameless Thing, Of the Deep' },
    '30_1': { image: 'EN/30/HDG-EN30S001.0_card.jpg', wiki: 'Ancestral_Knowledge_(30HDG1)' },
    '51_45': {
      image: 'EN/01/LOTR-EN01S045.1_card.jpg',
      wiki: 'Gandalf,_The_Grey_Wizard_(1R45)',
      history: ['EN/01/LOTR-EN01S045.0_card.jpg'],
      errata: true,
    },
    '51_100': {
      image: 'EN/01/LOTR-EN01S100.2_card.jpg',
      wiki: 'Lorien_Elf_(1C100)',
      history: ['EN/01/LOTR-EN01S100.0_card.jpg', 'EN/01/LOTR-EN01S100.1_card.jpg'],
      errata: true,
    },
    '52_120': {
      image: 'EN/02/LOTR-EN02S120.1_card.jpg',
      wiki: 'Dwarrowdelf_Chamber_(2U120)',
      history: ['EN/02/LOTR-EN02S120.0_card.jpg'],
      errata: true,
    },
    '90_1': { image: 'EN/90/LOTR-EN90S001.0_card.jpg', name: 'The Shire' },
    '91_1': { image: 'EN/91/LOTR-EN91S001.0_card.jpg', name: 'Race Text 91_1' },
    '100_1': { image: 'EN/V0/LOTR-ENV0S001.0_card.jpg', wiki: 'Rath_Dinen_(V0_1)' },
    '101_5': { image: 'EN/V1/LOTR-ENV1S005.1_card.jpg', wiki: 'Bilbo%27s_Pipe_(V1_5)' },
    '103_19': {
      image: 'EN/V3/LOTR-ENV3S019.1_card.jpg',
      wiki: 'Ulaire_Toldea,_Messenger_of_Morgul_(V3_19)',
      history: ['EN/V3/LOTR-ENV3S019.0_card.jpg'],
    },
  },
  local: { gl_theOneRing: '/gemp-lotr/images/cards/gl_theOneRing.png' },
  packs: {
    '(S)FotR - Booster': '/gemp-lotr/images/boosters/fotr_booster_selection.png',
    '(S)FotR - Starter': '/gemp-lotr/images/boosters/fotr_starter_selection.png',
    'FotR - Booster': '/gemp-lotr/images/boosters/fotr_booster.png',
    '2024 World Championship Invitation': 'https://cdn.test/wiki/other/2024-wc-invite.jpg',
  },
};
