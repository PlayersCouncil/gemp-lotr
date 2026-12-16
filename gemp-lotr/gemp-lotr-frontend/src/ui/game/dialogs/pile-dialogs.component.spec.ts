import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { GameDecisions } from '../../../core/game/decision/game-decisions.service';
import { ScenarioGuide } from '../../../core/game/scenario/scenario-guide.service';
import { GameSession } from '../../../core/game/session/game-session.service';
import { GameViewState } from '../../../core/game/session/game-view-state';
import { emptyGame, GameCard, GameModel } from '../../../core/game/state/game-model';
import { readEditBoard } from '../../../core/game/table-edit/edit-board';
import { EditSeating } from '../../../core/game/table-edit/edit-seating.service';
import { TableEdit } from '../../../core/game/table-edit/table-edit.service';
import { GameCardViews } from '../../../core/game/table/game-card-views';
import { PileName } from '../../../core/game/table/game-table';
import { PageLifetime } from '../../../core/platform/page-lifetime.service';
import { provideTestCardInteractions } from '../../../testing/card-interactions';
import { fakeTableEdit, FakeTableEdit } from '../../../testing/table-edit';
import {
  fakeEditSeating,
  fakeOpenPiles,
  FakeOpenPiles,
  provideOpenPilesTesting,
  SANDBOX_PILES_STATE,
} from '../../../testing/table-edit-piles';
import { FilledSlot } from '../../../core/game/table-edit/puzzle-backend';
import { readPuzzleSlots } from '../../../core/game/table-edit/puzzle-slots';
import { OpenPile } from '../../../core/game/table-edit/edit-piles';
import { EditPopups } from '../table-edit/edit-popups';
import { PuzzlePopups } from '../table-edit/puzzle-popups';
import { PILE_READ_MS, PileDialogsComponent } from './pile-dialogs.component';

const card = (id: string, zone: string, owner: string, blueprintId = '1_50'): GameCard => ({
  id,
  blueprintId,
  zone,
  owner,
  hindered: false,
  numbersHidden: false,
  index: null,
  attachedTo: null,
  stackedOn: null,
  attachedAt: 0,
  tokens: {},
  inactive: false,
  assignedTo: null,
  inSkirmish: false,
  testingText: null,
  backSideTestingText: null,
});

describe('PileDialogsComponent', () => {
  let edit: FakeTableEdit;
  const model = signal<GameModel>(emptyGame());
  const pileDialogs = signal<readonly { pile: PileName; player: string }[]>([]);
  const closePile = vi.fn();

  let piles: FakeOpenPiles;

  function render(
    level: 'sandbox' | 'none' | 'puzzle' = 'sandbox',
    mode: 'edit' | 'play' = 'edit',
    open: OpenPile[] = [],
    filled: FilledSlot[] = [],
  ) {
    vi.useFakeTimers();
    // (a puzzle has no tools: its slots are all it changes)
    edit = fakeTableEdit({ level, mode, ...(level === 'puzzle' ? { tools: [] } : {}) });
    piles = fakeOpenPiles();
    piles.open.set(open);
    // (the server's list of the piles it opens: the same cards as the sandbox's board has)
    piles.board.set(readEditBoard(SANDBOX_PILES_STATE));
    edit.board.set(readEditBoard(SANDBOX_PILES_STATE));
    model.set({
      ...emptyGame(),
      participantId: 'alice',
      players: ['alice', '~Scenario'],
      cards: { '7': card('7', 'DISCARD', 'alice', '1_92'), '8': card('8', 'HAND', 'alice') },
      cardOrder: ['7', '8'],
    });
    TestBed.configureTestingModule({
      providers: [
        ...provideOpenPilesTesting(piles, signal(filled)),
        PuzzlePopups,
        ...provideTestCardInteractions(),
        PageLifetime,
        GameCardViews,
        EditPopups,
        { provide: GameSession, useValue: { model } },
        { provide: GameViewState, useValue: { pileDialogs, closePile } },
        { provide: TableEdit, useValue: edit },
        { provide: EditSeating, useValue: fakeEditSeating() },
        { provide: GameDecisions, useValue: { view: signal({ marks: {}, noEffect: {} }) } },
        { provide: ScenarioGuide, useValue: { cardMarks: signal({}) } },
      ],
    });
    const fixture = TestBed.createComponent(PileDialogsComponent);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const pile = (name: string) => el.querySelector<HTMLElement>(`.gd-game-pile[data-pile="${name}"]`)!;
    const ids = (name: string) =>
      [...pile(name).querySelectorAll<HTMLElement>('button.gd-card')].map((button) => button.dataset['cardId']);
    const spots = (name: string) =>
      [...pile(name).querySelectorAll<HTMLElement>(':scope > *')]
        .filter((child) => child.tagName === 'GD-OPEN-SPOT')
        .map((spot) => spot.querySelector<HTMLElement>('button')!.dataset['zone']);
    return { fixture, el, pile, ids, spots };
  }

  afterEach(() => {
    vi.useRealTimers();
    pileDialogs.set([]);
  });

  it("shows a hidden pile from the sandbox's board, top first, with a draw deck's top and bottom spots", () => {
    pileDialogs.set([{ pile: 'deck', player: 'alice' }]);
    const { el, pile, ids, spots } = render();
    expect(el.querySelector('dialog[data-dialog="pile"]')?.textContent).toContain('Draw Deck - alice');
    expect(pile('deck').dataset).toMatchObject({ seat: 'freeps', source: 'board' });
    expect(ids('deck')).toEqual(['40', '41']);
    const children = [...pile('deck').children].map((child) => child.tagName.toLowerCase());
    expect(children).toEqual(['gd-open-spot', 'button', 'button', 'gd-open-spot']);
    expect(spots('deck')).toEqual(['deck.top', 'deck.bottom']);
  });

  it("shows the other seat's hand and discard pile from the board, one's own from the page, each with its spot", () => {
    pileDialogs.set([
      { pile: 'hand', player: '~Scenario' },
      { pile: 'discard', player: '~Scenario' },
      { pile: 'hand', player: 'alice' },
      { pile: 'adventureDeck', player: '~Scenario' },
    ]);
    const { pile, ids, spots } = render();
    expect(ids('hand')).toEqual(['32']);
    expect(pile('hand').dataset['source']).toBe('board');
    expect(spots('hand')).toEqual(['hand']);
    expect(ids('discard')).toEqual(['42']);
    expect(spots('discard')).toEqual(['discard']);
    const own = [...document.querySelectorAll<HTMLElement>('.gd-game-pile[data-pile="hand"]')];
    expect(own.map((box) => box.dataset['source'])).toEqual(['board', 'page']);
    expect([...own[1]!.querySelectorAll<HTMLElement>('button.gd-card')].map((b) => b.dataset['cardId'])).toEqual(['8']);
    // (nothing is added to an adventure deck)
    expect(ids('adventureDeck')).toEqual(['33', '34']);
    expect(spots('adventureDeck')).toEqual([]);
  });

  it('has no open spots in play mode, and reads the board again when a hidden pile opens and as the game moves', () => {
    pileDialogs.set([{ pile: 'discard', player: 'alice' }]);
    const { fixture, ids, spots } = render('sandbox', 'play');
    expect(ids('discard')).toEqual(['7']);
    expect(spots('discard')).toEqual([]);
    vi.advanceTimersByTime(PILE_READ_MS);
    expect(edit.refresh).not.toHaveBeenCalled();
    pileDialogs.set([...pileDialogs(), { pile: 'deck', player: '~Scenario' }]);
    fixture.detectChanges();
    vi.advanceTimersByTime(PILE_READ_MS);
    expect(edit.refresh).toHaveBeenCalledTimes(1);
    // The game moves twice in a moment: read once, after it
    model.update((now) => ({ ...now, twilight: 1 }));
    fixture.detectChanges();
    vi.advanceTimersByTime(PILE_READ_MS / 2);
    model.update((now) => ({ ...now, twilight: 2 }));
    fixture.detectChanges();
    vi.advanceTimersByTime(PILE_READ_MS);
    expect(edit.refresh).toHaveBeenCalledTimes(2);
  });

  it('outside a sandbox shows the piles as always, from the page, and the window closes', () => {
    pileDialogs.set([{ pile: 'discard', player: 'alice' }]);
    const { el } = render('none', 'play');
    const box = el.querySelector<HTMLElement>('.gd-game-pile')!;
    expect(box.dataset['pile']).toBeUndefined();
    expect(box.dataset['source']).toBeUndefined();
    expect(box.querySelectorAll('button.gd-card')).toHaveLength(1);
    el.querySelector<HTMLButtonElement>('.gd-dialog__close')!.click();
    expect(closePile).toHaveBeenCalledWith('discard', 'alice');
  });

  describe("a scripted game's open piles (options.openPiles)", () => {
    it("shows the opponent's hand and one's own deck from the server's list, read-only, read as the game moves", () => {
      pileDialogs.set([
        { pile: 'hand', player: '~Scenario' },
        { pile: 'deck', player: 'alice' },
      ]);
      const { fixture, pile, ids, spots } = render('none', 'play', ['opp.hand', 'self.deck']);
      expect(pile('hand').dataset).toMatchObject({ seat: 'shadow', source: 'board' });
      expect(ids('hand')).toEqual(['32']);
      expect(ids('deck')).toEqual(['40', '41']);
      expect(spots('deck')).toEqual([]);
      vi.advanceTimersByTime(PILE_READ_MS);
      expect(piles.refresh).toHaveBeenCalledTimes(1);
      expect(edit.refresh).not.toHaveBeenCalled();
      model.update((now) => ({ ...now, twilight: 1 }));
      fixture.detectChanges();
      vi.advanceTimersByTime(PILE_READ_MS);
      expect(piles.refresh).toHaveBeenCalledTimes(2);
    });

    it('shows nothing of a hidden pile it does not open', () => {
      pileDialogs.set([{ pile: 'deck', player: '~Scenario' }]);
      const { el } = render('none', 'play', ['opp.hand']);
      const box = el.querySelector<HTMLElement>('.gd-game-pile')!;
      expect(box.dataset['source']).toBeUndefined();
      expect(box.querySelectorAll('button.gd-card')).toHaveLength(0);
      vi.advanceTimersByTime(PILE_READ_MS);
      expect(piles.refresh).not.toHaveBeenCalled();
    });

    it('shows, held for its picks, the slots of places in the deck where their cards will go', () => {
      pileDialogs.set([{ pile: 'deck', player: 'alice' }]);
      // (as the info event has them: a place 2nd from the top, one past the end, the opponent's, and none in a deck)
      const filled: FilledSlot[] = readPuzzleSlots([
        { id: 'card3', zone: 'deck', position: 2, label: 'a tale' },
        { id: 'card9', zone: 'deck', position: 9, label: 'an event' },
        { id: 'theirs', zone: 'deck', position: 1, seat: 'opponent' },
        { id: 'ally', zone: 'support' },
      ]).map((slot) => ({ slot, card: null }));
      const { pile } = render('puzzle', 'edit', ['self.deck'], filled);
      const order = [...pile('deck').children].map(
        (child) =>
          child.querySelector<HTMLElement>('.gd-puzzle-slot')?.dataset['slot'] ?? child.getAttribute('data-card-id'),
      );
      expect(order).toEqual(['40', 'card3', '41', 'card9']);
    });
  });
});
