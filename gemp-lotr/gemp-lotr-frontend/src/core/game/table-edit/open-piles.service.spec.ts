import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideGempHttp } from '../../api/gemp-interceptors';
import { PageLifetime } from '../../platform/page-lifetime.service';
import { PAGE_QUERY_STRING } from '../../platform/page-location';
import { ScenarioInfo } from '../scenario/scenario-events';
import { ScenarioGuide } from '../scenario/scenario-guide.service';
import { GameSession } from '../session/game-session.service';
import { emptyGame, GameModel } from '../state/game-model';
import { SANDBOX_PILES_STATE } from '../../../testing/table-edit-piles';
import { OpenPiles } from './open-piles.service';

describe('OpenPiles', () => {
  let piles: OpenPiles;
  let backend: HttpTestingController;
  const model = signal<GameModel>(emptyGame());
  const info = signal<Partial<ScenarioInfo> | null>(null);
  const playing = signal(true);

  beforeEach(() => {
    model.set({ ...emptyGame(), participantId: 'alice', players: ['alice', '~Scenario'] });
    info.set({ id: 'decipher-06', openPiles: ['self.deck', 'opp.hand'] });
    playing.set(true);
    TestBed.configureTestingModule({
      providers: [
        provideGempHttp(),
        provideHttpClientTesting(),
        // (an admin acting as somebody: the piles are the person's own, so none is sent)
        { provide: PAGE_QUERY_STRING, useValue: '?participantId=Someone' },
        PageLifetime,
        { provide: GameSession, useValue: { model, openGame: '12' } },
        { provide: ScenarioGuide, useValue: { info, playing } },
        OpenPiles,
      ],
    });
    piles = TestBed.inject(OpenPiles);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it("are the scenario's, read for the person's game from the server as a board's cards", () => {
    expect(piles.open()).toEqual(['self.deck', 'opp.hand']);
    expect(piles.board()).toBeNull();
    piles.refresh();
    const asked = backend.expectOne((r) => r.url === '/gemp-lotr-server/scenarios/piles' && r.method === 'GET');
    expect(asked.request.params.get('gameId')).toBe('12');
    expect(asked.request.params.has('participantId')).toBe(false);
    asked.flush({ cards: SANDBOX_PILES_STATE.cards });
    expect(piles.board()?.cards.find((card) => card.cardId === '32')?.zone).toBe('hand');
  });

  it('are none, and nothing is asked, for anybody watching, in a replay, or for a scenario that opens none', () => {
    model.update((now) => ({ ...now, spectator: true }));
    expect(piles.open()).toEqual([]);
    piles.refresh();
    model.update((now) => ({ ...now, spectator: false }));
    playing.set(false);
    expect(piles.open()).toEqual([]);
    piles.refresh();
    playing.set(true);
    info.set({ id: 'decipher-01' });
    expect(piles.open()).toEqual([]);
    piles.refresh();
    backend.expectNone(() => true);
  });
});
