import { computed, inject, Injectable, signal } from '@angular/core';
import { catchError, defer, map, Observable, of, shareReplay, switchMap, throwError } from 'rxjs';
import { ApiError } from '../../api/api-error';
import { GempHttp } from '../../api/gemp-http.service';
import { readHeld, ScenarioHeld } from '../scenario/scenario-events';
import { ScenarioGuide } from '../scenario/scenario-guide.service';
import { GameSession } from '../session/game-session.service';
import { EditBoard, readEditBoard } from './edit-board';
import { EditOp } from './edit-ops';
import { emptySlots, PuzzleSlot, SlotRow } from './puzzle-slots';
import { BackendClaim, TableEditBackend } from './table-edit-backend';

/** A card in a slot: its blueprint and its name. */
export interface SlotCard {
  blueprintId: string;
  name: string;
}

/** A slot as the puzzle page shows it: the slot, and the card in it now (null: empty). */
export interface FilledSlot {
  slot: PuzzleSlot;
  card: SlotCard | null;
}

/** The server's word on a card for a slot (`POST scenarios/picks`): whether it fits, why not, and its name. */
export interface SlotVerdict {
  fits: boolean;
  why: string | null;
  name: string | null;
}

/** Said when a puzzle is asked for something only a sandbox has. */
export const NOT_A_SANDBOX = 'A puzzle is changed only by filling its slots.';
/** Said when a spectator's page is asked to change a slot (it never offers to). */
export const WATCHED = 'Only the solver fills the slots.';
/** Said when the server's answer about a pick is unreadable. */
export const NO_VERDICT = 'The server did not say whether that card fits.';

type Json = Record<string, unknown>;
const object = (value: unknown): Json =>
  typeof value === 'object' && value !== null && !Array.isArray(value) ? (value as Json) : {};

/** The verdict on one slot in an answer of `scenarios/picks`. */
export function readVerdict(answer: unknown, slot: string): SlotVerdict | null {
  const one = object(object(object(answer)['picks'])[slot]);
  if (typeof one['fits'] !== 'boolean') return null;
  return {
    fits: one['fits'],
    why: typeof one['why'] === 'string' ? one['why'] : null,
    name: typeof one['name'] === 'string' ? one['name'] : null,
  };
}

/** A refusal in the server's words (TableEdit shows an ApiError's `said`). */
const refusal = (said: string) => new ApiError(400, said, { said });

/**
 * A puzzle's slots before Submit (ep-notes.md P3), the backend of TableEdit's `puzzle` level: the held game is never
 * changed. The picks so far are the server's (LiveScenario.HoldPicks: the shared "held" event, which a reload, a
 * spectator and a puzzle held again by Change cards read too), never a copy of the page's own: a card put in a slot
 * (`{op: 'pick'}`) is checked with the server as it is made (`POST scenarios/picks`, with the other slots' cards, for
 * uniqueness), then told to it with the others (`POST scenarios/held`, every card in a slot; an emptied slot is told
 * the same way), and the page shows what the server answers it keeps; refused, nothing is told, and the server's words
 * are the refusal. Of the event and an answer, the one with more changes is the later (`change`). Submit (`POST
 * scenarios/start` with the picks) starts a fresh game built with them, which the page goes to (TableEdit.submit). The
 * candidates the slot's chooser lists are checked the same way (`verdict`), each once. A level without Stop, Start or
 * Reset: those are refused.
 *
 * WATCHING: a spectator of a held puzzle is shown the same slots, filled as the solver fills them (the shared "held"
 * event, GameModel.held: `watching`), drawn by the same components, read-only: this backend claims the page in edit
 * mode with no tools, and takes no pick. Page-scoped.
 */
@Injectable()
export class PuzzleBackend extends TableEditBackend {
  readonly level = 'puzzle' as const;
  private readonly http = inject(GempHttp);
  private readonly guide = inject(ScenarioGuide);
  private readonly session = inject(GameSession);

  /** What the server answered it keeps, to this page's last change of the picks (POST scenarios/held). */
  private readonly answered = signal<ScenarioHeld | null>(null);
  /** The server's record of the picks so far: the later of its event and its answer to this page's change. */
  private readonly held = computed(() => {
    const told = this.session.model().held ?? null;
    const answered = this.answered();
    return !told || (answered && answered.change > told.change) ? answered : told;
  });
  /** The cards in the slots so far, by slot id (the server's), until Submit. */
  readonly picks = computed<Readonly<Record<string, SlotCard>>>(() => this.held()?.picks ?? {});
  /** A held puzzle watched: its slots and the solver's picks as everybody at it is told them; null otherwise. */
  private readonly watched = computed(() => {
    const model = this.session.model();
    return model.spectator && !this.guide.info() ? (model.held ?? null) : null;
  });
  /** This page watches a held puzzle: its slots are drawn as the solver fills them, and nothing here changes them. */
  readonly watching = computed(() => this.watched() !== null);
  /** A spectator's page is in edit mode while it watches a held puzzle, with nothing it may change. */
  override readonly claim = computed<BackendClaim | null>(() => (this.watching() ? { mode: 'edit', tools: [] } : null));
  /** The row the Additional Cards box is drawn in for a spectator (the solver's is the info's). */
  readonly watchedStripRow = computed<SlotRow | null>(() => this.watched()?.additionalCards ?? null);
  /** The puzzle's slots, as its info says (or, watched, as everybody is told). */
  readonly slots = computed<readonly PuzzleSlot[]>(() => this.guide.info()?.slots ?? this.watched()?.slots ?? []);
  /** Each slot with its card now: the one put in it here while held, else the one the game was built with. */
  readonly filled = computed<readonly FilledSlot[]>(() => {
    const watched = this.watched();
    if (watched) return this.slots().map((slot) => ({ slot, card: watched.picks[slot.id] ?? null }));
    const held = this.guide.info()?.mode === 'edit';
    const picks = this.picks();
    return this.slots().map((slot) => ({
      slot,
      card: held
        ? (picks[slot.id] ?? null)
        : slot.pick === null
          ? null
          : { blueprintId: slot.pick, name: slot.pickName ?? slot.pick },
    }));
  });
  /** The slots still empty, by what the page calls them. */
  readonly missing = computed(() => emptySlots(this.slots(), this.picks()));

  private readonly verdicts = new Map<string, Observable<SlotVerdict>>();

  state(): Observable<EditBoard> {
    return of(this.board());
  }

  apply(gameId: string, ops: readonly EditOp[]): Observable<EditBoard> {
    const [op, ...more] = ops;
    if (this.watching()) return throwError(() => refusal(WATCHED));
    if (op?.op !== 'pick' || more.length > 0) return throwError(() => refusal(NOT_A_SANDBOX));
    const { slot, blueprint } = op;
    const others = Object.fromEntries(Object.entries(this.blueprints()).filter(([id]) => id !== slot));
    if (blueprint === null) return this.tell(gameId, others);
    const picks = { ...others, [slot]: blueprint };
    return this.ask(picks).pipe(
      switchMap((answer) => {
        const verdict = readVerdict(answer, slot);
        if (!verdict) throw refusal(NO_VERDICT);
        if (!verdict.fits) throw refusal(verdict.why ?? NO_VERDICT);
        return this.tell(gameId, picks);
      }),
    );
  }

  /** Tells the server the picks so far (every card in a slot), and shows what it answers it keeps. */
  private tell(gameId: string, picks: Readonly<Record<string, string>>): Observable<EditBoard> {
    return this.http.postJson<{ held?: unknown }>('/scenarios/held', { gameId, picks: JSON.stringify(picks) }).pipe(
      map((answer) => {
        const held = readHeld(answer.held);
        if (!held) throw refusal(NO_VERDICT);
        this.answered.set(held);
        return this.board();
      }),
    );
  }

  stop(): Observable<EditBoard> {
    return throwError(() => refusal(NOT_A_SANDBOX));
  }

  start(): Observable<EditBoard> {
    return throwError(() => refusal(NOT_A_SANDBOX));
  }

  reset(): Observable<string> {
    return throwError(() => refusal(NOT_A_SANDBOX));
  }

  /** Submit: a fresh game of the puzzle built with the picks (every slot filled); its id. */
  override submit(): Observable<string> {
    const id = this.guide.info()?.id;
    if (!id) return throwError(() => refusal(NOT_A_SANDBOX));
    return this.http
      .postJson<{ gameId?: unknown }>('/scenarios/start', { id, picks: JSON.stringify(this.blueprints()) })
      .pipe(map((answer) => String(answer.gameId)));
  }

  /**
   * The server's word on a card for a slot, beside the other slots' cards (uniqueness counts them): asked once for
   * each card, slot and set of other cards.
   */
  verdict(slot: string, blueprint: string): Observable<SlotVerdict> {
    const others = Object.fromEntries(Object.entries(this.blueprints()).filter(([id]) => id !== slot));
    const picks = { ...others, [slot]: blueprint };
    const key = JSON.stringify([slot, blueprint, others]);
    let known = this.verdicts.get(key);
    if (!known) {
      known = defer(() => this.ask(picks)).pipe(
        map((answer) => readVerdict(answer, slot) ?? { fits: false, why: NO_VERDICT, name: null }),
        catchError((error: unknown) => {
          // (not known after all: asked again next time)
          this.verdicts.delete(key);
          return of({ fits: false, why: ApiError.from(error).said ?? NO_VERDICT, name: null });
        }),
        shareReplay(1),
      );
      this.verdicts.set(key, known);
    }
    return known;
  }

  /** The picks as the server takes them: slot id → blueprint. */
  private blueprints(): Record<string, string> {
    return Object.fromEntries(Object.entries(this.picks()).map(([slot, card]) => [slot, card.blueprintId]));
  }

  private ask(picks: Readonly<Record<string, string>>): Observable<unknown> {
    const id = this.guide.info()?.id ?? '';
    return this.http.postJson<unknown>('/scenarios/picks', { id, picks: JSON.stringify(picks) });
  }

  /** The table as this level knows it: nothing but its mode (the slots are this backend's own). */
  private board(): EditBoard {
    return readEditBoard({ mode: this.watching() ? 'edit' : (this.guide.info()?.mode ?? 'play'), level: 'puzzle' });
  }
}
