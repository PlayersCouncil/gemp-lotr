import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FakeNotifier, provideFakeNotifier, settle } from '../../../testing/fake-notifier';
import { containing } from '../../../testing/matchers';
import { sentDecision, sentForm } from '../../../testing/sent-form';
import { provideGempHttp } from '../../api/gemp-interceptors';
import { CardInfoService } from '../../cards/card-info.service';
import { CardView } from '../../cards/card-view';
import { HallTab } from '../../platform/hall-tab.service';
import { PageCues } from '../../platform/page-cues';
import { PAGE_QUERY_STRING } from '../../platform/page-location';
import { GameDecisions } from '../decision/game-decisions.service';
import { provideGameState } from '../game-state';
import { readingTime } from '../session/event-pacing';
import { ScenarioSettings } from './scenario-events';
import { GameLog } from '../session/game-log';
import { GameSession, POLL_DELAY_MS } from '../session/game-session.service';
import { GameSettings } from '../settings/game-settings';
import {
  ACKNOWLEDGE_RETRY_MS,
  HINT_MS,
  ScenarioAuthorHooks,
  ScenarioGuide,
  CHANGE_QUESTION,
  PARKED_FOLDED_KEY,
  PARKED_HEADER,
  STOCK_NOT_NOW,
  SUBMIT_LINE,
  STOCK_OFF_SCRIPT,
} from './scenario-guide.service';

const GAME = '/gemp-lotr-server/game/7';
const ACK = `${GAME}/scenarioAck`;
const START = '/gemp-lotr-server/scenarios/start';

/** The first tutorial's info, as the server sends it. */
const INFO = {
  type: 'info',
  id: 'basics-01',
  version: 1,
  kind: 'tutorial',
  title: 'The Basics: Companions and Skirmishes',
  coverage: 'strict',
  human: 'asdf',
  humanSeat: 'freeps',
  opponent: '~Scenario',
  opponentName: 'Basic Shadow',
  autoAccept: true,
  autoDismissDeckReveal: true,
  animationSpeed: null,
  bubbleGap: null,
  resumedAt: null,
  campaign: {
    id: 'basics',
    title: 'Learn to Play',
    position: 1,
    count: 2,
    next: { id: 'basics-02-items-damage', title: 'The Basics: Items and Damage' },
  },
  author: false,
  draftTest: false,
};

const message = (header: string, extra: Record<string, unknown> = {}) => ({
  header,
  html: `<p>${header}</p>`,
  anchor: null,
  anchors: [],
  gap: null,
  highlight: [],
  highlightStyle: 'gold',
  avoid: [],
  side: 'auto',
  advance: 'next',
  advanceCard: null,
  choices: [],
  on: null,
  zoom: null,
  ...extra,
});

const step = (extra: Record<string, unknown> = {}) => ({
  type: 'step',
  step: 1,
  sub: 0,
  name: null,
  seat: 'human',
  acknowledge: false,
  pause: false,
  checkpoint: false,
  messages: [],
  parts: {},
  allow: null,
  cards: { frodo: 7, sam: 8, orc: 20, troll: 21 },
  ...extra,
});
const allow = (answers: string[], extra: Record<string, unknown> = {}) => ({
  answers,
  pass: false,
  otherwise: null,
  hints: {},
  ...extra,
});

const xmlJson = (value: unknown) =>
  JSON.stringify(value).replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
/** A scenario event as the server sends it. */
const S = (event: unknown) => `<ge type="S" scenario="${xmlJson(event)}"/>`;

const param = (name: string, ...values: string[]) =>
  values.map((value) => `<parameter name="${name}" value="${value}"/>`).join('');
const D = (type: string, params: string) =>
  `<ge type="D" id="3" decisionType="${type}" participantId="asdf" text="Do it">${params}</ge>`;
const TABLE =
  '<ge type="P" participantId="asdf" allParticipantIds="asdf,~Scenario" discardPublic="false"/>' +
  '<ge type="PCIP" cardId="7" blueprintId="1_290" participantId="asdf" zone="FREE_CHARACTERS"/>' +
  '<ge type="PCIP" cardId="8" blueprintId="1_311" participantId="asdf" zone="FREE_CHARACTERS"/>' +
  '<ge type="PCIP" cardId="20" blueprintId="1_191" participantId="~Scenario" zone="SHADOW_CHARACTERS"/>' +
  '<ge type="PCIP" cardId="21" blueprintId="1_165" participantId="~Scenario" zone="SHADOW_CHARACTERS"/>';
/** Frodo (7) and Sam (8) each have an action; Sam's card is offered from off the table. */
const CARD_ACTIONS = D(
  'CARD_ACTION_CHOICE',
  param('cardId', '7', '8') +
    param('blueprintId', 'inPlay', '1_311') +
    param('actionId', '12', '13') +
    param('actionText', 'Use', 'Play'),
);
const CARD_SELECTION = D('CARD_SELECTION', param('cardId', '7', '8') + param('min', '1') + param('max', '2'));
const ASSIGNMENT = D('ASSIGN_MINIONS', param('freeCharacters', '7', '8') + param('minions', '20', '21'));

const at = { x: 1, y: 2 };

describe('ScenarioGuide', () => {
  let guide: ScenarioGuide;
  let session: GameSession;
  let decisions: GameDecisions;
  let settings: GameSettings;
  let backend: HttpTestingController;
  let notifier: FakeNotifier;
  let cardInfo: CardInfoService;
  let log: GameLog;
  let cues: { go: ReturnType<typeof vi.fn> };
  let hall: { go: ReturnType<typeof vi.fn>; openHere: ReturnType<typeof vi.fn>; elsewhere: ReturnType<typeof signal> };
  let now = 1000;

  function setUp(query = '') {
    cues = { go: vi.fn() };
    hall = { go: vi.fn(), openHere: vi.fn(), elsewhere: signal<string | null>(null) };
    TestBed.configureTestingModule({
      providers: [
        provideGempHttp(),
        provideHttpClientTesting(),
        provideFakeNotifier(),
        { provide: PAGE_QUERY_STRING, useValue: query },
        provideGameState(),
        CardInfoService,
        { provide: PageCues, useValue: cues },
        { provide: HallTab, useValue: hall },
      ],
    });
    guide = TestBed.inject(ScenarioGuide);
    session = TestBed.inject(GameSession);
    decisions = TestBed.inject(GameDecisions);
    settings = TestBed.inject(GameSettings);
    backend = TestBed.inject(HttpTestingController);
    notifier = TestBed.inject(FakeNotifier);
    cardInfo = TestBed.inject(CardInfoService);
    log = TestBed.inject(GameLog);
  }

  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.clear();
    now = 1000;
    setUp();
  });

  afterEach(() => {
    backend.match(() => true);
    vi.useRealTimers();
  });

  /** Opens game 7 with these events (the players and four cards first). */
  function open(events: string) {
    session.open('7');
    backend
      .expectOne((r) => r.url === GAME && r.method === 'GET')
      .flush(`<gameState cn="1">${TABLE}${events}</gameState>`);
    TestBed.tick();
  }

  /** The answer sent to the decision, or null if none. */
  function answer(): string | null {
    return sentDecision(backend, GAME);
  }

  /** The "I have read it" sent, or null. */
  const acknowledged = () => {
    const sent = backend.match((r) => r.url === ACK);
    expect(sent.length).toBeLessThanOrEqual(1);
    return sent[0] ?? null;
  };

  /** The poll that asks for news, answered with these events. */
  function news(events: string) {
    backend
      .expectOne((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'))
      .flush(`<update cn="2">${events}</update>`);
    TestBed.tick();
  }

  const click = (cardId: string) => {
    now += 1000;
    decisions.cardClicked(cardId, at, now);
    TestBed.tick();
  };
  const header = () => guide.message()?.header ?? null;

  it('stays out of an ordinary game: nothing up, every gesture allowed, the settings the player chose', () => {
    settings.setAutoAccept(false);
    open(CARD_ACTIONS);
    expect(guide.info()).toBeNull();
    expect(guide.playing()).toBe(false);
    expect(guide.phase()).toBe('idle');
    expect(guide.message()).toBeNull();
    expect(guide.nextLabel()).toBeNull();
    expect(guide.cardMarks()).toEqual({});
    expect(guide.nextClicks()).toEqual({ cardIds: [], button: null, options: [], numbers: [] });
    expect(guide.allows({ kind: 'card', cardId: '8' })).toBe(true);
    expect(settings.fixed()).toEqual({});
    expect(settings.autoAccept()).toBe(false);
  });

  it("fixes the scenario's settings while it is played, over the player's own", () => {
    settings.setAutoAccept(false);
    open(S(INFO) + CARD_ACTIONS);
    expect(guide.info()?.title).toBe('The Basics: Companions and Skirmishes');
    expect(guide.playing()).toBe(true);
    expect(settings.fixed()).toEqual({ autoAccept: true, autoDismissDeckReveal: true, animationSpeed: null });
    expect(settings.autoAccept()).toBe(true);
    expect(settings.autoDismissDeckReveal()).toBe(true);
    // Any click goes through while nothing of the script is up
    expect(guide.phase()).toBe('idle');
    click('extra8');
    expect(answer()).toBe('13');
  });

  it('holds the decision while the opening messages are read, then takes only what the step allows', () => {
    open(
      S(INFO) +
        S(
          step({
            messages: [message('Welcome'), message('Frodo')],
            allow: allow(['12'], { hints: { sam: '<p>Not Sam.</p>' } }),
          }),
        ) +
        CARD_ACTIONS,
    );
    expect(guide.phase()).toBe('reading');
    expect(header()).toBe('Welcome');
    // (what the page answers by itself is not held to the script, and nobody is nudged for it)
    expect(guide.allowsUnasked()).toBe(true);
    expect(guide.nudges()).toBe(0);
    expect(guide.count()).toEqual({ at: 1, of: 2 });
    expect(guide.nextLabel()).toBe('Next');
    // The cards stand as the step will take them, though nothing may be clicked yet
    expect(guide.cardMarks()).toEqual({ '7': 'live', extra8: 'notnow' });
    expect(guide.nextClicks().cardIds).toEqual([]);
    click('7');
    expect(answer()).toBeNull();
    expect(guide.nudges()).toBe(1);

    guide.next();
    expect(header()).toBe('Frodo');
    expect(guide.count()).toEqual({ at: 2, of: 2 });
    guide.next();
    expect(guide.phase()).toBe('answering');
    expect(guide.message()).toBeNull();
    expect(guide.count()).toBeNull();
    // (nothing more to read)
    guide.next();
    expect(guide.phase()).toBe('answering');
    expect(guide.nextClicks()).toEqual({ cardIds: ['7'], button: null, options: [], numbers: [] });

    // A card the step doesn't take: its own hint, at the card clicked, for a while
    click('extra8');
    expect(answer()).toBeNull();
    expect(guide.hint()).toEqual({ html: '<p>Not Sam.</p>', cardId: 'extra8', button: null, option: null });
    vi.advanceTimersByTime(HINT_MS);
    expect(guide.hint()).toBeNull();

    click('7');
    expect(answer()).toBe('12');
    // Answered: the step has had its say
    expect(guide.step()).toBeNull();
    expect(guide.phase()).toBe('idle');
  });

  it('lets the decision be answered under an opening message that goes when it is answered', () => {
    open(
      S(INFO) +
        S(step({ messages: [message('Play Frodo', { advance: 'decision' })], allow: allow(['12']) })) +
        CARD_ACTIONS,
    );
    expect(guide.phase()).toBe('answering');
    expect(header()).toBe('Play Frodo');
    expect(guide.nextLabel()).toBeNull();
    expect(guide.count()).toBeNull();
    click('7');
    expect(answer()).toBe('12');
    expect(guide.message()).toBeNull();
  });

  it('says of any other click what the step says, or the stock line; the latest hint stays its full time', async () => {
    open(S(INFO) + S(step({ allow: allow(['12'], { otherwise: '<p>Frodo first.</p>' }) })) + CARD_ACTIONS);
    click('extra8');
    expect(guide.hint()?.html).toBe('<p>Frodo first.</p>');
    await decisions.press('Pass');
    expect(guide.hint()).toEqual({ html: '<p>Frodo first.</p>', cardId: null, button: 'Pass', option: null });
    vi.advanceTimersByTime(HINT_MS - 1000);
    click('extra8');
    vi.advanceTimersByTime(1000);
    // The first hint's time is up, the second's isn't
    expect(guide.hint()?.cardId).toBe('extra8');
    guide.dismissHint();
    expect(guide.hint()).toBeNull();
    expect(answer()).toBeNull();
  });

  it('says the stock line of a choice the step does not take, and takes the one it does', () => {
    open(S(INFO) + S(step({ allow: allow(['1']) })) + D('MULTIPLE_CHOICE', param('results', 'Yes', 'No')));
    expect(guide.nextClicks()).toEqual({ cardIds: [], button: null, options: [1], numbers: [] });
    decisions.answerChoice(0);
    expect(guide.hint()).toEqual({ html: STOCK_NOT_NOW, cardId: null, button: null, option: 0 });
    expect(answer()).toBeNull();
    decisions.answerChoice(1);
    expect(answer()).toBe('1');
  });

  it('takes only the allowed number', () => {
    open(S(INFO) + S(step({ allow: allow(['3']) })) + D('INTEGER', param('min', '0') + param('max', '5')));
    expect(guide.nextClicks()).toEqual({ cardIds: [], button: null, options: [], numbers: [3] });
    decisions.answerNumber('2');
    expect(answer()).toBeNull();
    // (said beside the OK it was given with)
    expect(guide.hint()).toMatchObject({ html: STOCK_NOT_NOW, button: 'OK', cardId: null });
    decisions.answerNumber('3');
    expect(answer()).toBe('3');
  });

  it('points at Pass when passing is all the step takes, and passes', async () => {
    open(S(INFO) + S(step({ allow: allow([], { pass: true }) })) + CARD_ACTIONS);
    expect(guide.nextClicks()).toEqual({ cardIds: [], button: 'Pass', options: [], numbers: [] });
    expect(guide.cardMarks()).toEqual({ '7': 'notnow', extra8: 'notnow' });
    await decisions.press('Pass');
    expect(answer()).toBe('');
  });

  it("holds no decision of a flipped page to the person's step: it is the other seat's decision (flip table)", () => {
    open(S({ ...INFO, seat: 'shadow', canFlip: true }) + S(step({ allow: allow(['3']) })) + CARD_ACTIONS);
    expect(guide.plan()).toBeNull();
    expect(guide.cardMarks()).toEqual({});
    click('extra8');
    expect(answer()).toBe('13');
  });

  it('takes anything for a step that allows anything', () => {
    open(S(INFO) + S(step({ messages: [message('Anything', { advance: 'decision' })] })) + CARD_ACTIONS);
    expect(guide.plan()).toBeNull();
    expect(guide.cardMarks()).toEqual({});
    expect(guide.nextClicks().cardIds).toEqual([]);
    click('extra8');
    expect(answer()).toBe('13');
  });

  it('puts up the message of a moment: a card picked, the choice ready; read, or taken back, it goes', async () => {
    open(
      S({ ...INFO, autoAccept: false }) +
        S(
          step({
            messages: [
              message('Pick both', { advance: 'decision' }),
              message('Frodo picked', { on: { moment: 'picked', card: 'frodo' } }),
              message('Ready', { on: { moment: 'ready', card: null } }),
            ],
            allow: allow(['7,8']),
          }),
        ) +
        CARD_SELECTION,
    );
    expect(header()).toBe('Pick both');
    expect(guide.count()).toBeNull();
    // Done isn't taken until both are chosen
    await decisions.press('Done');
    expect(guide.hint()?.button).toBe('Done');
    click('7');
    expect(header()).toBe('Frodo picked');
    expect(guide.nextLabel()).toBe('Next');
    guide.next();
    expect(header()).toBe('Pick both');
    click('8');
    expect(header()).toBe('Ready');
    expect(guide.nextClicks()).toEqual({ cardIds: [], button: 'Done', options: [], numbers: [] });
    // Taken back: the moment's message goes with it
    await decisions.press('Reset choice');
    TestBed.tick();
    expect(header()).toBe('Pick both');
    expect(session.model().local.selectedCardIds).toEqual([]);
    click('8');
    expect(header()).toBe('Pick both');
    // Picked and ready at once: the later moment has the bubble
    click('7');
    expect(header()).toBe('Ready');
    await decisions.press('Done');
    expect(answer()).toBe('8,7');
  });

  it('puts up the message of a minion picked up and of a character given every minion it is to have', async () => {
    open(
      S(INFO) +
        S(
          step({
            messages: [
              message('Assign', { advance: 'decision' }),
              message('The orc', { on: { moment: 'picked', card: 'orc' } }),
              message('Frodo has his', { on: { moment: 'assigned', card: 'frodo' } }),
            ],
            allow: allow(['7 20,8 21']),
          }),
        ) +
        ASSIGNMENT,
    );
    expect(guide.nextClicks().cardIds).toEqual(['20']);
    click('21');
    expect(guide.hint()?.html).toBe(STOCK_NOT_NOW);
    click('20');
    expect(header()).toBe('The orc');
    expect(guide.nextClicks().cardIds).toEqual(['7']);
    click('7');
    expect(header()).toBe('Frodo has his');
    click('21');
    click('8');
    // Nothing to say of the troll or of Sam: Frodo's message stays until read
    expect(header()).toBe('Frodo has his');
    expect(guide.nextClicks().button).toBe('Done');
    await decisions.press('Done');
    await settle();
    expect(notifier.dialogs).toEqual([]);
    expect(answer()).toBe('7 20,8 21');
  });

  it("reads the opponent's step and tells the server, once, that it has been read", () => {
    open(S(INFO) + S(step({ seat: 'opponent', messages: [message('Shadow'), message('Orcs')] })));
    expect(guide.phase()).toBe('waiting');
    expect(guide.nextLabel()).toBe('Next');
    expect(guide.allows({ kind: 'escape' })).toBe(false);
    expect(guide.nudges()).toBe(1);
    guide.next();
    expect(header()).toBe('Orcs');
    expect(guide.nextLabel()).toBe('Continue');
    guide.next();
    guide.next();
    const read = acknowledged();
    expect(sentForm(read!.request).get('step')).toBe('1');
    expect(sentForm(read!.request).get('choice')).toBe('');
    read?.flush('');
    TestBed.tick();
    expect(guide.step()).toBeNull();
    expect(guide.phase()).toBe('idle');
    // (the page was asking for news already: no second question)
    vi.advanceTimersByTime(POLL_DELAY_MS);
    expect(backend.match((r) => r.url === GAME && r.method === 'POST')).toHaveLength(1);
  });

  it('tells the server which button a step ended in', () => {
    open(
      S(INFO) +
        S(
          step({
            seat: 'opponent',
            messages: [message('Ready?', { choices: [{ name: 'yes', label: 'Yes' }, { name: 'no' }] })],
          }),
        ),
    );
    expect(guide.message()?.choices).toEqual([
      { name: 'yes', label: 'Yes' },
      { name: 'no', label: 'no' },
    ]);
    expect(guide.nextLabel()).toBeNull();
    guide.choose('yes');
    expect(sentForm(acknowledged()!.request).get('choice')).toBe('yes');
  });

  it('offers to try again when telling the server failed, and stops offering once it worked', () => {
    open(S(INFO) + S(step({ seat: 'opponent', messages: [message('Shadow')] })));
    guide.next();
    acknowledged()?.flush('', { status: 500, statusText: 'x' });
    TestBed.tick();
    expect(guide.acknowledgeFailed()).toBe(true);
    expect(guide.nextLabel()).toBe('Try again');
    expect(guide.nudges()).toBe(1);
    expect(header()).toBe('Shadow');
    guide.next();
    acknowledged()?.flush('');
    TestBed.tick();
    expect(guide.acknowledgeFailed()).toBe(false);
    expect(guide.step()).toBeNull();
  });

  it('tells the server at once of a step with nothing to read, and again a moment later if that failed', () => {
    open(S(INFO) + S(step({ seat: 'opponent' })));
    acknowledged()?.flush('', { status: 503, statusText: 'x' });
    TestBed.tick();
    // Nothing on the screen to press again
    expect(guide.acknowledgeFailed()).toBe(false);
    expect(guide.message()).toBeNull();
    vi.advanceTimersByTime(ACKNOWLEDGE_RETRY_MS - 1);
    expect(acknowledged()).toBeNull();
    vi.advanceTimersByTime(1);
    acknowledged()?.flush('');
    TestBed.tick();
    expect(guide.step()).toBeNull();
  });

  it('forgets telling the server about a step another has replaced', () => {
    open(S(INFO) + S(step({ seat: 'opponent' })));
    const first = acknowledged();
    vi.advanceTimersByTime(POLL_DELAY_MS);
    news(S(step({ step: 2, messages: [message('Yours')], allow: allow(['12']) })) + CARD_ACTIONS);
    first?.flush('', { status: 500, statusText: 'x' });
    TestBed.tick();
    vi.advanceTimersByTime(ACKNOWLEDGE_RETRY_MS);
    expect(acknowledged()).toBeNull();
    expect(guide.acknowledgeFailed()).toBe(false);
    expect(guide.step()?.step).toBe(2);
  });

  it('keeps a step that has been replaced while the server was told the last one had been read', () => {
    open(S(INFO) + S(step({ seat: 'opponent' })));
    const first = acknowledged();
    vi.advanceTimersByTime(POLL_DELAY_MS);
    news(S(step({ step: 2, messages: [message('Yours')], allow: allow(['12']) })) + CARD_ACTIONS);
    first?.flush('');
    TestBed.tick();
    expect(guide.step()?.step).toBe(2);
  });

  it("reads a step put before the player's own decision, then asks once for the news that follows", () => {
    open(S(INFO) + S(step({ pause: true, messages: [message('Before you play')] })) + CARD_ACTIONS);
    expect(guide.phase()).toBe('waiting');
    expect(guide.nextLabel()).toBe('Continue');
    click('7');
    expect(answer()).toBeNull();
    expect(guide.nudges()).toBe(1);
    guide.next();
    acknowledged()?.flush('');
    TestBed.tick();
    expect(guide.step()).toBeNull();
    // No news was being asked for over the waiting decision: asked for once
    news('');
    vi.advanceTimersByTime(POLL_DELAY_MS * 10);
    expect(backend.match((r) => r.url === GAME && r.method === 'POST')).toEqual([]);
    click('7');
    expect(answer()).toBe('12');
  });

  it('says once that the game has left its script, in its own words or the stock ones', () => {
    open(S(INFO) + S({ type: 'offscript', message: null }) + CARD_ACTIONS);
    expect(guide.phase()).toBe('notice');
    expect(guide.message()?.html).toBe(STOCK_OFF_SCRIPT);
    expect(guide.nextLabel()).toBe('OK');
    // An ordinary game from here on
    expect(guide.allows({ kind: 'card', cardId: '7' })).toBe(true);
    guide.next();
    expect(guide.phase()).toBe('idle');
    expect(guide.message()).toBeNull();

    TestBed.resetTestingModule();
    sessionStorage.clear();
    setUp();
    open(S(INFO) + S({ type: 'offscript', message: '<p>Off you go.</p>' }) + CARD_ACTIONS);
    expect(guide.message()?.html).toBe('<p>Off you go.</p>');
  });

  it('takes nothing once the scenario has ended', () => {
    open(
      S(INFO) + CARD_ACTIONS + S({ type: 'end', result: 'complete', messages: [], message: null, checkpoint: null }),
    );
    expect(guide.phase()).toBe('ended');
    expect(guide.end()?.result).toBe('complete');
    expect(guide.message()).toBeNull();
    click('7');
    expect(answer()).toBeNull();
    expect(guide.nudges()).toBe(1);
  });

  it("puts each message into the game log under the opponent's shown name, once however often it is shown", () => {
    open(
      S(INFO) +
        S(step({ seat: 'opponent', messages: [message('One'), message('Two'), message('Blank', { html: '' })] })),
    );
    guide.next();
    TestBed.tick();
    guide.next();
    TestBed.tick();
    const said = () =>
      log
        .entries()
        .flatMap((entry) =>
          entry.kind === 'chat' && entry.said ? [`${entry.said} ${entry.message.from}: ${entry.message.html}`] : [],
        );
    expect(said()).toEqual(['scenario 1.0:0 Basic Shadow: <p>One</p>', 'scenario 1.0:1 Basic Shadow: <p>Two</p>']);
    // The same step put up again (its author rewrote it): from its first message, the same lines
    vi.advanceTimersByTime(POLL_DELAY_MS);
    news(S(step({ seat: 'opponent', messages: [message('One', { html: '<p>One, again</p>' })] })));
    expect(header()).toBe('One');
    expect(said()).toEqual([
      'scenario 1.0:0 Basic Shadow: <p>One, again</p>',
      'scenario 1.0:1 Basic Shadow: <p>Two</p>',
    ]);
  });

  it('logs each message by its place in the file, which a message left out by its condition does not change', () => {
    open(
      S(INFO) + S(step({ seat: 'opponent', messages: [message('One', { index: 0 }), message('Three', { index: 2 })] })),
    );
    // (counted as said: two, not the file's three)
    expect(guide.count()).toEqual({ at: 1, of: 2 });
    guide.next();
    TestBed.tick();
    expect(guide.count()).toEqual({ at: 2, of: 2 });
    const said = log.entries().flatMap((entry) => (entry.kind === 'chat' && entry.said ? [entry.said] : []));
    expect(said).toEqual(['scenario 1.0:0', 'scenario 1.0:2']);
  });

  it('logs the notice too, and a step before the scenario said who it is under a stock name', () => {
    open(S(step({ messages: [message('Early')] })));
    expect(guide.playing()).toBe(false);
    expect(log.entries().at(-1)).toMatchObject({ kind: 'chat', said: 'scenario 1.0:0', message: { from: 'Scenario' } });
    vi.advanceTimersByTime(POLL_DELAY_MS);
    news(S({ type: 'offscript', message: null }));
    expect(log.entries().at(-1)).toMatchObject({ said: 'scenario notice', message: { html: STOCK_OFF_SCRIPT } });
  });

  describe('card information', () => {
    const shown = (cardId: string | null) => ({ ref: cardId === null ? null : { cardId } }) as unknown as CardView;

    it('goes on when the card the message names has its information opened, and when it is closed again', () => {
      open(
        S(INFO) +
          S(
            step({
              messages: [
                message('Look at Frodo', { advance: 'inspect', advanceCard: 'frodo' }),
                message('Close it', { advance: 'close' }),
                message('Look at anything', { advance: 'inspect' }),
                message('Done'),
              ],
            }),
          ) +
          CARD_ACTIONS,
      );
      expect(guide.nextLabel()).toBeNull();
      cardInfo.show(shown('8'));
      TestBed.tick();
      expect(header()).toBe('Look at Frodo');
      cardInfo.close();
      TestBed.tick();
      // Frodo, drawn under a stand-in id
      cardInfo.show(shown('extra7'));
      TestBed.tick();
      expect(header()).toBe('Close it');
      cardInfo.close();
      TestBed.tick();
      expect(header()).toBe('Look at anything');
      cardInfo.show(shown(null));
      TestBed.tick();
      expect(header()).toBe('Done');
      // Nothing waits for it now
      cardInfo.close();
      TestBed.tick();
      expect(header()).toBe('Done');
    });

    it('does not go on for a card without an id; one that waits for it and failed to be told offers to try again', () => {
      open(
        S(INFO) +
          S(
            step({
              seat: 'opponent',
              messages: [message('Look at Frodo', { advance: 'inspect', advanceCard: 'frodo' })],
            }),
          ),
      );
      cardInfo.show(shown(null));
      TestBed.tick();
      expect(acknowledged()).toBeNull();
      cardInfo.close();
      TestBed.tick();
      cardInfo.show(shown('7'));
      TestBed.tick();
      acknowledged()?.flush('', { status: 500, statusText: 'x' });
      TestBed.tick();
      expect(guide.acknowledgeFailed()).toBe(true);
      // Opening the card again isn't trying again; the button is
      cardInfo.close();
      TestBed.tick();
      cardInfo.show(shown('7'));
      TestBed.tick();
      expect(acknowledged()).toBeNull();
      expect(guide.nextLabel()).toBe('Try again');
      guide.next();
      acknowledged()?.flush('');
      TestBed.tick();
      expect(guide.step()).toBeNull();
    });
  });

  describe("the scenario's opening (its briefing)", () => {
    const briefing = (shows: boolean, extra: Record<string, unknown> = {}) => ({
      type: 'briefing',
      shows,
      messages: [message('Title'), message('Objective')],
      cards: { sam: 8 },
      parts: {},
      ...extra,
    });

    it('is read first by itself, over the first step, which is answered only once both are read', () => {
      open(
        S(INFO) +
          S(briefing(true)) +
          S(step({ messages: [message('Welcome', { advance: 'decision' })], allow: allow(['12']) })) +
          CARD_ACTIONS,
      );
      expect(guide.briefingUp()).toBe(true);
      expect(guide.phase()).toBe('reading');
      expect(header()).toBe('Title');
      expect(guide.count()).toEqual({ at: 1, of: 2 });
      expect(guide.nextLabel()).toBe('Next');
      expect(guide.cards()).toEqual({ sam: '8' });
      expect(guide.allows({ kind: 'card', cardId: '7' })).toBe(false);
      expect(guide.nudges()).toBe(1);
      guide.next();
      expect(header()).toBe('Objective');
      expect(guide.nextLabel()).toBe('Continue');
      guide.next();
      expect(guide.briefingUp()).toBe(false);
      // (the step's own messages, from its first)
      expect(header()).toBe('Welcome');
      expect(guide.cards()).toEqual({ frodo: '7', sam: '8', orc: '20', troll: '21' });
      expect(guide.phase()).toBe('answering');
    });

    it('is not shown by itself where the server says it is not, nor again when it is sent again', () => {
      open(S(INFO) + S(briefing(false)) + CARD_ACTIONS);
      expect(guide.briefing()?.messages.length).toBe(2);
      expect(guide.briefingUp()).toBe(false);
      expect(guide.phase()).toBe('idle');

      TestBed.resetTestingModule();
      setUp();
      open(S(INFO) + S(briefing(true)));
      guide.next();
      guide.next();
      expect(guide.briefingUp()).toBe(false);
      vi.advanceTimersByTime(POLL_DELAY_MS);
      news(S(briefing(true)));
      expect(guide.briefingUp()).toBe(false);
    });

    it('is read again from the menu, and a slot is held off while it is up', () => {
      open(S(INFO) + S(briefing(false)) + CARD_ACTIONS);
      expect(guide.tableFree()).toBe(true);
      guide.openBriefing();
      expect(header()).toBe('Title');
      expect(guide.tableFree()).toBe(false);
      expect(guide.nudges()).toBe(1);
      guide.next();
      guide.next();
      expect(guide.message()).toBeNull();
      expect(guide.tableFree()).toBe(true);
    });

    it('has nothing to read where the scenario has no opening, and is gone under the ending', () => {
      open(S(INFO) + S(briefing(true, { messages: [] })) + CARD_ACTIONS);
      expect(guide.briefing()).toBeNull();
      expect(guide.briefingUp()).toBe(false);
      guide.openBriefing();
      expect(guide.message()).toBeNull();

      TestBed.resetTestingModule();
      setUp();
      open(S(INFO) + S(briefing(true)) + S({ type: 'end', result: 'complete', messages: [] }));
      expect(guide.briefingUp()).toBe(false);
    });

    it("puts one of its messages up for its author to look at (step 0), and goes back to the step's after it", () => {
      open(
        S(INFO) + S(briefing(false)) + S(step({ messages: [message('Welcome')], allow: allow(['12']) })) + CARD_ACTIONS,
      );
      expect(guide.preview(0, 0, 1)).toBe(true);
      expect(header()).toBe('Objective');
      expect(guide.nextLabel()).toBe('Continue');
      expect(guide.tryPlace(1, { side: 'left' })).toBe(true);
      expect(guide.message()?.side).toBe('left');
      guide.next();
      expect(header()).toBe('Welcome');
      expect(guide.preview(0, 0, 5)).toBe(false);
    });

    it('is not shown by itself in a replay', () => {
      TestBed.resetTestingModule();
      setUp('?replayId=abc');
      expect(guide.briefingUp()).toBe(false);
    });
  });

  describe("a puzzle's parked objective", () => {
    const PUZZLE = { ...INFO, id: 'decipher-06', kind: 'puzzle', campaign: null, level: 'puzzle', mode: 'edit' };
    const PLAYING = { ...PUZZLE, mode: 'play' };
    const opening = (shows: boolean, messages: unknown[] = [message('Title'), message('Objective')]) => ({
      type: 'briefing',
      shows,
      messages,
      cards: {},
      parts: {},
    });

    it('is the last message, with the Submit line while choosing, once the opening is read; the briefing ends with it', () => {
      open(S(PUZZLE) + S(opening(true)));
      expect(guide.parked()).toBeNull();
      expect(guide.briefingFoot()).toBeNull();
      guide.next();
      expect(guide.briefingFoot()).toBe(SUBMIT_LINE);
      guide.next();
      expect(guide.message()).toBeNull();
      expect(guide.parked()).toEqual({ header: 'Objective', html: '<p>Objective</p>', submit: SUBMIT_LINE });
      // (Briefing reads it all again from the first, the parked one giving way meanwhile)
      guide.openBriefing();
      expect(header()).toBe('Title');
      expect(guide.parked()).toBeNull();
      guide.next();
      guide.next();
      expect(guide.parked()?.header).toBe('Objective');
    });

    it('stays in the game built with the picks, without the Submit line, and gives way to a step and to the end', () => {
      open(S(PLAYING) + S(opening(false)));
      expect(guide.parked()).toEqual({ header: 'Objective', html: '<p>Objective</p>', submit: null });
      expect(guide.briefingFoot()).toBeNull();
      vi.advanceTimersByTime(POLL_DELAY_MS);
      news(S(step({ messages: [message('Now', { advance: 'decision' })], allow: allow(['12']) })) + CARD_ACTIONS);
      expect(header()).toBe('Now');
      expect(guide.parked()).toBeNull();

      TestBed.resetTestingModule();
      setUp();
      open(S(PLAYING) + S(opening(false)) + S({ type: 'end', result: 'complete', messages: [] }));
      expect(guide.parked()).toBeNull();
    });

    it('is the Submit line alone for a puzzle with slots and no opening; headed Objective where its message is not', () => {
      open(S(PUZZLE));
      expect(guide.parked()).toEqual({ header: null, html: '', submit: SUBMIT_LINE });

      TestBed.resetTestingModule();
      setUp();
      open(S(PLAYING));
      expect(guide.parked()).toBeNull();

      TestBed.resetTestingModule();
      setUp();
      open(S(PLAYING) + S(opening(false, [{ ...message('x'), header: null }])));
      expect(guide.parked()?.header).toBe(PARKED_HEADER);
    });

    it('is not kept by a tutorial, a sandbox or a draft being written; a draft tested as a player would is', () => {
      open(S(INFO) + S(opening(false)));
      expect(guide.parked()).toBeNull();
      for (const info of [
        { ...PUZZLE, kind: 'sandbox' },
        { ...PUZZLE, author: true },
      ]) {
        TestBed.resetTestingModule();
        setUp();
        open(S(info) + S(opening(false)));
        expect(guide.parked()).toBeNull();
      }
      TestBed.resetTestingModule();
      setUp();
      open(S({ ...PUZZLE, draftTest: true }) + S(opening(false)));
      expect(guide.parked()?.submit).toBe(SUBMIT_LINE);
    });

    it('is folded and unfolded, and stays so for the sitting (the next game of the same puzzle, after a reload)', () => {
      open(S(PUZZLE) + S(opening(false)));
      expect(guide.parkedFolded()).toBe(false);
      guide.foldParked(true);
      expect(guide.parkedFolded()).toBe(true);
      expect(JSON.parse(sessionStorage.getItem(PARKED_FOLDED_KEY) ?? '[]') as unknown).toEqual(['decipher-06']);

      TestBed.resetTestingModule();
      setUp();
      open(S(PLAYING) + S(opening(false)));
      expect(guide.parkedFolded()).toBe(true);
      guide.foldParked(false);
      expect(guide.parkedFolded()).toBe(false);

      TestBed.resetTestingModule();
      setUp();
      open(S({ ...PUZZLE, id: 'another' }) + S(opening(false)));
      expect(guide.parkedFolded()).toBe(false);
    });
  });

  describe("a spectator's parked objective", () => {
    const WATCHED_P = '<ge type="P" participantId="carol" allParticipantIds="asdf,~Scenario" discardPublic="false"/>';
    const shared = (messages: unknown[]) => ({ type: 'opening', messages });

    it("is the opening's last message as everybody is told it, never the Submit line, and goes at the end", () => {
      open(
        WATCHED_P +
          S({ type: 'names', opponent: '~Scenario', opponentName: 'Puzzle' }) +
          S(
            shared([
              { header: 'Helm', html: 'The siege' },
              { header: 'The objective', html: 'Keep them alive' },
            ]),
          ),
      );
      expect(guide.info()).toBeNull();
      expect(guide.parked()).toEqual({ header: 'The objective', html: 'Keep them alive', submit: null });
      guide.foldParked(true);
      expect(guide.parkedFolded()).toBe(true);
      guide.foldParked(false);

      TestBed.resetTestingModule();
      setUp();
      open(WATCHED_P + S(shared([{ header: null, html: 'Win' }])));
      expect(guide.parked()?.header).toBe(PARKED_HEADER);

      TestBed.resetTestingModule();
      setUp();
      open(WATCHED_P + S(shared([])));
      expect(guide.parked()).toBeNull();
    });

    it("is nobody's but a spectator's: a player's page goes by its own info", () => {
      open(S(shared([{ header: 'x', html: 'y' }])));
      expect(guide.parked()).toBeNull();
    });
  });

  describe('starting again, the next scenario, leaving', () => {
    const start = () => backend.expectOne((r) => r.url === START && r.method === 'POST');

    it('says it has shown the opening when it starts the same scenario again, and not for the next one', () => {
      open(S(INFO) + CARD_ACTIONS);
      guide.restart();
      expect(sentForm(start().request).get('briefed')).toBe('true');
      TestBed.resetTestingModule();
      setUp();
      open(S(INFO) + CARD_ACTIONS);
      guide.startNext();
      expect(sentForm(start().request).has('briefed')).toBe(false);
    });

    it('starts the scenario again and goes to its new game; once, however often asked', () => {
      open(S(INFO) + CARD_ACTIONS);
      guide.restart();
      guide.restart();
      expect(guide.leaving()).toBe(true);
      const asked = start();
      expect(sentForm(asked.request).get('id')).toBe('basics-01');
      expect(sentForm(asked.request).has('from')).toBe(false);
      asked.flush('{"gameId":42}');
      expect(cues.go).toHaveBeenCalledWith('/gemp-lotr/ng/game?gameId=42');
    });

    it('starts from the last checkpoint, or the next of the campaign, for an admin acting as the player', () => {
      TestBed.resetTestingModule();
      setUp('?participantId=bob');
      open(S(INFO) + CARD_ACTIONS);
      guide.restart(true);
      const checkpoint = start();
      expect(sentForm(checkpoint.request).get('from')).toBe('checkpoint');
      checkpoint.flush('{"gameId":43}');
      expect(cues.go).toHaveBeenCalledWith('/gemp-lotr/ng/game?gameId=43');
    });

    it('starts the next scenario of the campaign, if there is one', () => {
      open(S(INFO) + CARD_ACTIONS);
      guide.startNext();
      expect(sentForm(start().request).get('id')).toBe('basics-02-items-damage');
      TestBed.resetTestingModule();
      setUp();
      open(S({ ...INFO, campaign: null }) + CARD_ACTIONS);
      guide.startNext();
      expect(backend.match((r) => r.url === START)).toEqual([]);
    });

    it('says so when the scenario could not be started, and can be asked again', () => {
      open(S(INFO) + CARD_ACTIONS);
      guide.restart();
      start().flush('', { status: 500, statusText: 'x' });
      expect(guide.leaving()).toBe(false);
      expect(notifier.dialogs).toEqual([
        'alert: The scenario could not be started. Go back to the Game Hall and try from there.',
      ]);
      guide.restart();
      start();
    });

    it('starts nothing in an ordinary game', () => {
      open(CARD_ACTIONS);
      guide.restart();
      guide.startNext();
      expect(backend.match((r) => r.url === START)).toEqual([]);
    });

    it('asks before starting again in the middle of a game, and not once it is over', async () => {
      open(S(INFO) + CARD_ACTIONS);
      notifier.answers.push(false);
      await guide.askRestart();
      expect(notifier.dialogs).toEqual(['confirm: Start this scenario again from the beginning?']);
      expect(backend.match((r) => r.url === START)).toEqual([]);
      notifier.answers.push(true);
      await guide.askRestart();
      start();

      TestBed.resetTestingModule();
      setUp();
      open(S(INFO) + '<ge type="EG"/>');
      await guide.askRestart();
      expect(notifier.dialogs).toEqual([]);
      start();
    });

    it('asks before leaving in the middle of a game, then concedes and goes back to the hall a moment later', async () => {
      open(S(INFO) + CARD_ACTIONS);
      notifier.answers.push(false);
      await guide.leave();
      expect(notifier.dialogs).toEqual(['confirm: Leave this scenario? You can start it again from the Game Hall.']);
      expect(guide.leaving()).toBe(false);
      notifier.answers.push(true);
      await guide.leave();
      expect(guide.leaving()).toBe(true);
      backend.expectOne((r) => r.url === `${GAME}/concede`).flush('');
      expect(hall.go).not.toHaveBeenCalled();
      vi.advanceTimersByTime(300);
      expect(hall.go).toHaveBeenCalledWith('');
    });

    it('offers the last checkpoint reached, kept between steps, and goes back to it once asked', async () => {
      open(S(INFO) + S(step({ lastCheckpoint: null })) + CARD_ACTIONS);
      expect(guide.checkpoint()).toBeNull();
      await guide.askCheckpoint();
      expect(notifier.dialogs).toEqual([]);
      session.refresh();
      news(S(step({ step: 5, lastCheckpoint: 5 })));
      expect(guide.checkpoint()).toBe(5);
      // (a step read, or one that doesn't say: still the one reached)
      session.refresh();
      news(S(step({ step: 6 })));
      expect(guide.checkpoint()).toBe(5);
      notifier.answers.push(false);
      await guide.askCheckpoint();
      expect(notifier.dialogs).toEqual(['confirm: Go back to the last checkpoint (step 5)?']);
      expect(backend.match((r) => r.url === START)).toEqual([]);
      notifier.answers.push(true);
      await guide.askCheckpoint();
      expect(sentForm(start().request).get('from')).toBe('checkpoint');
    });

    it('offers a checkpoint a game was brought back to, but none once it is over or in a test of a draft', () => {
      open(S({ ...INFO, resumedAt: 3 }) + CARD_ACTIONS);
      expect(guide.checkpoint()).toBe(3);
      TestBed.resetTestingModule();
      setUp();
      open(S({ ...INFO, resumedAt: 3 }) + S({ type: 'end', result: 'failed', checkpoint: 3 }));
      expect(guide.checkpoint()).toBeNull();
      TestBed.resetTestingModule();
      setUp();
      open(S({ ...INFO, draftTest: true }) + S(step({ lastCheckpoint: 2 })) + CARD_ACTIONS);
      expect(guide.checkpoint()).toBeNull();
    });

    it('goes straight back to the hall from a scenario that is over, to a place in it if asked', async () => {
      open(S(INFO) + S({ type: 'end', result: 'failed', checkpoint: 2 }));
      await guide.leave();
      expect(notifier.dialogs).toEqual([]);
      expect(hall.go).toHaveBeenCalledWith('');
      guide.backToHall('#account/scenarios');
      expect(hall.go).toHaveBeenLastCalledWith('#account/scenarios');
      // Starting again from the end panel isn't asked about either
      await guide.askRestart();
      start();
    });
  });

  describe("an author's game (the authoring panel's hooks)", () => {
    function hooks() {
      const author = {
        writing: signal(true),
        picking: signal(false),
        settings: signal<ScenarioSettings | null>(null),
        restart: vi.fn<(fromCheckpoint: boolean) => boolean>(() => true),
        leaving: vi.fn<(hash: string) => boolean>(() => false),
        stepShown: vi.fn(),
      };
      const typed: ScenarioAuthorHooks = author;
      return Object.assign(author, { typed });
    }

    it('goes back to the last checkpoint of a game being written through the panel, as it starts it again', async () => {
      open(S({ ...INFO, author: true }) + S(step({ lastCheckpoint: 2 })) + CARD_ACTIONS);
      const author = hooks();
      guide.attachAuthor(author);
      notifier.answers.push(true);
      await guide.askCheckpoint();
      expect(author.restart).toHaveBeenCalledWith(true);
      expect(backend.match((r) => r.url === START)).toEqual([]);
    });

    it('starts again through the panel, and as ever once the panel has no say', () => {
      open(S({ ...INFO, author: true }) + CARD_ACTIONS);
      const author = hooks();
      const detach = guide.attachAuthor(author);
      guide.restart(true);
      expect(author.restart).toHaveBeenCalledWith(true);
      expect(backend.match((r) => r.url === START)).toEqual([]);
      author.restart.mockReturnValue(false);
      guide.restart();
      expect(backend.match((r) => r.url === START)).toHaveLength(1);
      detach();
      // (taking it away twice, or after another took its place, changes nothing)
      const other = hooks();
      guide.attachAuthor(other);
      detach();
      guide.startNext();
      guide.restart();
      expect(other.restart).toHaveBeenCalled();
    });

    it('leaves a game being written without conceding, the panel asking about unsaved changes first', async () => {
      open(S({ ...INFO, author: true }) + CARD_ACTIONS);
      const author = hooks();
      guide.attachAuthor(author);
      await guide.leave();
      expect(notifier.dialogs).toEqual([]);
      expect(backend.match((r) => r.url === `${GAME}/concede`)).toEqual([]);
      expect(author.leaving).toHaveBeenCalledWith('');
      expect(hall.go).toHaveBeenCalledWith('');
      author.leaving.mockReturnValue(true);
      guide.backToHall('#account/scenarios');
      expect(author.leaving).toHaveBeenLastCalledWith('#account/scenarios');
      expect(hall.go).toHaveBeenCalledTimes(1);
      // (a test of the draft is left as a player's game is)
      author.writing.set(false);
      notifier.answers.push(false);
      await guide.leave();
      expect(notifier.dialogs).toHaveLength(1);
    });

    it("plays by the draft's settings as the panel has them, and takes nothing while the author picks on the table", () => {
      open(S({ ...INFO, author: true }) + CARD_ACTIONS);
      const author = hooks();
      guide.attachAuthor(author);
      TestBed.tick();
      expect(settings.fixed()).toEqual({ autoAccept: true, autoDismissDeckReveal: true, animationSpeed: null });
      author.settings.set({ autoAccept: false, autoDismissDeckReveal: false, animationSpeed: 2 });
      TestBed.tick();
      expect(settings.fixed()).toEqual({ autoAccept: false, autoDismissDeckReveal: false, animationSpeed: 2 });
      author.picking.set(true);
      expect(guide.picking()).toBe(true);
      const nudges = guide.nudges();
      expect(guide.allows({ kind: 'card', cardId: '7' })).toBe(false);
      expect(guide.nudges()).toBe(nudges);
      expect(guide.hint()).toBeNull();
    });

    it('says when a step is put on the screen', () => {
      const author = hooks();
      guide.attachAuthor(author);
      open(S({ ...INFO, author: true }) + S(step({ messages: [message('One')] })) + CARD_ACTIONS);
      expect(author.stepShown).toHaveBeenCalledWith(containing({ step: 1, sub: 0 }));
    });

    it('puts a message of the step on the screen up for its author, the decision answerable meanwhile', () => {
      const messages = [message('One'), message('Two'), message('Picked', { on: { moment: 'picked', card: 'frodo' } })];
      open(S({ ...INFO, author: true }) + S(step({ step: 4, sub: 2, messages, allow: allow(['12']) })) + CARD_ACTIONS);
      expect(guide.phase()).toBe('reading');
      expect(guide.preview(4, 1, 1)).toBe(false);
      expect(guide.preview(3, 2, 1)).toBe(false);
      expect(guide.preview(4, 2, 7)).toBe(false);
      expect(header()).toBe('One');
      expect(guide.preview(4, 2, 1)).toBe(true);
      expect(header()).toBe('Two');
      expect(guide.phase()).toBe('answering');
      expect(guide.preview(4, 2, 2)).toBe(true);
      expect(header()).toBe('Picked');
      guide.next();
      expect(header()).toBe('Two');
      expect(guide.preview(4, 2, 0)).toBe(true);
      expect(header()).toBe('One');
      // (the step put up again: from the first, to be read)
      session.refresh();
      backend
        .expectOne((r) => r.url === GAME && r.method === 'POST' && !sentForm(r).has('decisionId'))
        .flush(`<update cn="2">${S(step({ step: 4, sub: 2, messages, allow: allow(['12']) }))}</update>`);
      TestBed.tick();
      expect(guide.phase()).toBe('reading');
    });

    it('knows the messages by their place in the file: one left out by its condition is not there to preview', () => {
      const messages = [message('One', { index: 0 }), message('Three', { index: 2 })];
      open(S({ ...INFO, author: true }) + S(step({ messages, allow: allow(['12']) })) + CARD_ACTIONS);
      expect(guide.preview(1, 0, 1)).toBe(false);
      expect(guide.preview(1, 0, 2)).toBe(true);
      expect(header()).toBe('Three');
      expect(guide.tryPlace(1, { side: 'left' })).toBe(false);
      expect(guide.tryPlace(2, { side: 'left' })).toBe(true);
      expect(guide.message()).toMatchObject({ header: 'Three', side: 'left' });
    });

    it('previews a step that is only read without making anything answerable', () => {
      open(S({ ...INFO, author: true }) + S(step({ seat: 'opponent', messages: [message('One'), message('Two')] })));
      expect(guide.preview(1, 0, 1)).toBe(true);
      expect(header()).toBe('Two');
      expect(guide.phase()).toBe('waiting');
      expect(guide.preview(2, 0, 0)).toBe(false);
    });

    it('shows the message up where its author is trying its bubble, until the step is put up again', () => {
      const messages = [message('One', { side: 'left' }), message('Two')];
      open(S({ ...INFO, author: true }) + S(step({ messages })) + CARD_ACTIONS);
      expect(guide.tryPlace(1, { side: 'right' })).toBe(false);
      expect(guide.tryPlace(0, { side: 'above' })).toBe(true);
      expect(guide.message()).toMatchObject({ header: 'One', side: 'above', gap: null });
      expect(guide.tryPlace(0, { gap: '3' })).toBe(true);
      expect(guide.message()).toMatchObject({ side: 'above', gap: '3' });
      const logged = log.entries().length;
      TestBed.tick();
      expect(log.entries().length).toBe(logged);
      guide.next();
      expect(guide.message()).toMatchObject({ header: 'Two', side: 'auto' });
      expect(guide.tryPlace(1, { gap: '20px' })).toBe(true);
      expect(guide.message()).toMatchObject({ header: 'Two', gap: '20px', side: 'auto' });
      // (nothing up: nothing to try)
      open(S({ ...INFO, author: true }) + CARD_ACTIONS);
    });

    it('tries nothing with nothing on the screen', () => {
      open(S({ ...INFO, author: true }) + CARD_ACTIONS);
      expect(guide.tryPlace(0, { side: 'left' })).toBe(false);
      expect(guide.preview(1, 0, 0)).toBe(false);
    });
  });

  it("plays the role the step says: in a two-sided game the Shadow player on the opponent's turn", () => {
    open(S({ ...INFO, twoSided: true }) + CARD_ACTIONS);
    // (no step yet: the seat's)
    expect(guide.role()).toBe('freeps');
    session.refresh();
    news(S(step({ role: 'shadow', turnOf: 'opponent', turn: 2 })));
    expect(guide.role()).toBe('shadow');
    // (at a step that doesn't say: the last one said)
    session.refresh();
    news(S(step({ step: 2 })));
    expect(guide.role()).toBe('shadow');
    session.refresh();
    news(S(step({ step: 3, role: 'freeps' })));
    expect(guide.role()).toBe('freeps');
  });

  it('shows each opening message of a replay for as long as it takes to read, and fixes no settings there', () => {
    const messages = [message('First words here'), message('Then these')];
    session.openReplay('r');
    backend
      .expectOne((r) => r.url === '/gemp-lotr-server/replay/r')
      .flush(`<gameReplay>${TABLE}${S(INFO)}${S(step({ messages }))}<ge type="TP" count="1"/></gameReplay>`);
    session.togglePlay();
    TestBed.tick();
    for (let i = 0; i < 1000 && !guide.step(); i++) {
      vi.advanceTimersByTime(50);
      TestBed.tick();
    }
    expect(guide.playing()).toBe(false);
    expect(settings.fixed()).toEqual({});
    expect(header()).toBe('First words here');
    // Nothing to press in a replay: it goes by itself
    expect(guide.nextLabel()).toBeNull();
    expect(guide.allows({ kind: 'card', cardId: '7' })).toBe(true);
    vi.advanceTimersByTime(readingTime('<p>First words here</p>') * session.speed());
    TestBed.tick();
    expect(header()).toBe('Then these');
    expect(acknowledged()).toBeNull();
  });

  it('plays a puzzle again with the same cards, and changes its cards (asked first while the game is on)', async () => {
    const start = () => backend.expectOne((r) => r.url === START && r.method === 'POST');
    const PUZZLE = { ...INFO, id: 'GamePlayer3/p10', kind: 'puzzle', level: 'puzzle', campaign: null };
    open(S(PUZZLE) + CARD_ACTIONS);
    guide.restart();
    let asked = start();
    expect(sentForm(asked.request).get('picks')).toBe('same');
    asked.flush('{"gameId":50}');
    // (from a checkpoint the server keeps the cards itself)
    TestBed.resetTestingModule();
    setUp();
    open(S(PUZZLE) + CARD_ACTIONS);
    guide.restart(true);
    asked = start();
    expect(sentForm(asked.request).has('picks')).toBe(false);
    expect(sentForm(asked.request).get('from')).toBe('checkpoint');
    expect(sentForm(asked.request).has('choose')).toBe(false);

    TestBed.resetTestingModule();
    setUp();
    open(S(PUZZLE) + CARD_ACTIONS);
    notifier.answers.push(false);
    await guide.changeCards();
    expect(notifier.dialogs).toEqual([`confirm: ${CHANGE_QUESTION}`]);
    expect(backend.match((r) => r.url === START)).toEqual([]);
    notifier.answers.push(true);
    await guide.changeCards();
    asked = start();
    expect(sentForm(asked.request).get('id')).toBe('GamePlayer3/p10');
    expect(sentForm(asked.request).has('picks')).toBe(false);
    // (held again, its slots holding the cards just tried: the server's)
    expect(sentForm(asked.request).get('choose')).toBe('again');

    // Over: no question; held again with those cards too
    TestBed.resetTestingModule();
    setUp();
    open(S(PUZZLE) + '<ge type="EG"/>');
    await guide.changeCards();
    expect(sentForm(start().request).get('choose')).toBe('again');

    // Over: no question; not for a draft's game, nor a scenario that is no puzzle
    TestBed.resetTestingModule();
    setUp();
    open(S(PUZZLE) + '<ge type="EG"/>');
    await guide.changeCards();
    expect(notifier.dialogs).toEqual([]);
    start();
    for (const other of [{ ...PUZZLE, author: true }, { ...PUZZLE, draftTest: true }, INFO]) {
      TestBed.resetTestingModule();
      setUp();
      open(S(other) + CARD_ACTIONS);
      await guide.changeCards();
      expect(backend.match((r) => r.url === START)).toEqual([]);
    }
  });
});
