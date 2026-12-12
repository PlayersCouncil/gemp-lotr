import { TestBed } from '@angular/core/testing';
import { FoilSetting } from '../../platform/foil-setting';
import { SettingCookies } from '../../platform/setting-cookies';
import {
  ACTION_PAUSE_COOKIE,
  CHAT_NEWEST_FIRST_COOKIE,
  COOKIES,
  DEFAULT_ACTION_PAUSE_SECONDS,
  GameSettings,
  SERVER_COOKIE_PATH,
  UNDER_BUTTON_COOKIE,
} from './game-settings';

class FakeCookies {
  readonly values = new Map<string, string>();
  read(name: string): string | null {
    return this.values.get(name) ?? null;
  }
  /** A cookie under another path is kept as `path:name`. */
  write(name: string, value: string, path?: string): void {
    this.values.set(path === undefined ? name : `${path}:${name}`, value);
  }
}

function settings(cookies: Record<string, string> = {}): { settings: GameSettings; cookies: FakeCookies } {
  const fake = new FakeCookies();
  for (const [name, value] of Object.entries(cookies)) fake.values.set(name, value);
  TestBed.configureTestingModule({ providers: [GameSettings, { provide: SettingCookies, useValue: fake }] });
  return { settings: TestBed.inject(GameSettings), cookies: fake };
}

describe('GameSettings', () => {
  it("starts from the legacy page's defaults", () => {
    const { settings: s } = settings();
    expect(s.autoAccept()).toBe(true);
    expect(s.alwaysDropDown()).toBe(false);
    expect(s.autoPassPhases()).toEqual(['FELLOWSHIP', 'MANEUVER', 'ARCHERY', 'ASSIGNMENT', 'REGROUP']);
    expect(s.autoDismissDeckReveal()).toBe(false);
    expect(s.oldStackVisuals()).toBe(false);
    expect(s.animationSpeed()).toBe(0);
    expect(s.timerAudioMuted()).toBe(false);
    expect(s.timerAlertRules()).toEqual([
      { belowSeconds: 600, everySeconds: 30 },
      { belowSeconds: 300, everySeconds: 10 },
      { belowSeconds: 60, everySeconds: 1 },
    ]);
  });

  it('reads the legacy cookies', () => {
    const { settings: s } = settings({
      autoAccept: 'false',
      alwaysDropDown: 'true',
      autoPassPhases: 'SHADOW0SKIRMISH',
      autoDismissDeckReveal: 'true',
      'use-old-stack': 'true',
      'animation-speed': '-2',
      timerAudioMuted: 'true',
      timerAlertRules: '120:5,bad,30:0',
    });
    expect(s.autoAccept()).toBe(false);
    expect(s.alwaysDropDown()).toBe(true);
    expect(s.autoPassPhases()).toEqual(['SHADOW', 'SKIRMISH']);
    expect(s.autoDismissDeckReveal()).toBe(true);
    expect(s.oldStackVisuals()).toBe(true);
    expect(s.animationSpeed()).toBe(-2);
    expect(s.timerAudioMuted()).toBe(true);
    expect(s.timerAlertRules()).toEqual([
      { belowSeconds: 120, everySeconds: 5 },
      { belowSeconds: 30, everySeconds: 0 },
    ]);
  });

  it('the auto-pass phases go to the server too: a saved choice when the page opens, then each change', () => {
    expect(settings().cookies.values.size).toBe(0);
    TestBed.resetTestingModule();
    const { settings: s, cookies } = settings({ autoPassPhases: '' });
    expect(cookies.values.get(`${SERVER_COOKIE_PATH}:${COOKIES.autoPassPhases}`)).toBe('');
    expect(s.autoPassPhases()).toEqual([]);
    s.setAutoPass('SKIRMISH', true);
    expect(cookies.values.get(`${SERVER_COOKIE_PATH}:${COOKIES.autoPassPhases}`)).toBe('SKIRMISH');
  });

  it('an animation speed that is not a number is the default', () => {
    expect(settings({ 'animation-speed': 'fast' }).settings.animationSpeed()).toBe(0);
  });

  it('the pause between steps: half a second unless set, in quarter seconds from 0 to 2, kept in its own cookie', () => {
    expect(DEFAULT_ACTION_PAUSE_SECONDS).toBe(0.5);
    expect(settings().settings.actionPause()).toBe(0.5);
    for (const [saved, read] of [
      ['0', 0],
      ['1.25', 1.25],
      ['0.3', 0.25],
      ['9', 2],
      ['-1', 0],
      ['Infinity', 2],
      ['-Infinity', 0],
      ['', 0.5],
      ['slow', 0.5],
    ] as const) {
      TestBed.resetTestingModule();
      expect(settings({ [ACTION_PAUSE_COOKIE]: saved }).settings.actionPause()).toBe(read);
    }
    TestBed.resetTestingModule();
    const { settings: s, cookies } = settings();
    s.setActionPause(1.6);
    expect(s.actionPause()).toBe(1.5);
    expect(cookies.values.get(ACTION_PAUSE_COOKIE)).toBe('1.5');
    s.setActionPause(0);
    expect(s.actionPause()).toBe(0);
    expect(cookies.values.get(ACTION_PAUSE_COOKIE)).toBe('0');
    s.setActionPause(5);
    expect(cookies.values.get(ACTION_PAUSE_COOKIE)).toBe('2');
  });

  it('the foil presentation is the page-wide foil setting: shown, and changed for every card at once', () => {
    const { settings: s } = settings();
    const foil = TestBed.inject(FoilSetting);
    expect(s.foilPresentation()).toBe(foil.presentation());
    s.setFoilPresentation('none');
    expect(foil.presentation()).toBe('none');
    expect(s.foilPresentation()).toBe('none');
    for (const path of ['/', '/gemp-lotr']) document.cookie = `foilPresentation=; path=${path}; max-age=0`;
  });

  it('writes each change to its legacy cookie, as the legacy page wrote it', () => {
    const { settings: s, cookies } = settings();
    s.setAutoAccept(false);
    s.setAlwaysDropDown(true);
    s.setAutoPass('SHADOW', true);
    s.setAutoPass('FELLOWSHIP', false);
    s.setAutoDismissDeckReveal(true);
    s.setOldStackVisuals(true);
    s.setAnimationSpeed(9);
    s.setTimerAudioMuted(true);
    s.setTimerAlertRules([{ belowSeconds: 90, everySeconds: 3 }]);
    expect(Object.fromEntries(cookies.values)).toEqual({
      [COOKIES.autoAccept]: 'false',
      [COOKIES.alwaysDropDown]: 'true',
      [COOKIES.autoPassPhases]: 'SHADOW0MANEUVER0ARCHERY0ASSIGNMENT0REGROUP',
      [`${SERVER_COOKIE_PATH}:${COOKIES.autoPassPhases}`]: 'SHADOW0MANEUVER0ARCHERY0ASSIGNMENT0REGROUP',
      [COOKIES.autoDismissDeckReveal]: 'true',
      [COOKIES.oldStack]: 'true',
      [COOKIES.animationSpeed]: '4',
      [COOKIES.timerAudioMuted]: 'true',
      [COOKIES.timerAlertRules]: '90:3',
    });
    expect(s.autoPassPhases()).toEqual(['SHADOW', 'MANEUVER', 'ARCHERY', 'ASSIGNMENT', 'REGROUP']);
    expect(s.animationSpeed()).toBe(4);
  });

  it("plays by the settings a game fixes and shows them, keeping the player's own in their cookies", () => {
    const { settings: s, cookies } = settings({ autoAccept: 'false', 'animation-speed': '-1' });
    expect(s.fixed()).toEqual({});
    s.fix({ autoAccept: true, autoDismissDeckReveal: true, animationSpeed: 3 });
    expect(s.autoAccept()).toBe(true);
    expect(s.autoDismissDeckReveal()).toBe(true);
    expect(s.animationSpeed()).toBe(3);
    // A change while fixed is the player's own, kept for later; what the game fixes still counts
    s.setAutoAccept(false);
    s.setAnimationSpeed(2);
    expect(cookies.values.get(COOKIES.autoAccept)).toBe('false');
    expect(cookies.values.get(COOKIES.animationSpeed)).toBe('2');
    expect(s.autoAccept()).toBe(true);
    expect(s.animationSpeed()).toBe(3);
    // Null fixes nothing; {} gives the player's own back
    s.fix({ autoAccept: null, animationSpeed: null });
    expect(s.autoAccept()).toBe(false);
    expect(s.animationSpeed()).toBe(2);
    expect(s.autoDismissDeckReveal()).toBe(false);
    s.fix({});
    expect(s.fixed()).toEqual({});
  });

  it("keeps the phone layout's button under a card in its own cookie: shown by default, unknown values ignored", () => {
    expect(settings().settings.underButton()).toBe('button');
    TestBed.resetTestingModule();
    expect(settings({ [UNDER_BUTTON_COOKIE]: 'space' }).settings.underButton()).toBe('space');
    TestBed.resetTestingModule();
    expect(settings({ [UNDER_BUTTON_COOKIE]: 'big' }).settings.underButton()).toBe('button');
    TestBed.resetTestingModule();
    const { settings: s, cookies } = settings();
    s.setUnderButton('none');
    expect(s.underButton()).toBe('none');
    expect(cookies.values.get(UNDER_BUTTON_COOKIE)).toBe('none');
  });

  it("keeps the modern chat's order in its own cookie: oldest first unless the player chose otherwise", () => {
    expect(settings().settings.chatNewestFirst()).toBe(false);
    TestBed.resetTestingModule();
    expect(settings({ [CHAT_NEWEST_FIRST_COOKIE]: 'true' }).settings.chatNewestFirst()).toBe(true);
    TestBed.resetTestingModule();
    expect(settings({ [CHAT_NEWEST_FIRST_COOKIE]: 'false' }).settings.chatNewestFirst()).toBe(false);
    TestBed.resetTestingModule();
    const { settings: s, cookies } = settings();
    s.setChatNewestFirst(true);
    expect(s.chatNewestFirst()).toBe(true);
    expect(cookies.values.get(CHAT_NEWEST_FIRST_COOKIE)).toBe('true');
  });
});
