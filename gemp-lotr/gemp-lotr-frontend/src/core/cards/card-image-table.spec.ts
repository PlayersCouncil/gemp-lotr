import { mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import { CardImageTable } from './card-blueprint';

/**
 * How the card image table is built (scripts/card-data): from lotrtcg-card-data's records, blueprintMapping.txt, the
 * card definitions and Gemp's own pictures; and how the snapshot of lotrtcg-card-data it is built from is kept.
 */

interface Built {
  table: CardImageTable;
  report: {
    records: number;
    namedPictures: number;
    listedCopies: number;
    cardsPictures: number;
    conventional: number;
    noPicture: string[];
    notes: string[];
  };
}
interface Builder {
  buildCardImages(input: {
    cards: unknown[];
    locations: unknown;
    definitions: Map<string, { title: string | null; subtitle: string | null }>;
    copies: { copy: string; card: string; picture: string | null }[];
    gemp: unknown;
  }): Built;
  parseMapping(text: string): { copy: string; card: string; picture: string | null }[];
  picturePath(wikiId: string): string;
}
interface Snapshots {
  DEFAULT_SOURCE: string;
  pullSnapshot(options: {
    source: string;
    dir: string;
    log: { warn(message: string): void };
    offline?: boolean;
  }): Promise<{
    status: 'updated' | 'current' | 'kept';
    version: { contentHash: string };
  }>;
  readSnapshot(dir: string): { version: { contentHash: string }; cards: { id: string }[]; locations: unknown };
  snapshotVersion(dir: string): { contentHash: string } | null;
  folderSource(folder: string): string;
}
interface Extract {
  bringCardData(options: {
    source: string;
    dir: string;
    imagesFile: string;
    log: { log(message: string): void; warn(message: string): void };
  }): Promise<boolean>;
}

const script = <T>(name: string): Promise<T> =>
  import(/* @vite-ignore */ pathToFileURL(resolve(process.cwd(), 'scripts/card-data', name)).href) as Promise<T>;

/** lotrtcg-card-data's locations.json: the addresses its paths follow. */
const LOCATIONS = { wiki: 'https://wiki.example/wiki', images: 'https://cdn.example/wiki' };
const CDN = 'https://cdn.example/wiki/';
const WIKI = 'https://wiki.example/wiki/';
const picture = (path: string) => ({ '1x': `/1X/${path}` });
const GEMP = {
  cardBack: 'LOTR-EN00S000.0',
  decipherSets: [[0, 19]],
  conventionalSets: [[90, 94]],
  unlistedSets: [[404, 404]],
  local: { gl_theOneRing: '/gemp-lotr/images/cards/gl_theOneRing.png' },
  packs: { 'FotR - Booster': '/gemp-lotr/images/boosters/fotr_booster.png' },
};

/**
 * Gimli: printed, errata'd by Decipher, then by the PC (51_12); with a tengwar printing, a PC art card (1_366) and a
 * prize picture under the card's own ID.
 */
const GIMLI = {
  id: 'LOTR-EN01S012',
  gemp_id: '1_12',
  wiki: '/Gimli,_Dwarf_of_Erebor_(1U12)',
  revs: [
    { revision: 0, fields: { title: 'Gimli' }, images: picture('EN/01/LOTR-EN01S012.0_card.jpg') },
    { revision: 1, issuer: 'Decipher', fields: {}, images: picture('EN/01/LOTR-EN01S012.1_card.jpg') },
    { revision: 2, issuer: 'PC', gemp_id: '51_12', fields: {}, images: picture('EN/01/LOTR-EN01S012.2_card.jpg') },
  ],
  lang: {
    DE: { images: picture('DE/01/LOTR-DE01S012.0_card.jpg') },
    TW: { images: { ...picture('TW/01/LOTR-TW01S012.0_card.jpg'), foil: '/1X/TW/01/LOTR-TW01F012.0_card.jpg' } },
    // German Tengwar is another language's printing, not the card's tengwar one
    TG: { images: picture('TG/01/LOTR-TG01S012.0_card.jpg') },
    PL: {},
  },
  reprints: ['LOTR-EN00S012', 'LOTR-EN00S014', 'LOTR-EN01M012', 'LOTR-DE00T012'],
  alts: [
    // the second art card named LOTR-EN01U012: its picture's name has the revision
    { id: 'LOTR-EN01U012', revision: 2, gemp_id: '1_366', images: picture('EN/01/LOTR-EN01U012.2_card.jpg') },
    // a prize picture of the card itself is no copy
    { id: 'LOTR-EN01A012', gemp_id: '1_12', wiki: '/Gimli_(1A12)', images: picture('EN/01/LOTR-EN01A012.0_card.jpg') },
  ],
};
/** Its promo: a reprint, a record of its own with the ID of Gemp's copy and a page of its own. */
const GIMLI_PROMO = {
  id: 'LOTR-EN00S012',
  reprintOf: 'LOTR-EN01S012',
  gemp_id: '0_12',
  wiki: '/Gimli_(0P12)',
  revs: [{ revision: 0, fields: { lore: null }, images: picture('EN/00/LOTR-EN00S012.0_card.jpg') }],
};
/** Another promo, whose mapping line names a later picture than the card data lists. */
const GIMLI_PROMO_2 = {
  id: 'LOTR-EN00S014',
  reprintOf: 'LOTR-EN01S012',
  gemp_id: '0_14',
  wiki: '/Gimli_(0P14)',
  revs: [{ revision: 0, images: picture('EN/00/LOTR-EN00S014.0_card.jpg') }],
};
/** Its mega-sized printing, which Gemp has no copy of: it carries the card's own ID. */
const GIMLI_MEGA = {
  id: 'LOTR-EN01M012',
  reprintOf: 'LOTR-EN01S012',
  gemp_id: '1_12',
  wiki: '/Gimli_(1M12)',
  revs: [{ revision: 0, images: picture('EN/01/LOTR-EN01M012.0_card.jpg') }],
};
/** A tournament foil printed only in German, which Gemp has a copy of: a reprint with no picture of its own. */
const GIMLI_GERMAN_FOIL = {
  id: 'LOTR-DE00T012',
  reprintOf: 'LOTR-EN01S012',
  gemp_id: '0_15',
  revs: [{ revision: 0 }],
  lang: { DE: { images: picture('DE/00/LOTR-DE00T012.0_card.jpg') } },
};
/** A V-set card the PC revised once, with no picture of its first printing. */
const HOSPITALITY = {
  id: 'LOTR-ENV1S001',
  gemp_id: '101_1',
  wiki: '/Hospitality_of_the_Dwarves_(V1_1)',
  revs: [
    { revision: 0, fields: { title: 'Hospitality of the Dwarves' } },
    { revision: 1, issuer: 'PC', fields: {}, images: picture('EN/V1/LOTR-ENV1S001.1_card.jpg') },
  ],
};
/** Decipher changed its text twice and printed only the second; its tengwar printing is known by a foil scan alone. */
const ORC_BANNER = {
  id: 'LOTR-EN01S263',
  gemp_id: '1_263',
  wiki: '/Orc_Banner_(1R263)',
  revs: [
    { revision: 0, fields: { title: 'Orc Banner' }, images: picture('EN/01/LOTR-EN01S263.0_card.jpg') },
    { revision: 1, issuer: 'Decipher', fields: {} },
    { revision: 2, issuer: 'Decipher', fields: {}, images: picture('EN/01/LOTR-EN01S263.2_card.jpg') },
  ],
  lang: { TW: { images: picture('TW/01/LOTR-TW01F263.0_card.jpg') } },
};
/** Decipher changed its text and never printed the change; it has a German Tengwar printing and no tengwar one. */
const QUICKBEAM = {
  id: 'LOTR-EN06S033',
  gemp_id: '6_33',
  wiki: '/Quickbeam,_Bregalad_(6C33)',
  revs: [
    { revision: 0, fields: { title: 'Quickbeam' }, images: picture('EN/06/LOTR-EN06S033.0_card.jpg') },
    { revision: 1, issuer: 'Decipher', fields: {} },
  ],
  lang: { TG: { images: picture('TG/06/LOTR-TG06S033.0_card.jpg') } },
};
/**
 * Gemp plays it with a correction of its own; the PC then revised it, with no blueprint for that yet; and Gemp
 * corrected the text again, with no picture.
 */
const DEPART_SILENTLY = {
  id: 'LOTR-EN03S031',
  gemp_id: '3_31',
  wiki: '/Depart_Silently_(3C31)',
  revs: [
    { revision: 0, fields: { title: 'Depart Silently' }, images: picture('EN/03/LOTR-EN03S031.0_card.jpg') },
    { revision: 1, issuer: 'Gemp', fields: {}, images: picture('EN/03/LOTR-EN03S031.1_card.jpg') },
    { revision: 2, issuer: 'PC', fields: {}, images: picture('EN/03/LOTR-EN03S031.2_card.jpg') },
    { revision: 3, issuer: 'Gemp', fields: {} },
  ],
};
/** A card the wiki has no picture of, and a wiki card Gemp does not have. */
const UNPICTURED = {
  id: 'LOTR-EN01S013',
  gemp_id: '1_13',
  wiki: '/Gimli,_Son_of_Gloin_(1R13)',
  revs: [{ revision: 0, fields: {} }],
};
const NOT_IN_GEMP = {
  id: 'LOTR-EN00D001',
  wiki: '/Some_Dealer_Card_(0D1)',
  revs: [{ revision: 0, fields: {}, images: picture('EN/00/LOTR-EN00D001.0_card.jpg') }],
};
/**
 * Printed as 18U58, the wiki's card and Gemp's 18_58; Gemp's blueprint for it is 17_35, the card as first laid out,
 * never printed: the card itself under another Gemp ID, with no picture of its own.
 */
const SOLDIERS_CACHE = {
  id: 'LOTR-EN18S058',
  gemp_id: '18_58',
  wiki: "/Soldier's_Cache_(18U58)",
  revs: [{ revision: 0, fields: { title: "Soldier's Cache" }, images: picture('EN/18/LOTR-EN18S058.0_card.jpg') }],
  alts: [{ gemp_id: '17_35' }],
};
const CARDS = [
  GIMLI,
  GIMLI_PROMO,
  GIMLI_PROMO_2,
  GIMLI_MEGA,
  GIMLI_GERMAN_FOIL,
  HOSPITALITY,
  ORC_BANNER,
  QUICKBEAM,
  DEPART_SILENTLY,
  UNPICTURED,
  NOT_IN_GEMP,
  SOLDIERS_CACHE,
];

describe('the card image table', () => {
  let builder: Builder;
  let built: Built;
  const build = (cards: unknown[], locations: unknown = LOCATIONS) =>
    builder.buildCardImages({ cards, locations, definitions: new Map(), copies: [], gemp: GEMP });

  beforeAll(async () => {
    builder = await script<Builder>('card-images.mjs');
    built = builder.buildCardImages({
      cards: CARDS,
      locations: LOCATIONS,
      definitions: new Map([
        ['1_12', { title: 'Gimli', subtitle: 'Dwarf of Erebor' }],
        ['1_14', { title: 'Greatest Kingdom of My People', subtitle: null }],
        ['90_1', { title: 'The Shire', subtitle: null }],
        ['404_0', { title: 'Future Prize', subtitle: null }],
      ]),
      copies: builder.parseMapping(
        [
          '# promos',
          '0_12,1_12',
          '0_14,1_12,LOTR-EN00S014.1',
          '1_366,1_12,LOTR-EN01U012.2',
          '1_367,1_12,LOTR-EN01U013.0',
          '0_99,1_12',
          '0_15,1_12',
          '0_98,7_7',
          'gl_theOneRing,1_2',
          '',
        ].join('\n'),
      ),
      gemp: GEMP,
    });
  });

  it('says where the pictures and the wiki are, and the card back', () => {
    expect(built.table).toMatchObject({
      cdn: CDN,
      size: '1X/',
      wiki: WIKI,
      back: 'EN/00/LOTR-EN00S000.0_card.jpg',
      local: GEMP.local,
      packs: GEMP.packs,
    });
  });

  it("shows a Decipher card with Decipher's errata and not the PC's, its tengwar printing and its earlier versions", () => {
    expect(built.table.cards['1_12']).toEqual({
      image: 'EN/01/LOTR-EN01S012.1_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
      tengwar: 'TW/01/LOTR-TW01S012.0_card.jpg',
      history: ['EN/01/LOTR-EN01S012.0_card.jpg'],
      // a later revision of a Decipher card's standard picture
      errata: true,
    });
  });

  it('shows a PC erratum as the revision that carries its ID, with the versions before it', () => {
    expect(built.table.cards['51_12']).toEqual({
      image: 'EN/01/LOTR-EN01S012.2_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
      history: ['EN/01/LOTR-EN01S012.0_card.jpg', 'EN/01/LOTR-EN01S012.1_card.jpg'],
      errata: true,
    });
  });

  it('shows a card of another set with every revision, keeping the place of a version that has no picture', () => {
    expect(built.table.cards['101_1']).toEqual({
      image: 'EN/V1/LOTR-ENV1S001.1_card.jpg',
      wiki: 'Hospitality_of_the_Dwarves_(V1_1)',
      history: [null],
    });
  });

  it('shows the nearest earlier picture of a revision that was never printed', () => {
    // the latest revision has none: the card is drawn as first printed, so with no earlier versions and no marker
    expect(built.table.cards['6_33']).toEqual({
      image: 'EN/06/LOTR-EN06S033.0_card.jpg',
      wiki: 'Quickbeam,_Bregalad_(6C33)',
    });
    // one in between has none: its place is kept among the earlier versions
    expect(built.table.cards['1_263']).toEqual({
      image: 'EN/01/LOTR-EN01S263.2_card.jpg',
      wiki: 'Orc_Banner_(1R263)',
      history: ['EN/01/LOTR-EN01S263.0_card.jpg', null],
      errata: true,
    });
  });

  it('takes a tengwar printing only from its standard picture, not from a foil scan or from German Tengwar', () => {
    expect(built.table.cards['1_263']).not.toHaveProperty('tengwar');
    expect(built.table.cards['6_33']).not.toHaveProperty('tengwar');
  });

  it("shows a Decipher card with Gemp's corrections too, and never by a PC revision's picture", () => {
    // its last revision is Gemp's and has no picture: the nearest earlier one it has under this ID is Gemp's first
    expect(built.table.cards['3_31']).toEqual({
      image: 'EN/03/LOTR-EN03S031.1_card.jpg',
      wiki: 'Depart_Silently_(3C31)',
      history: ['EN/03/LOTR-EN03S031.0_card.jpg'],
      errata: true,
    });
  });

  it("gives a copy the picture lotrtcg-card-data has under the copy's ID: a reprint's, or an art card's", () => {
    const { cards } = built.table;
    // a reprint: its own picture and page
    expect(cards['0_12']).toEqual({ image: 'EN/00/LOTR-EN00S012.0_card.jpg', wiki: 'Gimli_(0P12)' });
    // an art card (an alt of its card): its own picture, its card's page
    expect(cards['1_366']).toEqual({ image: 'EN/01/LOTR-EN01U012.2_card.jpg', wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)' });
    // a printing under the card's own ID is no copy: the ID shows the card
    expect(cards['1_12'].image).toBe('EN/01/LOTR-EN01S012.1_card.jpg');
  });

  it('follows lotrtcg-card-data where the mapping names another picture, and says so', () => {
    expect(built.table.cards['0_14']).toEqual({ image: 'EN/00/LOTR-EN00S014.0_card.jpg', wiki: 'Gimli_(0P14)' });
    expect(built.report.notes).toEqual([
      '0_14: blueprintMapping.txt names LOTR-EN00S014.1, lotrtcg-card-data lists EN/00/LOTR-EN00S014.0_card.jpg; ' +
        "the card data's is used",
    ]);
  });

  it("gives a copy lotrtcg-card-data does not know the picture its mapping line names, else its card's", () => {
    const { cards } = built.table;
    expect(cards['1_367']).toEqual({ image: 'EN/01/LOTR-EN01U013.0_card.jpg', wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)' });
    expect(cards['0_99']).toEqual({
      image: 'EN/01/LOTR-EN01S012.1_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
      tengwar: 'TW/01/LOTR-TW01S012.0_card.jpg',
      errata: true,
    });
    // a reprint lotrtcg-card-data has no picture of is no more known there than any other copy
    expect(cards['0_15']).toEqual(cards['0_99']);
    expect(built.report).toMatchObject({ records: 8, listedCopies: 3, namedPictures: 1, cardsPictures: 3 });
  });

  it('shows the card itself under another Gemp ID (an alt with no picture of its own) as the card', () => {
    expect(built.table.cards['17_35']).toEqual({
      image: 'EN/18/LOTR-EN18S058.0_card.jpg',
      wiki: "Soldier's_Cache_(18U58)",
    });
    expect(built.report.noPicture).not.toContain('17_35');
  });

  it('has nothing for a wiki card Gemp does not have', () => {
    const pictures = Object.values(built.table.cards).map((card) => card.image);
    expect(pictures).not.toContain('EN/00/LOTR-EN00D001.0_card.jpg');
  });

  it('names a Race to Mount Doom card’s picture by the tree’s rule, and the card itself (it has no wiki page)', () => {
    expect(built.table.cards['90_1']).toEqual({ image: 'EN/90/LOTR-EN90S001.0_card.jpg', name: 'The Shire' });
    expect(built.report.conventional).toBe(1);
  });

  it('lists what has no picture: named when it has no wiki page to name it', () => {
    expect(built.table.cards['1_13']).toEqual({ wiki: 'Gimli,_Son_of_Gloin_(1R13)' });
    expect(built.table.cards['1_14']).toEqual({ name: 'Greatest Kingdom of My People' });
    // a copy of a card nothing knows
    expect(built.table.cards['0_98']).toEqual({});
    expect(built.report.noPicture).toEqual(['0_98', '1_13', '1_14']);
  });

  it("leaves out Gemp's own pictures and the Future Prizes, which the client draws itself", () => {
    expect(Object.keys(built.table.cards)).not.toContain('gl_theOneRing');
    expect(Object.keys(built.table.cards)).not.toContain('404_0');
  });

  it('reads blueprintMapping.txt: comments and blank lines aside, two values or three', () => {
    expect(builder.parseMapping('# x\n\n1_366,1_298,LOTR-EN01U298.0\r\n0_1,1_324\n')).toEqual([
      { copy: '1_366', card: '1_298', picture: 'LOTR-EN01U298.0' },
      { copy: '0_1', card: '1_324', picture: null },
    ]);
  });

  it('finds a picture in the tree by its wiki name alone', () => {
    expect(builder.picturePath('LOTR-ENV1U040.0')).toBe('EN/V1/LOTR-ENV1U040.0_card.jpg');
    expect(builder.picturePath('HDG-EN30S043.1')).toBe('EN/30/HDG-EN30S043.1_card.jpg');
    expect(() => builder.picturePath('LOTR01012')).toThrow('not a wiki card ID');
  });

  it("learns the standard-size folder's name from the card data", () => {
    const renamed = {
      ...UNPICTURED,
      revs: [{ revision: 0, images: { '1x': '/standard/EN/01/LOTR-EN01S013.0_card.jpg' } }],
    };
    const { table } = build([renamed]);
    expect(table).toMatchObject({ cdn: CDN, size: 'standard/' });
    expect(table.cards['1_13'].image).toBe('EN/01/LOTR-EN01S013.0_card.jpg');
  });

  it('refuses a picture in another folder of the tree, and what is no path of a picture in it', () => {
    const withPicture = (path: string) => () =>
      build([GIMLI, { ...UNPICTURED, revs: [{ revision: 0, images: { '1x': path } }] }]);
    expect(withPicture('/4X/EN/01/x_card.jpg')).toThrow(
      'is not in the standard-size folder (https://cdn.example/wiki/1X/)',
    );
    expect(withPicture('https://cdn.example/wiki/1X/EN/01/x_card.jpg')).toThrow("is not a picture's path in the tree");
    expect(withPicture('/1X/EN//x_card.jpg')).toThrow("is not a picture's path in the tree");
    expect(withPicture('/EN/01/x_card.jpg')).toThrow("is not a picture's path in the tree");
  });

  it('refuses card data that does not say where its paths lead, or that is of another layout', () => {
    expect(() => build([GIMLI], { wiki: LOCATIONS.wiki })).toThrow('gives no address for "images"');
    expect(() => build([GIMLI], null)).toThrow('gives no address for "images"');
    expect(() => build([GIMLI], { images: LOCATIONS.images })).toThrow('gives no address for "wiki"');
    // a record of the layout before: the card at its top, its revisions under another name
    expect(() => build([{ id: '1_12', versions: [] }])).toThrow('not card data of the layout this build reads');
  });

  it('says so when lotrtcg-card-data has one ID twice, and uses the first', () => {
    const { table, report } = build([GIMLI, GIMLI_PROMO, { ...GIMLI_PROMO_2, gemp_id: '0_12' }]);
    expect(table.cards['0_12'].image).toBe('EN/00/LOTR-EN00S012.0_card.jpg');
    expect(report.notes).toEqual([
      '0_12: lotrtcg-card-data lists more than one printing under this ID; the first is used',
    ]);
  });
});

describe('the lotrtcg-card-data snapshot', () => {
  let snapshots: Snapshots;
  let extract: Extract;
  let root: string;
  const quiet = { warn: () => undefined };

  /** A folder laid out as lotrtcg-card-data's data/, with one set of one card. */
  function publish(name: string, contentHash: string, cardId: string, schemaVersion = 4): string {
    const dir = join(root, name);
    mkdirSync(join(dir, 'cards'), { recursive: true });
    writeFileSync(join(dir, 'version.json'), JSON.stringify({ schemaVersion, contentHash, builtAt: 'today' }));
    writeFileSync(join(dir, 'locations.json'), JSON.stringify(LOCATIONS));
    writeFileSync(join(dir, 'sets.json'), JSON.stringify([{ set: '1', file: 'cards/01.json' }]));
    writeFileSync(join(dir, 'cards/01.json'), JSON.stringify({ set: '1', cards: [{ id: cardId }] }));
    return snapshots.folderSource(dir);
  }

  beforeAll(async () => {
    snapshots = await script<Snapshots>('snapshot.mjs');
    extract = await script<Extract>('../extract-card-data.mjs');
  });
  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'card-data-'));
  });
  afterEach(() => rmSync(root, { recursive: true, force: true }));

  it('names one build of lotrtcg-card-data, by its commit', () => {
    expect(snapshots.DEFAULT_SOURCE).toMatch(
      /^https:\/\/raw\.githubusercontent\.com\/PlayersCouncil\/lotrtcg-card-data\/[0-9a-f]{40}\/data\/$/,
    );
  });

  it('fetches the data, keeps it while the source has the same, and takes newer data whole', async () => {
    const dir = join(root, 'snapshot');
    expect(snapshots.snapshotVersion(dir)).toBeNull();
    expect((await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet })).status).toBe(
      'updated',
    );
    expect(snapshots.readSnapshot(dir)).toEqual({
      version: { schemaVersion: 4, contentHash: 'one', builtAt: 'today' },
      cards: [{ id: 'A' }],
      locations: LOCATIONS,
    });
    expect((await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet })).status).toBe(
      'current',
    );
    expect((await snapshots.pullSnapshot({ source: publish('b', 'two', 'B'), dir, log: quiet })).status).toBe(
      'updated',
    );
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: 'B' }]);
  });

  it('asks nothing of the named build once the snapshot is of it', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet });
    writeFileSync(join(dir, 'fetched-from.txt'), `${snapshots.DEFAULT_SOURCE}\n`);
    const warn = vi.fn<(message: string) => void>();
    const fetched = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('asked the network'));
    try {
      const pulled = await snapshots.pullSnapshot({ source: snapshots.DEFAULT_SOURCE, dir, log: { warn } });
      expect(pulled).toMatchObject({ status: 'current', version: { contentHash: 'one' } });
      expect(fetched).not.toHaveBeenCalled();
      expect(warn).not.toHaveBeenCalled();
    } finally {
      fetched.mockRestore();
    }
  });

  it('fetches the named build when the snapshot is of another source, and builds on from that one if it cannot', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet });
    const warn = vi.fn<(message: string) => void>();
    const fetched = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('no network'));
    try {
      const pulled = await snapshots.pullSnapshot({ source: snapshots.DEFAULT_SOURCE, dir, log: { warn } });
      expect(fetched).toHaveBeenCalled();
      expect(pulled.status).toBe('kept');
      expect(warn.mock.calls.map(([message]) => message).join()).toContain('building from the snapshot already here');
    } finally {
      fetched.mockRestore();
    }
  });

  it('with another source and offline, builds from the snapshot there is without asking', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet });
    const newer = publish('b', 'two', 'B');
    expect((await snapshots.pullSnapshot({ source: newer, dir, log: quiet, offline: true })).status).toBe('current');
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: 'A' }]);
    // with no snapshot there is something to ask for
    const empty = join(root, 'empty');
    expect((await snapshots.pullSnapshot({ source: newer, dir: empty, log: quiet, offline: true })).status).toBe(
      'updated',
    );
  });

  it('builds on from the snapshot it has when the source cannot be reached, and says so', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet });
    const warn = vi.fn<(message: string) => void>();
    const pulled = await snapshots.pullSnapshot({
      source: snapshots.folderSource(join(root, 'gone')),
      dir,
      log: { warn },
    });
    expect(pulled.status).toBe('kept');
    expect(warn.mock.calls.map(([message]) => message).join()).toContain('building from the snapshot already here');
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: 'A' }]);
  });

  it('keeps the snapshot when the new data is cut short or of another layout', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet });
    const cut = publish('b', 'two', 'B');
    writeFileSync(join(root, 'b/cards/01.json'), '{"set": "1", "cards": [');
    expect((await snapshots.pullSnapshot({ source: cut, dir, log: quiet })).status).toBe('kept');
    const warn = vi.fn<(message: string) => void>();
    const other = publish('c', 'three', 'C', 5);
    expect((await snapshots.pullSnapshot({ source: other, dir, log: { warn } })).status).toBe('kept');
    expect(warn.mock.calls.map(([message]) => message).join()).toContain(
      'schema version 5; this build reads version 4',
    );
    expect(snapshots.snapshotVersion(dir)).toMatchObject({ contentHash: 'one' });
  });

  it('does not read a snapshot of another layout: it is replaced, or named as the reason nothing can be built', async () => {
    // what a checkout that built before the layout changed has in its snapshot folder
    publish('snapshot', 'old', 'OLD', 2);
    const dir = join(root, 'snapshot');
    expect(snapshots.snapshotVersion(dir)).toBeNull();
    expect(() => snapshots.readSnapshot(dir)).toThrow('is of schema version 2; this build reads version 4');
    await expect(
      snapshots.pullSnapshot({ source: snapshots.folderSource(join(root, 'gone')), dir, log: quiet }),
    ).rejects.toThrow(/is of schema version 2; this build reads version 4, so there is none to build from/);
    expect((await snapshots.pullSnapshot({ source: publish('a', 'one', 'A'), dir, log: quiet })).status).toBe(
      'updated',
    );
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: 'A' }]);
  });

  it('does not read a snapshot with a file cut short: it is fetched again', async () => {
    const dir = join(root, 'snapshot');
    const source = publish('a', 'one', 'A');
    await snapshots.pullSnapshot({ source, dir, log: quiet });
    writeFileSync(join(dir, 'cards/01.json'), '{"set": "1", "cards": [');
    expect(snapshots.snapshotVersion(dir)).toBeNull();
    expect(() => snapshots.readSnapshot(dir)).toThrow('is not one complete build of the card data');
    // even when it says it is of the named build, which is otherwise not asked for again
    writeFileSync(join(dir, 'fetched-from.txt'), `${snapshots.DEFAULT_SOURCE}\n`);
    const fetched = vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('no network'));
    try {
      await expect(snapshots.pullSnapshot({ source: snapshots.DEFAULT_SOURCE, dir, log: quiet })).rejects.toThrow(
        /is not one complete build of the card data, so there is none to build from/,
      );
      expect(fetched).toHaveBeenCalled();
    } finally {
      fetched.mockRestore();
    }
    expect((await snapshots.pullSnapshot({ source, dir, log: quiet })).status).toBe('updated');
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: 'A' }]);
  });

  it('leaves the card image table of the build before as it is, with a warning, when no card data can be had', async () => {
    const said = { log: vi.fn<(message: string) => void>(), warn: vi.fn<(message: string) => void>() };
    const gone = snapshots.folderSource(join(root, 'gone'));
    const imagesFile = join(root, 'card-images.json');
    // a snapshot of the layout before, which this build does not read
    publish('snapshot', 'old', 'OLD', 2);
    const dir = join(root, 'snapshot');
    // no table either: nothing to build with, so the build stops
    await expect(extract.bringCardData({ source: gone, dir, imagesFile, log: said })).rejects.toThrow(
      /so there is none to build from/,
    );
    writeFileSync(imagesFile, '{"cards": {}}');
    expect(await extract.bringCardData({ source: gone, dir, imagesFile, log: said })).toBe(false);
    expect(readFileSync(imagesFile, 'utf8')).toBe('{"cards": {}}');
    expect(said.warn.mock.calls.map(([message]) => message).join('\n')).toMatch(
      /is of schema version 2.*\n.*WARNING: .*card-images\.json is left as the build before made it/s,
    );
    // and with card data to be had, the table is built anew
    expect(await extract.bringCardData({ source: publish('a', 'one', 'A'), dir, imagesFile, log: said })).toBe(true);
    expect(said.log).toHaveBeenCalledWith('Card data: fetched the data built today.');
  });

  it('fails, saying how to build without the network, when there is nothing to fall back on', async () => {
    await expect(
      snapshots.pullSnapshot({
        source: snapshots.folderSource(join(root, 'gone')),
        dir: join(root, 'snapshot'),
        log: quiet,
      }),
    ).rejects.toThrow(/no earlier snapshot.*GEMP_CARD_DATA_URL/s);
    expect(() => snapshots.readSnapshot(join(root, 'snapshot'))).toThrow('No complete card data snapshot');
  });
});
