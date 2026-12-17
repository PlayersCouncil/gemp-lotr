/**
 * What a scripted game (a scenario: a tutorial, a puzzle) tells the page beside the game itself: who it is and how it
 * plays (`info`), what the scenario is, read before anything is asked (`briefing`), what the script has to say about
 * the decision at hand and which answers it takes (`step`), that the game has left its script (`offscript`), and how it
 * ended (`end`). The server sends each as JSON in the `scenario`
 * attribute of a game event of type S, to the person playing only (LiveScenario.java builds them). Pure: read from
 * the JSON with every field checked, so the rest of the page can rely on the shapes.
 */
import { listOf, parseJson, stringsOf } from '../../api/json';
import { legacyRelativeImages } from '../../platform/app-paths';
import { editLevel, EditLevel, editMode, EditMode, editTools } from '../table-edit/edit-board';
import { EditTool } from '../table-edit/edit-ops';
import { OpenPile, readOpenPiles } from '../table-edit/edit-piles';
import { PuzzleSlot, readPuzzleSlots, readStripRow, SlotRow } from '../table-edit/puzzle-slots';
import { readScenarioScore, ScenarioScore } from './scenario-score';
import { OtherSeat, readOtherSeat, readOtherSeats, readSeat } from '../table-edit/table-seat';

export type ScenarioKind = 'tutorial' | 'puzzle' | 'sandbox';
export type ScenarioSeat = 'freeps' | 'shadow';

/** Where the scenario stands in the campaign it is part of. */
export interface ScenarioCampaign {
  id: string;
  title: string;
  position: number;
  count: number;
  next: { id: string; title: string } | null;
}

/** The player's own settings a scenario fixes for its game (null: the player's own). */
export interface ScenarioSettings {
  autoAccept: boolean | null;
  autoDismissDeckReveal: boolean | null;
  /** The animation speed slider's step, -4 to 4. */
  animationSpeed: number | null;
}

export interface ScenarioInfo {
  type: 'info';
  id: string;
  kind: ScenarioKind;
  title: string;
  /** The seat of the person playing. */
  humanSeat: ScenarioSeat;
  /** The scripted opponent's name as the game knows it, and the name it is shown under. */
  opponent: string;
  opponentName: string;
  settings: ScenarioSettings;
  /** How far a bubble sits from what it points at where its message doesn't say (see ScenarioMessage.gap). */
  bubbleGap: string | null;
  /** The checkpoint step the game was brought back to, or null for a game from the beginning. */
  resumedAt: number | null;
  /**
   * Both seats take turns: the person is the Free Peoples player on their own turns and a Shadow player on the
   * opponent's (the step says which, `ScenarioStep.role`). False: the person always plays their seat's role.
   */
  twoSided: boolean;
  /** How the game opens: the board laid out by the scenario, or the game's own opening played (the bid, ...). */
  opening: 'board' | 'game';
  campaign: ScenarioCampaign | null;
  /** The person is writing the scenario as they play it (the authoring panel goes with this)... */
  author: boolean;
  /** ...or playing a draft of it as a player would. */
  draftTest: boolean;
  /**
   * Whether the table is being changed by hand (`edit`: nobody is asked anything) or played (`play`). Sent again
   * whenever it, `canStop` or `canStart` changes.
   */
  mode: EditMode;
  /** What the person may change in edit mode: nothing (`none`), a puzzle's slots, a sandbox's everything. */
  level: Exclude<EditLevel, 'author'>;
  /** The kinds of change allowed (a sandbox's `options.tools`). */
  tools: readonly EditTool[];
  /** Play can be stopped for edit mode now (the game is at rest), or started again from it. */
  canStop: boolean;
  canStart: boolean;
  // (a puzzle's `slots` and `undo` come here too: the puzzle page reads them)
  /** A puzzle's slots (empty for a scenario without), each with the card in it as the game was built. */
  slots?: readonly PuzzleSlot[];
  /**
   * The row of the table that shows a puzzle's slots with no place on the table (the slots strip: the file's
   * `options.additionalCards`); the person's own support row where the server does not say.
   */
  additionalCards?: SlotRow;
  /** Whether the game can be taken back (the scenario's `options.undo`); null where the server does not say. */
  undo?: boolean | null;
  /** The hidden piles the person may look in (the scenario's `options.openPiles`); none where the server does not say. */
  openPiles?: readonly OpenPile[];
  // (flip table, ef-notes Part 2 E: always filled by the parser; optional so other specs' literals stay valid)
  /** The person's name as the server knows them (the logged-in player), whichever seat the page looks from. */
  human?: string | null;
  /** The seat this page shows the table from: the person's own (`humanSeat`) unless flipped. */
  seat?: ScenarioSeat;
  /** Who plays the seat the person does not sit in (a sandbox's); null for a scenario that is not a sandbox. */
  otherSeat?: OtherSeat | null;
  /** The choices of `otherSeat` on offer, in order (no `bot` on a server without one); empty outside a sandbox. */
  otherSeats?: readonly OtherSeat[];
  /** The seat whose decision the game waits on (the person's if both), or null; said while stopped too. */
  waitingOn?: ScenarioSeat | null;
  /** Whether the table can be flipped (a sandbox, or an author at the table). */
  canFlip?: boolean;
}

export type MessageSide = 'auto' | 'above' | 'below' | 'left' | 'right';
export type HighlightStyle = 'gold' | 'red' | 'green' | 'blue';
/** What takes a message off the screen: its button, the decision's answer, a card's information opened, or closed. */
export type MessageAdvance = 'next' | 'decision' | 'inspect' | 'close';
export type MessageMoment = 'start' | 'picked' | 'assigned' | 'ready';

/** A part of a picture, in hundredths of its width and height: left, top, width, height. */
export type PartRect = readonly [number, number, number, number];

/** A card or picture a message shows large, with the parts of it the message is about. */
export interface ScenarioZoom {
  blueprint: string | null;
  image: string | null;
  magnify: number;
  focus: readonly { name: string | null; rect: PartRect }[];
}

export interface ScenarioMessage {
  /**
   * Its place among the messages of its step in the scenario's file, from 0. A message whose condition doesn't hold is
   * left out of what the server sends, so this is not always its place in the list it came in (see messagePlace).
   * Null where the server doesn't say: a closing message, or a game recorded before messages could be left out.
   */
  index: number | null;
  header: string | null;
  /** The message, as the server rendered it (HTML: paragraphs, card links, culture and twilight icons). */
  html: string;
  /** What the bubble points at (see scenario anchors); none: it sits in the middle. */
  anchors: readonly string[];
  /** "3": hundredths of the window's shorter side; "20px": pixels; null: the scenario's, else the stock distance. */
  gap: string | null;
  highlight: readonly string[];
  highlightStyle: HighlightStyle;
  /** What the bubble must not cover. */
  avoid: readonly string[];
  side: MessageSide;
  advance: MessageAdvance;
  /** For `inspect`: the card (by its name in the scenario) whose information has to be opened; null: any. */
  advanceCard: string | null;
  /** Buttons in place of Next; the one pressed is told to the server. */
  choices: readonly { name: string; label: string }[];
  /** Shown at a moment inside the answering instead of when the step starts. */
  on: { moment: MessageMoment; card: string | null } | null;
  zoom: ScenarioZoom | null;
}

/** What a step takes for an answer. */
export interface ScenarioAllow {
  /**
   * The answers, as the game takes them for this decision: an action's id; card ids joined by commas ("" for none);
   * for an assignment "character minion minion" groups joined by commas, in the order they are to be made; a choice's
   * place in its list; a number.
   */
  answers: readonly string[];
  pass: boolean;
  /** What to say of any other click (HTML), or null for the stock line. */
  otherwise: string | null;
  /** What to say of a click on one card (by its name in the scenario; HTML). */
  hints: Readonly<Record<string, string>>;
}

export interface ScenarioStep {
  type: 'step';
  step: number;
  /** Which step of a block (from 1), or 0 for a step of the script itself. */
  sub: number;
  /** Whose decision it is about; the opponent's is only read. */
  seat: 'human' | 'opponent';
  /** A step read before the person's own decision is asked. */
  pause: boolean;
  /** The role the person plays at this moment (in a two-sided game, it changes with the turn); null: their seat's. */
  role: ScenarioSeat | null;
  /** Whose turn it is, and which (the game's own count; 0 in the game's own opening); null when not said. */
  turnOf: 'human' | 'opponent' | null;
  turn: number | null;
  /** The last checkpoint step reached (this one, if it is one), which the game can be taken back to; null: none. */
  lastCheckpoint: number | null;
  messages: readonly ScenarioMessage[];
  /** Where a printed part of a card is on it, by "name:part" in lower case. */
  parts: Readonly<Record<string, PartRect>>;
  /** Null: any answer. */
  allow: ScenarioAllow | null;
  /** The card id each name used by the step has at this moment. */
  cards: Readonly<Record<string, string>>;
}

/**
 * The scenario's opening (its file's `opening`): what the scenario is and what the person is to do, read with Next
 * over the board as it is laid out before anything is asked, and again from the scenario's menu (Briefing). It answers
 * nothing. Sent once the game is laid out, and again to a page that connects again.
 */
export interface ScenarioBriefing {
  type: 'briefing';
  /** The page shows it by itself when it arrives: the person comes to the scenario here (not a game started again). */
  shows: boolean;
  /** Each waits for Next, or for a card's information to be opened or closed. Empty: the scenario has no opening. */
  messages: readonly ScenarioMessage[];
  /** Where a printed part of a card is on it, by "name:part" in lower case. */
  parts: Readonly<Record<string, PartRect>>;
  /** The card id of each name the messages point at that is on the table. */
  cards: Readonly<Record<string, string>>;
}

export interface ScenarioOffScript {
  type: 'offscript';
  message: string | null;
}

/** `ended`: a sandbox's game came to its end (a sandbox is never complete or failed). */
export type ScenarioResult = 'complete' | 'failed' | 'off_script' | 'abandoned' | 'error' | 'ended';

export interface ScenarioEnd {
  type: 'end';
  result: ScenarioResult;
  messages: readonly ScenarioMessage[];
  message: string | null;
  /** The last checkpoint step reached, or null. */
  checkpoint: number | null;
  /**
   * The game left its script and the scenario has it played again (outcome.offScript.result: restart, the default),
   * rather than counting it a failure (`fail`). Only ever true with the result `off_script`.
   */
  restart: boolean;
  /** Who won the game, where it was played to its end (a sandbox's): the person, the opponent; null: nobody said. */
  winner: 'human' | 'opponent' | null;
  /** Why the game ended, in the game's words ("The Ring-Bearer is dead"), or null. */
  reason: string | null;
  /** The page offers Reset: a fresh game of the sandbox as it opened. */
  reset: boolean;
  /** A scored puzzle's score (null: unscored). */
  score?: ScenarioScore | null;
  /** The puzzle was solved with cards no solution of its author's lists. */
  unlisted?: boolean;
}

export type ScenarioEvent = ScenarioInfo | ScenarioStep | ScenarioBriefing | ScenarioOffScript | ScenarioEnd;

/**
 * The scripted opponent's name, which everybody at a scripted game is sent, spectators too (and nothing else of the
 * scenario): the account it plays under and the name the game shows it by, as the info has them.
 */
export interface ScenarioNames {
  type: 'names';
  opponent: string;
  opponentName: string;
  /** The person playing: a spectator watches from their side of the table, all game long. Null where not said. */
  human?: string | null;
}

/** A card the solver of a held puzzle has put in a slot, as everybody at the game is told it. */
export interface HeldPick {
  blueprintId: string;
  name: string;
}

/**
 * A held puzzle as everybody at the game is told it, spectators too (LiveScenario.heldEvent): its slots (where each is
 * drawn and what it is called; not what it may hold, `pool` and `filter` null), the row of the Additional Cards box,
 * and the cards the solver has put in the slots so far, by slot id.
 */
export interface ScenarioHeld {
  type: 'held';
  additionalCards: SlotRow;
  slots: readonly PuzzleSlot[];
  picks: Readonly<Record<string, HeldPick>>;
  /** How many times the picks have been changed: of two words of them, the one with more changes is the later. */
  change: number;
}

/** A puzzle's opening as everybody at the game is told it (each message's heading and text, nothing else). */
export interface ScenarioOpening {
  type: 'opening';
  messages: readonly { header: string | null; html: string }[];
}

/** What a scripted game tells everybody at it, spectators too: nothing that is the player's alone. */
export type ScenarioShared = ScenarioNames | ScenarioHeld | ScenarioOpening;

type Json = Record<string, unknown>;

const isObject = (value: unknown): value is Json =>
  typeof value === 'object' && value !== null && !Array.isArray(value);
const string = (value: unknown): string | null => (typeof value === 'string' ? value : null);
const number = (value: unknown): number | null => (typeof value === 'number' && Number.isFinite(value) ? value : null);
const boolean = (value: unknown): boolean | null => (typeof value === 'boolean' ? value : null);
const strings = (value: unknown): string[] => stringsOf(value);
const html = (value: unknown): string | null => {
  const text = string(value);
  return text === null ? null : legacyRelativeImages(text);
};

function oneOf<T extends string>(value: unknown, known: readonly T[], fallback: T): T {
  return known.includes(value as T) ? (value as T) : fallback;
}

function partRect(value: unknown): PartRect | null {
  const list = listOf(value);
  if (list.length !== 4) return null;
  const [left, top, width, height] = list.map(number);
  if (left == null || top == null || width == null || height == null) return null;
  return [left, top, width, height];
}

function zoom(value: unknown): ScenarioZoom | null {
  if (!isObject(value)) return null;
  const focus = listOf(value['focus']);
  return {
    blueprint: string(value['blueprint']),
    image: string(value['image']),
    magnify: Math.max(1, number(value['magnify']) ?? 1),
    focus: focus.flatMap((part: unknown) => {
      const rect = isObject(part) ? partRect(part['rect']) : null;
      return rect && isObject(part) ? [{ name: string(part['name']), rect }] : [];
    }),
  };
}

function message(value: unknown): ScenarioMessage | null {
  if (!isObject(value)) return null;
  const on = value['on'];
  const anchors = strings(value['anchors']);
  const anchor = string(value['anchor']);
  const choices = listOf(value['choices']);
  const index = number(value['index']);
  return {
    index: index !== null && Number.isInteger(index) && index >= 0 ? index : null,
    header: string(value['header']),
    html: html(value['html']) ?? '',
    // (a game recorded before a message could point at several things names the one)
    anchors: anchors.length > 0 ? anchors : anchor !== null ? [anchor] : [],
    gap: string(value['gap']),
    highlight: strings(value['highlight']),
    highlightStyle: oneOf<HighlightStyle>(value['highlightStyle'], ['gold', 'red', 'green', 'blue'], 'gold'),
    avoid: strings(value['avoid']),
    side: oneOf<MessageSide>(value['side'], ['auto', 'above', 'below', 'left', 'right'], 'auto'),
    advance: oneOf<MessageAdvance>(value['advance'], ['next', 'decision', 'inspect', 'close'], 'next'),
    advanceCard: string(value['advanceCard']),
    choices: choices.flatMap((choice: unknown) => {
      const name = isObject(choice) ? string(choice['name']) : null;
      return name !== null && isObject(choice) ? [{ name, label: string(choice['label']) ?? name }] : [];
    }),
    on: isObject(on)
      ? {
          moment: oneOf<MessageMoment>(on['moment'], ['start', 'picked', 'assigned', 'ready'], 'start'),
          card: string(on['card']),
        }
      : null,
    zoom: zoom(value['zoom']),
  };
}

function messages(value: unknown): ScenarioMessage[] {
  return listOf(value).flatMap((item: unknown) => {
    const parsed = message(item);
    return parsed ? [parsed] : [];
  });
}

function allow(value: unknown): ScenarioAllow | null {
  if (!isObject(value)) return null;
  const hints = isObject(value['hints']) ? value['hints'] : {};
  return {
    answers: strings(value['answers']),
    pass: boolean(value['pass']) ?? false,
    otherwise: html(value['otherwise']),
    hints: Object.fromEntries(
      Object.entries(hints).flatMap(([name, text]) => {
        const hint = html(text);
        return hint === null ? [] : [[name, hint] as const];
      }),
    ),
  };
}

function campaign(value: unknown): ScenarioCampaign | null {
  if (!isObject(value)) return null;
  const id = string(value['id']);
  if (id === null) return null;
  const next = value['next'];
  const nextId = isObject(next) ? string(next['id']) : null;
  return {
    id,
    title: string(value['title']) ?? id,
    position: number(value['position']) ?? 1,
    count: number(value['count']) ?? 1,
    next: nextId !== null && isObject(next) ? { id: nextId, title: string(next['title']) ?? nextId } : null,
  };
}

function info(value: Json): ScenarioInfo | null {
  const id = string(value['id']);
  if (id === null) return null;
  const opponent = string(value['opponent']) ?? '';
  return {
    type: 'info',
    id,
    kind: oneOf<ScenarioKind>(value['kind'], ['tutorial', 'puzzle', 'sandbox'], 'tutorial'),
    title: string(value['title']) ?? id,
    humanSeat: oneOf<ScenarioSeat>(value['humanSeat'], ['freeps', 'shadow'], 'freeps'),
    opponent,
    opponentName: string(value['opponentName']) ?? opponent,
    settings: {
      autoAccept: boolean(value['autoAccept']),
      autoDismissDeckReveal: boolean(value['autoDismissDeckReveal']),
      animationSpeed: number(value['animationSpeed']),
    },
    bubbleGap: string(value['bubbleGap']),
    resumedAt: number(value['resumedAt']),
    twoSided: boolean(value['twoSided']) ?? false,
    opening: value['opening'] === 'game' ? 'game' : 'board',
    campaign: campaign(value['campaign']),
    author: boolean(value['author']) ?? false,
    draftTest: boolean(value['draftTest']) ?? false,
    mode: editMode(value['mode']),
    level: ((level) => (level === 'author' ? 'none' : level))(editLevel(value['level'])),
    tools: editTools(value['tools']),
    canStop: boolean(value['canStop']) ?? false,
    canStart: boolean(value['canStart']) ?? false,
    slots: readPuzzleSlots(value['slots']),
    additionalCards: readStripRow(value['additionalCards']),
    undo: boolean(value['undo']),
    openPiles: readOpenPiles(value['openPiles']),
    human: string(value['human']),
    seat: readSeat(value['seat']) ?? oneOf<ScenarioSeat>(value['humanSeat'], ['freeps', 'shadow'], 'freeps'),
    otherSeat: readOtherSeat(value['otherSeat']),
    otherSeats: readOtherSeats(value['otherSeats']),
    waitingOn: readSeat(value['waitingOn']),
    canFlip: boolean(value['canFlip']) ?? false,
  };
}

/** Where printed parts of cards are, by "name:part" in lower case. */
function parts(value: unknown): Record<string, PartRect> {
  return Object.fromEntries(
    Object.entries(isObject(value) ? value : {}).flatMap(([name, rect]) => {
      const parsed = partRect(rect);
      return parsed ? [[name.toLowerCase(), parsed] as const] : [];
    }),
  );
}

/** The card id of each name (the game's card ids are numbers to the server and text to the page). */
function cardIds(value: unknown): Record<string, string> {
  return Object.fromEntries(
    Object.entries(isObject(value) ? value : {}).flatMap(([name, id]) =>
      typeof id === 'number' || typeof id === 'string' ? [[name, String(id)] as const] : [],
    ),
  );
}

function briefing(value: Json): ScenarioBriefing {
  return {
    type: 'briefing',
    shows: boolean(value['shows']) ?? false,
    messages: messages(value['messages']),
    parts: parts(value['parts']),
    cards: cardIds(value['cards']),
  };
}

function step(value: Json): ScenarioStep | null {
  const stepNumber = number(value['step']);
  if (stepNumber === null) return null;
  return {
    type: 'step',
    step: stepNumber,
    sub: number(value['sub']) ?? 0,
    seat: value['seat'] === 'opponent' ? 'opponent' : 'human',
    pause: boolean(value['pause']) ?? false,
    role: value['role'] === 'freeps' || value['role'] === 'shadow' ? value['role'] : null,
    turnOf: value['turnOf'] === 'human' || value['turnOf'] === 'opponent' ? value['turnOf'] : null,
    turn: number(value['turn']),
    lastCheckpoint: number(value['lastCheckpoint']),
    messages: messages(value['messages']),
    parts: parts(value['parts']),
    allow: allow(value['allow']),
    cards: cardIds(value['cards']),
  };
}

function end(value: Json): ScenarioEnd {
  return {
    type: 'end',
    result: oneOf<ScenarioResult>(
      value['result'],
      ['complete', 'failed', 'off_script', 'abandoned', 'error', 'ended'],
      'error',
    ),
    messages: messages(value['messages']),
    message: html(value['message']),
    checkpoint: number(value['checkpoint']),
    restart: boolean(value['restart']) ?? false,
    winner: value['winner'] === 'human' || value['winner'] === 'opponent' ? value['winner'] : null,
    reason: string(value['reason']),
    reset: boolean(value['reset']) ?? false,
    score: readScenarioScore(value['score']),
    unlisted: boolean(value['unlisted']) ?? false,
  };
}

/**
 * A message's place among its step's messages in the scenario's file: what it says (`index`), else its place in the
 * list it came in (a game recorded before messages could be left out has every one in its place). -1: not one of them.
 */
export function messagePlace(messages: readonly ScenarioMessage[], message: ScenarioMessage): number {
  const at = messages.indexOf(message);
  return at < 0 ? -1 : (message.index ?? at);
}

/** A held puzzle as the server says it (the shared "held" event, or the answer to POST scenarios/held's `held`). */
export function readHeld(value: unknown): ScenarioHeld | null {
  return isObject(value) ? held(value) : null;
}

function held(value: Json): ScenarioHeld {
  const picks: Record<string, HeldPick> = {};
  const given = isObject(value['picks']) ? value['picks'] : {};
  for (const [slot, card] of Object.entries(given)) {
    const blueprintId = isObject(card) ? string(card['blueprintId']) : null;
    if (blueprintId) picks[slot] = { blueprintId, name: (isObject(card) ? string(card['name']) : null) ?? blueprintId };
  }
  return {
    type: 'held',
    additionalCards: readStripRow(value['additionalCards']),
    slots: readPuzzleSlots(value['slots']),
    picks,
    change: number(value['change']) ?? 0,
  };
}

/** A scenario event from its JSON; null for anything that isn't one (unreadable, or of a kind the page doesn't know). */
export function parseScenarioEvent(json: string): ScenarioEvent | ScenarioShared | null {
  let value: unknown;
  try {
    value = parseJson(json);
  } catch {
    return null;
  }
  if (!isObject(value)) return null;
  switch (value['type']) {
    case 'info':
      return info(value);
    case 'step':
      return step(value);
    case 'briefing':
      return briefing(value);
    case 'offscript':
      return { type: 'offscript', message: html(value['message']) };
    case 'end':
      return end(value);
    case 'names': {
      const opponent = string(value['opponent']);
      const opponentName = string(value['opponentName']);
      return opponent && opponentName ? { type: 'names', opponent, opponentName, human: string(value['human']) } : null;
    }
    case 'held':
      return held(value);
    case 'opening':
      return {
        type: 'opening',
        messages: listOf(value['messages']).flatMap((item: unknown) => {
          if (!isObject(item)) return [];
          return [{ header: string(item['header']), html: html(item['html']) ?? '' }];
        }),
      };
    default:
      return null;
  }
}
