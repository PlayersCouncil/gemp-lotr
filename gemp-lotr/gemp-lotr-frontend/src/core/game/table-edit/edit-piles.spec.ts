import { readEditBoard } from './edit-board';
import {
  asGameCard,
  boardPileCards,
  deckWithSlots,
  inBoardOrder,
  openPileAccess,
  pageHasPile,
  PILE_BOARD_ZONES,
  pileSpots,
  readOpenPiles,
  sandboxPileAccess,
} from './edit-piles';
import { readPuzzleSlots } from './puzzle-slots';
import { SANDBOX_PILES_STATE } from '../../../testing/table-edit-piles';
import { PileName } from '../table/game-table';

const PILES: PileName[] = ['deck', 'hand', 'revealedHand', 'discard', 'deadPile', 'adventureDeck', 'removedPile'];

describe('edit piles', () => {
  const board = readEditBoard(SANDBOX_PILES_STATE);

  it("opens every pile of a sandbox, the hidden ones (draw decks, the other's hand and adventure deck) with piles", () => {
    expect(sandboxPileAccess(true, true)).toEqual({
      deck: true,
      hand: true,
      discard: true,
      dead: true,
      adventureDeck: true,
      removed: true,
    });
    expect(sandboxPileAccess(true, false)).toMatchObject({ deck: false, hand: true, adventureDeck: true });
    expect(sandboxPileAccess(false, false)).toMatchObject({
      deck: false,
      hand: false,
      discard: true,
      dead: true,
      adventureDeck: false,
      removed: true,
    });
  });

  it("knows which piles the page's own game view has", () => {
    const own = PILES.filter((pile) => pageHasPile(pile, true, false, false));
    expect(own).toEqual(['hand', 'revealedHand', 'discard', 'deadPile', 'adventureDeck', 'removedPile']);
    const other = PILES.filter((pile) => pageHasPile(pile, false, false, false));
    expect(other).toEqual(['deadPile', 'removedPile']);
    expect(pageHasPile('discard', false, true, false)).toBe(true);
    expect(pageHasPile('hand', false, false, true)).toBe(true);
    expect(PILES.map((pile) => PILE_BOARD_ZONES[pile])).toEqual([
      'deck',
      'hand',
      'hand',
      'discard',
      'deadPile',
      'adventureDeck',
      'removed',
    ]);
  });

  it("gives a seat's pile from the board in its order, top first, as the player's cards; a card with no id is left out", () => {
    const deck = boardPileCards(board, 'deck', 'freeps', 'alice');
    expect(deck.map((card) => [card.id, card.blueprintId, card.zone, card.owner])).toEqual([
      ['40', '1_50', 'DECK', 'alice'],
      ['41', '1_97', 'DECK', 'alice'],
    ]);
    expect(boardPileCards(board, 'hand', 'shadow', 'bob').map((card) => card.id)).toEqual(['32']);
    expect(boardPileCards(board, 'adventureDeck', 'shadow', 'bob').map((card) => card.id)).toEqual(['33', '34']);
    expect(boardPileCards(board, 'removedPile', 'shadow', 'bob')).toEqual([]);
    expect(boardPileCards(null, 'deck', 'freeps', 'alice')).toEqual([]);
  });

  it('keeps the board order where cards have no place', () => {
    const cards = boardPileCards(board, 'adventureDeck', 'freeps', 'alice');
    expect(cards.map((card) => card.id)).toEqual(['15']);
    expect(asGameCard({ ...board.cards[0]!, cardId: null }, 'hand', 'alice')).toMatchObject({ id: '', zone: 'HAND' });
  });

  it("puts a card added in a pile's window in that pile: a draw deck's top or bottom, nothing in an adventure deck", () => {
    expect(PILES.map((pile) => pileSpots(pile))).toEqual([
      ['deck.top', 'deck.bottom'],
      ['hand'],
      ['hand'],
      ['discard'],
      ['deadPile'],
      [],
      ['removed'],
    ]);
  });

  it("orders the page's own cards of a pile as the board places them, top first; others keep their order, after", () => {
    const deck = boardPileCards(board, 'deck', 'freeps', 'alice');
    const stray = { ...deck[0]!, id: '99' };
    const other = { ...deck[0]!, id: '98' };
    expect(inBoardOrder([stray, deck[1]!, other, deck[0]!], board).map((card) => card.id)).toEqual([
      '40',
      '41',
      '99',
      '98',
    ]);
    expect(inBoardOrder([deck[1]!, deck[0]!], null).map((card) => card.id)).toEqual(['41', '40']);
  });

  it("reads a scripted game's open piles in their own order, each once, the unknown left out", () => {
    expect(readOpenPiles(['opp.hand', 'self.deck', 'opp.hand', 'opp.discard', 3])).toEqual(['self.deck', 'opp.hand']);
    expect(readOpenPiles(undefined)).toEqual([]);
  });

  it('opens the piles a scripted game names: the person their own deck, the other player their deck, hand, adventure deck', () => {
    expect(openPileAccess(true, ['self.deck', 'opp.hand'])).toEqual({ deck: true, hand: false, adventureDeck: false });
    expect(openPileAccess(false, ['self.deck', 'opp.hand'])).toEqual({ deck: false, hand: true, adventureDeck: false });
    expect(openPileAccess(false, ['opp.deck', 'opp.adventureDeck'])).toEqual({
      deck: true,
      hand: false,
      adventureDeck: true,
    });
    expect(openPileAccess(true, [])).toEqual({ deck: false, hand: false, adventureDeck: false });
  });

  it("puts a held puzzle's deck slots where the server will put their cards: the shallowest first, past the end last", () => {
    const deck = boardPileCards(board, 'deck', 'freeps', 'alice');
    expect(deck.map((card) => card.id)).toEqual(['40', '41']);
    const slots = readPuzzleSlots([
      { id: 'late', zone: 'deck', position: 7 },
      { id: 'second', zone: 'deck', position: 2 },
      { id: 'top', zone: 'deck' },
      { id: 'third', zone: 'deck', position: 3 },
    ]).map((slot) => ({ slot, card: null }));
    const order = deckWithSlots(deck, slots).map((entry) => entry.card?.id ?? entry.slot?.slot.id);
    // (top: 1st; second: 2nd counting the top; third: 3rd; then the deck's two; late is past the end)
    expect(order).toEqual(['top', 'second', 'third', '40', '41', 'late']);
    expect(deckWithSlots(deck, []).map((entry) => entry.card?.id)).toEqual(['40', '41']);
  });
});
