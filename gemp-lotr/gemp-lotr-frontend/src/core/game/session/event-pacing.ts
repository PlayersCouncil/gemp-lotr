/**
 * How long each game event holds the page, as the legacy page's animation queue did (gameAnimations.js): the next
 * event waits until a card put into play has flown to its place, a removed card has faded, an activated card has
 * flashed, a played event has been shown. Pure: the page draws the animation (GameAnimation) for that time.
 */
import { Decision, GameEvent } from '../protocol/game-events';
import { openingMessages } from '../scenario/scenario-plan';

/** The legacy durations at normal speed (ms). */
export const DURATIONS = {
  playEvent: 1500,
  putCardIntoPlay: 1500,
  cardAffectsCard: 1200,
  cardActivated: 1200,
  decision: 1200,
  removeCardFromPlay: 600,
  flip: 80,
} as const;

/**
 * How long the table stays with the other side's assignments, or the skirmish they started, laid out before the next
 * thing happens (ms at normal speed): long enough to take them in. Its own value, whatever the action pause.
 */
export const TABLE_PAUSE_MS = 1000;

/** What the page draws while an event holds it. */
export type GameAnimation =
  | { kind: 'put'; cardId: string }
  | { kind: 'remove'; cardIds: readonly string[] }
  | { kind: 'flip'; cardIds: readonly string[]; phase: 'out' | 'in' }
  | { kind: 'activate'; cardId: string }
  | { kind: 'event'; blueprintId: string; testingText: string | null }
  | { kind: 'affect'; blueprintId: string; cardIds: readonly string[] }
  | { kind: 'decision' }
  /** A scripted game's message being read in a replay (nothing is drawn for it: the message is what shows). */
  | { kind: 'read'; message: number };

/** One stretch of time an event holds the page: drawn as `animation`, before or after the event changes the game. */
export interface EventPause {
  animation: GameAnimation;
  /** ms at normal speed (times the speed's factor). */
  duration: number;
  when: 'before' | 'after';
}

export interface PacingContext {
  /** False for the game's whole state as the page opens (nothing animates then). */
  animate: boolean;
  replay: boolean;
  spectator: boolean;
  /** The participant at the bottom of the table. */
  bottom: string | null;
  /**
   * Whether the page has the card: it was sent to the player and is still in the game as the page holds it (on the
   * table, in a pile, in the hand). The legacy page flashed an activated card only when it had a div for it, and it
   * made one for every card it was sent.
   */
  has: (cardId: string) => boolean;
  /**
   * Whose the card is as the page holds it (null when unknown): a card event the server sends without who performed
   * it (a required trigger's CA, a card discarded in reconciling) is the owner's for the steps.
   */
  ownerOf: (cardId: string) => string | null;
  /**
   * What the player chose in the answer that brought the event (the answer to the player's own request), or null
   * (news, a replay, the game's whole state): the table's moves it made are the player's own (tableMove).
   */
  own: OwnChoice | null;
}

/**
 * What an answer of the player lays out on the table: the minions it assigned (minion id → character id), and the card
 * it chose (the skirmish to resolve next is chosen by a card selection of its character, or of a minion of a skirmish
 * split in several).
 */
export interface OwnChoice {
  assignments: Readonly<Record<string, string>>;
  card: string | null;
}

/**
 * What the answer `value` to `decision` lays out (see OwnChoice): an assignment's "character minion minion" for each
 * character, joined by commas; a card selection's one card. Null for any other answer.
 */
export function ownChoice(decision: Decision, value: string): OwnChoice | null {
  if (decision.type === 'ASSIGN_MINIONS') {
    const assignments: Record<string, string> = {};
    for (const group of value.split(',')) {
      const [character, ...minions] = group.split(' ').filter((id) => id !== '');
      if (character !== undefined) for (const minion of minions) assignments[minion] = character;
    }
    return { assignments, card: null };
  }
  if (decision.type === 'CARD_SELECTION' && value !== '' && !value.includes(',')) {
    return { assignments: {}, card: value };
  }
  return null;
}

/**
 * Whether `event` lays out on the table what the player didn't just choose: assignments (AA) not made by the
 * player's own answer, a skirmish (SS) the player's own answer didn't choose. The events name nobody: the other side's
 * assignments (a bot's, or the minions left over), an assignment by a card or a rule, a skirmish another chose all
 * come so. After it the table stays a while (TABLE_PAUSE_MS, nextStep).
 */
export function tableMove(event: GameEvent, context: PacingContext): boolean {
  const own = context.own;
  switch (event.type) {
    case 'AA':
      return !own || !event.opposingCardIds.every((minion) => own.assignments[minion] === event.cardId);
    case 'SS': {
      const chosen = own?.card ?? null;
      return chosen === null || (event.cardId !== chosen && !event.opposingCardIds.includes(chosen));
    }
    default:
      return false;
  }
}

/** Zones a card put into play doesn't fly into (piles and the hand). */
const NO_FLIGHT = ['DISCARD', 'DEAD', 'HAND', 'ADVENTURE_DECK', 'DECK'];

/** Whether a participant's action is played out on this page: another's, or anybody's when watching. */
function othersOf(participantId: string | null, context: PacingContext): boolean {
  return context.spectator || context.replay || participantId !== context.bottom;
}

/** The pauses of one event, in order. The player's own actions aren't played out to them (unless watching). */
export function eventPauses(event: GameEvent, context: PacingContext): EventPause[] {
  if (!context.animate) return [];
  const others = (participantId: string | null) => othersOf(participantId, context);
  switch (event.type) {
    case 'PCIP':
      return others(event.participantId) && !NO_FLIGHT.includes(event.zone ?? '')
        ? [{ animation: { kind: 'put', cardId: event.cardId }, duration: DURATIONS.putCardIntoPlay, when: 'after' }]
        : [];
    case 'RCFP':
      return others(event.participantId)
        ? [
            {
              animation: { kind: 'remove', cardIds: event.cardIds },
              duration: DURATIONS.removeCardFromPlay,
              when: 'before',
            },
          ]
        : [];
    case 'FCIP':
      return event.cardIds.length === 0
        ? []
        : [
            {
              animation: { kind: 'flip', cardIds: event.cardIds, phase: 'out' },
              duration: DURATIONS.flip,
              when: 'before',
            },
            {
              animation: { kind: 'flip', cardIds: event.cardIds, phase: 'in' },
              duration: DURATIONS.flip,
              when: 'after',
            },
          ];
    case 'CA':
      // A trigger of a card the player wasn't sent (the opponent's hand or deck, a closed discard pile) shows nothing
      return others(event.participantId) && context.has(event.cardId)
        ? [{ animation: { kind: 'activate', cardId: event.cardId }, duration: DURATIONS.cardActivated, when: 'after' }]
        : [];
    case 'EP':
      return others(event.participantId)
        ? [
            {
              animation: { kind: 'event', blueprintId: event.blueprintId, testingText: event.testingText },
              duration: DURATIONS.playEvent,
              when: 'after',
            },
          ]
        : [];
    case 'CAC':
      return others(event.participantId)
        ? [
            {
              animation: { kind: 'affect', blueprintId: event.blueprintId, cardIds: event.affectedCardIds },
              duration: DURATIONS.cardAffectsCard,
              when: 'after',
            },
          ]
        : [];
    case 'D':
      // A replay shows each decision a while
      return context.replay ? [{ animation: { kind: 'decision' }, duration: DURATIONS.decision, when: 'after' }] : [];
    case 'S':
      // A replay shows each message a step opens with for as long as it takes to read
      return context.replay && event.scenario?.type === 'step'
        ? openingMessages(event.scenario).map((message, index) => ({
            animation: { kind: 'read' as const, message: index },
            duration: readingTime(message.html),
            when: 'after' as const,
          }))
        : [];
    default:
      return [];
  }
}

/**
 * What an event is to the pause between steps (nextStep): a card the other side played or used ('card'), the game
 * moving on ('game'), or what an action did to the table ('effect'); null for what only goes with a step (messages,
 * stats, twilight, whose turn it is, a decision) and for the bottom player's own cards.
 */
export type StepKind = 'card' | 'effect' | 'game';

/**
 * The step being shown: what opened it; the last event that was part of a step (its type and kind); whether that
 * event was the one just before (`touching`: nothing went with the step since); and whether the step lays out the
 * other side's assignments or skirmish (`held`: tableMove), which the table pause follows.
 */
export interface StepState {
  opened: StepKind | null;
  last: { type: GameEvent['type']; kind: StepKind } | null;
  touching: boolean;
  held: boolean;
}

/** Nothing shown yet: the next step is the first, shown at once. */
export const NO_STEPS: StepState = { opened: null, last: null, touching: false, held: false };

/**
 * The pause before an event (nextStep): none, the action pause between two steps ('step'), or the table pause after
 * the other side's assignments or skirmish ('table': TABLE_PAUSE_MS, or the action pause if that is longer).
 */
export type StepPause = false | 'step' | 'table';

/** Who performed a card's event, for the steps: as the server says, or else the card's owner as the page holds it. */
function performer(event: { participantId: string | null; cardId: string }, context: PacingContext): string | null {
  return event.participantId ?? context.ownerOf(event.cardId);
}

/** What `event` is to the steps (see StepKind). */
export function stepOf(event: GameEvent, context: PacingContext): StepKind | null {
  const others = (participantId: string | null) => othersOf(participantId, context);
  switch (event.type) {
    case 'PCIP':
      return others(event.participantId) && !NO_FLIGHT.includes(event.zone ?? '') ? 'card' : null;
    case 'CA':
      // A card the page doesn't have shows nothing: no step either
      return others(performer(event, context)) && context.has(event.cardId) ? 'card' : null;
    case 'EP':
    case 'CAC':
      return others(performer(event, context)) ? 'card' : null;
    case 'GPC':
    case 'PP':
    case 'AA':
    case 'SS':
    case 'ES':
      return 'game';
    case 'RCFP': {
      // Cards the page doesn't have (from the opponent's hand) go unseen: no step
      const shown = event.cardIds.filter((cardId) => context.has(cardId));
      return shown.length > 0 && others(event.participantId ?? context.ownerOf(shown[0] ?? '')) ? 'effect' : null;
    }
    case 'MCIP':
      return others(performer(event, context)) ? 'effect' : null;
    case 'FCIP':
      return event.cardIds.length > 0 ? 'effect' : null;
    case 'AT':
    case 'RT':
    case 'ATS':
    case 'RFS':
      return 'effect';
    default:
      return null;
  }
}

/**
 * Whether the page pauses before `event`, and the steps after it. What the server sends is
 * shown a step at a time: each card the other side plays or uses, each move of the game (a phase, the fellowship
 * moving, assignments, a skirmish starting or ending) and each effect that isn't a card's own is a step, and the pause
 * comes between two steps, never before the first (the player's own answer shows at once) or after the last (a
 * decision isn't held back). Everything else goes with the step it comes in. Joined to the step before:
 * - an event of the same type right after it (the assignments of one decision, wounds dealt at once, cards put into
 *   play together);
 * - a move of the game after a move of the game, whatever went with it between: the game moving on with nobody
 *   acting (phases nobody plays in, a skirmish starting with its phase, ending with the next) is one step;
 * - an effect after a card or an effect (what the card did).
 * A card or effect and a move of the game after it, or a move of the game and a card or effect after it, are two
 * steps. A decision ends a run of steps; nothing pauses while the game's whole state is applied (`animate` false).
 *
 * The other side's assignments, or a skirmish the player didn't choose (tableMove), are held a while (the table pause,
 * 'table'): the step that lays them out ends with them, and whatever comes next is a step of its own, even a move of
 * the game (the skirmish chosen after the assignments, a skirmish's end after it began), and waits the table pause.
 * Only what is part of them still goes with them: more assignments right after, the skirmish phase right after its
 * skirmish. An assignment taken away (RA) is then a move of the game too, so that the fight leaves the assignments
 * with the skirmish that takes it, not before. A decision isn't held: the player looks as long as they like there.
 */
export function nextStep(
  event: GameEvent,
  context: PacingContext,
  state: StepState,
): { pause: StepPause; state: StepState } {
  if (!context.animate || event.type === 'D') return { pause: false, state: NO_STEPS };
  const kind = stepOf(event, context) ?? (state.held && event.type === 'RA' ? 'game' : null);
  if (kind === null) return { pause: false, state: { ...state, touching: false } };
  const last = { type: event.type, kind };
  const table = tableMove(event, context);
  if (state.held) {
    const part =
      (state.touching && state.last?.type === event.type) || (state.last?.type === 'SS' && event.type === 'GPC');
    return part
      ? { pause: false, state: { ...state, last, touching: true } }
      : { pause: 'table', state: { opened: kind, last, touching: true, held: table } };
  }
  const joined =
    (state.touching && state.last?.type === event.type) ||
    (kind === 'game' && state.last?.kind === 'game') ||
    (kind === 'effect' && (state.opened === 'card' || state.opened === 'effect'));
  if (state.opened === null || joined) {
    return { pause: false, state: { opened: state.opened ?? kind, last, touching: true, held: table } };
  }
  return { pause: 'step', state: { opened: kind, last, touching: true, held: table } };
}

/** How long a replay leaves a message of so many words up (ms at normal speed). */
export function readingTime(html: string): number {
  const words = html
    .replace(/<[^>]*>/g, ' ')
    .split(/\s+/)
    .filter((word) => word !== '').length;
  return 1500 + 280 * words;
}

/** The factor of the animations' durations for the animation speed setting (-4 to 4): 2 to the minus speed. */
export function speedFactor(speed: number): number {
  return 2 ** -speed;
}
