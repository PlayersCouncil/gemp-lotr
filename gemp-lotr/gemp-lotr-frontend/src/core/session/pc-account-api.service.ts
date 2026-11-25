import { inject, Injectable } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { catchError, map, Observable, of, throwError } from 'rxjs';
import { ApiError } from '../api/api-error';
import { GempHttp } from '../api/gemp-http.service';
import { LogOutEnds, parseLogOutEnds, parsePcSession, PcSession } from './pc-account';

/** Which log-out: `alias` ends the alias and keeps the PC account signed in; `all` ends everything. */
export type LogoutScope = 'alias' | 'all';

/** A log-out's answer: where to send the browser next, or (nothing ended) what it would end in the hall. */
export type LogoutAnswer = { readonly next: string } | { readonly ends: LogOutEnds };

/**
 * The PC account's data calls (PC-ACCOUNT.md, "Data"), all under /gemp-lotr-server/argonauth, form-encoded. The
 * player comes from the session cookie and nothing else. A refusal is an ApiError whose
 * `said` is the server's code (`{"error": "..."}`).
 */
@Injectable({ providedIn: 'root' })
export class PcAccountApi {
  private readonly http = inject(GempHttp);

  /** GET /argonauth/session: who this browser is; always 200, in every mode. */
  session(): Observable<PcSession> {
    return this.http.getJson<unknown>('/argonauth/session').pipe(map(parsePcSession));
  }

  /** POST /argonauth/enter: plays as the alias. */
  enter(playerId: number): Observable<PcSession> {
    return this.post('/argonauth/enter', { playerId: String(playerId) });
  }

  /** POST /argonauth/create: a new alias, entered. */
  create(name: string): Observable<PcSession> {
    return this.post('/argonauth/create', { name });
  }

  /** POST /argonauth/link: adds an old account by its username and password; it is not entered. */
  link(login: string, password: string): Observable<PcSession> {
    return this.post('/argonauth/link', { login, password });
  }

  /**
   * POST /argonauth/connect: connects the account this browser is logged in to, by its password. The answer is where
   * to send the browser: the PC sign-in that links it.
   */
  connect(password: string): Observable<string> {
    return this.next('/argonauth/connect', { password });
  }

  /**
   * POST /argonauth/logout. Logging out takes the player off waiting tables and out of queues and concedes games in
   * play, so unless `sure` the server first answers what it would end (409 `leaving`) and ends nothing; with nothing
   * to end, or `sure`, it logs out and answers where to send the browser next.
   */
  logout(scope: LogoutScope, sure = false): Observable<LogoutAnswer> {
    return this.next('/argonauth/logout', sure ? { scope, sure: '1' } : { scope }).pipe(
      map((next): LogoutAnswer => ({ next })),
      catchError((error: unknown) => {
        const failure = ApiError.from(error);
        const ends =
          failure.is(409) && failure.cause instanceof HttpErrorResponse
            ? parseLogOutEnds(failure.cause.error as unknown)
            : null;
        return ends === null ? throwError(() => error) : of<LogoutAnswer>({ ends });
      }),
    );
  }

  /** A POST answered `{"next": "<address>"}`: the address, or '' without one. */
  private next(path: string, data: Record<string, string>): Observable<string> {
    return this.http
      .postJson<{ next?: unknown } | null>(path, data)
      .pipe(map((answer) => (typeof answer?.next === 'string' ? answer.next : '')));
  }

  private post(path: string, data: Record<string, string>): Observable<PcSession> {
    return this.http.postJson<unknown>(path, data).pipe(map(parsePcSession));
  }
}
