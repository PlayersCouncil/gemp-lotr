import { computed, DestroyRef, effect, inject, Injectable, signal, untracked } from '@angular/core';
import { DraftState, DraftStep } from '../../../../core/game/authoring/authoring-state';
import { Authoring, MessageAt } from '../../../../core/game/authoring/authoring.service';
import { StepForm, StepTransport } from '../../../../core/game/authoring/send-queue';
import { withValue, WorkStep } from '../../../../core/game/authoring/step-model';
import { MessageHost } from '../step/message-host';
import { FormPlace } from '../step/step-editor';
import { TYPING_SEND_MS } from '../widgets/author-send.directive';

/** The name the opening's form goes by (it is no step, and has none of its own). */
export const OPENING_UID = 'opening';
/** Where the opening is for the message editor: in no step's place, and called what it is. */
const PLACE: FormPlace = { index: -1, sub: -1, kind: 'step', number: 'opening' };

/** The opening as the message editor's form takes it: a step that is nothing but its messages. */
export function openingStep(state: DraftState | null): DraftStep {
  const opening = state?.draft.opening;
  return opening === undefined ? {} : { messages: opening };
}

/**
 * The scenario's opening (its file's top-level `opening`) as the message editor's host (MessageHost): its messages,
 * as the working copy of a form that has nothing else (StepForm, the Step tab's own sending: only what changed, one
 * send at a time, what comes back taken in where the author has left it alone), sent as the top-level part
 * (`top: {opening}`; none left takes the part out). The game in hand follows it without starting again (it says
 * nothing about how the game goes), and each message the author is in is put on the table (guide step 0). Provided
 * by the Scenario tab's Opening section, with `{ provide: MessageHost, useExisting: OpeningEditor }`.
 */
@Injectable()
export class OpeningEditor implements MessageHost {
  readonly of = 'opening' as const;
  readonly authoring = inject(Authoring);

  private readonly transport: StepTransport = {
    merge: async (_uid, set, unset) => {
      // (its messages are all there is to send: the rest of the form is a step's, and always empty)
      if (!('messages' in set) && !unset.includes('messages')) return this.authoring.draft();
      const messages = 'messages' in set ? set['messages'] : null;
      return (await this.authoring.edit({ top: { opening: messages } }))?.state ?? null;
    },
    problem: () => this.authoring.problem(),
    sayProblem: (text) => this.authoring.problem.set(text),
    focused: () => false,
    current: (form) => this.form() === form,
  };

  readonly form = signal<StepForm | null>(null);
  readonly work = computed<WorkStep | null>(() => this.form()?.work() ?? null);
  readonly place = signal<FormPlace | null>(PLACE);
  private timer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    // The draft as the server has it now: the form takes what changed where the author has left it alone
    effect(() => {
      const state = this.authoring.draft();
      untracked(() => {
        const form = this.form();
        if (!state) return;
        if (form) form.update(openingStep(state), undefined);
        else this.form.set(new StepForm(OPENING_UID, openingStep(state), undefined, PLACE, this.transport));
      });
    });
    inject(DestroyRef).onDestroy(() => {
      this.stop();
      // (the section is left: what has not been sent goes)
      void this.form()?.send();
    });
  }

  put(path: string, value: unknown): void {
    this.form()?.work.update((work) => withValue(work, path, value));
  }

  later(): void {
    this.schedule(TYPING_SEND_MS);
  }

  now(): void {
    this.schedule(0);
  }

  focusMessage(index: number): void {
    this.authoring.focusOn(this.messageAt(index));
  }

  messageAt(index: number): MessageAt {
    return { step: 0, sub: 0, index };
  }

  leftOut(): null {
    return null;
  }

  private schedule(ms: number): void {
    this.stop();
    this.timer = setTimeout(() => {
      this.timer = null;
      void this.form()?.send();
    }, ms);
  }

  private stop(): void {
    if (this.timer !== null) clearTimeout(this.timer);
    this.timer = null;
  }
}
