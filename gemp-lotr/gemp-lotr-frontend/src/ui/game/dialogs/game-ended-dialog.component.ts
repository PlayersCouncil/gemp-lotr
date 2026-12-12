import { DOCUMENT } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { GameEnding, replayUrl, thanksWithoutReplayNote } from '../../../core/game/session/game-ending';
import { GameLog } from '../../../core/game/session/game-log';
import { GameSession } from '../../../core/game/session/game-session.service';
import { PageCues } from '../../../core/platform/page-cues';
import { PageLifetime } from '../../../core/platform/page-lifetime.service';
import { DialogComponent } from '../../shared/dialog/dialog.component';
import { HALL_URL } from './problem-dialog.component';

/** How long "Link copied" (or "Copy failed") shows on the copy button (ms). */
const COPIED_MS = 2500;

/**
 * The game has ended (the owner, 2026-11-20; the modern theme, classic keeps game.html's feedback dialog): who won and
 * why, and for a player their replay of the game: watch it, or copy its link to share (two buttons, centred; the link
 * itself is not shown, Ketura 2026-12-12). The server's thanks with its feedback form come in it too, without the
 * server's note on the replay. It opens once the game's last events have played; closing it leaves the table as it
 * was, and the phone layout's menu and divider open it again. Its texts are each 1rem larger than the dialog's own
 * (Ketura, 2026-12-12), and nothing in it is wider than the dialog.
 *
 * DOM contract: a modal `gd-dialog` with `data-dialog=game-ended`: `[data-ended=result]` (`data-won`, `data-lost`),
 * `[data-ended=reason]`, `[data-ended=replay]` (`data-state`: looking, found, missing) with, once found,
 * `button[data-ended=watch]` ("Watch Replay") and `button[data-ended=copy]` ("Copy Replay Link"; `data-copied` while it
 * says "Link copied", `data-copy-failed` while it says "Copy failed"), the feedback in `[data-ended=feedback]`, and
 * `button[data-ended=hall]` ("Back to the Game Hall"), `button[data-ended=stay]` ("Stay at the Table"), centred.
 */
@Component({
  selector: 'gd-game-ended',
  styleUrl: './game-ended-dialog.component.css',
  imports: [DialogComponent],
  host: { style: 'display: contents' },
  template: `
    <gd-dialog name="game-ended" [heading]="heading()" [focusSelf]="true" [open]="open()" (closed)="ending.close()">
      @if (ending.outcome(); as outcome) {
        <div class="gd-game-ended">
          <p
            class="gd-game-ended__result"
            data-ended="result"
            [attr.data-won]="won() ? '' : null"
            [attr.data-lost]="lost() ? '' : null"
          >
            {{ result() }}
          </p>
          @if (outcome.reason) {
            <p class="gd-game-ended__reason" data-ended="reason">{{ outcome.reason }}</p>
          }
          @if (ending.replay(); as replay) {
            @if (replay.state !== 'none') {
              <section
                class="gd-game-ended__replay"
                data-ended="replay"
                aria-label="Replay"
                [attr.data-state]="replay.state"
              >
                @if (replay.state === 'looking') {
                  <p class="gd-game-ended__note">Looking for the replay…</p>
                } @else if (replay.state === 'found') {
                  <div class="gd-game-ended__buttons">
                    <button type="button" class="gd-button" data-ended="watch" (click)="watch(replay.replayId)">
                      Watch Replay
                    </button>
                    <button
                      type="button"
                      class="gd-button"
                      data-ended="copy"
                      [attr.data-copied]="copy() === 'copied' ? '' : null"
                      [attr.data-copy-failed]="copy() === 'failed' ? '' : null"
                      (click)="copyLink(replay.replayId)"
                    >
                      {{ copyLabel() }}
                    </button>
                  </div>
                } @else {
                  <p class="gd-game-ended__note">Replay not found yet: it will be in your game history in the hall.</p>
                }
              </section>
            }
          }
          @if (thanks(); as feedback) {
            <div class="gd-game-ended__feedback" data-ended="feedback" [innerHTML]="feedback"></div>
          }
        </div>
      }
      <div class="gd-dialog__actions gd-game-ended__actions" gdDialogActions>
        <button type="button" class="gd-button" data-ended="hall" (click)="hall()">Back to the Game Hall</button>
        <button type="button" class="gd-button" data-ended="stay" (click)="ending.close()">Stay at the Table</button>
      </div>
    </gd-dialog>
  `,
})
export class GameEndedDialogComponent {
  protected readonly ending = inject(GameEnding);
  protected readonly log = inject(GameLog);
  private readonly session = inject(GameSession);
  private readonly cues = inject(PageCues);
  private readonly lifetime = inject(PageLifetime);
  private readonly window = inject(DOCUMENT).defaultView;

  constructor() {
    this.ending.showReplay();
  }

  /** What the copy button says for a moment after a press: the link was copied, or the browser would not copy it. */
  protected readonly copy = signal<'copied' | 'failed' | null>(null);
  protected readonly copyLabel = computed(() =>
    this.copy() === 'copied' ? 'Link copied' : this.copy() === 'failed' ? 'Copy failed' : 'Copy Replay Link',
  );

  /** The server's thanks with its feedback form, without its note on the replay (the buttons are the replay's). */
  protected readonly thanks = computed(() => {
    const feedback = this.log.feedback();
    return feedback === null ? null : thanksWithoutReplayNote(feedback);
  });

  /** Once what happened last has played: the end comes after the last card moved. */
  protected readonly open = computed(() => this.ending.dialogOpen() && !this.session.busy());

  private readonly me = computed(() => {
    const model = this.session.model();
    return model.spectator ? null : model.participantId;
  });
  protected readonly won = computed(() => {
    const winner = this.ending.outcome()?.winner;
    return !!winner && winner === this.me();
  });
  protected readonly lost = computed(() => {
    const winner = this.ending.outcome()?.winner;
    return !!winner && this.me() !== null && winner !== this.me();
  });

  protected readonly heading = computed(() =>
    this.won() ? 'You won!' : this.lost() ? 'You lost' : 'The game has ended',
  );

  protected readonly result = computed(() => {
    const winner = this.ending.outcome()?.winner;
    if (!winner) return 'The game is over, with no winner.';
    return this.won() ? 'You won the game.' : `${winner} won the game.`;
  });

  protected url(replayId: string): string {
    return replayUrl(this.window?.location.origin ?? '', replayId);
  }

  protected watch(replayId: string): void {
    this.cues.go(this.url(replayId));
  }

  /** Copies the replay's link; the button says for a moment whether it was copied or the browser would not copy it. */
  protected copyLink(replayId: string): void {
    const clipboard = this.window?.navigator.clipboard;
    const say = (result: 'copied' | 'failed') => {
      this.copy.set(result);
      this.lifetime.later(() => {
        if (this.copy() === result) this.copy.set(null);
      }, COPIED_MS);
    };
    if (!clipboard) {
      say('failed');
      return;
    }
    clipboard.writeText(this.url(replayId)).then(
      () => say('copied'),
      () => say('failed'),
    );
  }

  protected hall(): void {
    this.cues.go(HALL_URL);
  }
}
