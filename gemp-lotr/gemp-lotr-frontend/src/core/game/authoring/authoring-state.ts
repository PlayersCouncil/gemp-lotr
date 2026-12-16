/**
 * What the server's scenario authoring tool (ScenarioAuthoring.java, under /scenarios/author/) answers with: the state
 * of the author's draft and of the game it is being written in (`describe`), the draft itself as its file has it
 * (ScenarioWriter.toJson), and what a change comes back with (`result`). Types only: the server builds every answer
 * from the same few methods, so the panel takes them as they come.
 *
 * The draft's own shapes are as loose as the file format is: a step's When can be a line of terms or an object, a
 * message a string or an object, and so on. Each such part is typed as the union it is.
 */

import { CardModifier, ModifyVocabulary, PuzzleState, SandboxTools, StartModifier } from './puzzle-state';

/** A seat as the draft names it. */
export type DraftSeat = 'freeps' | 'shadow';
export type ScenarioKind = 'tutorial' | 'puzzle' | 'sandbox';
/** What became of a step in the game in hand (StepStatus, lower-cased). */
export type StepStatus = 'unreached' | 'matched' | 'skipped' | 'bypassed';
/** What a decision is, in the scenario's words (AnswerCompiler.typeName). */
export type DecisionKind = 'action' | 'actionChoice' | 'cards' | 'arbitrary' | 'choice' | 'number' | 'assign';
/** The panel's tabs. */
export type AuthoringTab = 'timeline' | 'step' | 'opponent' | 'board' | 'scenario';

/* ------------------------------------------------------------------ the draft (ScenarioWriter.toJson) */

/** A requirement of the game's own (`{type: canSpot, filter: ...}`): whatever its type takes. */
export type DraftRequirement = Readonly<Record<string, unknown>>;

/**
 * A When (or an Until, a Skip when) written out in full. The server never writes `terms` back; the panel's copy of a
 * When it has split into terms and requirements may have it.
 */
export interface DraftWhen {
  seat?: string;
  decision?: string;
  text?: string;
  phase?: string;
  turn?: number | string;
  /** The role the seat plays then (A3): freeps or shadow. */
  as?: string;
  skirmish?: number | string;
  offers?: string;
  inSkirmish?: string;
  fighting?: string;
  after?: string;
  terms?: string;
  require?: DraftRequirement | readonly DraftRequirement[];
  /** Anything else a When can say, which the panel shows as `{...}`. */
  readonly [part: string]: unknown;
}

/** A When, Until or Skip when: a line of terms ("freeps, action, phase(fellowship)") or written out in full. */
export type DraftCondition = string | DraftWhen | readonly DraftRequirement[];

export interface DraftMessage {
  note?: string;
  header?: string;
  text: string;
  anchor?: string;
  highlight?: string;
  /** Absent: gold. */
  highlightStyle?: 'gold' | 'red' | 'green' | 'blue';
  avoid?: string;
  /** Absent: wherever fits best. */
  side?: 'above' | 'below' | 'left' | 'right';
  gap?: string | number;
  /** Only ever false (true is the default). */
  once?: boolean;
  advance?: string;
  on?: string;
  zoom?: string;
  focus?: string;
  magnify?: string | number;
  /** A pause's last message ends in these buttons: name to label. */
  choices?: Readonly<Record<string, string>>;
  /** Said only while these hold (requirements as a card's, as `when.require`): one, or a list of them all. */
  require?: DraftRequirement | readonly DraftRequirement[];
}

/** A message: just its text, or an object. */
export type DraftMessageValue = string | DraftMessage;

export interface DraftAllow {
  answers?: string;
  passWhen?: DraftCondition;
  otherwise?: string;
  hints?: Readonly<Record<string, string>>;
}

export interface DraftEnd {
  result: 'complete' | 'fail';
  messages?: readonly DraftMessageValue[] | DraftMessageValue;
}

/** One of the opponent's standing orders, as the file has it. */
export interface DraftOrder {
  id?: string;
  note?: string;
  once?: boolean;
  when: DraftCondition;
  /** Its answers, as a step's: terms on a line, or a list of lines. */
  answer: string | readonly string[];
}

export interface DraftStep {
  id?: string;
  note?: string;
  checkpoint?: boolean;
  pause?: boolean;
  once?: boolean;
  /** Comma-separated flags. */
  if?: string;
  unless?: string;
  when?: DraftCondition;
  until?: DraftCondition;
  skipWhen?: DraftCondition;
  /** Comma-separated `do` terms. */
  do?: string;
  messages?: readonly DraftMessageValue[] | DraftMessageValue;
  allow?: string | DraftAllow;
  /** Comma-separated answers, in the order the script plays them. */
  answer?: string;
  end?: 'complete' | 'fail' | DraftEnd;
  skirmishes?: boolean;
  /** A block: its steps. */
  anyOrder?: readonly DraftStep[];
  /** Answers its `allow` must refuse (the runner proves it): a line of terms, or lines; "2: x" is its 2nd decision. */
  refuses?: string | readonly string[];
}

/** One seat's cards: alias to blueprint id. */
export type DraftCards = Readonly<Record<string, string>>;

export interface DraftOptions {
  /**
   * Comma-separated phases the player is passed through (`true`: an ordinary table's); or, said for each role the
   * person plays (A3), the phases while they are the Free Peoples player and while they are the Shadow player (a role
   * with none written `false`).
   */
  autoPass?: string | boolean | { readonly freeps?: string | boolean; readonly shadow?: string | boolean };
  /** Only ever false. */
  autoAccept?: boolean;
  autoDismissDeckReveal?: boolean;
  /** -4 to 4. */
  animationSpeed?: number;
  rngDefault?: unknown;
  opponentDelayMs?: number;
  runnerLevel?: unknown;
  bubbleGap?: string;
  /** Take-backs: on or off (absent: off for a puzzle, on otherwise). */
  undo?: 'on' | 'off';
  /** A sandbox's tools: "add, move", or false for none (absent: every tool). */
  tools?: string | false;
  /** Who plays a sandbox's other seat: bot, person (absent: the script). */
  otherSeat?: string;
  /**
   * The row of the table that shows a puzzle's slots with no place on it: characters, hand, minions, opponentSupport,
   * opponentCharacters (absent: support, the solver's own support area).
   */
  additionalCards?: string;
  /**
   * The hidden piles the person may look in: self.deck, opp.deck, opp.hand, opp.adventureDeck, as one text
   * ("self.deck, opp.hand") or a list (absent: none).
   */
  openPiles?: string | readonly string[];
}

/** Where the story starts (setup.startAt), each part left out at its default. */
export interface DraftStartAt {
  site?: number;
  opponentSite?: number;
  phase?: string;
  turn?: number;
  moves?: number;
  twilight?: number;
}

/** The scenario as its file has it (defaults left out). */
export interface Draft {
  id: string;
  version?: number;
  kind?: ScenarioKind;
  title?: string;
  summary?: string;
  author?: string;
  tags?: string;
  note?: string;
  format?: string;
  human?: DraftSeat;
  opponent?: {
    name?: string;
    /** Absent: fail. */
    fallback?: string;
    orders?: readonly DraftOrder[];
    /** A Free Peoples character's name, or `ringBearer`; absent: none. */
    leftovers?: string;
    /** "a, b": the cards a sandbox fallback may play; absent: all. */
    plays?: string;
  };
  coverage?: 'strict' | 'guided';
  options?: DraftOptions;
  cards?: Partial<Record<DraftSeat, DraftCards>>;
  ringBearer?: Partial<Record<DraftSeat, string>>;
  ring?: Partial<Record<DraftSeat, string>>;
  /** Each seat's path: "id, id, ..." or, where a site has a name of its own, alias to id. */
  sites?: Partial<Record<DraftSeat, string | Readonly<Record<string, string>>>>;
  rules?: {
    oneSided?: boolean;
    freeps?: readonly DraftRequirement[];
    shadow?: readonly DraftRequirement[];
    /** One-sided games only: the Shadow seat's marker is put level with the fellowship's at each move. */
    markers?: 'together' | 'apart';
    /** What the person may not do: "shuffle, reveal". */
    forbid?: string;
  };
  setup?: {
    /** How the game opens (B10): `game` plays its own opening (bid, seats, starting fellowships, draw); absent: board. */
    opening?: 'board' | 'game';
    startAt?: DraftStartAt;
    freeps?: Readonly<Record<string, string>>;
    shadow?: Readonly<Record<string, string>>;
    attach?: Readonly<Record<string, string>>;
    stack?: Readonly<Record<string, string>>;
    wounds?: Readonly<Record<string, number>>;
    tokens?: Readonly<Record<string, number>>;
    burdens?: number;
    threats?: number;
    /** The pool when play begins, when nothing else of where the story starts is said (else startAt.twilight). */
    twilight?: number;
    /** Skirmishes already assigned: a Free Peoples character's alias to "minion + minion". */
    skirmishes?: Readonly<Record<string, string>>;
    /** Sites a seat controls: "1, site2" (numbers or names). */
    controlled?: Partial<Record<DraftSeat, string>>;
    /** Whose site is laid where, site 1 first: "site1, site2opp". */
    path?: string;
    /** Modifiers put on by hand at the start (em T5): a card's alias to "strength +2, damage +1 turn". */
    modifiers?: Readonly<Record<string, string>>;
  };
  rng?: string | readonly string[];
  outcome?: {
    win?: DraftRequirement | readonly DraftRequirement[];
    lose?: DraftRequirement | readonly DraftRequirement[];
    loseMessage?: string;
    offScript?: { message?: string; result?: string };
    /** Said when `win` / `lose` comes true. */
    winMessages?: readonly DraftMessageValue[] | DraftMessageValue;
    loseMessages?: readonly DraftMessageValue[] | DraftMessageValue;
    /** The game ending by itself, the person having won or lost it: the result it counts as, and what is said. */
    gameWon?: DraftEnd['result'] | DraftEnd;
    gameLost?: DraftEnd['result'] | DraftEnd;
    /** Judged at a moment: the moment alone, or it and its requirements. */
    judge?: string | { at: string; win?: DraftRequirement | readonly DraftRequirement[] | string };
    /** A number read from the game: a template ("strength:smeagol") or a card definition's value object. */
    score?: { value: string | Readonly<Record<string, unknown>>; better?: 'higher' | 'lower'; label?: string };
  };
  /**
   * What the scenario is, read over the board before anything is asked (the briefing): messages written as a step's
   * are, with nothing that waits for a decision. Absent: none.
   */
  opening?: readonly DraftMessageValue[] | DraftMessageValue;
  /** The server always sends it; the panel treats a missing one as none. */
  steps?: readonly DraftStep[];
  /** A puzzle's filter every slot's card passes (the deck builder's filter text). */
  pool?: string;
  /** A puzzle's slots: id to the slot, or to its zone alone. */
  slots?: Readonly<Record<string, DraftSlot | string>>;
  solutions?: readonly DraftSolution[];
}

/** A puzzle's slot as the file has it (each part left out at its default). */
export interface DraftSlot {
  zone: string;
  seat?: DraftSeat;
  on?: string;
  position?: number;
  filter?: string;
  tokens?: number;
  wounds?: number;
  label?: string;
}

/** One of a puzzle's solutions as the file has it. */
export interface DraftSolution {
  name: string;
  note?: string;
  picks?: Readonly<Record<string, string>>;
  answers?: readonly string[];
}

/* ------------------------------------------------------------------ the state (describe) */

/** Where the game in hand stands in the script. */
export interface AuthoringPosition {
  /** The script's position, from 1; the number of steps + 1 past the end. */
  step: number;
  /** Which of a block's steps is in hand, from 1; 0 for none. */
  sub: number;
  /** A step has the waiting decision. */
  inHand: boolean;
  /** No step in hand, and the current one has applied at least once: one that repeats, or a block, between decisions. */
  underWay: boolean;
  /** At the end of the script, with nothing in hand. */
  frontier: boolean;
  over: boolean;
  /** How the game ended ("complete", "failed", ...), lower-cased; null while it goes on. */
  result: string | null;
  /** 0 before the table is laid out. */
  turn: number;
  /** The phase, lower-cased ("fellowship", "between_turns"); null before the table is laid out. */
  phase: string | null;
  /** The flags chosen in this game. */
  chosen: readonly string[];
  /** Whose turn it is (A3). */
  turnOf?: 'human' | 'opponent';
  /** The role each seat is playing now: in a two-sided game the one whose turn it is is the Free Peoples player. */
  roles?: { readonly human: DraftSeat; readonly opponent: DraftSeat };
}

/** One of the answers a decision offers. */
export interface DecisionOffer {
  /** The answer in the scenario's words (an action, a choice); null for a card of a choice of cards, an assignment. */
  term: string | null;
  label: string;
  /** The card's name in the scenario, if it has one. */
  alias: string | null;
  /** The card's id, or its temporary id. */
  id: string | null;
}

/** A decision that is waiting (describeDecision). */
export interface AuthoringDecision {
  seat: DraftSeat;
  type: DecisionKind;
  /** The decision's text, its markup taken out. */
  text: string;
  /** "turn 3, fellowship". */
  where: string;
  min?: number;
  max?: number;
  options: readonly DecisionOffer[];
  /** Present (true) where Pass is one of the answers: an action, an assignment. */
  pass?: boolean;
  /** An assignment's characters. */
  characters?: readonly DecisionOffer[];
  /** The number of the step whose ruling has it, or null. */
  step: number | null;
  /** Which of a block's steps (from 1), or 0. */
  sub: number;
  /** The opponent's, held for the author to answer. */
  held: boolean;
  /** What it is for, as a When names it (nextSkirmish, phaseActions, ...), or null for none of those. */
  kind?: string | null;
  /** The player's, with a step in hand: how each of the step's refusals stands at it. */
  refuses?: readonly DecisionRefusal[];
  /** The role its seat is playing now (A3): freeps, the Free Peoples player, whose turn it is; or shadow. */
  role?: DraftSeat;
  /** Which of its step's decisions it is, from 1, as a refusal's "2: ..." counts them; 0 with no step. */
  at?: number;
}

/** One of a step's refusals, at the decision in hand (state.waiting.human.refuses). */
export interface DecisionRefusal {
  /** As the file has it: "2: choose(boromir)". */
  refusal: string;
  /** The step's decision it is about, from 1; 0 for every one. */
  at: number;
  /** refused (as it should be), allowed (the runner would fail), notOffered, elsewhere (another decision's). */
  now: 'refused' | 'allowed' | 'notOffered' | 'elsewhere';
}

/** The numbers from the game a message's text can quote ({twilight}, {strength:alias}, {hand:shadow}). */
export interface AuthoringTemplates {
  totals: readonly string[];
  perCard: readonly string[];
  perSeat: readonly string[];
}

/** A waiting decision that no step covers, and what adding a step for it would do. */
export interface UncoveredDecision {
  seat: 'human' | 'opponent';
  /** Where among the steps the new one would go (0: at the start); for a block, the block's place. */
  after: number;
  /** The new step's When. */
  when: string;
  /** The step that repeats and would give way to it, or null. */
  repeating: number | null;
  /** That step's Until as it is, and what it would become. */
  until: string | null;
  becomes: string | null;
  /** Why no step can be written for it, or null. */
  problem: string | null;
  /** The block the step would go into, or null; and the number it would have there (0: no block). */
  block: number | null;
  sub: number;
  /** A step that waits for an answer and says nothing yet, which would be the one, or null. */
  reuses: number | null;
}

/** A card of the scenario on the table, by its name in the scenario. */
export interface BoardCard {
  alias: string;
  blueprintId: string;
  name: string;
  /** The card type's enum name ("COMPANION", "MINION", "THE_ONE_RING"). */
  type: string;
  owner: DraftSeat;
  cardId: number;
  /** Lower-cased: characters, support, minions, hand, deck, discard, deadPile, removed, attached, stacked, ... */
  zone: string;
  /** Its place in a hand or a pile (0: the top); null on the table. */
  at: number | null;
  wounds: number;
  /** Culture tokens of its own culture. */
  tokens: number;
  /** The card it is attached to or stacked on, by alias. */
  on: string | null;
  /** What has been put on it by hand and is still in force (em: a server before it sends none). */
  modifiers?: readonly CardModifier[];
  /** Its seat's Ring-bearer, its seat's One Ring (ef-notes.md 6; a server before it sends neither). */
  ringBearer?: boolean;
  ring?: boolean;
}

export interface BoardSite {
  number: number;
  id: string;
  alias: string | null;
  name: string | null;
  /** The number printed on it: 0 for none (the Shadows block on). */
  printed?: number;
}

/** The table as the scenario names it (describeBoard). */
export interface AuthoringBoard {
  cards: readonly BoardCard[];
  twilight: number;
  burdens: number;
  threats: number;
  sites: Readonly<Record<DraftSeat, readonly BoardSite[]>>;
  /** Where each seat's marker is. */
  markers?: Readonly<Record<DraftSeat, number>>;
  /** The fellowship's site, whose turn it is. */
  currentSite?: number;
  /** Moves made this turn. */
  moves?: number;
  /** The sites on the adventure path, by number. */
  path?: readonly LaidSite[];
  /** Skirmishes assigned: a character's alias to its minions'. */
  skirmishes?: Readonly<Record<string, readonly string[]>>;
}

/** A site on the adventure path of the game as it stands. */
export interface LaidSite {
  number: number;
  alias: string | null;
  blueprintId: string;
  name: string | null;
  /** Whose adventure deck it came from. */
  owner: DraftSeat;
  controlledBy: DraftSeat | null;
  /** The number printed on it: 0 for none. */
  printed?: number;
}

/** Where the story starts, as the draft says it (describe's `start`), every part filled in. */
export interface DraftStart {
  site: number;
  opponentSite: number;
  /** The file says opponentSite (else it is the default). */
  opponentSiteSet: boolean;
  phase: string;
  turn: number;
  twilight: number;
  moves: number;
  /** The file says moves (else it is the default). */
  movesSet: boolean;
  /** Anything but the very start of a game: nothing earlier in the turn happens. */
  late: boolean;
  /** A character's alias to its minions'. */
  skirmishes: Readonly<Record<string, readonly string[]>>;
  /** As written: numbers as strings, or site names. */
  controlled: Partial<Record<DraftSeat, readonly string[]>>;
  /** setup.path: the sites' names, site 1 first. */
  path: readonly string[];
  markersTogether: boolean;
  /** The phases a start can be in. */
  phases: readonly string[];
  /** The longest seat path (at most 9). */
  lastSite: number;
  /** How the game opens (B10): laid out as the setup says (board), or its own opening played (game). */
  opening?: 'board' | 'game';
  openings?: readonly ('board' | 'game')[];
  /** setup.modifiers, by card. */
  modifiers?: Readonly<Record<string, readonly StartModifier[]>>;
}

/** A part of the file that was left out so that it could be opened at all. */
export interface LeftOutPart {
  /** "step 12 (...)", "cards", ... */
  where: string;
  message: string;
  /** What it said. */
  was: string;
  /** The step of the file it was in, from 1; 0 for none. */
  step: number;
  /** That step's name now, or null (no step, or the whole step went). */
  uid: string | null;
}

/** Where a step had its first decision, as far as it has been seen. */
export interface StepPlace {
  turn: number;
  phase: string;
}

/** The parts of a step written out in full ({ ... }), as the file has them (HJSON text). */
export interface StepTexts {
  when?: string;
  until?: string;
  skipWhen?: string;
  whenRequire?: string;
  passWhen?: string;
  /** A message's condition, by its place among the step's messages (from 0). */
  readonly [message: `messages.${number}.require`]: string | undefined;
  /** A closing message's condition (Ends the scenario), by its place among them. */
  readonly [closing: `end.messages.${number}.require`]: string | undefined;
}

/** No draft is open. */
export interface NoDraft {
  session: false;
}

/** A draft is open: it, and the game it is being written in. */
export interface DraftState {
  session: true;
  /** The draft's current game (the server sends it as a string; a number would do as well). */
  gameId: string | number;
  /** Bumped on each change to the draft (not to where its game stands). */
  revision: number;
  /** A game for writing in, or a player's game of the draft. */
  mode: 'author' | 'test';
  /** The step a test game began at. */
  testFrom: number | null;
  /** Changes that are in no file. */
  dirty: boolean;
  /** Its file as shown: users/<owner>/<path> or <path>. */
  path: string | null;
  /** Its file without the owner's folder. */
  file: string | null;
  kindFolder: string;
  fileOnSave: string;
  mayPublish: boolean;
  onDisk: boolean;
  own: boolean;
  canonical: boolean;
  canSaveAnywhere: boolean;
  /** Lines of comment in the file that saving would drop. */
  commentsLost: number;
  leftOut: readonly LeftOutPart[];
  /** "Write down what I do". */
  recording: boolean;
  /**
   * Whether the author has said "Write down what I do" (else it follows the draft's kind: off in a puzzle, on in any
   * other; ef-notes.md 2). Optional: a server before it sends none.
   */
  recordingSaid?: boolean;
  /** "Ask me for the opponent". */
  askOpponent: boolean;
  /** The forks' choices taken when the script plays itself. */
  way: readonly string[];
  /** Every flag the draft's pauses can set. */
  flags: readonly string[];
  /** The last thing the server said (where the script stopped, ...). */
  notice: string | null;
  /** Why the script stopped, while that is still the notice. */
  stopped: 'uncovered' | 'step' | null;
  draft: Draft;
  /** Each top-level part but the steps, as the file writes it. */
  parts: Readonly<Record<string, string>>;
  /** Per step. */
  statuses: readonly StepStatus[];
  places: readonly (StepPlace | null)[];
  /** The steps' names, stable across changes. */
  uids: readonly string[];
  /** Per step, its block's steps' names ([] for a step that is no block); and what became of each. */
  kids: readonly (readonly string[])[];
  substatuses: readonly (readonly StepStatus[])[];
  /** Steps that wait for an answer: what is done at them becomes it. */
  awaiting: readonly string[];
  /** By step name. */
  texts: Readonly<Record<string, StepTexts>>;
  position: AuthoringPosition;
  waiting: { human: AuthoringDecision | null; opponent: AuthoringDecision | null };
  uncovered: UncoveredDecision | null;
  /** `do` terms waiting for a step to carry them. */
  pending: readonly string[];
  /** Null until the table is laid out. */
  board: AuthoringBoard | null;
  /** What has gone wrong with the script in this game, oldest first. */
  problems: readonly string[];
  /** Where the story starts (the server always sends it; tests may not). */
  start?: DraftStart;
  /** What a message's text can quote from the game (Templates.names). */
  templates?: AuthoringTemplates;
  /** The opponent's rules and standing orders (absent from a server that does not say). */
  opponent?: OpponentState;
  /** Both seats take turns (rules.oneSided is not set): A3. */
  twoSided?: boolean;
  /** options.autoPass, read (A3). */
  autoPass?: AuthoringAutoPass;
  /** The conditions of the outcome's closing messages, as the file has them: "winMessages.0.require", ... */
  outcomeTexts?: Readonly<Record<string, string>>;
  /** The kinds a scenario can be. */
  kinds?: readonly ScenarioKind[];
  /** What a sandbox's player may change. */
  sandboxTools?: SandboxTools;
  /** The Modify… vocabulary. */
  modify?: ModifyVocabulary;
  /** A puzzle's parts. */
  puzzle?: PuzzleState;
  /** Who plays a sandbox's other seat (options.otherSeat, ef-notes.md A). */
  sandboxOtherSeat?: SandboxOtherSeat;
}

/** `state.sandboxOtherSeat`: the choices, whether the file says one, and the one in force. */
export interface SandboxOtherSeat {
  choices: readonly string[];
  said: boolean;
  value: string;
}

/** options.autoPass as the server reads it (describeAutoPass). */
export interface AuthoringAutoPass {
  /** Said for each role. */
  byRole: boolean;
  /** The one list's phases; null when said for each role. */
  all: readonly string[] | null;
  /** The phases while the person is the Free Peoples player, and while the Shadow player (each the list, without roles). */
  freeps: readonly string[];
  shadow: readonly string[];
  phases: readonly string[];
}

export type AuthoringState = NoDraft | DraftState;

/* ------------------------------------------------------------------ what calls answer */

/** What a save says of the file it wrote. */
export interface SaveReport {
  path: string;
  id: string;
  playable: boolean;
  verified: boolean;
  errors: readonly string[];
  warnings: readonly string[];
  report: string | null;
  /** A plain save that moved the file to where its kind is kept. */
  movedFrom?: string;
  /** What the runner said of each of a puzzle's solutions: null, it solves it; else why not (ef-notes.md 3). */
  solutions?: Readonly<Record<string, string | null>>;
}

/**
 * What a change answers with: a fresh game to go to (`rebuilt`), or the game in hand was sent something it must ask
 * for (`events`), and the state.
 */
export interface AuthoringResult {
  ok: true;
  gameId: string | number;
  events: boolean;
  rebuilt: boolean;
  state: DraftState;
  /** Save, Save as. */
  saved?: SaveReport;
  /** Rename: the file's new path as shown. */
  renamed?: string;
}

/** A card found by name (findCards). */
export interface FoundCard {
  id: string;
  name: string;
  /** Lower-case card type. */
  type: string;
  culture: string | null;
  side: string | null;
  cost: number | null;
  /** Sites only. */
  site?: number;
}

export interface CheckReport {
  passed: boolean;
  report: string | null;
  warnings: readonly string[];
  /** What the runner said of each of a puzzle's solutions: null, it solves it; else why not (ef-notes.md 3). */
  solutions?: Readonly<Record<string, string | null>>;
}

export interface OffScriptReport {
  tries: number;
  handled: boolean;
  report: string | null;
}

/** Whether a draft is open. */
export function hasDraft(state: AuthoringState | null): state is DraftState {
  return state?.session === true;
}

/* ------------------------------------------------------------------ the opponent (describeOpponent) */

/** One of the opponent's standing orders, part by part. */
export interface OpponentOrder {
  /** Its place among the orders, from 0. */
  index: number;
  id: string | null;
  note: string | null;
  once: boolean;
  /** Its When as the file has it: terms, or (with requirements) the { object } as HJSON text. */
  when: string;
  /** Each answer as written. */
  answers: readonly string[];
  /** A `once` that has answered its decision in the game in hand. */
  spent: boolean;
  /** The whole order as the file has it (HJSON text). */
  text: string;
}

/** What of the opponent's own would answer its waiting decision, when no step has it. */
export interface OpponentAnswering {
  /** The order that would answer it (from 0), or null. */
  order: number | null;
  id: string | null;
  /** Which of that order's answers, as written. */
  answer: string | null;
  /** What that comes to now, in the scenario's words. */
  gives: string | null;
  /** Answered by rule when no order does. */
  rule: 'leftovers' | 'sandbox' | 'eager' | null;
  /** A When for a new order that would take it. */
  when: string;
}

/** The opponent, for the Opponent tab's editor. */
export interface OpponentState {
  fallback: string;
  fallbacks: readonly string[];
  /** `ringBearer`, a character's name, or null (none). */
  leftovers: string | null;
  leftoversChoices: readonly string[];
  plays: readonly string[];
  playsChoices: readonly string[];
  orders: readonly OpponentOrder[];
  answering: OpponentAnswering | null;
}
