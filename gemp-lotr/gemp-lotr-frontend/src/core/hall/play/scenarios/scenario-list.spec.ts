import { readServerResponse } from '../../../../testing/files';
import {
  buildScenarioTree,
  folderGroups,
  folderLines,
  folderOf,
  nextIds,
  parseScenarioListing,
  prettyFolder,
  progressOf,
  statusOf,
  windowTooSmallForTutorial,
} from './scenario-list';
import { parseJson } from '../../../api/json';

const listing = parseScenarioListing(parseJson(readServerResponse('scenarios.json')));
const byId = (id: string) => listing.scenarios.find((s) => s.id === id)!;

describe('the scenario list', () => {
  it('reads GET /scenarios', () => {
    expect(listing.current).toEqual({ gameId: 'g-77', id: 'p1' });
    expect(listing.mayAuthor).toBe(true);
    expect(listing.unreadable[0]).toMatchObject({
      id: 'broken',
      openable: true,
      errors: ["Unknown card 'the'", 'No such format'],
    });
    expect(byId('t1').progress).toEqual({ status: 'complete', attempts: 3, version: 2 });
    expect(parseScenarioListing(null).scenarios).toEqual([]);
  });

  it('puts each scenario in its folder: its kind, then its campaign or its directories; the player own ones apart', () => {
    expect(prettyFolder('01-first-steps')).toBe('First steps');
    expect(prettyFolder('42')).toBe('42');
    expect(folderOf(byId('t1'))).toEqual(['Tutorials', 'The Basics']);
    expect(folderOf({ ...byId('t1'), campaign: null })).toEqual(['Tutorials', 'Basics']);
    expect(folderOf(byId('p1'))).toEqual(['Puzzles']);
    expect(folderOf(byId('m1'))).toEqual(['My scenarios', 'Puzzles']);
    expect(folderOf({ ...byId('m1'), mine: false, owner: 'bob' })).toEqual(['Other players', 'bob', 'Puzzles']);
  });

  it('builds the folder column and the groups of the selected folder', () => {
    const tree = buildScenarioTree(listing.scenarios);
    expect(folderLines(tree)).toEqual([
      { key: 'Tutorials', name: 'Tutorials', depth: 0, count: 2 },
      { key: 'Tutorials/The Basics', name: 'The Basics', depth: 1, count: 2 },
      { key: 'Puzzles', name: 'Puzzles', depth: 0, count: 1 },
      { key: 'My scenarios', name: 'My scenarios', depth: 0, count: 1 },
      { key: 'My scenarios/Puzzles', name: 'Puzzles', depth: 1, count: 1 },
    ]);
    const groups = folderGroups(tree.children[0]);
    expect(groups.map((g) => [g.heading, g.scenarios.map((s) => s.id)])).toEqual([
      ['Tutorials', []],
      ['The Basics', ['t1', 't2']],
    ]);
  });

  it('lists campaigns as tutorials and puzzles alike: by their order, each in its own order, before the rest', () => {
    const puzzle = (id: string, path: string, campaign: { title: string; order: number; position: number } | null) => ({
      ...byId('m1'),
      id,
      path,
      campaign: campaign === null ? null : { id: campaign.title, ...campaign },
    });
    const decipher = (n: number, position: number) =>
      puzzle(`d${n}`, `puzzles/0${n}.hjson`, { title: 'Decipher Puzzles', order: 20, position });
    const tree = buildScenarioTree([
      // (the files' names say one order, the campaign another: the campaign's is the one)
      decipher(1, 3),
      decipher(2, 1),
      decipher(3, 2),
      puzzle('loose', 'puzzles/a/loose.hjson', null),
      puzzle('first', 'puzzles/z.hjson', { title: 'Earlier', order: 10, position: 1 }),
    ]);
    expect(folderLines(tree)).toEqual([
      { key: 'My scenarios', name: 'My scenarios', depth: 0, count: 5 },
      { key: 'My scenarios/Puzzles', name: 'Puzzles', depth: 1, count: 5 },
      { key: 'My scenarios/Puzzles/Earlier', name: 'Earlier', depth: 2, count: 1 },
      { key: 'My scenarios/Puzzles/Decipher Puzzles', name: 'Decipher Puzzles', depth: 2, count: 3 },
      { key: 'My scenarios/Puzzles/A', name: 'A', depth: 2, count: 1 },
    ]);
    expect(folderGroups(tree.children[0]).map((g) => [g.heading, g.scenarios.map((s) => s.id)])).toEqual([
      ['My scenarios', []],
      ['Puzzles › Earlier', ['first']],
      ['Puzzles › Decipher Puzzles', ['d2', 'd3', 'd1']],
      ['Puzzles › A', ['loose']],
    ]);
    // a campaign of two kinds: under each kind, with the scenarios of that kind
    const mixed = buildScenarioTree([decipher(1, 1), { ...decipher(2, 2), kind: 'tutorial' }]);
    expect(folderLines(mixed).map((line) => line.key)).toEqual([
      'My scenarios',
      'My scenarios/Tutorials',
      'My scenarios/Tutorials/Decipher Puzzles',
      'My scenarios/Puzzles',
      'My scenarios/Puzzles/Decipher Puzzles',
    ]);
  });

  it('tags the progress, and the next one of a campaign', () => {
    expect(progressOf(byId('t1'), listing.current).kind).toBe('complete');
    expect(progressOf({ ...byId('t1'), version: 3 }, listing.current).kind).toBe('updated');
    expect(progressOf(byId('p1'), null).kind).toBe('progress');
    const next = nextIds(listing.scenarios, listing.current);
    expect([...next]).toEqual(['t2']);
    expect(statusOf(byId('t2'), listing.current, next)).toEqual({
      kind: 'next',
      text: 'Next',
      hint: 'The next one in The Basics',
    });
    expect(windowTooSmallForTutorial(999, 800)).toBe(true);
    expect(windowTooSmallForTutorial(1200, 600)).toBe(false);
  });
});
