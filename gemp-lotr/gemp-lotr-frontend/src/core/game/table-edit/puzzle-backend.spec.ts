import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { PUZZLE_SLOTS } from '../../../testing/table-edit';
import { sentForm } from '../../../testing/sent-form';
import { containing } from '../../../testing/matchers';
import { parseJson } from '../../api/json';
import { ApiError } from '../../api/api-error';
import { provideGempHttp } from '../../api/gemp-interceptors';
import { emptyGame, GameModel } from '../state/game-model';
import { PageLifetime } from '../../platform/page-lifetime.service';
import { ScenarioGuide } from '../scenario/scenario-guide.service';
import { GameSession } from '../session/game-session.service';
import { parseScenarioEvent, ScenarioHeld } from '../scenario/scenario-events';
import { readPuzzleSlots } from './puzzle-slots';
import { EditBoard } from './edit-board';
import { NO_VERDICT, NOT_A_SANDBOX, PuzzleBackend, readVerdict, SlotVerdict, WATCHED } from './puzzle-backend';

const PICKS = '/gemp-lotr-server/scenarios/picks';

describe('PuzzleBackend', () => {
  let puzzle: PuzzleBackend;
  let backend: HttpTestingController;
  const info = signal<{
    id: string;
    mode: 'edit' | 'play';
    level?: 'puzzle';
    slots: ReturnType<typeof readPuzzleSlots>;
  } | null>(null);
  const model = signal<GameModel>(emptyGame());

  const answer = (slot: string, verdict: SlotVerdict) => ({ ok: verdict.fits, picks: { [slot]: verdict } });
  const HELD = '/gemp-lotr-server/scenarios/held';
  /** The server's word of the picks so far, as its event and its answers say them. */
  const heldJson = (picks: Record<string, string>, change: number) => ({
    type: 'held',
    additionalCards: 'support',
    slots: PUZZLE_SLOTS,
    picks: Object.fromEntries(
      Object.entries(picks).map(([slot, id]) => [slot, { blueprintId: id, name: NAMES[id] ?? id }]),
    ),
    change,
  });
  const NAMES: Record<string, string> = { '5_87': 'Parapet', '4_262': 'Aldor', '5_79': 'Armory' };
  /** The shared "held" event, as the page's game has it. */
  const told = (picks: Record<string, string>, change: number) =>
    model.update((now) => ({
      ...now,
      held: parseScenarioEvent(JSON.stringify(heldJson(picks, change))) as ScenarioHeld,
    }));
  /** The page's own change told to the server; it answers it keeps them (or `kept`). */
  const tells = (picks: Record<string, string>, change: number, kept = picks) => {
    const sent = backend.expectOne((r) => r.url === HELD && r.method === 'POST');
    expect(sentForm(sent.request).get('gameId')).toBe('12');
    expect(parseJson(sentForm(sent.request).get('picks') ?? '')).toEqual(picks);
    sent.flush({ ok: true, problem: null, held: heldJson(kept, change) });
  };

  beforeEach(() => {
    info.set({ id: 'GamePlayer3/check-p10', mode: 'edit', slots: readPuzzleSlots(PUZZLE_SLOTS) });
    model.set(emptyGame());
    TestBed.configureTestingModule({
      providers: [
        provideGempHttp(),
        provideHttpClientTesting(),
        PageLifetime,
        { provide: ScenarioGuide, useValue: { info } },
        { provide: GameSession, useValue: { model, openGame: '12' } },
        PuzzleBackend,
      ],
    });
    puzzle = TestBed.inject(PuzzleBackend);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('is the puzzle level, with the slots its info has, empty while held', async () => {
    expect(puzzle.level).toBe('puzzle');
    expect(puzzle.filled().map((filled) => [filled.slot.id, filled.card])).toEqual([
      ['condition', null],
      ['ally', null],
    ]);
    expect(puzzle.missing()).toEqual(['a Rohan condition', 'a Rohan ally']);
    const board = await firstValueFrom(puzzle.state());
    expect(board).toEqual(containing({ mode: 'edit', level: 'puzzle', tools: [], cards: [] }));
  });

  it('checks a pick with the server beside the other slots, and holds it once it fits', () => {
    const boards: EditBoard[] = [];
    puzzle.apply('12', [{ op: 'pick', slot: 'condition', blueprint: '5_87' }]).subscribe((board) => boards.push(board));
    const asked = backend.expectOne((r) => r.url === PICKS && r.method === 'POST');
    expect(sentForm(asked.request).get('id')).toBe('GamePlayer3/check-p10');
    expect(parseJson(sentForm(asked.request).get('picks') ?? '')).toEqual({ condition: '5_87' });
    asked.flush(answer('condition', { fits: true, why: null, name: 'Parapet' }));
    // (fitting, it is told to the server, and the page shows what the server keeps)
    expect(boards.length).toBe(0);
    expect(puzzle.picks()).toEqual({});
    tells({ condition: '5_87' }, 1);
    expect(boards.length).toBe(1);
    expect(puzzle.picks()).toEqual({ condition: { blueprintId: '5_87', name: 'Parapet' } });
    expect(puzzle.missing()).toEqual(['a Rohan ally']);

    // The next is checked with the first beside it (uniqueness counts it)
    puzzle.apply('12', [{ op: 'pick', slot: 'ally', blueprint: '4_262' }]).subscribe();
    const next = backend.expectOne(PICKS);
    expect(parseJson(sentForm(next.request).get('picks') ?? '')).toEqual({ condition: '5_87', ally: '4_262' });
    next.flush(answer('ally', { fits: true, why: null, name: null }));
    tells({ condition: '5_87', ally: '4_262' }, 2);
    expect(puzzle.picks()['ally']).toEqual({ blueprintId: '4_262', name: 'Aldor' });
    expect(puzzle.filled().map((filled) => filled.card?.blueprintId)).toEqual(['5_87', '4_262']);
  });

  it("refuses a pick that does not fit in the server's words, and holds nothing", () => {
    let refusal: ApiError | null = null;
    puzzle
      .apply('12', [{ op: 'pick', slot: 'condition', blueprint: '4_262' }])
      .subscribe({ error: (error: unknown) => (refusal = ApiError.from(error)) });
    backend
      .expectOne(PICKS)
      .flush(answer('condition', { fits: false, why: 'Aldor is not a Rohan condition.', name: 'Aldor' }));
    expect(refusal!.said).toBe('Aldor is not a Rohan condition.');
    expect(puzzle.picks()).toEqual({});

    // An answer that says nothing of the slot, or nothing at all of why
    puzzle.apply('12', [{ op: 'pick', slot: 'condition', blueprint: '4_262' }]).subscribe({
      error: (error: unknown) => (refusal = ApiError.from(error)),
    });
    backend.expectOne(PICKS).flush({ ok: false, picks: {} });
    expect(refusal!.said).toBe(NO_VERDICT);
    puzzle.apply('12', [{ op: 'pick', slot: 'condition', blueprint: '4_262' }]).subscribe({
      error: (error: unknown) => (refusal = ApiError.from(error)),
    });
    backend.expectOne(PICKS).flush(answer('condition', { fits: false, why: null, name: null }));
    expect(refusal!.said).toBe(NO_VERDICT);
  });

  it('empties a slot by telling the server the others, asking nobody whether anything fits', () => {
    told({ condition: '5_87', ally: '4_262' }, 3);
    puzzle.apply('12', [{ op: 'pick', slot: 'condition', blueprint: null }]).subscribe();
    backend.expectNone(PICKS);
    tells({ ally: '4_262' }, 4);
    expect(puzzle.picks()).toEqual({ ally: { blueprintId: '4_262', name: 'Aldor' } });
  });

  it("goes by the server's record of the picks: its event (a reload, Change cards) and its answers, the later one", () => {
    // A puzzle held again by Change cards: the cards just tried, from the first moment, nothing touched
    told({ condition: '5_87', ally: '4_262' }, 0);
    expect(puzzle.filled().map((filled) => filled.card?.blueprintId)).toEqual(['5_87', '4_262']);
    expect(puzzle.missing()).toEqual([]);
    puzzle.apply('12', [{ op: 'pick', slot: 'ally', blueprint: null }]).subscribe();
    tells({ condition: '5_87' }, 1);
    expect(Object.keys(puzzle.picks())).toEqual(['condition']);
    // (an event of the change before, come late, changes nothing; the one after the answer does)
    told({ condition: '5_87', ally: '4_262' }, 0);
    expect(Object.keys(puzzle.picks())).toEqual(['condition']);
    told({}, 2);
    expect(puzzle.picks()).toEqual({});
  });

  it('shows what the server keeps of a change, which can be less than was told', () => {
    told({}, 0);
    puzzle.apply('12', [{ op: 'pick', slot: 'ally', blueprint: '4_262' }]).subscribe();
    backend.expectOne(PICKS).flush(answer('ally', { fits: true, why: null, name: 'Aldor' }));
    tells({ ally: '4_262' }, 1, {});
    expect(puzzle.picks()).toEqual({});
  });

  it('refuses anything but one pick, and Stop, Start and Reset', () => {
    const said: (string | null)[] = [];
    const refused = { error: (error: unknown) => said.push(ApiError.from(error).said) };
    puzzle.apply('12', [{ op: 'add', blueprint: '1_50', to: 'freeps.hand' }]).subscribe(refused);
    puzzle
      .apply('12', [
        { op: 'pick', slot: 'a', blueprint: '1_1' },
        { op: 'pick', slot: 'b', blueprint: '1_1' },
      ])
      .subscribe(refused);
    puzzle.apply('12', []).subscribe(refused);
    puzzle.stop().subscribe(refused);
    puzzle.start().subscribe(refused);
    puzzle.reset().subscribe(refused);
    expect(said).toEqual(Array<string>(6).fill(NOT_A_SANDBOX));
  });

  it('submits the picks as a fresh game of the puzzle', () => {
    told({ condition: '5_87', ally: '4_262' }, 2);
    let fresh = '';
    puzzle.submit().subscribe((gameId) => (fresh = gameId));
    const sent = backend.expectOne((r) => r.url === '/gemp-lotr-server/scenarios/start' && r.method === 'POST');
    expect(sentForm(sent.request).get('id')).toBe('GamePlayer3/check-p10');
    expect(parseJson(sentForm(sent.request).get('picks') ?? '')).toEqual({ condition: '5_87', ally: '4_262' });
    sent.flush({ gameId: 124, resumedAt: null, mode: 'play' });
    expect(fresh).toBe('124');

    info.set(null);
    let said: string | null = null;
    puzzle.submit().subscribe({ error: (error: unknown) => (said = ApiError.from(error).said) });
    expect(said).toBe(NOT_A_SANDBOX);
  });

  it('shows the cards the game was built with once it is played', () => {
    const slots = readPuzzleSlots(
      PUZZLE_SLOTS.map((slot) => ({ ...slot, pick: '5_87', pickName: slot.id === 'ally' ? null : 'Parapet' })),
    );
    info.set({ id: 'x', mode: 'play', slots });
    expect(puzzle.filled().map((filled) => filled.card)).toEqual([
      { blueprintId: '5_87', name: 'Parapet' },
      { blueprintId: '5_87', name: '5_87' },
    ]);
    info.set({ id: 'x', mode: 'play', slots: readPuzzleSlots(PUZZLE_SLOTS) });
    expect(puzzle.filled().map((filled) => filled.card)).toEqual([null, null]);
  });

  it("asks the server's word on a card for a slot once, beside the other slots' cards", async () => {
    told({ ally: '4_262' }, 1);
    const first = firstValueFrom(puzzle.verdict('condition', '5_87'));
    const asked = backend.expectOne(PICKS);
    expect(parseJson(sentForm(asked.request).get('picks') ?? '')).toEqual({ ally: '4_262', condition: '5_87' });
    asked.flush(answer('condition', { fits: true, why: null, name: 'Parapet' }));
    expect(await first).toEqual({ fits: true, why: null, name: 'Parapet' });
    // (asked again: known)
    expect(await firstValueFrom(puzzle.verdict('condition', '5_87'))).toEqual({
      fits: true,
      why: null,
      name: 'Parapet',
    });
    backend.expectNone(PICKS);
    // (its own slot's card is no other card)
    told({ ally: '4_262', condition: '5_79' }, 2);
    void firstValueFrom(puzzle.verdict('condition', '5_87'));
    backend.expectNone(PICKS);
  });

  it('says a card does not fit when the server cannot be asked, and asks again next time', async () => {
    const failed = firstValueFrom(puzzle.verdict('ally', '1_1'));
    backend
      .expectOne(PICKS)
      .flush({ error: 'There is no scenario called x.' }, { status: 404, statusText: 'Not Found' });
    expect(await failed).toEqual({ fits: false, why: 'There is no scenario called x.', name: null });
    const again = firstValueFrom(puzzle.verdict('ally', '1_1'));
    backend.expectOne(PICKS).flush({ ok: true, picks: { ally: { fits: true, why: null, name: 'One' } } });
    expect((await again).fits).toBe(true);
    // (an answer without the slot)
    const blank = firstValueFrom(puzzle.verdict('ally', '1_2'));
    backend.expectOne(PICKS).flush({});
    expect(await blank).toEqual({ fits: false, why: NO_VERDICT, name: null });
  });
  describe('watched (a spectator of a held puzzle)', () => {
    const held = (picks: Record<string, unknown>) =>
      parseScenarioEvent(
        JSON.stringify({
          type: 'held',
          additionalCards: 'minions',
          slots: [
            { id: 'condition', label: 'a Rohan condition', zone: 'support', seat: 'human' },
            { id: 'ally', label: 'a Rohan ally', zone: 'support', seat: 'human' },
          ],
          picks,
          change: 0,
        }),
      ) as ScenarioHeld;

    beforeEach(() => {
      info.set(null);
      model.set({ ...emptyGame(), spectator: true, held: held({}) });
    });

    it('draws the slots as everybody is told them, filled as the solver fills them, in edit mode with no tools', async () => {
      expect(puzzle.watching()).toBe(true);
      expect(puzzle.claim()).toEqual({ mode: 'edit', tools: [] });
      expect(puzzle.watchedStripRow()).toBe('minions');
      expect(puzzle.filled().map((filled) => [filled.slot.id, filled.card])).toEqual([
        ['condition', null],
        ['ally', null],
      ]);
      // (what a slot may hold is not told: its search is the solver's)
      expect(puzzle.slots().map((slot) => [slot.pool, slot.filter, slot.bound])).toEqual([
        [null, null, ''],
        [null, null, ''],
      ]);
      model.update((now) => ({ ...now, held: held({ ally: { blueprintId: '4_262', name: 'Aldor' } }) }));
      expect(puzzle.filled().map((filled) => filled.card)).toEqual([null, { blueprintId: '4_262', name: 'Aldor' }]);
      expect(await firstValueFrom(puzzle.state())).toEqual(containing({ mode: 'edit', level: 'puzzle' }));
    });

    it('takes no pick and tells the server nothing', () => {
      let refusal: ApiError | null = null;
      puzzle
        .apply('12', [{ op: 'pick', slot: 'ally', blueprint: '4_262' }])
        .subscribe({ error: (error: unknown) => (refusal = ApiError.from(error)) });
      expect(refusal!.said).toBe(WATCHED);
      TestBed.tick();
      backend.expectNone(() => true);
    });

    it("is the player's own page's no more once the scenario's info is the page's (the solver's)", () => {
      model.set({ ...emptyGame(), spectator: false, held: held({}) });
      expect(puzzle.watching()).toBe(false);
      expect(puzzle.claim()).toBeNull();
    });
  });
});

describe('readVerdict', () => {
  it("reads one slot's verdict from an answer of scenarios/picks", () => {
    expect(readVerdict({ picks: { a: { fits: true, why: null, name: 'X' } } }, 'a')).toEqual({
      fits: true,
      why: null,
      name: 'X',
    });
    expect(readVerdict({ picks: { a: { fits: 'yes' } } }, 'a')).toBeNull();
    expect(readVerdict(null, 'a')).toBeNull();
  });
});
