import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideGempHttp } from '../../api/gemp-interceptors';
import { PAGE_QUERY_STRING } from '../../platform/page-location';
import { GameApi } from '../api/game-api.service';
import { provideGameState } from '../game-state';
import { ACTION_PAUSE_COOKIE, GameSettings, TABLE_PAUSE_COOKIE } from '../settings/game-settings';
import { DURATIONS, TABLE_PAUSE_MS } from './event-pacing';
import { PageLifetime } from '../../platform/page-lifetime.service';
import { GameSession, POLL_DELAY_MS, problemFor } from './game-session.service';
import { gameTable } from '../table/game-table';
import { GameModel } from '../state/game-model';
import { WritableSignal } from '@angular/core';
import { sentForm } from '../../../testing/sent-form';

const GAME = '/gemp-lotr-server/game/7';
const decision = (
  type = 'ASSIGN_MINIONS',
  params = '<parameter name="freeCharacters" value="10"/><parameter name="minions" value="20"/>',
) => `<ge type="D" id="1" decisionType="${type}" participantId="alice" text="Do it">${params}</ge>`;
const state = (cn: string, events: string) => `<gameState cn="${cn}">${events}</gameState>`;
const update = (cn: string, events: string) =>
  `<update cn="${cn}">${events}<clocks><clock participantId="alice">100</clock></clocks></update>`;

describe('GameSession', () => {
  let session: GameSession;
  let backend: HttpTestingController;

  function setUp() {
    TestBed.configureTestingModule({
      providers: [
        provideGempHttp(),
        provideHttpClientTesting(),
        { provide: PAGE_QUERY_STRING, useValue: '' },
        provideGameState(),
      ],
    });
    session = TestBed.inject(GameSession);
    backend = TestBed.inject(HttpTestingController);
  }

  /** The page asks for news a moment after an answer (POLL_DELAY_MS). */
  const expectPoll = (cn: string) => {
    vi.advanceTimersByTime(POLL_DELAY_MS);
    return backend.expectOne(
      (r) =>
        r.url === GAME &&
        r.method === 'POST' &&
        sentForm(r).get('channelNumber') === cn &&
        !sentForm(r).has('decisionId'),
    );
  };

  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.clear();
    setUp();
  });

  afterEach(() => {
    vi.advanceTimersByTime(POLL_DELAY_MS);
    // A question for news may be open (the page asks while nothing waits for the player, also after the end)
    backend.match((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'));
    backend.verify();
    vi.useRealTimers();
  });

  it('opens the game, and asks for news while no decision waits for the player', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', '<ge type="TP" count="2"/>'));
    expect(session.model().twilight).toBe(2);
    expectPoll('1').flush(update('2', '<ge type="TP" count="3"/>'));
    expect(session.model()).toMatchObject({ twilight: 3, clocks: { alice: 100 } });
    expectPoll('2').flush(update('3', decision()));
    expect(session.model().decision?.decision.type).toBe('ASSIGN_MINIONS');
    // A decision waits: no more news until it is answered
  });

  it("answers the decision: sent with the channel, and what happened next is the answer's", () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.answer('10 20');
    expect(session.model().decision).toBeNull();
    const answer = backend.expectOne((r) => r.url === GAME && r.method === 'POST');
    expect(sentForm(answer.request).get('channelNumber')).toBe('1');
    expect(sentForm(answer.request).get('decisionId')).toBe('1');
    expect(sentForm(answer.request).get('decisionValue')).toBe('10 20');
    answer.flush(update('2', '<ge type="GPC" phase="Skirmish"/>'));
    expect(session.model().phase).toBe('Skirmish');
    expectPoll('2').flush(update('3', '<ge type="EG"/>'));
    expect(session.model().ended).toBe(true);
    // The game is over, and the page still asks for news, as the legacy page did (the server sends the draw deck then)
    expectPoll('3').flush(
      update('4', '<ge type="PCIP" cardId="9" blueprintId="1_1" participantId="alice" zone="DECK"/>'),
    );
    expect(session.model().cards['9']?.zone).toBe('DECK');
    expectPoll('4').flush(update('5', decision()));
  });

  it('answers nothing when no decision waits', () => {
    session.answer('x');
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', '<ge type="EG"/>'));
    session.answer('x');
  });

  it('after conceding with a decision waiting, asks once for news, to learn the game ended', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.concede();
    backend.expectOne((r) => r.url === `${GAME}/concede`).flush('');
    expectPoll('1').flush(update('2', '<ge type="EG"/>'));
    expect(session.model()).toMatchObject({ ended: true, decision: null });
  });

  it('while it is asking for news already, conceding asks no more', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    const poll = expectPoll('1');
    session.concede();
    backend.expectOne((r) => r.url === `${GAME}/concede`).flush('');
    poll.flush(update('2', '<ge type="EG"/>'));
  });

  it('knows the game it has open, and none in a replay', () => {
    expect(session.openGame).toBeNull();
    session.open('7');
    expect(session.openGame).toBe('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
  });

  it('asked to, asks once for news over a waiting decision, and not again while that decision waits', () => {
    session.refresh();
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.refresh();
    const news = backend.expectOne((r) => r.url === GAME && r.method === 'POST');
    expect(sentForm(news.request).get('channelNumber')).toBe('1');
    // Already asking: not asked twice
    session.refresh();
    news.flush(update('2', '<ge type="TP" count="5"/>'));
    expect(session.model().twilight).toBe(5);
    vi.advanceTimersByTime(POLL_DELAY_MS * 5);
    backend.expectNone((r) => r.url === GAME && r.method === 'POST');
  });

  it('asked to, asks for news once and goes on asking if the news answered the decision', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.refresh();
    backend.expectOne((r) => r.url === GAME && r.method === 'POST').flush(update('2', '<ge type="EG"/>'));
    expect(session.model().decision).toBeNull();
    expectPoll('2').flush(update('3', decision()));
  });

  it("keeps a scripted game's step until it is answered, read, or its notice read", () => {
    const S = (json: string) => `<ge type="S" scenario="${json.replace(/"/g, '&quot;')}"/>`;
    const step = (seat: string) => S(`{"type":"step","step":1,"seat":"${seat}","messages":[]}`);
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', step('human') + decision()));
    expect(session.model().scenario?.step?.step).toBe(1);
    session.answer('10 20');
    expect(session.model().scenario?.step).toBeNull();
    backend.expectOne((r) => r.url === GAME && sentForm(r).has('decisionId')).flush(update('2', step('opponent')));
    expect(session.model().scenario?.step?.seat).toBe('opponent');
    session.stepRead();
    expect(session.model().scenario?.step).toBeNull();
    expectPoll('2').flush(update('3', S('{"type":"offscript","message":null}')));
    expect(session.model().scenario?.notice).toEqual({ type: 'offscript', message: null });
    session.noticeRead();
    expect(session.model().scenario?.notice).toBeNull();
  });

  it('asks the opponent to cancel', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.cancel();
    backend.expectOne((r) => r.url === `${GAME}/cancel` && r.method === 'POST').flush('');
  });

  it('does nothing about a game it has not opened', () => {
    session.concede();
    session.cancel();
    session.cardInfo('5', () => {
      throw new Error('no game');
    });
  });

  it("shows a card's information as the server writes it, or nothing when it fails", () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    const shown: string[] = [];
    session.cardInfo('5', (html) => shown.push(html));
    const info = backend.expectOne((r) => r.url === `${GAME}/cardInfo`);
    expect(info.request.params.get('cardId')).toBe('5');
    info.flush('<b>Strength +1</b>');
    session.cardInfo('6', (html) => shown.push(html));
    backend.expectOne((r) => r.url === `${GAME}/cardInfo`).flush('', { status: 500, statusText: 'x' });
    expect(shown).toEqual(['<b>Strength +1</b>', '']);
  });

  it("stops at a failed call with the legacy page's message", () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush('', { status: 410, statusText: 'Gone' });
    expect(session.model().started).toBe(false);
    expect(session.problem()).toEqual(problemFor(410));
  });

  it('a failed poll, answer, concede or cancel stops the game too', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    expectPoll('1').flush('', { status: 409, statusText: 'x' });
    expect(session.problem()?.title).toBe('Concurrent access error');

    for (const failing of [
      () => {
        session.open('7');
        backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
        session.answer('x');
        backend.expectOne((r) => r.url === GAME).flush('', { status: 500, statusText: 'x' });
      },
      () => {
        session.concede();
        backend.expectOne((r) => r.url === `${GAME}/concede`).flush('', { status: 401, statusText: 'x' });
      },
      () => {
        session.cancel();
        backend.expectOne((r) => r.url === `${GAME}/cancel`).flush('', { status: 403, statusText: 'x' });
      },
    ]) {
      session.problem.set(null);
      failing();
      expect(session.problem()).not.toBeNull();
    }
  });

  it('keeps the choices not sent yet, and brings them back after a reload', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.assign('20', '10');
    session.keepView({ tab: 'settings' });
    expect(session.model().local.assignments).toEqual({ '20': '10' });

    // The page reloads: a new session, the server sends the whole game and the same decision again
    TestBed.resetTestingModule();
    setUp();
    expect(session.savedView('7')).toEqual({ tab: 'settings' });
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('5', '<ge type="M" message="Welcome back"/>' + decision()));
    expect(session.model().local.assignments).toEqual({ '20': '10' });
  });

  it('changes the choices: unassign, select, clear', () => {
    session.open('7');
    backend
      .expectOne((r) => r.url === GAME)
      .flush(state('1', decision('CARD_SELECTION', '<parameter name="cardId" value="4"/>')));
    session.select('4');
    expect(session.model().local.selectedCardIds).toEqual(['4']);
    session.clearSelection();
    session.assign('20', '10');
    session.unassign('20');
    expect(session.model().local).toEqual({ assignments: {}, selectedCardIds: [], markedCardIds: [], minion: null });
  });

  it('leaving the page stops asking for news', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    const poll = expectPoll('1');
    TestBed.resetTestingModule();
    expect(poll.cancelled).toBe(true);
    backend = { verify: () => undefined, match: () => [] } as unknown as HttpTestingController;
  });

  it('plays a replay event by event while it plays, each held as long as its animation, and stops at its end', () => {
    session.openReplay('alice$abc');
    expect(session.replaying()).toBe(true);
    backend
      .expectOne((r) => r.url === '/gemp-lotr-server/replay/alice$abc')
      .flush(
        '<gameReplay><ge type="TP" count="1"/>' +
          decision('CARD_SELECTION', '<parameter name="cardId" value="4"/>') +
          '<ge type="TP" count="2"/></gameReplay>',
      );
    expect(session.replayDone()).toBe(false);
    session.togglePlay();
    expect(session.replayPlaying()).toBe(true);
    vi.advanceTimersByTime(60_000);
    // The decision asked on the way was put away before the next event (nothing is answered in a replay)
    expect(session.model()).toMatchObject({ twilight: 2, decision: null });
    expect(session.replayDone()).toBe(true);
    expect(session.busy()).toBe(false);

    // Paused, it waits; played again at its end, nothing more happens
    session.togglePlay();
    expect(session.replayPlaying()).toBe(false);
    session.togglePlay();
    vi.advanceTimersByTime(1000);
    expect(session.model().twilight).toBe(2);
  });

  it('a replay with nothing in it is done at once; its speed halves and doubles within limits', () => {
    session.togglePlay();
    expect(session.replayPlaying()).toBe(false);
    session.openReplay('x');
    backend.expectOne((r) => r.url === '/gemp-lotr-server/replay/x').flush('<gameReplay></gameReplay>');
    expect(session.replayDone()).toBe(true);
    const start = session.speed();
    session.slower();
    expect(session.speed()).toBe(Math.min(16, start * 2));
    for (let i = 0; i < 10; i++) session.slower();
    expect(session.speed()).toBe(16);
    for (let i = 0; i < 20; i++) session.faster();
    expect(session.speed()).toBe(0.0625);
  });

  it('a replay that fails to come shows the problem', () => {
    session.openReplay('gone');
    backend.expectOne((r) => r.url === '/gemp-lotr-server/replay/gone').flush('', { status: 404, statusText: 'x' });
    expect(session.problem()).not.toBeNull();
  });

  describe('the choices of an answer sent', () => {
    const TABLE =
      '<ge type="P" participantId="alice" allParticipantIds="alice,bob" discardPublic="false"/>' +
      '<ge type="PCIP" cardId="10" blueprintId="1_1" participantId="alice" zone="FREE_CHARACTERS"/>' +
      '<ge type="PCIP" cardId="20" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/>' +
      '<ge type="PCIP" cardId="30" blueprintId="1_3" participantId="bob" zone="SUPPORT"/>';
    const fights = () =>
      gameTable(session.model()).assignments.map((a) => [a.characterId, a.minions.map((m) => m.card.id)]);
    const sent = () => backend.expectOne((r) => r.url === GAME && r.method === 'POST' && sentForm(r).has('decisionId'));

    /** Opens the game at the assignment, with minion 20 assigned to character 10, and presses Done. */
    function assignedAndDone() {
      session.open('7');
      backend.expectOne((r) => r.url === GAME).flush(state('1', TABLE + decision()));
      session.assign('20', '10');
      expect(fights()).toEqual([['10', ['20']]]);
      session.answer('10 20');
    }

    it('stay drawn where the player put them until the answer is shown, then the server has the table', () => {
      assignedAndDone();
      // The decision waits no more, but the fight is still drawn: the minion never goes back to its row
      expect(session.model().decision).toBeNull();
      expect(fights()).toEqual([['10', ['20']]]);
      sent().flush(
        update(
          '2',
          '<ge type="M" message="alice assigns characters to skirmish"/><ge type="AA" cardId="10" otherCardIds="20"/>' +
            decision('CARD_SELECTION', '<parameter name="cardId" value="10"/>'),
        ),
      );
      expect(session.model().local.assignments).toEqual({});
      expect(session.model().cards['20']?.assignedTo).toBe('10');
      expect(fights()).toEqual([['10', ['20']]]);
    });

    it('the server says otherwise: its table, with nothing of the choices left', () => {
      assignedAndDone();
      // (an answer refused: a warning, and nothing assigned)
      sent().flush(update('2', '<ge type="W" message="Assignments are not valid"/>'));
      expect(session.model().local).toEqual({ assignments: {}, selectedCardIds: [], markedCardIds: [], minion: null });
      expect(fights()).toEqual([]);
      expectPoll('2').flush(update('3', ''));
    });

    it('an answer with nothing in it, or one that fails, leaves the table as the server had it', () => {
      assignedAndDone();
      sent().flush(update('2', ''));
      expect(fights()).toEqual([]);
      expectPoll('2').flush(update('3', ''));

      TestBed.resetTestingModule();
      sessionStorage.clear();
      setUp();
      assignedAndDone();
      sent().flush('', { status: 500, statusText: 'x' });
      expect(session.problem()).not.toBeNull();
      expect(fights()).toEqual([]);
    });

    it('stay drawn while an animation holds the answer before its first event, and go with it', () => {
      assignedAndDone();
      // The answer opens with the opponent's condition removed (a fade before it goes), then the assignment
      sent().flush(
        update(
          '2',
          '<ge type="RCFP" otherCardIds="30" participantId="bob"/><ge type="AA" cardId="10" otherCardIds="20"/>' +
            decision('CARD_SELECTION', '<parameter name="cardId" value="10"/>'),
        ),
      );
      expect(session.animation()?.animation.kind).toBe('remove');
      expect(fights()).toEqual([['10', ['20']]]);
      vi.advanceTimersByTime(DURATIONS.removeCardFromPlay);
      // (and the action pause between that step and the assignment, the choices still drawn)
      expect(session.model().cards['30']).toBeUndefined();
      expect(fights()).toEqual([['10', ['20']]]);
      vi.advanceTimersByTime(2000);
      expect(session.model().local.assignments).toEqual({});
      expect(session.model().cards['20']?.assignedTo).toBe('10');
      expect(fights()).toEqual([['10', ['20']]]);
    });

    it('are not brought back by a reload, nor kept when the game is read again after a revert', () => {
      assignedAndDone();
      TestBed.resetTestingModule();
      setUp();
      session.open('7');
      backend.expectOne((r) => r.url === GAME).flush(state('5', TABLE + decision()));
      expect(fights()).toEqual([]);

      session.assign('20', '10');
      session.answer('10 20');
      const before = sent();
      session.reopen(null);
      // Until the game read again comes, the page shows what it had
      expect(fights()).toEqual([['10', ['20']]]);
      backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('6', TABLE + decision()));
      expect(fights()).toEqual([]);
      // The answer to the request sent before the revert is dropped
      before.flush(update('7', '<ge type="AA" cardId="10" otherCardIds="20"/>'));
      expect(fights()).toEqual([]);
    });

    it('news asked for before Done and coming before the answer leaves them drawn until the answer comes', () => {
      session.open('7');
      backend.expectOne((r) => r.url === GAME).flush(state('1', TABLE + decision()));
      // A question for news over the waiting decision (a scripted game's step read), still on its way at Done
      session.refresh();
      const news = backend.expectOne((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'));
      session.assign('20', '10');
      session.answer('10 20');
      const answer = sent();
      news.flush(update('2', '<ge type="TP" count="5"/>'));
      expect(session.model().twilight).toBe(5);
      expect(fights()).toEqual([['10', ['20']]]);
      answer.flush(
        update(
          '3',
          '<ge type="AA" cardId="10" otherCardIds="20"/>' +
            decision('CARD_SELECTION', '<parameter name="cardId" value="10"/>'),
        ),
      );
      expect(session.model().local.assignments).toEqual({});
      expect(fights()).toEqual([['10', ['20']]]);
    });

    it("two characters' assignments in one answer: never a moment with either's minion back in its row", () => {
      session.open('7');
      backend
        .expectOne((r) => r.url === GAME)
        .flush(
          state(
            '1',
            TABLE +
              '<ge type="PCIP" cardId="11" blueprintId="1_1" participantId="alice" zone="FREE_CHARACTERS"/>' +
              '<ge type="PCIP" cardId="21" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/>' +
              decision(
                'ASSIGN_MINIONS',
                '<parameter name="freeCharacters" value="10"/><parameter name="freeCharacters" value="11"/>' +
                  '<parameter name="minions" value="20"/><parameter name="minions" value="21"/>',
              ),
          ),
        );
      session.assign('20', '10');
      session.assign('21', '11');
      expect(fights()).toEqual([
        ['10', ['20']],
        ['11', ['21']],
      ]);
      // Every state the model goes through from here on, as the table draws it
      const model = (session as unknown as { state: WritableSignal<GameModel> }).state;
      const update_ = model.update.bind(model);
      const seen: unknown[] = [];
      model.update = (apply) => {
        update_(apply);
        seen.push(fights());
      };
      session.answer('10 20,11 21');
      sent().flush(
        update(
          '2',
          '<ge type="M" message="alice assigns characters to skirmish"/>' +
            '<ge type="AA" cardId="10" otherCardIds="20"/><ge type="AA" cardId="11" otherCardIds="21"/>' +
            decision('CARD_SELECTION', '<parameter name="cardId" value="10"/>'),
        ),
      );
      expect(session.model().local.assignments).toEqual({});
      expect(seen.length).toBeGreaterThan(3);
      for (const shown of seen) {
        expect(shown).toEqual([
          ['10', ['20']],
          ['11', ['21']],
        ]);
      }
    });

    it("a spectator has none: the table is the server's throughout", () => {
      session.open('7');
      backend
        .expectOne((r) => r.url === GAME)
        .flush(
          state(
            '1',
            TABLE.replace('participantId="alice" allParticipantIds', 'participantId="carol" allParticipantIds'),
          ),
        );
      expect(session.model().spectator).toBe(true);
      session.assign('20', '10');
      expect(fights()).toEqual([]);
      expectPoll('1').flush(update('2', '<ge type="AA" cardId="10" otherCardIds="20"/>'));
      expect(fights()).toEqual([['10', ['20']]]);
    });
  });

  it('read again from nothing after a revert: drops the choices and what is on its way, and keeps the chat box', () => {
    session.open('7');
    backend
      .expectOne((r) => r.url === GAME)
      .flush(state('1', '<ge type="M" message="one"/><ge type="M" message="two"/>' + decision()));
    session.assign('20', '10');
    expect(session.model().local.assignments).toEqual({ '20': '10' });
    session.reopen('alice reverted: Played Gimli');
    expect(session.reopened()).toBe(0);
    backend
      .expectOne((r) => r.url === GAME && r.method === 'GET')
      .flush(
        state(
          '5',
          '<ge type="M" message="one"/><ge type="M" message="alice reverted: Played Gimli"/><ge type="TP" count="4"/>' +
            decision(),
        ),
      );
    expect(session.model().messages.map((m) => m.text)).toEqual(['one', 'two', 'alice reverted: Played Gimli']);
    expect(session.model()).toMatchObject({ twilight: 4, local: { assignments: {} } });
    expect(session.reopened()).toBe(1);
    // The new channel is the one answered on
    session.answer('10 20');
    expect(
      sentForm(backend.expectOne((r) => r.method === 'POST' && sentForm(r).has('decisionId')).request).get(
        'channelNumber',
      ),
    ).toBe('5');
  });

  it('after a revert, an answer to a request sent before it is dropped, a refusal of the old channel too', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', '<ge type="TP" count="1"/>'));
    const old = expectPoll('1');
    // The old channel refused just before the notice came: that was the revert
    session.reopen(null);
    const again = backend.expectOne((r) => r.url === GAME && r.method === 'GET');
    old.flush('', { status: 409, statusText: 'Conflict' });
    expect(session.problem()).toBeNull();
    again.flush(state('2', '<ge type="TP" count="3"/>' + decision()));
    expect(session.model().twilight).toBe(3);
  });

  it('a refusal of the old channel that came before the notice is no problem once the game is read again', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    expectPoll('1').flush('', { status: 409, statusText: 'Conflict' });
    expect(session.problem()?.status).toBe(409);
    session.reopen(null);
    expect(session.problem()).toBeNull();
    backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('2', ''));
    // Nothing waits for the player: the page asks for news on the new channel
    expectPoll('2').flush(update('3', decision()));
  });

  it('an animation running when the game is read again ends nothing of the new game', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    expectPoll('1').flush(
      update('2', '<ge type="PCIP" cardId="5" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/>'),
    );
    expect(session.busy()).toBe(true);
    session.reopen(null);
    expect(session.busy()).toBe(false);
    backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('3', decision()));
    vi.advanceTimersByTime(60_000);
    expect(session.animation()).toBeNull();
    expect(session.model().cards['5']).toBeUndefined();
  });

  it('is read again only in a game: not in a replay, nor before a game opened', () => {
    session.reopen(null);
    session.openReplay('x');
    backend.expectOne((r) => r.url === '/gemp-lotr-server/replay/x').flush('<gameReplay></gameReplay>');
    session.reopen(null);
    expect(session.reopened()).toBe(0);
  });

  it('counts the answers that brought events, and says when the game was taken back (GR)', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', '<ge type="TP" count="1"/>'));
    expect(session.moved()).toBe(1);
    expectPoll('1').flush(update('2', ''));
    expect(session.moved()).toBe(1);
    expectPoll('2').flush(
      update('3', '<ge type="GR" participantId="bob" tier="YELLOW" message="bob reverted: x"/>' + decision()),
    );
    expect(session.moved()).toBe(2);
    expect(session.reverted()).toEqual({ message: 'bob reverted: x', tier: 'YELLOW', count: 1 });
  });

  it('asks for news once over a waiting decision (the game ended meanwhile), and starts no asking of its own', () => {
    session.pollOnce();
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', decision()));
    session.pollOnce();
    session.pollOnce();
    // Something else happened, not the end: the decision still waits, and nothing more is asked
    backend
      .expectOne((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'))
      .flush(update('2', '<ge type="M" message="hm"/>'));
    vi.advanceTimersByTime(POLL_DELAY_MS);
    backend.expectNone((r) => r.url === GAME && r.method === 'POST');
    session.pollOnce();
    backend
      .expectOne((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'))
      .flush(update('3', '<ge type="EG"/>'));
    expect(session.model()).toMatchObject({ ended: true, decision: null });
    // With no decision waiting the page asks for news as usual (afterEach)
  });

  it('asks for nothing once when no decision waits: the usual asking is going on', () => {
    session.open('7');
    backend.expectOne((r) => r.url === GAME).flush(state('1', ''));
    const poll = expectPoll('1');
    session.pollOnce();
    backend.expectNone((r) => r.url === GAME && r.method === 'POST' && r !== poll.request);
  });

  it('a replay of a game taken back lays the table out again from nothing, at once, up to its GR', () => {
    session.openReplay('alice$r');
    const P = '<ge type="P" participantId="alice" allParticipantIds="alice,bob" discardPublic="false"/>';
    backend
      .expectOne((r) => r.url === '/gemp-lotr-server/replay/alice$r')
      .flush(
        `<gameReplay>${P}<ge type="M" message="before"/>` +
          '<ge type="PCIP" cardId="1" blueprintId="1_2" participantId="alice" zone="FREE_CHARACTERS"/>' +
          `${P}<ge type="M" message="again"/>` +
          '<ge type="PCIP" cardId="2" blueprintId="1_2" participantId="alice" zone="FREE_CHARACTERS"/>' +
          '<ge type="GR" participantId="alice" tier="GREEN" message="alice undid: x"/><ge type="TP" count="2"/>' +
          '</gameReplay>',
      );
    session.togglePlay();
    vi.advanceTimersByTime(60_000);
    expect(Object.keys(session.model().cards)).toEqual(['2']);
    expect(session.model().messages.map((m) => m.text)).toEqual(['again']);
    expect(session.model().twilight).toBe(2);
    expect(session.reverted()?.message).toBe('alice undid: x');
  });

  describe('the action pause', () => {
    const SEATS = '<ge type="P" participantId="alice" allParticipantIds="alice,bob" discardPublic="false"/>';
    const bobPlays = (id: string) =>
      `<ge type="M" message="bob plays"/><ge type="TP" count="3"/>` +
      `<ge type="PCIP" cardId="${id}" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/><ge type="GS"/>`;
    const phase = (name: string) => `<ge type="M" message="Start of ${name}"/><ge type="GPC" phase="${name}"/>`;
    const settings = () => TestBed.inject(GameSettings);

    afterEach(() => {
      for (const path of ['/', '/gemp-lotr']) document.cookie = `${ACTION_PAUSE_COOKIE}=; path=${path}; max-age=0`;
    });

    /** Opens the game with the seats known, and gets `events` as news. */
    function news(events: string) {
      session.open('7');
      backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS));
      expectPoll('1').flush(update('2', events));
    }

    it("shows an answer's steps one at a time, pausing between them besides the animations, not after the last", () => {
      settings().setActionPause(0.5);
      news(bobPlays('5') + phase('Maneuver') + phase('Archery') + decision());
      // The first step at once, with what goes with it; its card is shown flying in (1.5 s)
      expect(session.model()).toMatchObject({ twilight: 3, phase: null, decision: null });
      expect(session.model().cards['5']).toBeDefined();
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay + 499);
      expect(session.model().phase).toBeNull();
      expect(session.animation()).toBeNull();
      expect(session.busy()).toBe(true);
      vi.advanceTimersByTime(1);
      // Two phases with nothing done between them are one step; the decision comes with the last step
      expect(session.model()).toMatchObject({ phase: 'Archery', decision: { decision: { type: 'ASSIGN_MINIONS' } } });
      expect(session.busy()).toBe(false);
    });

    /** From now on, the delays of the timers the session sets (lifetime.later), read as they are asked for. */
    function timers(): () => number[] {
      const later = vi.spyOn(TestBed.inject(PageLifetime), 'later');
      return () => later.mock.calls.map(([, ms]) => ms);
    }

    /** The player answers the waiting decision; the server's answer brings `events`. */
    function answered(events: string) {
      session.answer('');
      backend
        .expectOne((r) => r.url === GAME && r.method === 'POST' && sentForm(r).has('decisionId'))
        .flush(update('9', events));
    }

    it("shows the player's own answer at once, even where the steps before it were still going on", () => {
      settings().setActionPause(2);
      // A decision, and after it a move of the game: a step the player's answer would otherwise go on from
      news(bobPlays('5') + decision() + phase('Maneuver'));
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay + 2000);
      expect(session.model()).toMatchObject({ phase: 'Maneuver', decision: { decision: { type: 'ASSIGN_MINIONS' } } });
      answered(bobPlays('7') + decision());
      // Its first step at once: the opponent's card (it flies in), the decision with it
      expect(session.model().cards['7']).toBeDefined();
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      expect(session.model().decision).not.toBeNull();
    });

    it("waits the pause after the player's own answer before the other side's next step, in the next answer", () => {
      settings().setActionPause(0.5);
      session.open('7');
      backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS + decision()));
      // The player's answer: what it brings shows at once (the bot answers on its own thread, afterwards)
      answered('<ge type="PCIP" cardId="6" blueprintId="1_7" participantId="alice" zone="FREE_CHARACTERS"/>');
      expect(session.model().cards['6']).toBeDefined();
      // The bot's first action comes with the next question for news, 100 ms later: it waits the rest of the pause
      expectPoll('9').flush(update('10', bobPlays('5')));
      vi.advanceTimersByTime(399);
      expect(session.model().cards['5']).toBeUndefined();
      vi.advanceTimersByTime(1);
      expect(session.model().cards['5']).toBeDefined();
    });

    it('paces a bot whose actions come one per answer: each waits the pause after the last step shown', () => {
      settings().setActionPause(0.5);
      news(bobPlays('5'));
      // Its card shown (1.5 s), the page asks for news 100 ms later: the next card waits 400 ms more
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      expectPoll('2').flush(update('3', bobPlays('6')));
      vi.advanceTimersByTime(399);
      expect(session.model().cards['6']).toBeUndefined();
      vi.advanceTimersByTime(1);
      expect(session.model().cards['6']).toBeDefined();
      // News that comes long after the last step: nothing left to wait, and no timer for it
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      const poll = expectPoll('3');
      vi.advanceTimersByTime(5000);
      const delays = timers();
      poll.flush(update('4', phase('Regroup')));
      expect(session.model().phase).toBe('Regroup');
      expect(delays().filter((ms) => ms !== POLL_DELAY_MS)).toEqual([]);
    });

    it('at 0, an answer is applied as it ever was: held by its animations only, with no timer of its own', () => {
      settings().setActionPause(0);
      session.open('7');
      backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS));
      vi.advanceTimersByTime(POLL_DELAY_MS);
      const delays = timers();
      const shown: unknown[] = [];
      const poll = backend.expectOne((r) => r.url === GAME && r.method === 'POST');
      poll.flush(update('2', bobPlays('5') + phase('Maneuver') + bobPlays('6') + phase('Archery') + decision()));
      shown.push(session.animation());
      expect(session.model().phase).toBeNull();
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      shown.push(session.animation());
      expect(session.model().phase).toBe('Maneuver');
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      // The two cards' flights, nothing else
      expect(delays()).toEqual([DURATIONS.putCardIntoPlay, DURATIONS.putCardIntoPlay]);
      expect(shown.map((current) => (current as { animation: { kind: string } } | null)?.animation.kind)).toEqual([
        'put',
        'put',
      ]);
      expect(session.model()).toMatchObject({ phase: 'Archery', decision: { decision: { type: 'ASSIGN_MINIONS' } } });
      expect(session.busy()).toBe(false);
    });

    it('pauses nowhere while the whole game is applied: as the page opens, and when it is read again', () => {
      settings().setActionPause(2);
      session.open('7');
      backend
        .expectOne((r) => r.url === GAME && r.method === 'GET')
        .flush(state('1', SEATS + bobPlays('5') + phase('Maneuver') + phase('Archery') + decision()));
      expect(session.model()).toMatchObject({ phase: 'Archery', decision: { decision: { type: 'ASSIGN_MINIONS' } } });
      expect(session.busy()).toBe(false);
      session.reopen(null);
      backend
        .expectOne((r) => r.url === GAME && r.method === 'GET')
        .flush(state('3', SEATS + bobPlays('5') + phase('Maneuver') + phase('Regroup') + decision()));
      expect(session.model().phase).toBe('Regroup');
      expect(session.busy()).toBe(false);
    });

    it('a pause running when the game is read again ends nothing of the new game', () => {
      settings().setActionPause(1);
      news(phase('Maneuver') + bobPlays('9'));
      expect(session.model().phase).toBe('Maneuver');
      expect(session.busy()).toBe(true);
      session.reopen(null);
      backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('3', SEATS + decision()));
      vi.advanceTimersByTime(60_000);
      expect(session.model().cards['9']).toBeUndefined();
      expect(session.busy()).toBe(false);
    });

    it('an answer that comes while steps are still being shown goes on with them', () => {
      settings().setActionPause(0.5);
      news(bobPlays('5'));
      // Something else made the page ask meanwhile (a scripted game's step read)
      session.refresh();
      backend
        .expectOne((r) => r.url === GAME && r.method === 'POST' && sentForm(r).get('channelNumber') === '2')
        .flush(update('3', phase('Maneuver')));
      vi.advanceTimersByTime(DURATIONS.putCardIntoPlay);
      expect(session.model().phase).toBeNull();
      vi.advanceTimersByTime(500);
      expect(session.model().phase).toBe('Maneuver');
    });

    it('pauses a replay too, scaled as its animations are: by its Slower and Faster', () => {
      settings().setActionPause(0.5);
      session.openReplay('x');
      backend
        .expectOne((r) => r.url === '/gemp-lotr-server/replay/x')
        .flush(`<gameReplay>${phase('Maneuver')}${bobPlays('9')}</gameReplay>`);
      session.slower();
      session.slower();
      session.togglePlay();
      vi.advanceTimersByTime(0);
      expect(session.model().phase).toBe('Maneuver');
      // Half a second as set, four times as long: 2 s
      vi.advanceTimersByTime(1900);
      expect(session.model().cards['9']).toBeUndefined();
      vi.advanceTimersByTime(200);
      expect(session.model().cards['9']).toBeDefined();
    });

    describe("the table pause after the other side's assignments and skirmish", () => {
      const assigned =
        '<ge type="M" message="bob assigns characters to skirmish"/><ge type="AA" cardId="10" otherCardIds="20"/>';
      const skirmish =
        '<ge type="M" message="Next skirmish"/><ge type="RA" cardId="10"/><ge type="SS" cardId="10" otherCardIds="20"/>' +
        '<ge type="GPC" phase="Skirmish"/>';
      const bobEvent = '<ge type="EP" cardId="30" blueprintId="1_5" participantId="bob"/>';
      const skirmishChoice = decision('CARD_SELECTION', '<parameter name="cardId" value="10"/>');
      const fight = () => ({
        assigned: session.model().cards['20']?.assignedTo ?? null,
        skirmish: session.model().skirmish !== null,
        event: session.animation()?.animation.kind === 'event',
      });

      const CARDS =
        '<ge type="PCIP" cardId="10" blueprintId="1_1" participantId="alice" zone="FREE_CHARACTERS"/>' +
        '<ge type="PCIP" cardId="11" blueprintId="1_1" participantId="alice" zone="FREE_CHARACTERS"/>' +
        '<ge type="PCIP" cardId="20" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/>' +
        '<ge type="PCIP" cardId="21" blueprintId="1_2" participantId="bob" zone="SHADOW_CHARACTERS"/>';

      /** Opens the game with the seats and the cards known, and gets `events` as news. */
      function cardsNews(events: string) {
        session.open('7');
        backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS + CARDS));
        expectPoll('1').flush(update('2', events));
      }

      afterEach(() => {
        for (const path of ['/', '/gemp-lotr']) document.cookie = `${TABLE_PAUSE_COOKIE}=; path=${path}; max-age=0`;
      });

      it('holds a second on the assignments, then a second on the skirmish, even with the action pause at 0', () => {
        settings().setActionPause(0);
        cardsNews(assigned + skirmish + bobEvent);
        expect(fight()).toEqual({ assigned: '10', skirmish: false, event: false });
        vi.advanceTimersByTime(TABLE_PAUSE_MS - 1);
        expect(fight()).toEqual({ assigned: '10', skirmish: false, event: false });
        vi.advanceTimersByTime(1);
        expect(fight()).toEqual({ assigned: null, skirmish: true, event: false });
        vi.advanceTimersByTime(TABLE_PAUSE_MS - 1);
        expect(fight().event).toBe(false);
        vi.advanceTimersByTime(1);
        expect(fight()).toEqual({ assigned: null, skirmish: true, event: true });
      });

      // Ketura's game (2026-12-12): the human Shadow player passes the assignment phase; the bot, the Free Peoples
      // player, assigns, chooses the first skirmish and plays its first skirmish event (AssignmentPhaseEffect,
      // PlayoutSkirmishesGameProcess, SkirmishPhaseAction; the bot answers on its own thread, so its decisions come
      // with the answer to the pass or with later news)
      const botAssigns =
        '<ge type="M" message="Start of ASSIGNMENT phase."/><ge type="GPC" phase="Assignment"/>' +
        '<ge type="M" message="bob assigns characters to skirmish"/>' +
        '<ge type="AA" cardId="10" otherCardIds="20"/><ge type="AA" cardId="11" otherCardIds="21"/>';
      const botSkirmish = skirmish + '<ge type="GS"/>' + bobEvent + '<ge type="M" message="bob plays"/>';
      const assignedTo = () => [session.model().cards['20']?.assignedTo, session.model().cards['21']?.assignedTo];

      /** From the bot's assignments shown: a full second, the skirmish, a full second, the bot's card. */
      function aSecondEach(fromAssignments = 0) {
        expect(assignedTo()).toEqual(['10', '11']);
        expect(fight().skirmish).toBe(false);
        vi.advanceTimersByTime(TABLE_PAUSE_MS - fromAssignments - 1);
        expect(fight().skirmish).toBe(false);
        vi.advanceTimersByTime(1);
        expect(fight()).toEqual({ assigned: null, skirmish: true, event: false });
        expect(assignedTo()).toEqual([null, '11']);
        vi.advanceTimersByTime(TABLE_PAUSE_MS - 1);
        expect(fight().event).toBe(false);
        vi.advanceTimersByTime(1);
        expect(fight().event).toBe(true);
      }

      function passing() {
        settings().setActionPause(0);
        session.open('7');
        backend
          .expectOne((r) => r.url === GAME && r.method === 'GET')
          .flush(state('1', SEATS + CARDS + decision('CARD_ACTION_CHOICE', '')));
        session.answer('');
        return backend.expectOne((r) => r.url === GAME && r.method === 'POST' && sentForm(r).has('decisionId'));
      }

      it("the human Shadow player's pass, the bot's answer in it: its assignments at once, a second, the skirmish, a second, its card", () => {
        passing().flush(update('9', botAssigns + botSkirmish + decision('CARD_ACTION_CHOICE', '')));
        aSecondEach();
        vi.advanceTimersByTime(DURATIONS.playEvent);
        expect(session.model().decision).not.toBeNull();
      });

      it('the same in later news: the second counts from the assignments shown', () => {
        passing().flush(update('9', '<ge type="M" message="alice passes"/>'));
        expectPoll('9').flush(update('10', botAssigns));
        // The skirmish comes with the next question for news, a moment later: it waits what is left of the second
        expectPoll('10').flush(update('11', botSkirmish + decision('CARD_ACTION_CHOICE', '')));
        aSecondEach(POLL_DELAY_MS);
      });

      it('with a longer action pause, that one: the two never add up', () => {
        settings().setActionPause(2);
        cardsNews(assigned + skirmish);
        vi.advanceTimersByTime(1999);
        expect(fight().skirmish).toBe(false);
        vi.advanceTimersByTime(1);
        expect(fight().skirmish).toBe(true);
      });

      it("the player's own Done and own choice of skirmish show at once, and no decision is held back", () => {
        settings().setActionPause(0);
        session.open('7');
        backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS + CARDS + decision()));
        const delays = timers();
        const answer = (value: string, events: string) => {
          session.answer(value);
          backend
            .expectOne((r) => r.url === GAME && r.method === 'POST' && sentForm(r).has('decisionId'))
            .flush(update('9', events));
        };
        answer('10 20', assigned.replace('bob assigns', 'alice assigns') + skirmishChoice);
        expect(session.model()).toMatchObject({ decision: { decision: { type: 'CARD_SELECTION' } } });
        answer('10', skirmish + decision('CARD_ACTION_CHOICE', ''));
        expect(session.model()).toMatchObject({
          phase: 'Skirmish',
          decision: { decision: { type: 'CARD_ACTION_CHOICE' } },
        });
        // The skirmish chosen by the bot, the player's decision right after it: not held either
        answer('', '<ge type="ES"/>' + skirmish.replace(/"10"/g, '"11"') + decision('CARD_ACTION_CHOICE', ''));
        expect(session.model().decision).not.toBeNull();
        expect(delays()).toEqual([]);
      });

      it('switched off (the parity specs and browser checks), the page times as the legacy page: no timer', () => {
        document.cookie = `${TABLE_PAUSE_COOKIE}=false; path=/`;
        TestBed.resetTestingModule();
        setUp();
        settings().setActionPause(0);
        session.open('7');
        backend.expectOne((r) => r.url === GAME && r.method === 'GET').flush(state('1', SEATS + CARDS));
        vi.advanceTimersByTime(POLL_DELAY_MS);
        const delays = timers();
        backend
          .expectOne((r) => r.url === GAME && r.method === 'POST')
          .flush(update('2', assigned + skirmish + decision()));
        expect(fight().skirmish).toBe(true);
        expect(session.model().decision).not.toBeNull();
        expect(delays()).toEqual([]);
      });

      it('scaled in a replay as the action pause is', () => {
        settings().setActionPause(0);
        session.openReplay('x');
        backend
          .expectOne((r) => r.url === '/gemp-lotr-server/replay/x')
          .flush(`<gameReplay>${SEATS}${CARDS}${assigned}${skirmish}</gameReplay>`);
        session.faster();
        session.togglePlay();
        // (the cards fly in first, at twice the speed)
        vi.advanceTimersByTime((4 * DURATIONS.putCardIntoPlay) / 2 + 10);
        expect(session.model().cards['20']?.assignedTo).toBe('10');
        vi.advanceTimersByTime(TABLE_PAUSE_MS / 2 - 60);
        expect(session.model().skirmish).toBeNull();
        vi.advanceTimersByTime(100);
        expect(session.model().skirmish).not.toBeNull();
      });
    });

    it('in a game, pauses as set whatever the animation speed', () => {
      try {
        settings().setAnimationSpeed(-2);
        settings().setActionPause(0.5);
        news(phase('Maneuver') + bobPlays('9'));
        expect(session.speed()).toBe(4);
        vi.advanceTimersByTime(400);
        expect(session.model().cards['9']).toBeUndefined();
        vi.advanceTimersByTime(200);
        expect(session.model().cards['9']).toBeDefined();
      } finally {
        for (const path of ['/', '/gemp-lotr']) document.cookie = `animation-speed=; path=${path}; max-age=0`;
      }
    });
  });

  it("the legacy page's messages for each failure", () => {
    expect(problemFor(0)).toMatchObject({ title: 'Server connection error', actions: ['reload'] });
    expect(problemFor(401)).toMatchObject({ title: 'Authentication error', actions: ['mainPage'] });
    expect(problemFor(403)).toMatchObject({ title: 'Game access forbidden', actions: ['hall'] });
    expect(problemFor(500)).toMatchObject({ title: null, actions: [] });
    expect(problemFor(500).lines[0]).toContain('(500)');
  });
});

describe('GameApi', () => {
  it('reads a replay, and fails on anything else', async () => {
    TestBed.configureTestingModule({
      providers: [provideGempHttp(), provideHttpClientTesting(), { provide: PAGE_QUERY_STRING, useValue: '' }, GameApi],
    });
    const api = TestBed.inject(GameApi);
    const backend = TestBed.inject(HttpTestingController);
    const events: unknown[] = [];
    api.replay('alice$abc').subscribe((e) => events.push(e));
    backend
      .expectOne((r) => r.url === '/gemp-lotr-server/replay/alice$abc')
      .flush('<gameReplay><ge type="ES"/></gameReplay>');
    expect(events).toEqual([[{ type: 'ES' }]]);
    let failed: unknown;
    api.replay('x').subscribe({ error: (e: unknown) => (failed = e) });
    backend.expectOne((r) => r.url === '/gemp-lotr-server/replay/x').flush('<update/>');
    api.open('7').subscribe({ error: (e: unknown) => (failed = failed ?? e) });
    backend.expectOne((r) => r.url === GAME).flush('<error/>');
    expect(failed).toBeDefined();
    backend.verify();
  });
});
