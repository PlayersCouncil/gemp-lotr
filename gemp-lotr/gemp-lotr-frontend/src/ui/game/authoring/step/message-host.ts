import { Signal } from '@angular/core';
import { Authoring, MessageAt } from '../../../../core/game/authoring/authoring.service';
import { StepForm } from '../../../../core/game/authoring/send-queue';
import { WorkStep } from '../../../../core/game/authoring/step-model';
import { FormPlace } from './step-editor';

/**
 * What the message editor (gd-author-messages, gd-author-message, and the fields in them, gdStepField) works on: a
 * working copy whose `messages` it edits by path ("messages.0.text"), when a change goes to the server, and where each
 * message is put on the table to be seen. The Step tab's form is one (StepEditor: a step's messages, and the rest of
 * the step); the scenario's opening is another (OpeningEditor: its messages alone, written to the file's top-level
 * `opening`). Provide it as `{ provide: MessageHost, useExisting: ... }`.
 */
export abstract class MessageHost {
  /** Whose messages they are: a step's, or the scenario's opening (which has no step either side, and no decision). */
  abstract readonly of: 'step' | 'opening';
  abstract readonly authoring: Authoring;
  /** The form being edited, its working copy, and where it is; null when nothing is. Signals. */
  abstract readonly form: Signal<StepForm | null>;
  abstract readonly work: Signal<WorkStep | null>;
  abstract readonly place: Signal<FormPlace | null>;
  /** Changes the value at a path of the working copy. */
  abstract put(path: string, value: unknown): void;
  /** Sends what has changed a moment after the last change (typing). */
  abstract later(): void;
  /** Sends what has changed at once (a field left, a tick, a choice). */
  abstract now(): void;
  /** A message has the focus: it is put on the table. */
  abstract focusMessage(index: number): void;
  /** Message `index` as the guide knows it (its step, or step 0 for the opening), or null. */
  abstract messageAt(index: number): MessageAt | null;
  /** Whether message `index` was left out on the table ('no'), may have been ('maybe'), or neither. */
  abstract leftOut(index: number): 'no' | 'maybe' | null;
}
