import { computed, inject, Injectable, signal } from '@angular/core';
import { FoilPresentation } from '../../cards/foil-presentation';
import { FoilSetting } from '../../platform/foil-setting';
import { SettingCookies } from '../../platform/setting-cookies';

/** The phases the game passes for the player when they have nothing to play, as the server names them. */
export const AUTO_PASS_PHASES = ['FELLOWSHIP', 'SHADOW', 'MANEUVER', 'ARCHERY', 'ASSIGNMENT', 'SKIRMISH', 'REGROUP'];

/** A timer alert rule: below `belowSeconds` left in the bank, a sound every `everySeconds` (0 = never). */
export interface TimerAlertRule {
  belowSeconds: number;
  everySeconds: number;
}

/**
 * The legacy cookies of the game page's settings (D4 of trymarz/gemp-lotr-private#27: names and values kept; the
 * server itself reads autoPassPhases). Each default is the legacy page's.
 */
export const COOKIES = {
  autoAccept: 'autoAccept',
  alwaysDropDown: 'alwaysDropDown',
  autoPassPhases: 'autoPassPhases',
  autoDismissDeckReveal: 'autoDismissDeckReveal',
  oldStack: 'use-old-stack',
  animationSpeed: 'animation-speed',
  timerAudioMuted: 'timerAudioMuted',
  timerAlertRules: 'timerAlertRules',
} as const;

const DEFAULT_AUTO_PASS = 'FELLOWSHIP0MANEUVER0ARCHERY0ASSIGNMENT0REGROUP';

/**
 * The phone layout's button under a card that others lie under (the owner, 2026-11-18): shown (▾ opens them below it,
 * ▴ closes them), an empty space that still opens them, or none (they only peek out on its left). A cookie of the
 * modern layout's own, not a legacy one.
 */
export const UNDER_BUTTONS = ['button', 'space', 'none'] as const;
export type UnderButton = (typeof UNDER_BUTTONS)[number];
export const UNDER_BUTTON_COOKIE = 'gempPhoneUnderButton';

/**
 * The modern theme's chat order (the owner, 2026-11-20): the newest lines first, or last as classic always has them
 * (the default: Ketura, 2026-12-12). A cookie of the modern layout's own.
 */
export const CHAT_NEWEST_FIRST_COOKIE = 'gempChatNewestFirst';

/**
 * The pause between the steps of what the other side did, as one answer of the server brings them (event-pacing.ts
 * nextStep), in seconds: from 0 (none) to 2 in quarter seconds. A cookie of the modern layout's own.
 */
export const ACTION_PAUSE_COOKIE = 'gempActionPause';
export const DEFAULT_ACTION_PAUSE_SECONDS = 0.5;
export const MAX_ACTION_PAUSE_SECONDS = 2;
export const ACTION_PAUSE_STEP_SECONDS = 0.25;

/**
 * Whether the table stays a while with the other side's assignments, or the skirmish they started, laid out
 * (event-pacing.ts TABLE_PAUSE_MS): on unless the cookie says "false". Not shown in the settings: the parity specs and
 * the browser checks switch it off, as they set the action pause to 0, to time the page as the legacy page.
 */
export const TABLE_PAUSE_COOKIE = 'gempTablePause';

/** A pause as the settings show it: "0.5 s". */
export function actionPauseLabel(seconds: number): string {
  return `${seconds} s`;
}

/** A pause in seconds within its range, in its steps. */
export function actionPauseSeconds(value: number): number {
  const steps = Math.round(value / ACTION_PAUSE_STEP_SECONDS) * ACTION_PAUSE_STEP_SECONDS;
  return Math.max(0, Math.min(MAX_ACTION_PAUSE_SECONDS, steps));
}

/**
 * The server reads autoPassPhases from the cookies of its own requests, which a cookie under /gemp-lotr never reaches,
 * so the value is written under the server's path too (the legacy page does the same).
 */
export const SERVER_COOKIE_PATH = '/gemp-lotr-server';
const DEFAULT_TIMER_ALERTS = '600:30,300:10,60:1';

function readActionPause(text: string | null): number {
  const seconds = text === null || text.trim() === '' ? NaN : Number(text);
  // A number out of range is clamped, whatever its size; only what is no number is the default
  return Number.isNaN(seconds) ? DEFAULT_ACTION_PAUSE_SECONDS : actionPauseSeconds(seconds);
}

function parseRules(text: string): TimerAlertRule[] {
  return text
    .split(',')
    .map((rule) => rule.split(':').map(Number))
    .filter(([below, every]) => Number.isFinite(below) && Number.isFinite(every))
    .map(([below = 0, every = 0]) => ({ belowSeconds: below, everySeconds: every }));
}

/**
 * Settings a game fixes for as long as it lasts, whatever the player's own are (a scripted game does: its text says
 * what a click will do). Null or absent: the player's own.
 */
export interface FixedSettings {
  autoAccept?: boolean | null;
  autoDismissDeckReveal?: boolean | null;
  animationSpeed?: number | null;
}

/**
 * The game page's settings, read from and written to the legacy cookies. A game may fix some of them (`fix`): the
 * page then plays by the fixed value and shows it, and the player's own stays in its cookie untouched. Page-scoped.
 */
@Injectable()
export class GameSettings {
  private readonly cookies = inject(SettingCookies);

  /** What the game fixes (see `fix`). */
  readonly fixed = signal<FixedSettings>({});

  private readonly ownAutoAccept = signal(this.cookies.read(COOKIES.autoAccept) !== 'false');
  private readonly ownAutoDismissDeckReveal = signal(this.cookies.read(COOKIES.autoDismissDeckReveal) === 'true');
  private readonly ownAnimationSpeed = signal(Number(this.cookies.read(COOKIES.animationSpeed) ?? '0') || 0);
  private readonly ownActionPause = signal(readActionPause(this.cookies.read(ACTION_PAUSE_COOKIE)));

  /** After choosing a card or an action, the decision is answered at once (default on). */
  readonly autoAccept = computed(() => this.fixed().autoAccept ?? this.ownAutoAccept());
  /** A choice of two shows a drop-down list too (default off). */
  readonly alwaysDropDown = signal(this.cookies.read(COOKIES.alwaysDropDown) === 'true');
  readonly autoPassPhases = signal<readonly string[]>(
    (this.cookies.read(COOKIES.autoPassPhases) ?? DEFAULT_AUTO_PASS).split('0').filter(Boolean),
  );
  /** Searching one's own deck skips the window showing the whole deck (default off). */
  readonly autoDismissDeckReveal = computed(
    () => this.fixed().autoDismissDeckReveal ?? this.ownAutoDismissDeckReveal(),
  );
  private readonly foil = inject(FoilSetting);
  /** How foil cards are drawn (default a static layer): every card on the page at once (FoilSetting). */
  readonly foilPresentation = this.foil.presentation.asReadonly();
  /** Stacked cards drawn the old way (default off). */
  readonly oldStackVisuals = signal(this.cookies.read(COOKIES.oldStack) === 'true');
  /** The phone layout's button under a card others lie under (default shown). */
  readonly underButton = signal<UnderButton>(
    UNDER_BUTTONS.find((value) => value === this.cookies.read(UNDER_BUTTON_COOKIE)) ?? 'button',
  );
  /** The modern theme's chat lists the newest lines first (default off); classic never does. */
  readonly chatNewestFirst = signal(this.cookies.read(CHAT_NEWEST_FIRST_COOKIE) === 'true');
  /** -4 (slowest) to 4 (fastest); animations last 2^-speed times as long (default 0). */
  readonly animationSpeed = computed(() => this.fixed().animationSpeed ?? this.ownAnimationSpeed());
  /** Seconds between the steps of what the other side did (0 to 2; default DEFAULT_ACTION_PAUSE_SECONDS). */
  readonly actionPause = this.ownActionPause.asReadonly();
  /** The table pause after the other side's assignments or skirmish (default on; see TABLE_PAUSE_COOKIE). */
  readonly tablePause = signal(this.cookies.read(TABLE_PAUSE_COOKIE) !== 'false').asReadonly();
  readonly timerAudioMuted = signal(this.cookies.read(COOKIES.timerAudioMuted) === 'true');
  readonly timerAlertRules = signal<readonly TimerAlertRule[]>(
    parseRules(this.cookies.read(COOKIES.timerAlertRules) ?? DEFAULT_TIMER_ALERTS),
  );

  constructor() {
    // A choice saved before the server's copy existed reaches the server from the game's first request
    const saved = this.cookies.read(COOKIES.autoPassPhases);
    if (saved !== null) this.cookies.write(COOKIES.autoPassPhases, saved, SERVER_COOKIE_PATH);
  }

  /** Fixes settings for this game (replacing what was fixed before); `{}` gives the player's own back. */
  fix(settings: FixedSettings): void {
    this.fixed.set(settings);
  }

  setAutoAccept(value: boolean): void {
    this.ownAutoAccept.set(value);
    this.cookies.write(COOKIES.autoAccept, String(value));
  }

  setAlwaysDropDown(value: boolean): void {
    this.alwaysDropDown.set(value);
    this.cookies.write(COOKIES.alwaysDropDown, String(value));
  }

  /** Auto-pass in one phase on or off; written in the server's order, as the legacy page wrote it. */
  setAutoPass(phase: string, value: boolean): void {
    const phases = AUTO_PASS_PHASES.filter((p) => (p === phase ? value : this.autoPassPhases().includes(p)));
    this.autoPassPhases.set(phases);
    this.cookies.write(COOKIES.autoPassPhases, phases.join('0'));
    this.cookies.write(COOKIES.autoPassPhases, phases.join('0'), SERVER_COOKIE_PATH);
  }

  setAutoDismissDeckReveal(value: boolean): void {
    this.ownAutoDismissDeckReveal.set(value);
    this.cookies.write(COOKIES.autoDismissDeckReveal, String(value));
  }

  setFoilPresentation(value: FoilPresentation): void {
    this.foil.set(value);
  }

  setOldStackVisuals(value: boolean): void {
    this.oldStackVisuals.set(value);
    this.cookies.write(COOKIES.oldStack, String(value));
  }

  setUnderButton(value: UnderButton): void {
    this.underButton.set(value);
    this.cookies.write(UNDER_BUTTON_COOKIE, value);
  }

  setChatNewestFirst(value: boolean): void {
    this.chatNewestFirst.set(value);
    this.cookies.write(CHAT_NEWEST_FIRST_COOKIE, String(value));
  }

  setAnimationSpeed(value: number): void {
    const speed = Math.max(-4, Math.min(4, Math.round(value)));
    this.ownAnimationSpeed.set(speed);
    this.cookies.write(COOKIES.animationSpeed, String(speed));
  }

  setActionPause(seconds: number): void {
    const pause = actionPauseSeconds(seconds);
    this.ownActionPause.set(pause);
    this.cookies.write(ACTION_PAUSE_COOKIE, String(pause));
  }

  setTimerAudioMuted(value: boolean): void {
    this.timerAudioMuted.set(value);
    this.cookies.write(COOKIES.timerAudioMuted, String(value));
  }

  setTimerAlertRules(rules: readonly TimerAlertRule[]): void {
    this.timerAlertRules.set(rules);
    this.cookies.write(COOKIES.timerAlertRules, rules.map((r) => `${r.belowSeconds}:${r.everySeconds}`).join(','));
  }
}
