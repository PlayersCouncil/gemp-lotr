import { inject, Injectable, linkedSignal, signal } from '@angular/core';
import { ApiError } from '../../api/api-error';
import { PageLifetime } from '../../platform/page-lifetime.service';
import { GameApi } from '../api/game-api.service';
import { GameEvent, GameUpdate } from '../protocol/game-events';
import { applyEvent } from '../state/apply-event';
import { GameSettings } from '../settings/game-settings';
import {
  eventPauses,
  EventPause,
  GameAnimation,
  nextStep,
  NO_STEPS,
  OwnChoice,
  ownChoice,
  speedFactor,
  StepPause,
  StepState,
  TABLE_PAUSE_MS,
} from './event-pacing';
import { emptyGame, GameModel } from '../state/game-model';
import {
  assignMinion,
  choicesDropped,
  clearSelection,
  decisionAnswered,
  decisionSent,
  selectCard,
  unassignMinion,
} from '../state/local-choices';
import { noticeRead, scenarioAnswered, stepRead } from '../scenario/scenario-state';
import { GameLog } from './game-log';
import { continuedMessages, GameRestore } from './game-restore';

/**
 * The events that change the fights the table draws (assignments made or taken away, a skirmish starting or ending):
 * the first of them in the answer to the player's own request ends the drawing of the choices sent with it, as the
 * events applied with it are shown.
 */
const FIGHT_EVENTS: readonly GameEvent['type'][] = ['AA', 'RA', 'SS', 'ES'];

/** How long after an answer the page asks for news again (the legacy page's 100 ms). */
export const POLL_DELAY_MS = 100;

/** Where the page may send the player when a game can't go on (the legacy error dialog's buttons). */
export type ProblemAction = 'reload' | 'mainPage' | 'hall';

/**
 * Something that stops the game on this page, as the legacy page said it: a dialog with a title, or (`title` null)
 * warnings in the chat.
 */
export interface GameProblem {
  status: number;
  title: string | null;
  lines: readonly string[];
  actions: readonly ProblemAction[];
}

/** The legacy page's answers to a failed game call (gameUi.js gameErrorMap and its communication failure). */
export function problemFor(status: number): GameProblem {
  switch (status) {
    case 0:
      return dialog(
        status,
        'Server connection error',
        'Unable to connect to server. Either server is down or there is a problem with your internet connection.',
        ['reload'],
      );
    case 401:
      return dialog(status, 'Authentication error', 'You are not logged in', ['mainPage']);
    case 403:
      return dialog(status, 'Game access forbidden', 'This game is private and does not allow spectators.', ['hall']);
    case 409:
      return dialog(
        status,
        'Concurrent access error',
        'You are observing this Game Hall from another browser or window. Close this window or if you wish to observe it here, click "Refresh page".',
        ['reload'],
      );
    case 410:
      return dialog(
        status,
        'Inactivity error',
        'You were inactive for too long and have been removed from observing this game. If you wish to start again, click "Refresh page".',
        ['reload'],
      );
    default:
      return {
        status,
        title: null,
        lines: [
          `There was a problem communicating with the server (${status}), if the game is finished, it has been removed, otherwise you have lost connection to the server.`,
          'Refresh the page (press F5) to resume the game, or press back on your browser to get back to the Game Hall.',
        ],
        actions: [],
      };
  }
}

function dialog(status: number, title: string, text: string, actions: ProblemAction[]): GameProblem {
  return { status, title, lines: [text], actions };
}

/**
 * One game as the page plays (or watches) it: the game the server sends, the player's answers and choices, and the
 * long poll that keeps it current. Like the legacy page, it asks for news only while no decision waits for the
 * player: the answer to the decision brings what happened next. Page-scoped.
 */
@Injectable()
export class GameSession {
  private readonly api = inject(GameApi);
  private readonly lifetime = inject(PageLifetime);
  private readonly restore = inject(GameRestore);
  private readonly log = inject(GameLog);

  private readonly state = signal<GameModel>(emptyGame());
  /** The game as the page holds it. */
  readonly model = this.state.asReadonly();
  readonly problem = signal<GameProblem | null>(null);
  /** Whether the page shows a replay (a finished game played back) rather than a game. */
  readonly replaying = signal(false);
  /** The animation the page draws while an event holds it, and for how long (ms); null when nothing animates. */
  readonly animation = signal<{ animation: GameAnimation; duration: number } | null>(null);
  /** True while events wait to be applied (an animation holds them). */
  readonly busy = signal(false);
  /** A replay: whether it plays, and whether it has played to its end. */
  readonly replayPlaying = signal(false);
  readonly replayDone = signal(false);
  /** How many answers of the server have brought events (not in a replay): what the player may take back changes. */
  readonly moved = signal(0);
  /**
   * The game was taken back (a GR event, in a game or a replay): what the game says of it and its tier, with a count
   * so that each one is seen. Null until it happens.
   */
  readonly reverted = signal<{ message: string; tier: string; count: number } | null>(null);
  /** How many times the game was read again from nothing after it was taken back (reopen). */
  readonly reopened = signal(0);

  private readonly settings = inject(GameSettings);
  /**
   * The factor of the animations' durations: from the animation speed setting (also during a replay, as the legacy
   * slider did), and in a replay also its Slower and Faster buttons (as the legacy page shared one value) until the
   * setting changes again.
   */
  readonly speed = linkedSignal(() => speedFactor(this.settings.animationSpeed()));
  /**
   * Events waiting to be applied, each with whether it animates, its pauses, and how far it got; `own` for the events
   * of the answer to the player's own request (`fresh` on its first: its steps start afresh; `choice` what that answer
   * chose, for the table pause), `gap` the pause before it (ms), `step` whether it is part of a step (nextStep).
   */
  private readonly queue: {
    event: GameEvent;
    animate: boolean;
    own?: boolean;
    fresh?: boolean;
    choice?: OwnChoice | null;
    pauses?: EventPause[];
    gap?: number;
    step?: boolean;
    stage: number;
    applied: boolean;
  }[] = [];
  /**
   * The steps shown of what the events bring (nextStep): where the action pause falls. They go on from one answer of
   * the server to the next, but for the answer to the player's own request, which starts afresh.
   */
  private steps: StepState = NO_STEPS;
  /**
   * When the last step was shown (its animations over; Date.now()), or the player's own answer came: news that comes
   * sooner than the pause after it waits out the rest. Null until then (and after the game was read again).
   */
  private lastStepAt: number | null = null;
  /**
   * Whether the choices of the answer just sent are still drawn (decisionSent): until the server's answer to it changes
   * what they draw (FIGHT_EVENTS) or has been shown in full, so the table goes from the player's drawing straight to
   * the server's, with nothing between. An answer that fails, or a game read again, drops them too.
   */
  private choicesSent = false;
  /**
   * Whether the server's answer to the choices sent has come: news that comes before it (a question for news already on
   * its way when the player answered) doesn't end their drawing when it has been shown.
   */
  private sentAnswered = false;
  /**
   * Whether the answer to the choices sent has applied an event that changes the fights (FIGHT_EVENTS): the choices go
   * when the page next stops (pump), with every event applied in the same pass (each character's assignment) shown.
   */
  private fightsShown = false;
  /** What runs once the queue is empty (asking for news). */
  private afterQueue: (() => void)[] = [];
  private holding = false;
  /** The hold now running: a hold's end that comes after the game was read again from nothing ends nothing. */
  private holdToken = 0;
  private replayEvents: readonly GameEvent[] = [];
  private replayNext = 0;
  /** A replay: whether its table has been laid out once, and whether it is being laid out again (after a revert). */
  private replayTableLaid = false;
  private replayLaying = false;

  private gameId: string | null = null;
  /** The game the page has open, or null (none yet, or a replay). */
  get openGame(): string | null {
    return this.gameId;
  }
  private channel: string | null = null;
  private polling = false;
  /**
   * Counts the times the game was read again from nothing (reopen): an answer to a request sent before that is for a
   * game that is no longer there, and is dropped.
   */
  private generation = 0;
  /** While the game read again is applied: its messages aren't news for the chat box (reopen says which are). */
  private quiet = false;
  /** The view's own state, kept with the game for a reload (see GameRestore). */
  private view: Readonly<Record<string, unknown>> = {};
  /** True once the game is open and what the page held before was read back: only then is anything saved over it. */
  private ready = false;

  /**
   * Opens the game: its whole state from the server, then what only the page held before a reload. `opened` runs
   * once the game is there, before the page asks for news (the legacy page joins the game's chat then).
   */
  open(gameId: string, opened?: () => void): void {
    this.gameId = gameId;
    const generation = this.generation;
    this.lifetime.read(this.api.open(gameId), {
      next: (update) => {
        if (generation !== this.generation) return;
        // What the page held is read back before anything is saved over it
        this.receive(update, false, false);
        this.state.update((model) => this.restore.restore(gameId, model));
        // With the messages the page had shown before a reload in front
        this.log.restart(gameId, this.state().messages);
        this.ready = true;
        this.save();
        opened?.();
        this.keepCurrent(update);
      },
      error: (error: unknown) => this.fail(error, generation),
    });
  }

  /** What the view saved with the game before a reload, for it to take up again. */
  savedView(gameId: string): Readonly<Record<string, unknown>> {
    return this.restore.saved(gameId)?.view ?? {};
  }

  /** The view's own state changed: kept with the game. */
  keepView(view: Readonly<Record<string, unknown>>): void {
    this.view = view;
    this.save();
  }

  /** The player's answer to the waiting decision. */
  answer(value: string): void {
    const waiting = this.state().decision;
    if (!waiting || !this.gameId || this.channel === null) return;
    // (a scripted game's step about this decision has had its say); what was chosen stays drawn until the server's
    // answer is shown (choicesSent)
    this.state.update((model) => ({ ...decisionSent(model), scenario: scenarioAnswered(model.scenario) }));
    this.choicesSent = true;
    this.sentAnswered = false;
    this.fightsShown = false;
    this.save();
    const generation = this.generation;
    const choice = ownChoice(waiting.decision, value);
    this.lifetime.write(this.api.answer(this.gameId, this.channel, waiting.decision.id, value), {
      next: (update) => {
        if (generation !== this.generation) return;
        this.receive(update, true, true, choice);
        this.afterEvents(() => this.keepCurrent(update));
      },
      error: (error: unknown) => this.fail(error, generation),
    });
  }

  /**
   * The game was taken back (a revert): the server now plays another game behind the same id, and gives this page a new
   * channel. The page doesn't load again: what it holds of the game is dropped (the events waiting, the choices not
   * sent, what it made of the game that the server's full state doesn't say again) and the game is read again from
   * nothing, as when it opens. The chat box keeps what it showed: the game's messages from `announcement` (the game's
   * own line about the revert) on are added to it. Answers to requests sent before are dropped.
   */
  reopen(announcement: string | null): void {
    const gameId = this.gameId;
    if (!gameId || this.replaying()) return;
    const generation = ++this.generation;
    // A refusal of the old channel that came just before the notice was the revert, not another window
    if (this.problem()?.status === 409) this.problem.set(null);
    this.ready = false;
    this.polling = false;
    this.queue.length = 0;
    this.afterQueue = [];
    // (the choices of an answer sent before go with the game they were for, as it is read again)
    this.choicesSent = false;
    this.fightsShown = false;
    this.steps = NO_STEPS;
    this.lastStepAt = null;
    this.holding = false;
    this.holdToken++;
    this.animation.set(null);
    this.busy.set(false);
    this.lifetime.read(this.api.open(gameId), {
      next: (update) => {
        if (generation !== this.generation) return;
        const kept = this.state().messages;
        this.state.set(emptyGame());
        this.quiet = true;
        try {
          this.receive(update, false, false);
        } finally {
          this.quiet = false;
        }
        const messages = continuedMessages(kept, this.state().messages, announcement);
        this.log.game(messages.slice(kept.length));
        this.state.update((model) => ({ ...model, messages }));
        this.ready = true;
        this.save();
        this.reopened.update((count) => count + 1);
        this.keepCurrent(update);
      },
      error: (error: unknown) => this.fail(error, generation),
    });
  }

  /**
   * Asks for news once while a decision waits for the player, when nothing else asks: something the player must see
   * at once happened meanwhile (the game ended: the opponent conceded). As the legacy page's pollOnce, it starts no
   * asking of its own while the decision still waits.
   */
  pollOnce(): void {
    if (!this.state().decision || this.replaying()) return;
    this.refresh();
  }

  /**
   * Opens a replay: every event of a finished game, played one after the other when the player presses play (the
   * legacy replay page), each held as the animations say. A replay has no chat and nothing to answer.
   */
  openReplay(replayId: string): void {
    this.replaying.set(true);
    this.log.restart(null, []);
    this.lifetime.read(this.api.replay(replayId), {
      next: (events) => {
        this.replayEvents = events;
        this.replayNext = 0;
        this.replayDone.set(events.length === 0);
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  /** The replay's play/pause button. */
  togglePlay(): void {
    if (!this.replaying()) return;
    const playing = !this.replayPlaying();
    this.replayPlaying.set(playing);
    if (playing && !this.holding && this.queue.length === 0) this.playNext();
  }

  /** Slower: everything takes twice as long (at most 16 times as long as normal). */
  slower(): void {
    this.speed.update((factor) => Math.min(16, factor * 2));
  }

  /** Faster: everything takes half as long (at least a sixteenth of normal). */
  faster(): void {
    this.speed.update((factor) => Math.max(0.0625, factor / 2));
  }

  /** The player's choice for the waiting decision changed (see local-choices.ts): kept with the game. */
  choose(apply: (model: GameModel) => GameModel): void {
    this.change(apply);
  }

  assign(minionId: string, characterId: string): void {
    this.change((model) => assignMinion(model, minionId, characterId));
  }

  unassign(minionId: string): void {
    this.change((model) => unassignMinion(model, minionId));
  }

  select(cardId: string): void {
    this.change((model) => selectCard(model, cardId));
  }

  clearSelection(): void {
    this.change(clearSelection);
  }

  /**
   * Concedes. The page doesn't ask for news while a decision waits, so it asks once after conceding, to learn that the
   * game ended (as the legacy page now does).
   */
  concede(): void {
    if (!this.gameId) return;
    this.lifetime.write(this.api.concede(this.gameId), {
      next: () => {
        if (!this.polling) this.poll();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  /**
   * Asks for news once, though a decision may be waiting (when nothing else asks): something outside the game's own
   * to and fro has made the server send (a scripted game's step read, or rewritten by its author). With news already
   * asked for, it comes that way.
   */
  refresh(): void {
    if (!this.polling) this.poll(true);
  }

  /** A scripted game's step that only waited to be read has been read (and the server told). */
  stepRead(): void {
    this.change((model) => ({ ...model, scenario: stepRead(model.scenario) }));
  }

  /** A scripted game's notice that it has left its script has been read. */
  noticeRead(): void {
    this.change((model) => ({ ...model, scenario: noticeRead(model.scenario) }));
  }

  /** Asks the opponent to cancel the game. */
  cancel(): void {
    if (!this.gameId) return;
    this.lifetime.write(this.api.cancel(this.gameId), { error: (error: unknown) => this.fail(error) });
  }

  /** What affects a card, as the server writes it (HTML), for the card's information. */
  cardInfo(cardId: string, show: (html: string) => void): void {
    if (!this.gameId) return;
    this.lifetime.read(this.api.cardInfo(this.gameId, cardId), { next: show, error: () => show('') });
  }

  private change(apply: (model: GameModel) => GameModel): void {
    this.state.update(apply);
    this.save();
  }

  /**
   * An answer of the server: its clocks at once, its events one after the other, each held as long as its animation
   * (eventPauses), with the action pause between steps (nextStep). The game's whole state, as the page opens, animates
   * nothing and is applied at once. `own`: the answer to the player's own request, whose steps start afresh and whose
   * first step is never held; news goes on with the steps before it, also across answers (a bot's actions often come
   * in several). `own` is what the player chose in that request (null when it chose nothing the table lays out).
   */
  private receive(update: GameUpdate, save = true, animate = true, own: OwnChoice | null | false = false): void {
    this.channel = update.channel ?? this.channel;
    if (update.events.length > 0) this.moved.update((count) => count + 1);
    this.state.update((model) => ({ ...model, clocks: { ...model.clocks, ...update.clocks } }));
    // The player's own answer is a step of its own: what the other side does next waits the pause after it
    if (own !== false && animate) this.lastStepAt = Date.now();
    const mine = own !== false;
    if (mine) this.sentAnswered = true;
    update.events.forEach((event, index) =>
      this.queue.push({
        event,
        animate,
        own: mine,
        fresh: mine && index === 0,
        choice: mine ? own : null,
        stage: 0,
        applied: false,
      }),
    );
    // An answer that brings nothing has nothing to draw the table by but what the page already holds
    if (mine && update.events.length === 0) this.dropSentChoices();
    this.pump();
    if (save) this.afterEvents(() => this.save());
  }

  /** Runs once every event received so far has been applied (at once if none waits). */
  private afterEvents(action: () => void): void {
    if (this.queue.length === 0 && !this.holding) action();
    else this.afterQueue.push(action);
  }

  /** Applies the waiting events in order, stopping while one holds the page. */
  private pump(): void {
    if (this.holding) return;
    for (;;) {
      const item = this.queue[0];
      if (!item) break;
      if (!item.pauses) {
        const model = this.state();
        const context = {
          animate: item.animate,
          replay: this.replaying(),
          spectator: model.spectator,
          bottom: model.participantId,
          has: (cardId: string) => model.cards[cardId] !== undefined,
          ownerOf: (cardId: string) => model.cards[cardId]?.owner ?? null,
          own: item.choice ?? null,
        };
        item.pauses = eventPauses(item.event, context);
        const before = item.fresh ? NO_STEPS : this.steps;
        const step = nextStep(item.event, context, before);
        this.steps = step.state;
        item.step = step.state.touching;
        // News whose first step opens a run of steps (after the player's own answer, or after the page went idle)
        // waits the pause after the last step too, whatever answer that was in (not in a replay: one stream)
        const after =
          !item.own &&
          !context.replay &&
          this.lastStepAt !== null &&
          before.opened === null &&
          step.state.opened !== null;
        item.gap = step.pause || after ? this.gapBefore(context.replay, step.pause || 'step') : 0;
      }
      if (item.gap) {
        const gap = item.gap;
        item.gap = 0;
        this.hold(null, gap);
        return;
      }
      const before = item.pauses.filter((pause) => pause.when === 'before');
      const after = item.pauses.filter((pause) => pause.when === 'after');
      if (item.stage < before.length) {
        const pause = before[item.stage];
        item.stage++;
        if (pause) this.hold(pause.animation, pause.duration * this.speed());
        return;
      }
      if (!item.applied) {
        item.applied = true;
        this.apply(item.event);
        // The server's fights take over from the player's drawing of them once this pass of events is applied
        if (item.own && this.choicesSent && FIGHT_EVENTS.includes(item.event.type)) this.fightsShown = true;
      }
      const next = after[item.stage - before.length];
      if (next) {
        item.stage++;
        this.hold(next.animation, next.duration * this.speed());
        return;
      }
      if (item.step || item.own) this.lastStepAt = Date.now();
      this.queue.shift();
      // The answer shown in full: the table is the server's
      if (this.choicesSent && this.sentAnswered && !this.queue.some((waiting) => waiting.own)) this.dropSentChoices();
    }
    if (this.fightsShown) this.dropSentChoices();
    this.busy.set(false);
    const waiting = this.afterQueue;
    this.afterQueue = [];
    for (const action of waiting) action();
    // A replay goes on with its next event while it plays
    if (this.replaying()) this.lifetime.later(() => this.playNext(), 0);
  }

  /** The choices of the answer sent are drawn no more: the table shows the game as the server has it. */
  private dropSentChoices(): void {
    this.choicesSent = false;
    this.fightsShown = false;
    this.state.update(choicesDropped);
    this.save();
  }

  /**
   * The pause before a step, less the time since the last step was shown (ms; 0: none): the action pause, or after the
   * other side's assignments or skirmish the table pause if it is longer (the two don't add up). In a game not scaled
   * by the animation speed (the pauses have their own settings); a replay scales them as it scales its animations, by
   * its Slower and Faster too.
   */
  private gapBefore(replay: boolean, kind: Exclude<StepPause, false>): number {
    const table = kind === 'table' && this.settings.tablePause() ? TABLE_PAUSE_MS : 0;
    const pause = Math.max(this.settings.actionPause() * 1000, table) * (replay ? this.speed() : 1);
    if (pause <= 0) return 0;
    return this.lastStepAt === null ? pause : Math.max(0, pause - (Date.now() - this.lastStepAt));
  }

  /** Holds the page for `duration` ms, drawing `animation` meanwhile (nothing for the action pause). */
  private hold(animation: GameAnimation | null, duration: number): void {
    // (the page stops here: the fights the answer brought so far are shown, the choices sent with them go)
    if (this.fightsShown) this.dropSentChoices();
    const token = ++this.holdToken;
    this.holding = true;
    this.busy.set(true);
    this.animation.set(animation ? { animation, duration } : null);
    this.lifetime.later(() => {
      if (token !== this.holdToken) return;
      this.holding = false;
      this.animation.set(null);
      this.pump();
    }, duration);
  }

  private apply(event: GameEvent): void {
    const shown = this.state().messages.length;
    this.state.update((model) => applyEvent(model, event));
    if (!this.quiet) this.log.game(this.state().messages.slice(shown));
    if (event.type === 'GR') {
      this.reverted.update((last) => ({ message: event.message, tier: event.tier, count: (last?.count ?? 0) + 1 }));
    }
  }

  /** The replay's next event, while it plays: what the last one asked is put away first (legacy cleanupDecision). */
  private playNext(): void {
    if (!this.replayPlaying() || this.holding || this.queue.length > 0) return;
    const event = this.replayEvents[this.replayNext];
    if (!event) {
      if (this.replayEvents.length > 0) this.replayDone.set(true);
      return;
    }
    this.replayNext++;
    if (this.state().decision) this.state.update(decisionAnswered);
    if (event.type === 'P' && this.replayTableLaid) {
      // The game was taken back here: the recording lays the table out again from nothing, at once, up to its GR
      this.state.set(emptyGame());
      this.log.restart(null, []);
      this.replayLaying = true;
    }
    if (event.type === 'P') this.replayTableLaid = true;
    const animate = !this.replayLaying;
    if (event.type === 'GR') this.replayLaying = false;
    this.queue.push({ event, animate, stage: 0, applied: false });
    this.busy.set(true);
    this.pump();
  }

  /**
   * After an answer: news is asked for again unless a decision now waits for the player. Also after the game's end, as
   * the legacy page did: the server then still sends what it shows of the game (the player's draw deck).
   */
  private keepCurrent(update: GameUpdate): void {
    const decides = update.events.some((event) => event.type === 'D');
    if (decides) return;
    // A moment later, as the legacy page did: what the page starts on an answer (joining the chat) is asked first
    this.polling = true;
    this.lifetime.later(() => this.poll(), POLL_DELAY_MS);
  }

  /**
   * `once`: asked for over a waiting decision (refresh, pollOnce); the asking doesn't go on while that decision still
   * waits, and goes on only once no decision waits any more.
   */
  private poll(once = false): void {
    if (!this.gameId || this.channel === null) return;
    this.polling = true;
    const generation = this.generation;
    this.lifetime.read(this.api.poll(this.gameId, this.channel), {
      next: (update) => {
        if (generation !== this.generation) return;
        this.polling = false;
        this.receive(update);
        this.afterEvents(() => {
          if (!once || !this.state().decision) this.keepCurrent(update);
        });
      },
      error: (error: unknown) => {
        if (generation !== this.generation) return;
        this.polling = false;
        this.fail(error);
      },
    });
  }

  /** `generation`: of the request that failed; one sent before the game was read again from nothing is no problem. */
  private fail(error: unknown, generation = this.generation): void {
    if (generation !== this.generation) return;
    // An answer that failed brings nothing to draw the table by: the choices sent are drawn no more
    if (this.choicesSent) this.dropSentChoices();
    const problem = problemFor(ApiError.from(error).status);
    this.problem.set(problem);
    // A problem with a title is a dialog; the others are warnings in the chat box, as on the legacy page
    if (problem.title === null) this.log.warn(problem.lines);
  }

  private save(): void {
    if (this.gameId && this.ready) this.restore.save(this.gameId, this.state(), this.view);
  }
}
