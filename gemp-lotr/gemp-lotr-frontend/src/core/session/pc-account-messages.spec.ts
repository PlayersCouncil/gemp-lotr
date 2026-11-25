import { readServerResponse } from '../../testing/files';
import {
  ACTION_FAILED,
  ALIAS_BANNED,
  ALIAS_BUSY,
  BAD_CREDENTIALS,
  blockedReason,
  INVALID_ALIAS_NAME,
  logOutQuestion,
  LINKED_ELSEWHERE,
  NAME_TAKEN,
  NO_PC_ACCOUNT,
  NOT_ALLOWED,
  NOT_LINKED,
  pageLine,
  PC_CANCELLED,
  PC_CONNECTED,
  PC_FAILED,
  PC_LINKED_ELSEWHERE,
  PcAction,
  pcNotice,
  refusalCode,
  refusalMessage,
  SLOW_DOWN,
  UNAVAILABLE,
  WRONG_PASSWORD,
} from './pc-account-messages';

const ERRORS = JSON.parse(readServerResponse('argonauth-errors.json')) as Record<PcAction, [number, string][]>;

describe('the PC account refusals', () => {
  it("words every error of PC-ACCOUNT.md's tables but reauth, which is no message (a sign-in instead)", () => {
    const worded = Object.entries(ERRORS).flatMap(([action, errors]) =>
      errors
        .filter(([, code]) => code !== 'reauth')
        .map(([status, code]) => refusalMessage(refusalCode(action as PcAction, status, code), action as PcAction)),
    );
    expect(worded).not.toContain(ACTION_FAILED);
    expect(new Set(worded)).toEqual(
      new Set([
        NO_PC_ACCOUNT,
        NOT_LINKED,
        ALIAS_BANNED,
        ALIAS_BUSY,
        UNAVAILABLE,
        INVALID_ALIAS_NAME,
        NAME_TAKEN,
        SLOW_DOWN,
        BAD_CREDENTIALS,
        LINKED_ELSEWHERE,
        WRONG_PASSWORD,
        NOT_ALLOWED,
      ]),
    );
  });

  it("words Connect's wrong password as the account's own, and the other actions' as before", () => {
    expect(refusalMessage('bad-credentials', 'connect')).toBe(WRONG_PASSWORD);
    expect(refusalMessage('bad-credentials', 'link')).toBe(BAD_CREDENTIALS);
    expect(refusalMessage('bad-credentials')).toBe(BAD_CREDENTIALS);
    expect(refusalMessage('slow-down', 'connect')).toBe(SLOW_DOWN);
    expect(refusalCode('connect', 403, null)).toBe('not-allowed');
  });

  it("tells the codes that share a status apart by the server's code", () => {
    expect(refusalCode('enter', 403, 'banned')).toBe('banned');
    expect(refusalCode('enter', 403, 'not-linked')).toBe('not-linked');
    expect(refusalCode('create', 409, 'busy')).toBe('busy');
    expect(refusalCode('create', 409, 'name-taken')).toBe('name-taken');
  });

  it('takes the likeliest code for an answer without one, and none for a status the table has not', () => {
    expect(refusalCode('enter', 409, null)).toBe('busy');
    expect(refusalCode('create', 409, null)).toBe('name-taken');
    expect(refusalCode('link', 401, 'whatever')).toBe('bad-credentials');
    expect(refusalCode('enter', 0, null)).toBeNull();
    expect(refusalCode('link', 500, null)).toBeNull();
    expect(refusalMessage(null)).toBe(ACTION_FAILED);
    expect(refusalMessage('reauth')).toBe(ACTION_FAILED);
  });
});

describe('pcNotice', () => {
  it("gives the login page's lines for a cancelled or failed sign-in", () => {
    expect(pcNotice('?pc=cancelled', 'login')).toBe(PC_CANCELLED);
    expect(pcNotice('?pc=failed', 'login')).toBe(PC_FAILED);
    expect(pcNotice('?pc=connected', 'login')).toBeNull();
    expect(pcNotice('', 'login')).toBeNull();
  });

  it("gives My Account's lines for a Connect", () => {
    expect(pcNotice('?pc=connected', 'account')).toBe(PC_CONNECTED);
    expect(pcNotice('?pc=linked-elsewhere', 'account')).toBe(PC_LINKED_ELSEWHERE);
    expect(pcNotice('?pc=failed', 'account')).toBe(PC_FAILED);
    expect(pcNotice('?pc=cancelled', 'account')).toBe(PC_CANCELLED);
    expect(pcNotice('?pc=toString', 'account')).toBeNull();
    expect(pcNotice('', 'account')).toBeNull();
  });
});

describe('the alias list wording', () => {
  it('names the busy alias and the page', () => {
    expect(blockedReason('Underhill')).toBe(
      'Underhill is in a game, queue, table or tournament: finish or leave it to switch.',
    );
    expect(pageLine(2, 3)).toBe('Page 2 of 3');
  });
});

describe('logOutQuestion', () => {
  it('says what logging out would end, and only that', () => {
    expect(logOutQuestion({ tables: 0, queues: 0, games: 1 })).toBe(
      'Logging out will concede your game in progress. Log out?',
    );
    expect(logOutQuestion({ tables: 1, queues: 0, games: 0 })).toBe(
      'Logging out will leave your waiting table. Log out?',
    );
    expect(logOutQuestion({ tables: 0, queues: 1, games: 0 })).toBe(
      'Logging out will leave the queue you joined. Log out?',
    );
    expect(logOutQuestion({ tables: 1, queues: 1, games: 0 })).toBe(
      'Logging out will leave your waiting table and leave the queue you joined. Log out?',
    );
    expect(logOutQuestion({ tables: 2, queues: 3, games: 2 })).toBe(
      'Logging out will concede your 2 games in progress, leave your 2 waiting tables and leave the 3 queues you joined. Log out?',
    );
  });
});
