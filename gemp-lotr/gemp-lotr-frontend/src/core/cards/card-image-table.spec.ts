import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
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
    definitions: Map<string, { title: string | null; subtitle: string | null }>;
    copies: { copy: string; card: string; picture: string | null }[];
    gemp: unknown;
  }): Built;
  parseMapping(text: string): { copy: string; card: string; picture: string | null }[];
  picturePath(wikiId: string): string;
}
interface Snapshots {
  pullSnapshot(options: { source: string; dir: string; log: { warn(message: string): void } }): Promise<{
    status: 'updated' | 'current' | 'kept';
    version: { contentHash: string };
  }>;
  readSnapshot(dir: string): { version: { contentHash: string }; cards: { id: string }[] };
  snapshotVersion(dir: string): { contentHash: string } | null;
  folderSource(folder: string): string;
}

const script = <T>(name: string): Promise<T> =>
  import(/* @vite-ignore */ pathToFileURL(resolve(process.cwd(), 'scripts/card-data', name)).href) as Promise<T>;

const CDN = 'https://cdn.example/wiki/';
const WIKI = 'https://wiki.example/wiki/';
const picture = (path: string) => ({ '1x': `${CDN}1X/${path}` });
const GEMP = {
  cardBack: 'LOTR-EN00S000.0',
  decipherSets: [[0, 19]],
  conventionalSets: [[90, 94]],
  unlistedSets: [[404, 404]],
  local: { gl_theOneRing: '/gemp-lotr/images/cards/gl_theOneRing.png' },
  packs: { 'FotR - Booster': '/gemp-lotr/images/boosters/fotr_booster.png' },
};

/** Gimli: printed, errata'd by Decipher, then by the PC (51_12); with a masterwork, a promo and a tengwar printing. */
const GIMLI = {
  id: '1_12',
  kind: 'card',
  wikiUrl: `${WIKI}Gimli,_Dwarf_of_Erebor_(1U12)`,
  images: picture('EN/01/LOTR-EN01S012.1_card.jpg'),
  versions: [
    { wikiId: 'LOTR-EN01S012.0', revision: 0, images: picture('EN/01/LOTR-EN01S012.0_card.jpg') },
    { wikiId: 'LOTR-EN01S012.1', revision: 1, images: picture('EN/01/LOTR-EN01S012.1_card.jpg') },
    { wikiId: 'LOTR-EN01S012.2', revision: 2, images: picture('EN/01/LOTR-EN01S012.2_card.jpg') },
  ],
  translations: [
    { language: 'DE', subset: 'S', images: picture('DE/01/LOTR-DE01S012.0_card.jpg') },
    { language: 'TW', subset: 'F', images: picture('TW/01/LOTR-TW01F012.0_card.jpg') },
    { language: 'TW', subset: 'S', images: picture('TW/01/LOTR-TW01S012.0_card.jpg') },
  ],
  alts: [
    // a foil row under the card's own ID is no copy
    { gempId: '1_12', subset: 'F', images: picture('EN/01/LOTR-EN01F012.0_card.jpg') },
    { gempId: '0_12', subset: 'W', images: picture('EN/00/LOTR-EN00W012.0_card.jpg') },
    { gempId: '0_12', subset: 'S', images: picture('EN/00/LOTR-EN00S012.0_card.jpg'), wikiUrl: `${WIKI}Gimli_(0P12)` },
    { gempId: '12_195', subset: 'O', images: picture('EN/12/LOTR-EN12O012.0_card.jpg') },
  ],
};
const GIMLI_ERRATA = {
  id: '51_12',
  kind: 'errata',
  errataOf: '1_12',
  wikiUrl: GIMLI.wikiUrl,
  images: picture('EN/01/LOTR-EN01S012.2_card.jpg'),
};
/** A V-set card revised once, and a card the wiki has no picture of. */
const HOSPITALITY = {
  id: '101_1',
  kind: 'card',
  wikiUrl: `${WIKI}Hospitality_of_the_Dwarves_(V1_1)`,
  images: picture('EN/V1/LOTR-ENV1S001.1_card.jpg'),
  versions: [
    { wikiId: 'LOTR-ENV1S001.0', revision: 0 },
    { wikiId: 'LOTR-ENV1S001.1', revision: 1, images: picture('EN/V1/LOTR-ENV1S001.1_card.jpg') },
  ],
};
const UNPICTURED = { id: '1_13', kind: 'card', wikiUrl: `${WIKI}Gimli,_Son_of_Gloin_(1R13)`, versions: [] };

describe('the card image table', () => {
  let builder: Builder;
  let built: Built;

  beforeAll(async () => {
    builder = await script<Builder>('card-images.mjs');
    built = builder.buildCardImages({
      cards: [GIMLI, GIMLI_ERRATA, HOSPITALITY, UNPICTURED],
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
          '12_195,1_12',
          '1_366,1_12,LOTR-EN01U012.0',
          '0_99,1_12',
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

  it("gives a card the picture and page lotrtcg-card-data gives it, its tengwar printing's and its earlier versions'", () => {
    expect(built.table.cards['1_12']).toEqual({
      image: 'EN/01/LOTR-EN01S012.1_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
      tengwar: 'TW/01/LOTR-TW01S012.0_card.jpg',
      history: ['EN/01/LOTR-EN01S012.0_card.jpg'],
      // a later revision of a Decipher card's standard picture
      errata: true,
    });
  });

  it("gives a PC erratum its original card's earlier versions", () => {
    expect(built.table.cards['51_12']).toMatchObject({
      image: 'EN/01/LOTR-EN01S012.2_card.jpg',
      history: ['EN/01/LOTR-EN01S012.0_card.jpg', 'EN/01/LOTR-EN01S012.1_card.jpg'],
    });
  });

  it('keeps the place of an earlier version that has no picture, and does not mark a revised V-set card', () => {
    expect(built.table.cards['101_1']).toEqual({
      image: 'EN/V1/LOTR-ENV1S001.1_card.jpg',
      wiki: 'Hospitality_of_the_Dwarves_(V1_1)',
      history: [null],
    });
  });

  it('gives a copy the picture its mapping line names, else the one listed under its ID, else its card’s', () => {
    const { cards } = built.table;
    expect(cards['1_366']).toEqual({ image: 'EN/01/LOTR-EN01U012.0_card.jpg', wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)' });
    // of two pictures listed under one ID, the standard printing's; with that printing's own page
    expect(cards['0_12']).toEqual({ image: 'EN/00/LOTR-EN00S012.0_card.jpg', wiki: 'Gimli_(0P12)' });
    expect(cards['12_195']).toEqual({
      image: 'EN/12/LOTR-EN12O012.0_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
    });
    expect(cards['0_99']).toEqual({
      image: 'EN/01/LOTR-EN01S012.1_card.jpg',
      wiki: 'Gimli,_Dwarf_of_Erebor_(1U12)',
      tengwar: 'TW/01/LOTR-TW01S012.0_card.jpg',
      errata: true,
    });
    expect(built.report).toMatchObject({ records: 4, namedPictures: 1, listedCopies: 2, cardsPictures: 1 });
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

  it('refuses a picture outside the tree the others are in', () => {
    const elsewhere = { ...UNPICTURED, images: { '1x': 'https://other.example/wiki/1X/EN/01/x_card.jpg' } };
    expect(() =>
      builder.buildCardImages({ cards: [GIMLI, elsewhere], definitions: new Map(), copies: [], gemp: GEMP }),
    ).toThrow('is not under https://cdn.example/wiki/');
  });

  it("learns the standard-size folder's name from the card data", () => {
    const renamed = {
      ...GIMLI,
      images: { '1x': `${CDN}standard/EN/01/LOTR-EN01S012.1_card.jpg` },
      versions: [],
      translations: [],
      alts: [],
    };
    const { table } = builder.buildCardImages({ cards: [renamed], definitions: new Map(), copies: [], gemp: GEMP });
    expect(table).toMatchObject({ cdn: CDN, size: 'standard/' });
    expect(table.cards['1_12'].image).toBe('EN/01/LOTR-EN01S012.1_card.jpg');
  });

  it('refuses a picture in another folder of the tree, and an address that is no picture of a tree', () => {
    const build = (url: string) => () =>
      builder.buildCardImages({
        cards: [GIMLI, { ...UNPICTURED, images: { '1x': url } }],
        definitions: new Map(),
        copies: [],
        gemp: GEMP,
      });
    expect(build(`${CDN}4X/EN/01/x_card.jpg`)).toThrow(
      'is not in the standard-size folder (https://cdn.example/wiki/1X/)',
    );
    expect(build('https://cdn.example/EN/01/x_card.jpg')).toThrow('is not a picture in a tree');
    expect(build(`${CDN}1X/EN//x_card.jpg`)).toThrow('is not a picture in a tree');
  });
});

describe('the lotrtcg-card-data snapshot', () => {
  let snapshots: Snapshots;
  let root: string;
  const quiet = { warn: () => undefined };

  /** A folder laid out as lotrtcg-card-data's data/, with one set of one card. */
  function publish(name: string, contentHash: string, cardId: string): string {
    const dir = join(root, name);
    mkdirSync(join(dir, 'cards'), { recursive: true });
    writeFileSync(join(dir, 'version.json'), JSON.stringify({ schemaVersion: 2, contentHash }));
    writeFileSync(join(dir, 'sets.json'), JSON.stringify([{ set: '1', file: 'cards/01.json' }]));
    writeFileSync(join(dir, 'cards/01.json'), JSON.stringify({ set: '1', cards: [{ id: cardId }] }));
    return snapshots.folderSource(dir);
  }

  beforeAll(async () => {
    snapshots = await script<Snapshots>('snapshot.mjs');
  });
  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'card-data-'));
  });
  afterEach(() => rmSync(root, { recursive: true, force: true }));

  it('fetches the data, keeps it while the source has the same, and takes newer data whole', async () => {
    const dir = join(root, 'snapshot');
    expect(snapshots.snapshotVersion(dir)).toBeNull();
    expect((await snapshots.pullSnapshot({ source: publish('a', 'one', '1_1'), dir, log: quiet })).status).toBe(
      'updated',
    );
    expect(snapshots.readSnapshot(dir)).toMatchObject({ version: { contentHash: 'one' }, cards: [{ id: '1_1' }] });
    expect((await snapshots.pullSnapshot({ source: publish('a', 'one', '1_1'), dir, log: quiet })).status).toBe(
      'current',
    );
    expect((await snapshots.pullSnapshot({ source: publish('b', 'two', '1_2'), dir, log: quiet })).status).toBe(
      'updated',
    );
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: '1_2' }]);
  });

  it('builds on from the snapshot it has when the source cannot be reached, and says so', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', '1_1'), dir, log: quiet });
    const warn = vi.fn<(message: string) => void>();
    const pulled = await snapshots.pullSnapshot({
      source: snapshots.folderSource(join(root, 'gone')),
      dir,
      log: { warn },
    });
    expect(pulled.status).toBe('kept');
    expect(warn.mock.calls.map(([message]) => message).join()).toContain('building from the snapshot already here');
    expect(snapshots.readSnapshot(dir).cards).toEqual([{ id: '1_1' }]);
  });

  it('keeps the snapshot when the new data is cut short or of another layout', async () => {
    const dir = join(root, 'snapshot');
    await snapshots.pullSnapshot({ source: publish('a', 'one', '1_1'), dir, log: quiet });
    const cut = publish('b', 'two', '1_2');
    writeFileSync(join(root, 'b/cards/01.json'), '{"set": "1", "cards": [');
    expect((await snapshots.pullSnapshot({ source: cut, dir, log: quiet })).status).toBe('kept');
    const other = publish('c', 'three', '1_3');
    writeFileSync(join(root, 'c/version.json'), JSON.stringify({ schemaVersion: 3, contentHash: 'three' }));
    expect((await snapshots.pullSnapshot({ source: other, dir, log: quiet })).status).toBe('kept');
    expect(snapshots.snapshotVersion(dir)).toMatchObject({ contentHash: 'one' });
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
