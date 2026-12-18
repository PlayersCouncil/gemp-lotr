# The PC Account In Gemp

Signing in to Gemp with a Player's Council account, beside the old username and password.
The account service is Argonauth (`X:\Projects\Argonauth`, `auth.lotrtcgpc.net`); nobody who
plays sees that name. On screen it is "PC Account".

Decided with Ketura on 2026-11-23, starting from `migration/mellon-plan/05-gemp.md`, which
this replaces where they differ. What Gemp asks of Argonauth is in
`migration/mellon-plan/08-gemp-integration-notes.md`; the wire contract is Argonauth's
`docs/INTEGRATING.md`.

## Words

| Word | Means |
|---|---|
| PC account | The person: an Argonauth account, known to Gemp by its permanent `sub` |
| Alias | A Gemp account (`player` row). A PC account may have any number. **On screen it is a "profile"** (Ketura, 2026-11-24); this document, the code and the wire say alias |
| Link | Argonauth's record that an alias belongs to a PC account. Argonauth is the authority; Gemp keeps a copy (`player_argonauth`) |
| Session | Gemp's own, in memory: which PC account is signed in (if any) and which alias is being played (if any). The two are separate |

## Modes

`SSO_MODE` in `docker/.env`. Moving between modes is a setting and a restart.

| Mode | PC account | Password login | Registration | Where |
|---|---|---|---|---|
| `test` (default) | Nowhere to be seen; the `argonauth` addresses answer 404, but for `session` and `logout` | Yes | Local, as it always was | Local development, test servers |
| `optional` | "Sign in with PC Account" beside the form | Yes, for accounts that have a password | Through a PC account only | Production, from Yuletide 2026 |
| `pester`, `required`, `argonauth_only` | | | | Named in `05`; not built. The server refuses to start in them |

| Setting | |
|---|---|
| `SSO_MODE` | Above |
| `SSO_ISSUER` | The address in tokens and the one browsers are sent to. `https` unless the host is `localhost` |
| `SSO_CLIENT_ID`, `SSO_CLIENT_SECRET` | This Gemp's registration at that Argonauth |
| `SSO_REDIRECT_URI` | This Gemp's public callback address, exactly as registered: `<site>/gemp-lotr-server/sso/callback` |
| `SSO_POSTLOGOUT_URI` | Where Argonauth sends the browser after a sign-out: `<site>/gemp-lotr/ng/login`, as registered |
| `SSO_BACKCHANNEL_URL` | Optional. Where Gemp's server reaches Argonauth, when that differs from the issuer (both in containers on one machine). Defaults to the issuer |
| `SSO_NOTIFY_SECRET` | Optional. The secret Argonauth calls this server with when an account changes ("What Argonauth Tells Gemp", below); the same value as Argonauth's `ARGONAUTH_NOTIFY_SECRET_GEMP`. At least 32 characters unless Argonauth is on this machine. Blank: its calls are not taken |

These are environment variables. Gemp itself reads properties, `sso.mode` and the rest, and
`gemp-lotr.properties` takes each from its variable (`sso.mode=${SSO_MODE:-test}`), as it does the
database's: a variable unset or left blank is the default there, which for all but the mode is nothing. A run
outside Docker sets the variables in its own environment.

A test Gemp is never registered at production Argonauth: links are keyed by `player.id`, and
a test server's ids are production's ids for other people. Test servers that try the
integration use the dev Argonauth, which has its own database.

### Turning It On

1. **The table.** Run `db/2026-11-23_player-argonauth.sql` on the database. It is empty until someone signs in
   with a PC account and never read in `test` mode, so it can go in ahead of time. (A new database gets it from
   `database_script.sql`.)
2. **The registration at Argonauth.** `python manage.py client save ...` there, with this Gemp's two addresses
   exactly as they will be set here (Argonauth's `docs/INTEGRATING.md`). A local Argonauth already has `gemp-dev`
   for a Gemp on port 17001.
3. **The settings.** In `docker/.env`, which reaches the app's container and is not in the repository (copy
   `docker/.env.example`, which lists every one of these), so the secret goes there and not in the
   repository. For a local Gemp against a local Argonauth, both in Docker:

       SSO_MODE=optional
       SSO_ISSUER=http://localhost:1630
       SSO_CLIENT_ID=gemp-dev
       SSO_CLIENT_SECRET=gemp-dev-secret
       SSO_REDIRECT_URI=http://localhost:17001/gemp-lotr-server/sso/callback
       SSO_POSTLOGOUT_URI=http://localhost:17001/gemp-lotr/ng/login
       SSO_BACKCHANNEL_URL=http://host.docker.internal:1630
       SSO_NOTIFY_SECRET=gemp-dev-notify-secret

   and, in that Argonauth's own `docker/.env`, so that it calls this Gemp when an account changes:

       ARGONAUTH_NOTIFY_URL_GEMP=http://host.docker.internal:17001/gemp-lotr-server/sso/notices
       ARGONAUTH_NOTIFY_SECRET_GEMP=gemp-dev-notify-secret

   On Linux Docker the app's service also needs `extra_hosts: ["host.docker.internal:host-gateway"]`. On the
   droplets there is no back channel: leave it unset and the server uses the public https address.
4. **Restart.** The log says `PC accounts: sso.mode is optional, at <issuer> as <client id>`. A setting
   that is missing or malformed stops the server and names itself, as the property and as the variable. Argonauth is first reached for when someone
   signs in, not at start: a Gemp can start while Argonauth is down.

Going back is `SSO_MODE=test` and a restart. Aliases created through a PC account have no password, so in
`test` mode nobody can log in to them; they are there again when the mode is.

## What A Person Does

**The login page** in `optional` (Ketura, 2026-11-24) is two columns with a vertical rule between
them, on a panel that blurs the page's picture behind it. Left, "Legacy Login": name, password,
Login. Right, "PC SSO": two buttons, **Sign in with PC Account** and **Register PC Account**. In
`test` the page is the legacy one, untouched, which the hall check holds it to. Both go to Argonauth and come back signed in; Register asks
Argonauth for its sign-up page.

**Coming back.** With one alias the person lands in the hall. With none (a PC account just
registered, most of all) they land on the login page with Create New Gemp Profile already open, and
linking an old account beside it. With several they land on the login page, which shows their
aliases:

- each alias with **Enter Gemp**;
- **Create New Gemp Profile**: asks for a name, creates the account, enters the hall as it;
- **Link Existing Gemp Account**: asks for an old username and password, and adds that account;
- **Return to Login** (the primary of the two by the name): the login page's first screen, the PC account still
  signed in. Legacy Login is on its left as ever; in PC SSO's place, "Currently logged in as" the account, with
  **Enter Gemp** (back to this list) and **Sign Out PC Account** under it;
- **Sign Out PC Account** (secondary): signs the PC account out of every PC service. It asks first, in the site's
  own dialog, never the browser's: "This will sign <account> out of all PC services, including RedBook and GEMP.
  Sign out everywhere?" with Yes and No (Ketura, 2026-12-18). Yes is the log-out of everything (below).

The list is paged at 10. There is no limit on aliases.

**The same list** shows whenever someone with a PC account signed in opens the login page,
and on the profile page (My Account), which also has a link to manage the PC account. My Account has Sign Out PC
Account (asked the same way) and no Return to Login.

**An account a PC account has claimed has no password login** (Ketura, 2026-11-24). From the
moment it is linked, by its owner or by an admin, the login form answers for it "That account is
linked to a PC Account, please use that to log in.", whatever password is typed, and anyone logged
in to it by password is logged out. Its password is kept, and works again if the link is ever
removed. In `test` mode there are no PC accounts and every password works as ever.

**Someone logged in with a password** sees their one account on the login page with Enter
Gemp and Log Out, and on the profile page a **Connect PC Account** button, which asks for the
account's password once more, goes through Argonauth, and links the account they are logged in as.

**Switching is gated, per browser.** A browser does not leave the alias it is playing for another one, entered
or newly created, while that alias sits at a table, in a queue, in a running tournament or in a game. Leagues do
not count. The busy alias itself can always be entered again, and Log Out is always allowed. The gate is that
browser's alone: what the PC account's other aliases are doing in other browsers does not come into it, because
people do play themselves with two of their own accounts (Ketura, 2026-11-23). So it keeps someone from walking
off a table by mistake; it is not a limit of one alias at a time.

**Logging out is leaving** (Ketura, 2026-11-24). Log Out, in the hall or on the login page, takes the player
being played off every table still waiting for players and out of every queue, and concedes every game that
player is playing at a table, so that nobody is left across from an empty seat. A running tournament keeps the
player: the game in hand is lost, and the rounds to come are there to log back in for. A game played alone (a
scenario, a puzzle, the sandbox, a draft being written) is left as it is. This goes by the player, not by the
browser: the same player logged in somewhere else is off those tables as well.

**And is asked about first** (Ketura, 2026-11-25). When logging out would end any of that, the browser asks:
"Logging out will concede your game in progress and leave your waiting table. Log out?", naming only what applies.
No leaves everything as it was. With nothing to end, nothing is asked. The server decides what there is to ask
about, at the moment of the click: `POST /logout` answers 409 with what would end, and ends nothing, until it is
sent again with `sure=1`.

**Two log-outs.**

| From | Ends | Lands on |
|---|---|---|
| The hall's Log Out | The alias. The PC account stays signed in | The alias list on the login page |
| Sign Out PC Account (the alias list, the login page's first screen, My Account), once Yes is said | Everything: Gemp's session, then the PC session at Argonauth (the browser goes to Argonauth's sign-out, which signs it out of every PC service) | Argonauth's sign-out page, then the login page |

For a password login the list keeps a plain **Log Out**, and both simply log out.

**Registration** in `optional` is Register PC Account, then Create New Gemp Profile. The
old registration form is gone there. An alias made this way has no Gemp password.

**A lost or leaked Gemp password.** Admins no longer reset passwords. An admin checks the player is
who they say (the deck-name check, as before), then links the Gemp account to the PC
account the player names, in Argonauth's admin. The player signs in with the PC account and
finds the alias in their list. The Gemp admin page shows the player's id for this. That link is
also what makes a password that has got about worthless: Argonauth calls Gemp when the link is made
(below), and from then the password logs nobody in and whoever was in by it is out. Where its calls
are not taken (no `SSO_NOTIFY_SECRET`), that starts when the owner next signs in.

**What Argonauth tells Gemp** (Ketura, 2026-11-25). Argonauth calls this server when something happens to a PC
account, so that it takes effect here at once and not at the person's next sign-in:

| Argonauth says | Gemp |
|---|---|
| The account was switched off (a ban), or erased | Ends every session of that PC account, and takes every Gemp account of its out of the hall for good: off waiting tables, out of queues, games conceded, dropped from running tournaments. Its accounts stay claimed, so with no PC account to sign in with and no password login they cannot be entered at all |
| Its password was changed or reset | Ends every session of that PC account, the one that changed it included, since Gemp cannot tell which that is. Tables and games are left as they are: the person signs in again and carries on |
| An admin signed it out of everything | The same |
| Its links changed | Asks Argonauth which Gemp accounts that PC account has now (`GET /api/v1/links?sub=`) and writes the answer over its copy, as a sign-in does. One newly linked stops taking its password, whoever is in by it is out, and it shows in its owner's list; one unlinked or moved takes its password again or goes to its new owner (at Argonauth's call about that one), and a browser playing it is back at its list |
| Its name changed | The browsers signed in show the new name. Nothing else of what is sent (the address, the language) is kept |

A session ended this way finds out at its next request: the hall's poll is answered 401 and the browser goes to
the login page. An account switched on again is not announced, and needs nothing: its owner signs in.
The look every five minutes (below) stays, as the net under a call that is lost.

## Rules The Code Keeps

- **Gemp never trusts a PC account's username.** It enters an alias only because Argonauth
  says that alias is linked to the `sub` that just signed in.
- **Only a PC-account session can switch.** A password login for one alias opens that alias
  and nothing else, whatever it is linked beside.
- **Every enter is checked with Argonauth** (`GET /api/v1/links/{id}`): its call about a change
  can be lost, and Gemp's own copy decides only what the list shows. (The one alias of a sign-in
  is entered on that sign-in's own userinfo, seconds old.) A PC account the answer says is no
  longer active is signed out as if Argonauth had called to say it was switched off.
- **An alias being played is looked at again every five minutes** in every PC-account session
  used since the last look: one Argonauth no longer says is theirs is put down, and the browser
  is back at its list; one whose PC account is no longer active has its sessions ended. An
  Argonauth that cannot be asked changes nothing.
- **Argonauth's calls carry a secret and nothing else is taken for one.** It is compared in
  constant time; a session's cookie means nothing there; with no secret set the addresses
  answer 404, which Argonauth reads as a site that does not take the call.
- **A claimed account's password is never looked at**: not at the login form (423), not to link
  it (`linked-elsewhere`). Gemp's copy answers "not claimed" at once; a "claimed" from the copy
  is put to Argonauth first, since the call about an unlink there can be lost, and the copy
  stands when Argonauth cannot be asked.
- **The player comes from the session cookie and nothing else.** The `participantId`
  parameter no longer names the acting player for anyone.
- **Linking and connecting need the account's password**, typed then, with guesses counted as
  at the login form. Being logged in is not enough: a browser left logged in, or a borrowed
  cookie, must not make an account somebody's for good. An account with a blank password (a
  reset that was never completed, an alias made through a PC account, a bot) cannot be linked
  with one, and cannot log in with one.
- **Only a password login connects.** A PC account's own aliases are linked already, and one
  it has lost to an admin's unlink is not taken back that way.
- **Nothing that changes anything answers a GET.** The two pages below only start or finish a
  trip to Argonauth.
- **Creating and linking need a fresh PC sign-in** (Argonauth's token lasts ten minutes).
  Started later in a session, they pass through Argonauth first; with a live PC session
  that shows no page.
- **Nothing in the sign-in blocks the server's IO threads.** Calls to Argonauth run on
  virtual threads with timeouts.

## The Server's Addresses

All under `/gemp-lotr-server/sso`. In `test` mode all but `session` and `logout` answer 404: logging out
is for every mode.

### Pages (the browser is sent to these)

| | |
|---|---|
| `GET /login` | Starts a PC sign-in: 302 to Argonauth. `then` = `link` or `create`: land on the list with that form open. `register=1`: Register PC Account; Argonauth is asked for its sign-up page (`prompt=create`) if its discovery document says it takes that, and for its sign-in page otherwise. `return` = a place in the app to go to after entering (as the login page's `?return=`) |
| `GET /callback` | Argonauth's answer. Always ends in a 302 into the app (below) |

Where the callback lands:

| Outcome | Lands on |
|---|---|
| One alias, nothing asked by `then` | `return`, or `/gemp-lotr/ng/hall` |
| No alias | `/gemp-lotr/ng/login?open=create` |
| Several aliases | `/gemp-lotr/ng/login` |
| `then=link` or `then=create` | `/gemp-lotr/ng/login?open=link` or `?open=create` |
| Started by `POST /connect`, linked | `/gemp-lotr/ng/account?pc=connected` |
| Started by `POST /connect`, the alias belongs to another PC account | `/gemp-lotr/ng/account?pc=linked-elsewhere`. The browser stays a password login |
| The person cancelled at Argonauth | `/gemp-lotr/ng/login?pc=cancelled`; for a connect, `/gemp-lotr/ng/account?pc=cancelled` |
| Anything else went wrong | `/gemp-lotr/ng/login?pc=failed`; for a connect, `/gemp-lotr/ng/account?pc=failed` |

### Data (JSON)

`GET /session`: who this browser is. Public, always 200, in every mode.

```json
{
  "mode": "optional",
  "player": "Underhill",
  "pcAccount": { "name": "Frodo Baggins", "manageUrl": "https://auth.lotrtcgpc.net/", "fresh": true },
  "linked": true,
  "aliases": [
    { "id": 900001, "name": "Frodo", "current": false, "busy": false },
    { "id": 900002, "name": "Underhill", "current": true, "busy": true }
  ],
  "blockedBy": "Underhill"
}
```

| Field | |
|---|---|
| `mode` | `test` or `optional`. In `test` every other field is as for a password login |
| `player` | The alias this session plays as, or null |
| `pcAccount` | Null for a password login and for nobody. `name` is the display name. `fresh` is false once Argonauth's token has lapsed: create and link then start with `GET /login?then=...` |
| `linked` | Whether `player` is linked to a PC account, by Gemp's copy. Null with no player. For a password login this decides whether "Connect PC Account" is offered |
| `aliases` | Every alias of the signed-in PC account, by name. Empty without one. `busy`: sits at a table, in a queue, in a running tournament or in a game, in whatever browser. Shown, and gates nothing by itself |
| `blockedBy` | `player`, when a PC account is signed in and that alias is busy; otherwise null. While set, this browser can enter only that alias, and can create none |

The actions answer 200 with the session as above, or an error as `{"error": "..."}`:

| | Form fields | Errors |
|---|---|---|
| `POST /enter` | `playerId` | `401 no-pc-account`; `403 not-linked` (the list has been corrected; ask for the session again); `403 banned`; `409 busy`; `503 unavailable` (Argonauth did not answer) |
| `POST /create` | `name` | `401 no-pc-account`; `401 reauth`; `400 invalid-name`; `409 name-taken`; `409 busy`; `429 slow-down`; `503 unavailable` |
| `POST /link` | `login`, `password` | `401 no-pc-account`; `401 reauth`; `401 bad-credentials` (also for an account that cannot be linked with a password); `409 linked-elsewhere`; `429 slow-down`; `503 unavailable` |
| `POST /connect` | `password` | For a password login: checks the password of the account this browser is logged in to, and answers `{"next": "<address>"}`, Argonauth's sign-in address, in place of the session. `403 not-allowed` (nobody is logged in, or a PC account is); `401 bad-credentials`; `429 slow-down`; `503 unavailable` |
| `POST /logout` | `scope` = `alias` or `all`; `sure` = `1` once the player has been asked | `409 leaving`, with `tables`, `queues` and `games` (how many of each logging out would end), when there is any and `sure` was not sent: nothing has ended. Otherwise none. Answers `{"next": "<address>"}`: where to send the browser, which for `all` with a PC account is Argonauth's own address. Sets no cookie: the session is ended here, and its cookie names nothing. The player being played leaves the hall's tables, queues and games (above, "Logging out is leaving") |

`create` enters the new alias. `link` does not enter the linked one. A PC account creates at most 10 aliases an
hour (Argonauth takes 20 links an hour from one person, creating and linking together); an alias that could not
be recorded at Argonauth is taken back, and its name with it.

### Argonauth's calls

Under `/gemp-lotr-server/sso/notices`, which is what Argonauth is given as `ARGONAUTH_NOTIFY_URL_GEMP`. Each is
a `POST` with `Authorization: Bearer <SSO_NOTIFY_SECRET>`; `{sub}` is the PC account's permanent id. The contract
is Argonauth's (`docs/INTEGRATING.md` there, "What This Site Tells You").

| Address | Body | Does |
|---|---|---|
| `/notices/accounts/{sub}` | The account's claims, as JSON | Its name in the browsers signed in |
| `/notices/accounts/{sub}/disabled` | None | Sessions ended; its accounts out of the hall and its tournaments |
| `/notices/accounts/{sub}/erased` | None | The same |
| `/notices/accounts/{sub}/signed-out` | None | Sessions ended |
| `/notices/accounts/{sub}/password` | None | Sessions ended |
| `/notices/accounts/{sub}/links` | None | Argonauth is asked for its links, which are written over Gemp's copy |

`200 {}` once the sessions are ended and, for `links`, the copy is written; the hall's part is done after the
answer, which Argonauth waits five seconds for. `503` for `links` when Argonauth could not then be asked what
they are (unreachable, a `5xx`, a `429`): nothing was done, and Argonauth sends the call again. A look-up
Argonauth refuses outright is logged and answered `200`, since sent again it would be refused again; the copy
is left as it was. `401` without the secret. `404` for anything else under `/notices`, and
for all of it when `SSO_NOTIFY_SECRET` is blank or the mode is `test`. `400` for claims that are not JSON. A
`sub` nobody has used here is a `200` and nothing done. Every call can be repeated.

`POST /gemp-lotr-server/register` answers 403 in any mode but `test`.

`POST /gemp-lotr-server/login` answers **423** for an account a PC account has claimed, in any mode but `test`,
whatever the password. `POST /link` for such an account answers `409 linked-elsewhere` the same way, or the
session, nothing changed, when it is this PC account's already.

Landings on `?open=link` and `?open=create` carry `&return=<path>` when the sign-in was asked from somewhere in
the app: where to go once an alias is entered.

**Password guesses** (the login form, `link` and `connect` alike) are counted over ten minutes: 10 wrong for one
name from one address, 30 for one name from everywhere, 50 from one address whatever the names. At a limit the
answer is 429 and the password is not looked at. The limit for a name from everywhere is the one that can be
turned on a player (wrong passwords typed for a rival's name on purpose), which is why it is the higher one and
why one address alone cannot reach it. A request's address is the one nginx saw: the last entry of
`X-Forwarded-For`.

## Sessions And The Cookie

- One cookie, `loggedUser`, as before: now `HttpOnly`, `SameSite=Lax`, and `Secure` when the
  request came over https. Its value is 32 characters from `SecureRandom`.
- A session lasts six months without use (Ketura, 2026-11-24), and is lost on a restart. One that is nobody's (made to carry a sign-in to
  Argonauth and back, which anyone can ask for) lasts ten minutes. The code used to say ten
  minutes, but its sweep looked at one session a minute, so in practice sessions already
  lasted until a restart. That is now what the code says.
- A sign-in in progress (its `state`, `nonce` and PKCE verifier) is kept in the session that
  started it, for five minutes, and can be answered once. The callback must come back with
  the same cookie. A completed sign-in gets a new session id, and the session under the old
  one is left with nothing. A browser has one sign-in in progress at a time: starting a
  second (another tab) drops the first.
- There are at most 50,000 sessions. Past that a PC sign-in from a browser with no session is
  turned away, and says so in the log.
- `Secure` on the cookie goes by `X-Forwarded-Proto`, which the new nginx layout sends
  (`snippets/proxy.conf`) and the old production `nginx.conf` did not.

## How It Was Checked

- **Unit tests** beside each part. The server's run against `FakeArgonauth`, which answers Argonauth's wire in
  the test's own process, with a switch for each way a real one could fail or be imitated.
- **An independent review** (2026-11-23) by an instance that had not seen the code written; what it found is in
  the commit "what an independent review found, fixed".
- **`npm run check:account`**: the client in a real browser against a stand-in for the server.
- **A whole run, once, by hand** (2026-11-23): this server in `optional` mode on a real MariaDB with
  `database_script.sql`, `FakeArgonauth` with its two browser pages, and the built client driven in Chrome
  through signing in, creating, linking, entering, both log-outs, connecting, an alias unlinked meanwhile, and a
  second tab. The same server in `test` mode: only `session` and `logout` answer, registration works. That
  harness is not in the repository (it needs a database in the build).
- **Not yet:** anything against the real Argonauth.

## Later

- **The look every five minutes still asks about one account at a time**, and only about accounts being
  played. A call about changed links that is lost for good (Argonauth gives up after a week) leaves a link made
  there unknown here until its owner next signs in. The look could ask for each signed-in PC account's links by
  `sub` instead.
- **A session ended from Argonauth's side is not told why.** The browser lands on the login page as for any
  session that has ended.
- **The new SQL has no test in the repository.** The tests stand a map in for the tables. It was run once by
  hand (2026-11-23) against an embedded MariaDB 10.11 (production is 10.5), with the tables as
  `database_script.sql` makes them and the DAOs as they are: `player_argonauth` (the upsert keeping `linked_at`
  for the same PC account and renewing it for another, `replaceLinks`, the foreign key, 320 concurrent
  `replaceLinks` without a deadlock), `registerAlias`, `removeUnusedAlias` (leaves alone an account with a
  password or one that has been entered), and that `'Frodo '` matches the row `Frodo` in the column but no longer
  logs in. The repository's tests go on using a map (Ketura, 2026-11-24).
- **Bans that follow the PC account.** A ban is per alias today, and a new alias is one
  click. Ketura is settling with the moderators how it should behave; until then dodgers are
  dealt with by IP.
- **`pester`, `required`, `argonauth_only`**, and with them the `local_only` marker for the
  Librarian (the one account that is not a person's).
- **The promo pack** for connecting: once per PC account, grantable to everyone already
  linked when it arrives.
- **Stored passwords**: still one unsalted SHA-256. `05` proposes wrapping them in PBKDF2 in
  place.
- **`origin.allowed.pattern=^.*$`** in the default properties.
- **The legacy Admin tab** still runs in `hall-legacy.html` (see `gemp-lotr-frontend/HALL-PORT.md`).
- **`login-legacy.html`**, kept until it is removed, still offers Register. In `optional` the server refuses it
  (403) and the page says nothing. Nothing links to that page.
