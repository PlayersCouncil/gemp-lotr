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
    expect(boards.length).toBe(1);
    expect(puzzle.picks()).toEqual({ condition: { blueprintId: '5_87', name: 'Parapet' } });
    expect(puzzle.missing()).toEqual(['a Rohan ally']);

    // The next is checked with the first beside it (uniqueness counts it)
    puzzle.apply('12', [{ op: 'pick', slot: 'ally', blueprint: '4_262' }]).subscribe();
    const next = backend.expectOne(PICKS);
    expect(parseJson(sentForm(next.request).get('picks') ?? '')).toEqual({ condition: '5_87', ally: '4_262' });
    next.flush(answer('ally', { fits: true, why: null, name: null }));
    expect(puzzle.picks()['ally']).toEqual({ blueprintId: '4_262', name: '4_262' });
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

  it('empties a slot on the page, asking nobody', async () => {
    puzzle.picks.set({ condition: { blueprintId: '5_87', name: 'Parapet' } });
    await firstValueFrom(puzzle.apply('12', [{ op: 'pick', slot: 'condition', blueprint: null }]));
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
    puzzle.picks.set({
      condition: { blueprintId: '5_87', name: 'Parapet' },
      ally: { blueprintId: '4_262', name: 'Aldor' },
    });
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
    puzzle.picks.set({ ally: { blueprintId: '4_262', name: 'Aldor' } });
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
    puzzle.picks.update((held) => ({ ...held, condition: { blueprintId: '5_79', name: 'Armory' } }));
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
  it("tells the server the picks so far as they change, a slot emptied too, while the solver fills a held puzzle's slots", () => {
    info.set({ id: 'GamePlayer3/check-p10', mode: 'edit', level: 'puzzle', slots: readPuzzleSlots(PUZZLE_SLOTS) });
    TestBed.tick();
    const told = () => {
      const sent = backend.expectOne((r) => r.url === '/gemp-lotr-server/scenarios/held' && r.method === 'POST');
      sent.flush({ ok: true });
      return [sentForm(sent.request).get('gameId'), parseJson(sentForm(sent.request).get('picks') ?? '')];
    };
    expect(told()).toEqual(['12', {}]);
    puzzle.picks.set({ ally: { blueprintId: '4_262', name: 'Aldor' } });
    TestBed.tick();
    expect(told()).toEqual(['12', { ally: '4_262' }]);
    // Emptied (on the page alone, asking nobody whether it fits): told too
    puzzle.apply('12', [{ op: 'pick', slot: 'ally', blueprint: null }]).subscribe();
    TestBed.tick();
    expect(told()).toEqual(['12', {}]);
    // In play the slots are not being filled: nothing is told
    info.set({ id: 'GamePlayer3/check-p10', mode: 'play', level: 'puzzle', slots: readPuzzleSlots(PUZZLE_SLOTS) });
    puzzle.picks.set({ ally: { blueprintId: '4_262', name: 'Aldor' } });
    TestBed.tick();
    backend.expectNone('/gemp-lotr-server/scenarios/held');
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
