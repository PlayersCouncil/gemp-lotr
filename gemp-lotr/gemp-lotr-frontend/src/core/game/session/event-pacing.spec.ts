import { readGameRecording } from '../../../testing/game/recording';
import { GameEvent } from '../protocol/game-events';
import { parseGameUpdate } from '../protocol/game-xml';
import { applyEvent } from '../state/apply-event';
import { emptyGame, GameModel } from '../state/game-model';
import { ScenarioMessage, ScenarioStep } from '../scenario/scenario-events';
import {
  DURATIONS,
  eventPauses,
  nextStep,
  NO_STEPS,
  ownChoice,
  PacingContext,
  readingTime,
  speedFactor,
  StepState,
  tableMove,
} from './event-pacing';
import { Decision } from '../protocol/game-events';

const PLAYING: PacingContext = {
  animate: true,
  replay: false,
  spectator: false,
  bottom: 'alice',
  has: () => true,
  ownerOf: () => null,
  own: null,
};
const REPLAY: PacingContext = { ...PLAYING, replay: true };

const message = (html: string, on: ScenarioMessage['on'] = null) => ({ html, on }) as ScenarioMessage;
const step = (...messages: ScenarioMessage[]): GameEvent => ({
  type: 'S',
  scenario: { type: 'step', messages } as unknown as ScenarioStep,
});

/** How the specs write a pause before an event: | between steps, || the table pause. */
const mark = (pause: ReturnType<typeof nextStep>['pause']) => (pause === 'table' ? '|| ' : pause ? '| ' : '');

describe('event pacing', () => {
  it("plays out the opponent's card put into play, not the player's own, and nothing while the page opens", () => {
    const put = (participantId: string, zone = 'SHADOW_CHARACTERS') =>
      ({ type: 'PCIP', cardId: '5', participantId, zone }) as GameEvent;
    expect(eventPauses(put('bob'), PLAYING)).toEqual([
      { animation: { kind: 'put', cardId: '5' }, duration: DURATIONS.putCardIntoPlay, when: 'after' },
    ]);
    expect(eventPauses(put('alice'), PLAYING)).toEqual([]);
    expect(eventPauses(put('bob', 'HAND'), PLAYING)).toEqual([]);
    expect(eventPauses(put('bob'), { ...PLAYING, animate: false })).toEqual([]);
    expect(eventPauses(put('alice'), { ...PLAYING, spectator: true })).toHaveLength(1);
  });

  it('shows a decision a while in a replay only', () => {
    const decision = { type: 'D' } as GameEvent;
    expect(eventPauses(decision, PLAYING)).toEqual([]);
    expect(eventPauses(decision, REPLAY)).toEqual([
      { animation: { kind: 'decision' }, duration: DURATIONS.decision, when: 'after' },
    ]);
  });

  it("holds a replay on each message a scripted game's step opens with, as long as it takes to read", () => {
    const opening = step(
      message('<p>One two three</p>'),
      message('<p>Picked</p>', { moment: 'picked', card: 'frodo' }),
      message('Four', { moment: 'start', card: null }),
    );
    expect(eventPauses(opening, REPLAY)).toEqual([
      { animation: { kind: 'read', message: 0 }, duration: 1500 + 3 * 280, when: 'after' },
      { animation: { kind: 'read', message: 1 }, duration: 1500 + 280, when: 'after' },
    ]);
    // Played, the player reads at their own pace; other scenario events don't hold the page
    expect(eventPauses(opening, PLAYING)).toEqual([]);
    expect(eventPauses({ type: 'S', scenario: { type: 'offscript', message: null } }, REPLAY)).toEqual([]);
    expect(eventPauses({ type: 'S', scenario: null }, REPLAY)).toEqual([]);
  });

  it('gives a message 1.5 s and a little more for each word, its markup left out', () => {
    expect(readingTime('')).toBe(1500);
    expect(readingTime('<p>Hello <b>there</b>\n  friend</p>')).toBe(1500 + 3 * 280);
    expect(readingTime('<img src="x.png"/>')).toBe(1500);
  });

  it('halves the durations for each step of the speed setting up, and doubles them for each down', () => {
    expect(speedFactor(0)).toBe(1);
    expect(speedFactor(2)).toBe(0.25);
    expect(speedFactor(-1)).toBe(2);
  });

  describe('the pause between steps', () => {
    /**
     * The events' types in order, with a | where the page pauses between steps and a || where it holds the table after
     * the other side's assignments or skirmish (the steps starting afresh, as an answer does).
     */
    function paced(events: readonly GameEvent[], context = PLAYING, state: StepState = NO_STEPS): string {
      const shown: string[] = [];
      for (const event of events) {
        const step = nextStep(event, context, state);
        state = step.state;
        shown.push(`${mark(step.pause)}${event.type}`);
      }
      return shown.join(' ');
    }
    const card = (type: 'PCIP' | 'CA' | 'EP' | 'CAC', participantId: string, zone = 'SHADOW_CHARACTERS') =>
      ({ type, cardId: '5', blueprintId: '1_1', participantId, zone, affectedCardIds: ['6'] }) as unknown as GameEvent;
    const phase = { type: 'GPC', phase: 'Maneuver' } as GameEvent;
    const said = { type: 'M', message: 'x' } as GameEvent;
    const stats = { type: 'GS' } as GameEvent;
    const twilight = { type: 'TP', count: 2 } as GameEvent;
    const wound = { type: 'AT', cardId: '6', token: 'WOUND', count: 1 } as GameEvent;
    const assigned = { type: 'AA', cardId: '6', opposingCardIds: ['5'] } as GameEvent;
    const decision = { type: 'D' } as GameEvent;

    it('shows the first step at once and pauses before each next one; what goes with a step adds no pause', () => {
      expect(paced([said, card('PCIP', 'bob'), stats, said, twilight, card('CA', 'bob'), said, phase])).toBe(
        'M PCIP GS M TP | CA M | GPC',
      );
      expect(paced([said, stats, twilight, said])).toBe('M GS TP M');
    });

    it("never pauses for the player's own cards, nor for cards going to a pile or the hand", () => {
      expect(
        paced([card('PCIP', 'alice'), card('CA', 'alice'), card('EP', 'alice'), card('PCIP', 'bob', 'HAND')]),
      ).toBe('PCIP CA EP PCIP');
      expect(paced([phase, card('CA', 'alice'), card('PCIP', 'bob')])).toBe('GPC CA | PCIP');
      // Watching, or in a replay, everybody's cards are steps
      expect(paced([card('PCIP', 'alice'), card('CA', 'alice')], { ...PLAYING, spectator: true })).toBe('PCIP | CA');
      expect(paced([card('PCIP', 'alice'), card('CA', 'alice')], REPLAY)).toBe('PCIP | CA');
    });

    it("a card event the server sends with nobody performing it is its owner's (a required trigger)", () => {
      const owned = (owner: string): PacingContext => ({ ...PLAYING, ownerOf: () => owner });
      const trigger = { ...card('CA', 'bob'), participantId: null } as GameEvent;
      expect(paced([phase, trigger, said, phase], owned('alice'))).toBe('GPC CA M GPC');
      expect(paced([phase, trigger, said, phase], owned('bob'))).toBe('GPC | CA M | GPC');
      // Unknown: another's, as legacy took it
      expect(paced([phase, trigger], PLAYING)).toBe('GPC | CA');
      // The flash itself plays as legacy played it: for anybody's event the server names nobody for
      expect(eventPauses(trigger, owned('alice'))).toHaveLength(1);
      // Cards removed: the page's own ones go with what the player did; ones it never had go unseen
      const removed = (cardId: string) => ({ type: 'RCFP', cardIds: [cardId], participantId: null }) as GameEvent;
      expect(paced([phase, removed('5')], owned('alice'))).toBe('GPC RCFP');
      expect(paced([phase, removed('5')], owned('bob'))).toBe('GPC | RCFP');
      expect(paced([phase, removed('5')], { ...owned('bob'), has: () => false })).toBe('GPC RCFP');
    });

    it('a move of the game after a move of the game, whatever went with it, is one step: nobody acted between', () => {
      const ended = { type: 'ES' } as GameEvent;
      const moved = { type: 'PP', participantId: 'alice', index: 2 } as GameEvent;
      expect(paced([phase, said, said, phase, stats, said, phase, said])).toBe('GPC M M GPC GS M GPC M');
      expect(paced([phase, assigned, assigned, said])).toBe('GPC AA AA M');
      expect(paced([ended, stats, phase, said, moved])).toBe('ES GS GPC M PP');
      // A card or an effect and a move of the game are two steps, either way round
      expect(paced([card('PCIP', 'bob'), said, phase, said, card('CA', 'bob')])).toBe('PCIP M | GPC M | CA');
      expect(paced([phase, wound, stats, ended, stats, phase])).toBe('GPC | AT GS | ES GS GPC');
    });

    it("joins to a step what is part of it: the same right after, a card or effect's effects, the skirmish phase", () => {
      expect(paced([card('CA', 'bob'), wound, wound, stats])).toBe('CA AT AT GS');
      expect(paced([card('PCIP', 'bob', 'FREE_CHARACTERS'), card('PCIP', 'bob', 'ATTACHED')])).toBe('PCIP PCIP');
      expect(paced([card('PCIP', 'bob'), said, card('PCIP', 'bob')])).toBe('PCIP M | PCIP');
      expect(
        paced([
          card('CA', 'bob'),
          said,
          twilight,
          wound,
          { type: 'FCIP', cardIds: ['7'], hindered: false } as GameEvent,
        ]),
      ).toBe('CA M TP AT FCIP');
      const removed = { type: 'RA', cardId: '6', opposingCardIds: [] } as GameEvent;
      const started = { type: 'SS', cardId: '6', opposingCardIds: [] } as GameEvent;
      expect(paced([said, removed, started, { type: 'GPC', phase: 'Skirmish' } as GameEvent, stats])).toBe(
        'M RA SS GPC GS',
      );
      expect(paced([{ type: 'ES' } as GameEvent, stats, phase])).toBe('ES GS GPC');
    });

    it("an activated card the page doesn't have (the opponent's hand or deck) is no step and holds nothing", () => {
      const unseen: PacingContext = { ...PLAYING, has: (cardId) => cardId !== '5' };
      expect(eventPauses(card('CA', 'bob'), unseen)).toEqual([]);
      expect(eventPauses(card('CA', 'bob'), PLAYING)).toEqual([
        { animation: { kind: 'activate', cardId: '5' }, duration: DURATIONS.cardActivated, when: 'after' },
      ]);
      expect(paced([phase, said, card('CA', 'bob'), said, twilight, phase], unseen)).toBe('GPC M CA M TP GPC');
      // What it did is shown as the effect it is
      expect(paced([phase, card('CA', 'bob'), wound], unseen)).toBe('GPC CA | AT');
    });

    it('starts afresh after a decision, and never pauses while the whole game is applied', () => {
      expect(paced([card('PCIP', 'bob'), decision, phase, card('CA', 'bob')])).toBe('PCIP D GPC | CA');
      expect(paced([card('PCIP', 'bob'), phase], { ...PLAYING, animate: false })).toBe('PCIP GPC');
      expect(
        nextStep(
          phase,
          { ...PLAYING, animate: false },
          { opened: 'card', last: { type: 'PCIP', kind: 'card' }, touching: true, held: false },
        ).state,
      ).toEqual(NO_STEPS);
    });

    describe("the table held after the other side's assignments or skirmish", () => {
      const aa = (character: string, ...minions: string[]) =>
        ({ type: 'AA', cardId: character, opposingCardIds: minions }) as GameEvent;
      const ra = (character: string) => ({ type: 'RA', cardId: character, opposingCardIds: [] }) as GameEvent;
      const ss = (character: string, ...minions: string[]) =>
        ({ type: 'SS', cardId: character, opposingCardIds: minions }) as GameEvent;
      const skirmishPhase = { type: 'GPC', phase: 'Skirmish' } as GameEvent;
      const ended = { type: 'ES' } as GameEvent;
      const decide = (type: Decision['type']) => ({ id: '1', participantId: 'alice', type, text: '', params: {} });
      const mine = (own: PacingContext['own']): PacingContext => ({ ...PLAYING, own });

      it("tells the player's own assignments and skirmish from anybody else's by what the player's answer chose", () => {
        const own = ownChoice(decide('ASSIGN_MINIONS'), '10 20 21,11,12 22');
        expect(own).toEqual({ assignments: { '20': '10', '21': '10', '22': '12' }, card: null });
        expect(tableMove(aa('10', '20', '21'), mine(own))).toBe(false);
        expect(tableMove(aa('12', '22'), mine(own))).toBe(false);
        // The minions left over, assigned by the Shadow player after the player's own Done; any assignment in news
        expect(tableMove(aa('11', '23'), mine(own))).toBe(true);
        expect(tableMove(aa('10', '20'), PLAYING)).toBe(true);
        // The skirmish chosen by a card selection of its character, or of a minion of a split skirmish
        const chosen = ownChoice(decide('CARD_SELECTION'), '10');
        expect(chosen).toEqual({ assignments: {}, card: '10' });
        expect(tableMove(ss('10', '20'), mine(chosen))).toBe(false);
        expect(tableMove(ss('11', '10'), mine(chosen))).toBe(false);
        expect(tableMove(ss('11', '21'), mine(chosen))).toBe(true);
        expect(tableMove(ss('10', '20'), mine(own))).toBe(true);
        expect(tableMove(ss('10', '20'), PLAYING)).toBe(true);
        // Nothing else lays the table out; nor does any other answer choose it
        expect(tableMove(ra('10'), PLAYING)).toBe(false);
        expect(tableMove(phase, PLAYING)).toBe(false);
        expect(ownChoice(decide('CARD_SELECTION'), '10,11')).toBeNull();
        expect(ownChoice(decide('CARD_ACTION_CHOICE'), '3')).toBeNull();
      });

      it('a bot: its assignments, a second, the skirmish it chose, a second, its first skirmish action', () => {
        // (as the server sends them after the player's last pass of the assignment phase; AssignmentPhaseEffect,
        // PlayoutSkirmishesGameProcess, SkirmishPhaseAction)
        expect(
          paced([
            phase,
            said,
            said,
            aa('10', '20'),
            aa('11', '21', '22'),
            said,
            said,
            ra('10'),
            ss('10', '20'),
            skirmishPhase,
            stats,
            said,
            card('EP', 'bob'),
            said,
            decision,
          ]),
        ).toBe('GPC M M AA AA M M || RA SS GPC GS M || EP M D');
      });

      it("the player's own assignments and own choice of skirmish are shown at once, and nothing is held after them", () => {
        const own = mine(ownChoice(decide('ASSIGN_MINIONS'), '10 20'));
        expect(paced([said, aa('10', '20'), said, decision], own)).toBe('M AA M D');
        // The Shadow player's leftover minions, after the player's own Done in the same answer: held
        expect(paced([said, aa('10', '20'), said, aa('11', '21'), said, ra('10'), ss('10', '20')], own)).toBe(
          'M AA M AA M || RA SS',
        );
        const chosen = mine(ownChoice(decide('CARD_SELECTION'), '10'));
        expect(paced([said, ra('10'), ss('10', '20'), skirmishPhase, stats, card('EP', 'bob')], chosen)).toBe(
          'M RA SS GPC GS | EP',
        );
      });

      it('holds nothing before a decision: the player looks as long as they like there', () => {
        expect(paced([said, ra('10'), ss('10', '20'), skirmishPhase, stats, decision, card('EP', 'bob')])).toBe(
          'M RA SS GPC GS D EP',
        );
        expect(paced([said, aa('10', '20'), said, decision])).toBe('M AA M D');
      });

      it('skirmishes resolving one after another with nothing played: each is held a second', () => {
        const resolved = { type: 'M', message: 'Skirmish resolved' } as GameEvent;
        expect(
          paced([
            ra('10'),
            ss('10', '20'),
            skirmishPhase,
            stats,
            resolved,
            wound,
            stats,
            ended,
            stats,
            said,
            ra('11'),
            ss('11', '21'),
            skirmishPhase,
            stats,
            resolved,
            ended,
            stats,
            phase,
          ]),
        ).toBe('RA SS GPC GS M || AT GS | ES GS M RA SS GPC GS M || ES GS GPC');
      });

      it('goes on across answers, and the assignment taken away waits for the skirmish that takes it', () => {
        let state = nextStep(aa('10', '20'), PLAYING, NO_STEPS).state;
        expect(state.held).toBe(true);
        // An answer that ended there; the next brings the skirmish
        expect(paced([said, ra('10'), ss('10', '20')], PLAYING, state)).toBe('M || RA SS');
        // Without assignments laid out first, an assignment taken away goes with what took it, as before
        state = nextStep(card('CA', 'bob'), PLAYING, NO_STEPS).state;
        expect(paced([ra('10'), wound], PLAYING, state)).toBe('RA AT');
      });
    });

    /** The events of an answer of the server (an exchange of a recording). */
    function eventsOf(body: string): readonly GameEvent[] {
      return parseGameUpdate(new DOMParser().parseFromString(body, 'application/xml'))?.events ?? [];
    }

    /**
     * A recorded answer of the server paced as the page paces it: with the cards the page has at each event (the
     * game of every answer before it, then the answer's own events up to that one), and for the answer to the
     * player's own answer of a decision what that answer chose (ownChoice). Several answers in a row are paced as one
     * answer of news with their events, the decisions but the last left out: as another seat gets them when the
     * player deciding them is a bot that answers at once.
     */
    function answer(recording: string, which: number | readonly number[]): string {
      const { exchanges, participant } = readGameRecording(recording);
      const several = typeof which !== 'number';
      const answers = several ? which : [which];
      const exchange = answers[0] ?? 0;
      let model: GameModel = emptyGame();
      let decision: Decision | null = null;
      for (const before of exchanges.slice(0, exchange)) {
        if (before.path !== '/game/<id>') continue;
        for (const event of eventsOf(before.body)) {
          model = applyEvent(model, event);
          if (event.type === 'D') decision = event.decision;
        }
      }
      const value = exchanges[exchange]?.params['decisionValue'];
      const own = !several && decision && value !== undefined ? ownChoice(decision, value) : null;
      const events = answers.flatMap((index, i) =>
        eventsOf(exchanges[index]?.body ?? '').filter((event) => event.type !== 'D' || i === answers.length - 1),
      );
      let state = NO_STEPS;
      const shown: string[] = [];
      for (const event of events) {
        const now = model;
        const step = nextStep(
          event,
          {
            ...PLAYING,
            bottom: participant,
            has: (cardId) => now.cards[cardId] !== undefined,
            ownerOf: (cardId) => now.cards[cardId]?.owner ?? null,
            own,
          },
          state,
        );
        state = step.state;
        shown.push(`${mark(step.pause)}${event.type}`);
        model = applyEvent(model, event);
      }
      return shown.join(' ');
    }

    it('paces real answers a step at a time', () => {
      // The opponent's shadow phase, in one answer to a question for news: three cards played, two used, and the
      // phases the game passes through
      expect(answer('effects-skirmish', 12)).toBe(
        'M TP M GS PCIP M TP M GS | PCIP M TP M GS | PCIP GS | CA M M TP | CA M M FCIP GS M | GPC M M GPC GS M M M GPC GS M D',
      );
      // The player passing the fellowship phase: the opponent's site; the fellowship moving into the next phase
      expect(answer('effects-skirmish', 11)).toBe('PCIP M GS | PP GS M TP M GPC GS M');
      // The player's own choice of skirmish and own skirmish event: shown at once
      expect(answer('skirmish-event', 14)).toBe('M RA SS GPC GS D');
      // The player's own Done on the assignment (Gandalf's minion to Frodo, the other left over): shown at once, and
      // the choice of skirmish asked right after it is not held back
      expect(answer('minions-and-skirmish', 13)).toBe('M AA M D');
      expect(answer('minions-and-skirmish', 14)).toBe('M RA SS GPC GS D');
      // The same two answers as the other seat gets them when the Free Peoples player is a bot (its assignment, its
      // choice of skirmish): the assignment held a second (the messages that come go with it), then the skirmish; the
      // decision after it is not held
      expect(answer('minions-and-skirmish', [13, 14])).toBe('M AA M M || RA SS GPC GS D');
      expect(answer('skirmish-event', 15)).toBe('M RCFP EP TP GS CAC M GS PCIP GS');
      // The player's own pass after Gimli's skirmish: the player's own triggers (the Dwarven Axe, Let Them Come!) go
      // with the click; the skirmish ends into the regroup phase; a card turned over
      expect(answer('effects-skirmish', 19)).toBe('CA M M GS CA M ES GS GPC M M | FCIP GS M');
      // A skirmish lost: the wounds at once (the player's own pass), then the skirmish's end with the next phase
      expect(answer('effects-transfer', 17)).toBe('M M AT GS M AT GS M RT RCFP PCIP GS | ES GS GPC M M');
      // Regroup: the opponent's minion discarded, then the turn passing into the next phase
      expect(answer('shadow-turn', 15)).toBe('RCFP GS M | GPC M TP TC GS M M GPC GS M');
    });
  });
});
