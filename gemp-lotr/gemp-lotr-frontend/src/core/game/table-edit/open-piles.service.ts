import { computed, inject, Injectable, signal } from '@angular/core';
import { map } from 'rxjs';
import { GempHttp } from '../../api/gemp-http.service';
import { PageLifetime } from '../../platform/page-lifetime.service';
import { ScenarioGuide } from '../scenario/scenario-guide.service';
import { GameSession } from '../session/game-session.service';
import { EditBoard, readEditBoard } from './edit-board';
import { OpenPile } from './edit-piles';

/**
 * The hidden piles a scripted game lets the person look in (its `options.openPiles`: their own draw deck, the
 * opponent's draw deck, hand and adventure deck), outside a sandbox, which has its `piles` tool for them: which they
 * are, and their cards as the server knows them (`GET /scenarios/piles`, answered to the person playing the game and
 * to nobody else; the cards as a sandbox's board has them, so its pile windows show them the same way). Read when a
 * pile's window opens and as the game moves (the pile windows ask: PileDialogsComponent). Reading changes nothing in
 * the game. Page-scoped.
 */
@Injectable()
export class OpenPiles {
  private readonly http = inject(GempHttp);
  private readonly session = inject(GameSession);
  private readonly guide = inject(ScenarioGuide);
  private readonly lifetime = inject(PageLifetime);

  /** The piles the person may look in: none for anybody watching, in a replay, or outside a scripted game. */
  readonly open = computed<readonly OpenPile[]>(() => {
    if (!this.guide.playing() || this.session.model().spectator) return [];
    return this.guide.info()?.openPiles ?? [];
  });
  /** Their cards as the server last said (null before they have been read). */
  readonly board = signal<EditBoard | null>(null);

  /** Reads their cards again. */
  refresh(): void {
    const gameId = this.session.openGame;
    if (!gameId || this.open().length === 0) return;
    this.lifetime.read(
      this.http.getJson<unknown>('/scenarios/piles', { gameId }).pipe(map((answer) => readEditBoard(answer))),
      { next: (board) => this.board.set(board), error: () => undefined },
    );
  }
}
