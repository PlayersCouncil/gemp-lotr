package com.gempukku.lotro.async.handler;

import com.gempukku.lotro.async.HttpProcessingException;
import com.gempukku.lotro.async.ResponseWriter;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.scenario.ScenarioAuthoring;
import com.gempukku.lotro.scenario.ScenarioCardSearch;
import com.gempukku.lotro.scenario.ScenarioDefinition;
import com.gempukku.lotro.common.DBDefs;
import com.gempukku.lotro.scenario.ScenarioLibrary;
import com.gempukku.lotro.scenario.ScenarioRunLog;
import com.gempukku.lotro.scenario.ScenarioShelf;
import com.gempukku.util.JsonUtils;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scenarios: tutorials, puzzles and sandboxes (see {@link ScenarioLibrary}).  Everything here needs a login.
 * <p>
 * GET /scenarios - what the player can start, and {@code unreadable: [{path, owner, mine, id, errors}]}: the files a
 * game cannot be started of, with why (all of them for an admin, their own for anybody else); and, for somebody who
 * may write scenarios, {@code mayAuthor: true}, {@code mayPublish} (whether they may put one among the game's own) and
 * {@code authoring: {gameId, id, title, over, test}|null}, the draft they have open):
 * {@code {scenarios:[{id, kind, title, summary, author, tags, version, canonical, verified, path, owner, mine,
 * checked, campaign:{id, title, order, position, count, next:{id, title}|null}|null,
 * progress:{status, attempts, version, firstCompleted, lastPlayed, bestScore}|null}], current:{gameId, id}|null}}.
 * {@code campaign} is the campaign the scenario is part of: a game of it ends by offering {@code next}.
 * {@code progress.status} is "started" or "complete" ("visited" for a sandbox, which is never complete).
 * {@code verified} is false for a scenario that does not play through headless; only its owner and the admins are
 * offered one of those.  {@code checked} is false for one the server has read and not yet played through (it does so
 * in the background, after it starts and when a file changes): listed, and not yet to be started; {@code checking}
 * (beside {@code scenarios}) is true while there is any such work left, files not yet read included, and the list
 * may still change.  {@code current} is the scenario game the player is in the middle of, if any.<br>
 * POST /scenarios/start (form: id, optionally from=checkpoint, picks={slot: blueprint} or picks=same) - starts a game of the scenario against its scripted
 * opponent and answers {@code {gameId, resumedAt}}; the client then opens game.html?gameId=...  A scenario the player
 * was already in the middle of is given up.  With from=checkpoint, and if that scenario was this same one and had
 * reached a checkpoint, the new game picks up there and resumedAt is the checkpoint step's number; otherwise the game
 * starts at the beginning and resumedAt is null.  An unknown id, or one the player is not offered, is a 404 with an
 * {@code {error}} body; one not yet checked, a 409.  A puzzle with slots started without picks is held, waiting for them (mode "edit" in the answer and
 * in its info); with picks that do not all fit, it is a 400 {@code {error, refused: {slot: why}}}.  briefed=true says the
 * page asking has shown the scenario's opening already (it starts the scenario again), so the new game's page does
 * not show it by itself.  choose=again (Change cards) starts a puzzle held for its picks with its slots holding the
 * cards of the player's previous game of it, those that still fit.<br>
 * POST /scenarios/picks (form: id, picks, all) - whether cards fit a puzzle's slots: {@code {ok, picks: {slot: {fits, why, name}}}}.<br>
 * POST /scenarios/held (form: gameId, picks) - the solver of a held puzzle says what is in its slots so far, for
 * whoever watches: {@code {ok, problem, held}}, held as the shared "held" event says it (the picks as now kept).<br>
 * GET /scenarios/mine/unlisted?id=, /scenarios/admin/unlisted?id= - the games that solved a puzzle (the player's own, or any
 * for an admin) with picks none of its solutions lists: {@code {runs: [{run, player, version, started, ended, picks, score,
 * recordingId, replayId}]}}.<br>
 * GET /scenarios/errors - admins only: every scenario file, with what is wrong with it and the report of its
 * headless run: {@code {files:[{path, owner, id, playable, verified, checked, errors, warnings, report}]}}.
 * <p>
 * My Scenarios (see {@link ScenarioShelf}), for any player who may write scenarios:<br>
 * GET /scenarios/mine - {@code {scenarios:[...], campaigns:[...], limit, authoring}}: the player's own, as
 * ScenarioShelf.mine gives them, their campaigns (ScenarioShelf.campaigns), how many scenarios they may keep, and the
 * draft they have open in the authoring tool (as in GET /scenarios).<br>
 * GET /scenarios/public - {@code {scenarios:[...]}}: the public scenarios they may take a copy of.<br>
 * POST /scenarios/mine/copy (path), mine/copyPublic (id), mine/delete (path), mine/submit (path).  Copies answer
 * {@code {ok, id, path}}: the copy's id (to open it by) and file.<br>
 * POST /scenarios/mine/campaign (op, campaign: the campaign's own id, id: a scenario's full id, title) - the player's
 * own campaigns: op=create (title), rename (campaign, title), delete (campaign), add (campaign, id: put at its end,
 * and out of any other of theirs), remove (campaign, id), up / down (campaign, and id to move a scenario within it;
 * without id, the campaign among theirs).  {@code {ok}}.
 * <p>
 * Scenario Admin, for admins:<br>
 * GET /scenarios/admin - {@code {public, conflicts, submissions, archive, archived, hasArchive, authoring}}
 * (ScenarioShelf.adminState, and the admin's own draft as in GET /scenarios).<br>
 * POST /scenarios/admin/approve (owner, path), reject (owner, path, feedback), disable (id, disabled), delete (path),
 * edit (id: copies a public scenario into the admin's own folder, answering {@code {ok, id, path}}), restore (key),
 * settle (path, take=repository|ours).
 * <p>
 * Something that cannot be done is a 400 with an {@code {error}} body.
 * <p>
 * Under /scenarios/author/ is the authoring tool (see {@link ScenarioAuthoring}), open to every player.  An
 * author has one draft open at a time, and a game it is being written in.  Every POST answers
 * {@code {ok, gameId, events, rebuilt, state}}: {@code rebuilt} means there is a fresh game to go to (gameId),
 * {@code events} that the game in hand has been sent something its client should fetch, and {@code state} is what
 * GET state gives.  Something that cannot be done is a 400 with an {@code {error}} body.<br>
 * GET state - the draft and where its game stands: {@code {session, gameId, revision, mode, dirty, path, draft,
 * statuses, position, waiting, pending, board, problems, ...}}; {@code {session:false}} with no draft open.<br>
 * GET source - {@code {source}}: the draft as the file it would be saved as.<br>
 * GET cards?q=&sites= - {@code {cards:[{id, name, type, culture, side, cost}]}}: cards by name.<br>
 * POST open (id | new=true, id, title); edit (patch, goto); goto (step, sub); answer (term, record | least=true);
 * do (op, setup); alias (from, to); here; before (a step for the waiting decision, in front of the block's step that has
 * it); retake; settings (recording, askOpponent, way);
 * save (path, canonical, as: copy|rename); submit (the draft's saved file, for review: the draft is closed); left;
 * check; test (step);
 * resume; close.
 * <p>
 * GET /scenarios/piles?gameId= - for the person playing a scripted game that lets them look in some of its hidden
 * piles (options.openPiles), and for nobody else (a 404): {cards: [...]}, the cards in those piles as the sandbox's
 * state gives a card (LiveScenario.OpenPiles).  Reading them changes nothing in the game.<br>
 * A sandbox (kind: sandbox; see ScenarioSandbox), for the person playing it, in their own game (gameId):<br>
 * GET /scenarios/sandbox/state?gameId= - what they may see of the table: {mode, level, tools, canStop, canStart,
 * over, cards, piles, hiddenPilesOpen, twilight, burdens, threats, markers, currentSite, moves, path, skirmishes,
 * cultures}.<br>
 * POST /scenarios/sandbox/stop, start (gameId); edit (gameId, ops: a JSON list of edits, made whole or not at all);
 * each answers {ok: true, state} or a 400 {error}.<br>
 * POST /scenarios/sandbox/otherSeat (gameId, to: script | bot | person) - who plays the other seat from now on.<br>
 * POST /scenarios/sandbox/flip (gameId, optionally seat: freeps | shadow) - the person's page shows the table from
 * that seat (by default the other one from the seat it shows now): {ok, seat, state}; the page is sent a resync
 * notice (reason "flip") and reads the game again from nothing, as after a take-back.  Also for an author at the
 * table of a draft (state null then).<br>
 * POST /scenarios/sandbox/reset (gameId) - a fresh game of the sandbox as it opened: {gameId}, which the page goes to
 * as to any fresh game of a scenario.  Allowed once the game is over too.<br>
 * GET /scenarios/search?filter=&start=&count= - for any logged-in player: cards found with the deck builder's filter
 * (ScenarioCardSearch): {total, start, cards: [{blueprintId, name, type, side, culture, site, siteNumber, twilight}]}.
 * Optionally pool= and bound= (a puzzle's pool, a slot's filter): only the cards each of them finds as well, each
 * searched with by itself, so that what is typed can narrow a slot's bound and never widen it; and strict=true: a key
 * the search does not know is refused (400 {error}) rather than ignored.  pool and bound are always read strictly.<br>
 * GET /scenarios/author/bound?filter=&pool= - whether a filter is a bound a slot can be given (as strictly as saving
 * the slot is) and how many cards it finds, with the pool if one is given: {ok, why, total}.
 */
public class ScenarioRequestHandler extends LotroServerRequestHandler implements UriRequestHandler {
    private static final Logger _log = LogManager.getLogger(ScenarioRequestHandler.class);

    private final ScenarioLibrary _scenarios;
    private final ScenarioRunLog _runLog;
    private final LotroServer _lotroServer;
    private final ScenarioAuthoring _authoring;
    private final ScenarioShelf _shelf;
    private final ScenarioCardSearch _search;

    public ScenarioRequestHandler(Map<Type, Object> context) {
        super(context);
        _search = new ScenarioCardSearch(extractObject(context, LotroCardBlueprintLibrary.class), extractObject(context, LotroFormatLibrary.class));
        _authoring = extractObject(context, ScenarioAuthoring.class);
        _shelf = extractObject(context, ScenarioShelf.class);
        _scenarios = extractObject(context, ScenarioLibrary.class);
        _runLog = extractObject(context, ScenarioRunLog.class);
        _lotroServer = extractObject(context, LotroServer.class);
    }

    @Override
    public void handleRequest(String uri, HttpRequest request, Map<Type, Object> context, ResponseWriter responseWriter, String remoteIp) throws Exception {
        if ((uri.isEmpty() || uri.equals("/")) && request.method() == HttpMethod.GET) {
            list(request, responseWriter);
        } else if (uri.equals("/start") && request.method() == HttpMethod.POST) {
            start(request, responseWriter);
        } else if (uri.equals("/picks") && request.method() == HttpMethod.POST) {
            picks(request, responseWriter);
        } else if (uri.equals("/held") && request.method() == HttpMethod.POST) {
            held(request, responseWriter);
        } else if (uri.equals("/errors") && request.method() == HttpMethod.GET) {
            errors(request, responseWriter);
        } else if (uri.startsWith("/author/")) {
            author(uri.substring("/author/".length()), request, responseWriter);
        } else if (uri.equals("/mine") || uri.equals("/public") || uri.startsWith("/mine/")) {
            mine(uri.substring(1), request, responseWriter);
        } else if (uri.equals("/admin") || uri.startsWith("/admin/")) {
            admin(uri.substring(1), request, responseWriter);
        } else if (uri.equals("/piles") && request.method() == HttpMethod.GET) {
            piles(request, responseWriter);
        } else if (uri.startsWith("/sandbox/")) {
            sandbox(uri.substring("/sandbox/".length()), request, responseWriter);
        } else if (uri.equals("/search") && request.method() == HttpMethod.GET) {
            search(request, responseWriter);
        } else {
            throw new HttpProcessingException(404);
        }
    }

    private void list(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        Player player = getResourceOwnerSafely(request);

        Map<String, DBDefs.ScenarioProgress> progress = _runLog.progressOf(player);
        List<Map<String, Object>> scenarios = new ArrayList<>();
        for (ScenarioLibrary.Entry entry : _scenarios.getAvailableTo(player.getName(), player.hasType(Player.Type.ADMIN))) {
            ScenarioDefinition def = entry.def();
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("id", entry.id());
            json.put("kind", def.kind.name().toLowerCase());
            json.put("title", def.title);
            json.put("summary", def.summary);
            json.put("author", def.author);
            json.put("tags", def.tags);
            json.put("version", def.version);
            json.put("canonical", entry.canonical());
            json.put("verified", entry.verified());
            //False while it waits to be played through, which the server does in the background after it starts and
            // after a file changes: it cannot be started until then, and 'verified' says nothing yet
            json.put("checked", entry.checked());
            //Where the file is within its folder ("tutorials/basics/01-into-the-wild.hjson", "users/<name>/..."), and
            // whose it is: the picker shows scenarios in the folders they are kept in
            json.put("path", entry.path());
            json.put("owner", entry.owner());
            json.put("mine", entry.owner() != null && entry.owner().equals(player.getName()));
            //The campaign it is part of, if any: {id, title, order, position, count, next}
            json.put("campaign", _scenarios.campaignInfo(entry.id(), player.getName(), player.hasType(Player.Type.ADMIN)));
            DBDefs.ScenarioProgress played = progress.get(entry.id());
            if (played == null) {
                json.put("progress", null);
            } else {
                Map<String, Object> progressJson = new LinkedHashMap<>();
                //(a sandbox has no end to come to: somebody who has played one has visited it, S6)
                progressJson.put("status", def.kind == ScenarioDefinition.Kind.SANDBOX && "started".equals(played.status) ? "visited" : played.status);
                progressJson.put("attempts", played.attempts);
                //The version last played or, once completed, the version completed: older than the scenario's own
                // version means it has changed since
                progressJson.put("version", played.version);
                progressJson.put("firstCompleted", played.first_completed == null ? null : played.first_completed.toString());
                progressJson.put("lastPlayed", played.last_played == null ? null : played.last_played.toString());
                //(a scored puzzle's: the best score of the player's complete games, null for none)
                progressJson.put("bestScore", played.best_score);
                json.put("progress", progressJson);
            }
            scenarios.add(json);
        }

        //The files that are not in that list because a game of them cannot be started at all (a file that is not
        // HJSON, a card that was never declared, a format that does not exist), each with why.  An admin is told of
        // every public one; anybody, of their own.  Without this a scenario that has been edited into a mistake just
        // disappears from the list, and nothing says why.  'openable' is whether the authoring tool can open it all
        // the same, with what is mistaken left out (see ScenarioSalvage).
        boolean admin = player.hasType(Player.Type.ADMIN);
        List<Map<String, Object>> unreadable = new ArrayList<>();
        for (ScenarioLibrary.Entry entry : _scenarios.getAll()) {
            boolean mine = entry.owner() != null && entry.owner().equals(player.getName());
            if (entry.playable() || !((admin && entry.canonical()) || mine))
                continue;
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("path", (entry.owner() == null ? "" : "users/" + entry.owner() + "/") + entry.path());
            json.put("owner", entry.owner());
            json.put("mine", mine);
            json.put("id", entry.id());
            json.put("title", entry.def() == null ? null : entry.def().title);
            json.put("errors", entry.errors());
            json.put("openable", entry.openable() && mayAuthor(player) && (mine || admin));
            unreadable.add(json);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scenarios", scenarios);
        result.put("unreadable", unreadable);
        //Whether the server is still reading or playing through scenarios: there may be more to come, and some of
        // these may change (the page asks again in a moment)
        result.put("checking", !_scenarios.settled());
        //Whether the player may write scenarios, and the draft they have open (if they have one): {gameId, id, title,
        // over, test}
        result.put("mayAuthor", mayAuthor(player));
        result.put("authoring", mayAuthor(player) ? _authoring.currentForHall(player) : null);
        //(whether a new scenario can be kept somewhere other than among the game's own)
        result.put("ownFolder", _scenarios.hasUserFolder());
        //(and whether this player may put one among the game's own: the admins)
        result.put("mayPublish", admin);
        LotroGameMediator current = _lotroServer.getScenarioGame(player.getName());
        if (current == null) {
            result.put("current", null);
        } else {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("gameId", current.getGameId());
            json.put("id", current.getScenario().Definition().id);
            result.put("current", json);
        }
        responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
    }

    private void start(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            Player player = getResourceOwnerSafely(request);
            String id = getFormParameterSafely(postDecoder, "id");

            ScenarioLibrary.Entry entry = _scenarios.get(id);
            if (entry != null && entry.playable() && !entry.checked()) {
                writeError(responseWriter, 409, "'" + entry.def().title + "' is still being checked: it can be played in a moment.");
                return;
            }
            if (entry == null || !_scenarios.startableBy(entry, player.getName(), player.hasType(Player.Type.ADMIN))) {
                writeError(responseWriter, 404, "There is no scenario called '" + id + "'.");
                return;
            }

            //A puzzle's picks (slot id -> blueprint): every slot filled, each with a card it takes; "same" for the picks
            // of the player's last game of it (Start again).  None, for a puzzle with slots: its game is held, waiting.
            String picksText = getFormParameterSafely(postDecoder, "picks");
            boolean samePicks = "same".equals(picksText);
            Map<String, String> picks = null;
            if (!samePicks && picksText != null && !picksText.isBlank()) {
                picks = picksOf(picksText);
                if (picks == null) {
                    writeError(responseWriter, 400, "The picks are written as {\"slot\": \"blueprint\"}.");
                    return;
                }
                Map<String, String> checked = com.gempukku.lotro.scenario.SlotBounds.check(entry.def(), picks, true, _scenarios.library());
                if (!com.gempukku.lotro.scenario.SlotBounds.allFit(checked)) {
                    Map<String, Object> error = new LinkedHashMap<>();
                    error.put("error", "Not every slot has a card it takes.");
                    Map<String, String> refused = new LinkedHashMap<>();
                    checked.forEach((slot, why) -> {
                        if (why != null)
                            refused.put(slot, why);
                    });
                    error.put("refused", refused);
                    responseWriter.writeJsonResponse(400, JsonUtils.SerializeWithNulls(error));
                    return;
                }
            }

            LotroGameMediator mediator;
            try {
                mediator = _lotroServer.createScenarioGame(player, entry.def(), entry.format(), _scenarios.textFor(entry),
                        "checkpoint".equals(getFormParameterSafely(postDecoder, "from")),
                        _scenarios.campaignInfo(entry.id(), player.getName(), player.hasType(Player.Type.ADMIN)), picks, samePicks,
                        "true".equals(getFormParameterSafely(postDecoder, "briefed")),
                        "again".equals(getFormParameterSafely(postDecoder, "choose")));
            } catch (RuntimeException exp) {
                _log.error("Scenario " + id + " could not be started for " + player.getName(), exp);
                writeError(responseWriter, 500, "The scenario could not be started.");
                return;
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("gameId", mediator.getGameId());
            //Where the game picks up: the number of the checkpoint step, or null for the beginning
            result.put("resumedAt", mediator.getScenario().ResumedAt());
            //(a puzzle waiting for its picks: the page opens it in edit mode, as its info says)
            result.put("mode", mediator.getScenario().Holding() ? "edit" : "play");
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            postDecoder.destroy();
        }
    }

    /** {slot: blueprint} as the page sends it; null if it is not that. */
    private static Map<String, String> picksOf(String text) {
        try {
            Map<String, String> picks = new LinkedHashMap<>();
            com.alibaba.fastjson2.JSONObject json = com.alibaba.fastjson2.JSON.parseObject(text);
            if (json == null)
                return null;
            for (Map.Entry<String, Object> pick : json.entrySet())
                if (pick.getValue() != null && !pick.getValue().toString().isBlank())
                    picks.put(pick.getKey(), pick.getValue().toString().trim());
            return picks;
        } catch (RuntimeException exp) {
            return null;
        }
    }

    /**
     * Whether cards fit a puzzle's slots, before it is submitted (form: id, picks: {slot: blueprint}, all=true to have
     * every slot filled): {ok, picks: {slot: {fits, why, name}}}.  'why' says plainly why a card is refused; 'name' is
     * the card's.  A slot that is not in picks is not looked at unless all is asked for.
     */
    private void picks(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            Player player = getResourceOwnerSafely(request);
            String id = getFormParameterSafely(postDecoder, "id");
            ScenarioLibrary.Entry entry = _scenarios.get(id);
            if (entry == null || !_scenarios.startableBy(entry, player.getName(), player.hasType(Player.Type.ADMIN))) {
                writeError(responseWriter, 404, "There is no scenario called '" + id + "'.");
                return;
            }
            Map<String, String> picks = picksOf(getFormParameterSafely(postDecoder, "picks"));
            if (picks == null) {
                writeError(responseWriter, 400, "The picks are written as {\"slot\": \"blueprint\"}.");
                return;
            }
            Map<String, String> checked = com.gempukku.lotro.scenario.SlotBounds.check(entry.def(), picks,
                    "true".equals(getFormParameterSafely(postDecoder, "all")), _scenarios.library());
            Map<String, Object> each = new LinkedHashMap<>();
            checked.forEach((slot, why) -> {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("fits", why == null);
                one.put("why", why);
                one.put("name", picks.get(slot) == null ? null : com.gempukku.lotro.scenario.SlotBounds.nameOf(picks.get(slot), _scenarios.library()));
                each.put(slot, one);
            });
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", com.gempukku.lotro.scenario.SlotBounds.allFit(checked));
            result.put("picks", each);
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            postDecoder.destroy();
        }
    }

    /**
     * The solver of a held puzzle, in their own game (form: gameId, picks: {slot: blueprint}, every card in a slot so
     * far; a slot not named is empty): kept as the picks so far and shown to whoever watches the game
     * (LiveScenario.HoldPicks).  {ok: true}, or a 400 {error} (not their held puzzle; a card that does not fit its
     * slot, which is not kept).
     */
    private void held(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            Player player = getResourceOwnerSafely(request);
            LotroGameMediator mediator = _lotroServer.getGameById(getFormParameterSafely(postDecoder, "gameId"));
            Map<String, String> picks = picksOf(getFormParameterSafely(postDecoder, "picks"));
            if (picks == null) {
                writeError(responseWriter, 400, "The picks are written as {\"slot\": \"blueprint\"}.");
                return;
            }
            String problem = mediator == null ? "This is not a puzzle you are choosing cards for"
                    : mediator.scenarioHoldPicks(player.getName(), picks);
            Map<String, Object> held = mediator == null ? null : mediator.scenarioHeld(player.getName());
            if (held == null) {
                writeError(responseWriter, 400, problem != null ? problem : "This is not a puzzle you are choosing cards for");
                return;
            }
            //(the picks as now kept, whether or not every one was: see LiveScenario.HoldPicks)
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", problem == null);
            result.put("problem", problem);
            result.put("held", held);
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            postDecoder.destroy();
        }
    }

    private void errors(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: the caller has to be an admin themselves
        Player player = getResourceOwnerSafely(request);
        if (!player.hasType(Player.Type.ADMIN))
            throw new HttpProcessingException(403);

        List<Map<String, Object>> files = new ArrayList<>();
        for (ScenarioLibrary.Entry entry : _scenarios.getAll()) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("path", entry.path());
            json.put("owner", entry.owner());
            json.put("id", entry.id());
            json.put("playable", entry.playable());
            json.put("verified", entry.verified());
            json.put("checked", entry.checked());
            json.put("openable", entry.openable());
            json.put("errors", entry.errors());
            json.put("warnings", entry.warnings());
            json.put("report", entry.report() == null ? null : entry.report().toString());
            files.add(json);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("files", files);
        responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
    }

    /** Who may write scenarios: every player (but the bots). */
    private static boolean mayAuthor(Player player) {
        return !player.hasType(Player.Type.BOT);
    }

    /** POST /scenarios/mine/campaign: one change to one of the player's own campaigns (see the class's description). */
    private void campaign(String name, HttpPostRequestDecoder form) throws Exception {
        String campaign = getFormParameterSafely(form, "campaign");
        String scenario = getFormParameterSafely(form, "id");
        String op = getFormParameterSafely(form, "op");
        switch (op == null ? "" : op) {
            case "create" -> _shelf.createCampaign(name, getFormParameterSafely(form, "title"));
            case "rename" -> _shelf.renameCampaign(name, campaign, getFormParameterSafely(form, "title"));
            case "delete" -> _shelf.deleteCampaign(name, campaign);
            case "add" -> _shelf.addToCampaign(name, campaign, scenario);
            case "remove" -> _shelf.removeFromCampaign(name, campaign, scenario);
            case "up", "down" -> {
                int by = op.equals("up") ? -1 : 1;
                if (scenario == null)
                    _shelf.moveCampaign(name, campaign, by);
                else
                    _shelf.moveInCampaign(name, campaign, scenario, by);
            }
            default -> throw new HttpProcessingException(400);
        }
    }

    private void mine(String what, HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: a player's scenarios are their own
        Player player = getResourceOwnerSafely(request);
        if (!mayAuthor(player))
            throw new HttpProcessingException(403);
        boolean admin = player.hasType(Player.Type.ADMIN);
        String name = player.getName();
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            if (request.method() == HttpMethod.GET) {
                switch (what) {
                    case "mine" -> {
                        result.put("scenarios", _shelf.mine(name));
                        result.put("campaigns", _shelf.campaigns(name));
                        result.put("limit", ScenarioLibrary.MAX_OWN);
                        result.put("ownFolder", _scenarios.hasUserFolder());
                        result.put("authoring", _authoring.currentForHall(player));
                    }
                    case "public" -> result.put("scenarios", _shelf.publicOnes(name, admin));
                    case "mine/unlisted" -> {
                        //(the games that solved one of the player's own puzzles in a way it does not list)
                        String id = getQueryParameterSafely(new QueryStringDecoder(request.uri()), "id");
                        ScenarioLibrary.Entry entry = id == null ? null : _scenarios.get(id);
                        if (entry == null || entry.owner() == null || !entry.owner().equals(name))
                            throw new HttpProcessingException(404);
                        result.put("runs", _runLog.unlistedRuns(entry.id(), 100));
                    }
                    default -> throw new HttpProcessingException(404);
                }
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
                return;
            }
            if (request.method() != HttpMethod.POST)
                throw new HttpProcessingException(404);
            HttpPostRequestDecoder form = new HttpPostRequestDecoder(request);
            try {
                String path = getFormParameterSafely(form, "path");
                switch (what) {
                    case "mine/copy" -> copied(result, _shelf.copy(name, path));
                    case "mine/copyPublic" -> copied(result, _shelf.copyPublic(name, getFormParameterSafely(form, "id"), admin));
                    case "mine/delete" -> _shelf.delete(name, path);
                    case "mine/campaign" -> campaign(name, form);
                    case "mine/submit" -> {
                        //(submitting closes a draft of it that is open in the authoring tool: not one with changes in it)
                        if (path != null && _authoring.unsavedOn(name, path))
                            throw new ScenarioShelf.ShelfException("You have it open in the authoring tool, with changes that have not been saved.  "
                                    + "Save them (what is submitted is what is saved), or close the draft, first.");
                        _shelf.submit(name, path);
                    }
                    default -> throw new HttpProcessingException(404);
                }
                result.put("ok", true);
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
            } finally {
                form.destroy();
            }
        } catch (ScenarioShelf.ShelfException exp) {
            writeError(responseWriter, 400, exp.getMessage());
        } catch (HttpProcessingException exp) {
            throw exp;
        } catch (RuntimeException exp) {
            _log.error("My Scenarios could not " + what + " for " + name, exp);
            writeError(responseWriter, 500, "That went wrong on the server: " + exp);
        }
    }

    private static void copied(Map<String, Object> result, ScenarioLibrary.Entry entry) {
        result.put("id", entry.id());
        result.put("path", entry.path());
    }

    private void admin(String what, HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: the caller has to be an admin themselves
        Player player = getResourceOwnerSafely(request);
        if (!player.hasType(Player.Type.ADMIN))
            throw new HttpProcessingException(403);
        String name = player.getName();
        try {
            Map<String, Object> result = new LinkedHashMap<>();
            if (request.method() == HttpMethod.GET && what.equals("admin/unlisted")) {
                String id = getQueryParameterSafely(new QueryStringDecoder(request.uri()), "id");
                if (id == null || id.isBlank())
                    throw new HttpProcessingException(404);
                result.put("runs", _runLog.unlistedRuns(id, 100));
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
                return;
            }
            if (request.method() == HttpMethod.GET) {
                if (!what.equals("admin"))
                    throw new HttpProcessingException(404);
                QueryStringDecoder query = new QueryStringDecoder(request.uri());
                Integer limit = null;
                try {
                    String asked = getQueryParameterSafely(query, "limit");
                    limit = asked == null ? null : Integer.parseInt(asked);
                } catch (NumberFormatException ignored) {
                }
                Map<String, Object> state = _shelf.adminState(limit == null ? 100 : Math.max(1, limit), name);
                //(the draft the admin has open in the authoring tool, which opening another drops)
                state.put("authoring", _authoring.currentForHall(player));
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(state));
                return;
            }
            if (request.method() != HttpMethod.POST)
                throw new HttpProcessingException(404);
            HttpPostRequestDecoder form = new HttpPostRequestDecoder(request);
            try {
                String owner = getFormParameterSafely(form, "owner");
                String path = getFormParameterSafely(form, "path");
                String id = getFormParameterSafely(form, "id");
                switch (what) {
                    case "admin/approve" -> copied(result, _shelf.approve(owner, path, name));
                    case "admin/reject" -> _shelf.reject(owner, path, getFormParameterSafely(form, "feedback"), name);
                    case "admin/disable" -> _shelf.disable(id, !"false".equals(getFormParameterSafely(form, "disabled")));
                    case "admin/delete" -> _shelf.deletePublic(path, name);
                    //(over the admin's own copy of it, if they have one and say so; another copy otherwise)
                    case "admin/edit" -> copied(result, "overwrite".equals(getFormParameterSafely(form, "copy"))
                            ? _shelf.overwriteCopy(name, id, true) : _shelf.copyPublic(name, id, true));
                    case "admin/restore" -> {
                        ScenarioLibrary.Entry entry = _shelf.restore(getFormParameterSafely(form, "key"), name);
                        if (entry != null)
                            copied(result, entry);
                    }
                    case "admin/settle" -> _shelf.settle(path, "repository".equals(getFormParameterSafely(form, "take")), name);
                    default -> throw new HttpProcessingException(404);
                }
                result.put("ok", true);
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
            } finally {
                form.destroy();
            }
        } catch (ScenarioShelf.ShelfException exp) {
            writeError(responseWriter, 400, exp.getMessage());
        } catch (HttpProcessingException exp) {
            throw exp;
        } catch (RuntimeException exp) {
            _log.error("Scenario Admin could not " + what + " for " + name, exp);
            writeError(responseWriter, 500, "That went wrong on the server: " + exp);
        }
    }

    private void author(String what, HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: a draft is its author's own
        Player player = getResourceOwnerSafely(request);
        if (!mayAuthor(player))
            throw new HttpProcessingException(403);
        boolean admin = player.hasType(Player.Type.ADMIN);

        try {
            if (request.method() == HttpMethod.GET) {
                QueryStringDecoder query = new QueryStringDecoder(request.uri());
                Map<String, Object> result = new LinkedHashMap<>();
                switch (what) {
                    case "state" -> result = _authoring.state(player);
                    case "source" -> result.put("source", _authoring.source(player));
                    case "cards" -> result.put("cards", _authoring.findCards(getQueryParameterSafely(query, "q"),
                            "true".equals(getQueryParameterSafely(query, "sites"))));
                    case "images" -> result.put("images", _authoring.images());
                    //(whether a filter is a bound a slot can be given, as strictly as saving it: {ok, why, total})
                    case "bound" -> result = _search.bound(getQueryParameterSafely(query, "filter"), getQueryParameterSafely(query, "pool"));
                    default -> throw new HttpProcessingException(404);
                }
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
                return;
            }
            if (request.method() != HttpMethod.POST)
                throw new HttpProcessingException(404);

            HttpPostRequestDecoder form = new HttpPostRequestDecoder(request);
            try {
                Map<String, Object> result;
                switch (what) {
                    case "open" -> result = "true".equals(getFormParameterSafely(form, "new"))
                            ? _authoring.create(player, getFormParameterSafely(form, "id"), getFormParameterSafely(form, "title"),
                                    "true".equals(getFormParameterSafely(form, "canonical")), admin)
                            : _authoring.open(player, getFormParameterSafely(form, "id"), admin);
                    case "edit" -> result = _authoring.edit(player, getFormParameterSafely(form, "patch"), number(form, "goto"));
                    case "goto" -> {
                        Integer step = number(form, "step");
                        Integer sub = number(form, "sub");
                        result = _authoring.goTo(player, step == null ? 1 : step, sub == null ? 0 : sub);
                    }
                    case "answer" -> result = "true".equals(getFormParameterSafely(form, "least"))
                            ? _authoring.answer(player, null, "true".equals(getFormParameterSafely(form, "record")))
                            : _authoring.answer(player, getFormParameterSafely(form, "term"), !"false".equals(getFormParameterSafely(form, "record")));
                    case "do" -> result = _authoring.apply(player, getFormParameterSafely(form, "op"), "true".equals(getFormParameterSafely(form, "setup")));
                    case "alias" -> result = _authoring.renameCard(player, getFormParameterSafely(form, "from"), getFormParameterSafely(form, "to"));
                    case "here" -> result = _authoring.stepHere(player);
                    case "before" -> result = _authoring.stepBefore(player);
                    case "retake" -> result = _authoring.retake(player);
                    case "settings" -> {
                        String way = getFormParameterSafely(form, "way");
                        List<String> names = null;
                        if (way != null) {
                            names = new ArrayList<>();
                            for (String name : way.split(","))
                                if (!name.isBlank())
                                    names.add(name.trim());
                        }
                        result = _authoring.settings(player, flag(form, "recording"), flag(form, "askOpponent"), names,
                                "true".equals(getFormParameterSafely(form, "seenLeftOut")));
                    }
                    case "save" -> {
                        String path = getFormParameterSafely(form, "path");
                        boolean canonical = "true".equals(getFormParameterSafely(form, "canonical"));
                        String as = getFormParameterSafely(form, "as");
                        result = "copy".equals(as) ? _authoring.saveAs(player, path, canonical, admin)
                                : "rename".equals(as) ? _authoring.rename(player, path, canonical, admin)
                                : _authoring.save(player, path, canonical, admin);
                    }
                    case "submit" -> {
                        String path = _authoring.submitting(player);
                        try {
                            _shelf.submit(player.getName(), path);
                        } catch (ScenarioShelf.ShelfException exp) {
                            throw new ScenarioAuthoring.AuthoringException(exp.getMessage());
                        }
                        //(submitting closes the draft: what it answers is that it is gone)
                        result = new LinkedHashMap<>();
                        result.put("ok", true);
                        result.put("submitted", path);
                    }
                    case "left" -> {
                        _authoring.left(player);
                        result = new LinkedHashMap<>();
                        result.put("ok", true);
                    }
                    case "check" -> result = _authoring.check(player);
                    case "solution" -> result = _authoring.solution(player, getFormParameterSafely(form, "op"), getFormParameterSafely(form, "name"),
                            getFormParameterSafely(form, "picks"));
                    case "offscript" -> result = _authoring.offScript(player);
                    case "test" -> {
                        Integer step = number(form, "step");
                        result = _authoring.test(player, step == null ? 1 : step);
                    }
                    case "resume" -> result = _authoring.resume(player);
                    case "close" -> {
                        _authoring.close(player);
                        result = new LinkedHashMap<>();
                        result.put("ok", true);
                    }
                    default -> throw new HttpProcessingException(404);
                }
                responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
            } finally {
                form.destroy();
            }
        } catch (ScenarioAuthoring.AuthoringException exp) {
            writeError(responseWriter, 400, exp.getMessage());
        } catch (HttpProcessingException exp) {
            throw exp;
        } catch (RuntimeException exp) {
            _log.error("The authoring tool could not " + what + " for " + player.getName(), exp);
            writeError(responseWriter, 500, "That went wrong on the server: " + exp);
        }
    }

    /**
     * The hidden piles a scripted game lets the person playing it look in (see the class's description); the caller has
     * to be that person.
     */
    private void piles(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: what the piles hold is the person's alone to see
        Player player = getResourceOwnerSafely(request);
        LotroGameMediator mediator = _lotroServer.getGameById(getQueryParameterSafely(new QueryStringDecoder(request.uri()), "gameId"));
        Map<String, Object> piles = mediator == null ? null : mediator.scenarioPiles(player.getName());
        if (piles == null) {
            writeError(responseWriter, 404, "This is not a game you are playing that lets you look in its hidden piles.");
            return;
        }
        responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(piles));
    }

    /** A sandbox's calls (see the class's description).  The caller has to be the person playing it. */
    private void sandbox(String what, HttpRequest request, ResponseWriter responseWriter) throws Exception {
        //Not on behalf of anybody else: a sandbox is its player's own
        Player player = getResourceOwnerSafely(request);
        if (request.method() == HttpMethod.GET) {
            if (!what.equals("state"))
                throw new HttpProcessingException(404);
            LotroGameMediator mediator = _lotroServer.getGameById(getQueryParameterSafely(new QueryStringDecoder(request.uri()), "gameId"));
            Map<String, Object> state = mediator == null ? null : mediator.sandboxState(player.getName());
            if (state == null) {
                writeError(responseWriter, 404, "This is not a sandbox you are playing.");
                return;
            }
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(state));
            return;
        }
        if (request.method() != HttpMethod.POST)
            throw new HttpProcessingException(404);
        HttpPostRequestDecoder form = new HttpPostRequestDecoder(request);
        try {
            LotroGameMediator mediator = _lotroServer.getGameById(getFormParameterSafely(form, "gameId"));
            //(the flip is an author's at the table too, whose game is no sandbox)
            boolean flip = what.equals("flip") && mediator != null && mediator.getScenario() != null && mediator.getScenario().CanFlip();
            if (mediator == null || mediator.getScenario() == null || !mediator.getScenario().HumanPlayer().equals(player.getName())
                    || (mediator.getScenario().Sandbox() == null && !flip)) {
                writeError(responseWriter, 404, "This is not a sandbox you are playing.");
                return;
            }
            if (what.equals("reset")) {
                reset(player, mediator, responseWriter);
                return;
            }
            String problem = switch (what) {
                case "stop" -> mediator.sandboxStop(player.getName());
                case "start" -> mediator.sandboxStart(player.getName());
                case "edit" -> {
                    String ops = getFormParameterSafely(form, "ops");
                    yield ops == null ? "Say what to change: ops, a list of edits" : mediator.sandboxEdit(player.getName(), ops);
                }
                case "otherSeat" -> mediator.sandboxOtherSeat(player.getName(), getFormParameterSafely(form, "to"));
                case "flip" -> mediator.sandboxFlip(player.getName(), getFormParameterSafely(form, "seat"));
                default -> throw new HttpProcessingException(404);
            };
            if (problem != null) {
                writeError(responseWriter, 400, problem);
                return;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            if (what.equals("flip"))
                result.put("seat", mediator.getScenario().Looking().key());
            //(null for an author's game, which is no sandbox)
            result.put("state", mediator.sandboxState(player.getName()));
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            form.destroy();
        }
    }

    /** A fresh game of the sandbox the player is in, as it opened: the same file, from its beginning. */
    private void reset(Player player, LotroGameMediator mediator, ResponseWriter responseWriter) throws Exception {
        ScenarioDefinition def = mediator.getScenario().Definition();
        //(the library's entry for it: the very definition, or failing that, if the file was read again, the same scenario)
        ScenarioLibrary.Entry found = null;
        for (ScenarioLibrary.Entry entry : _scenarios.getAll())
            if (entry.def() == def)
                found = entry;
        if (found == null)
            for (ScenarioLibrary.Entry entry : _scenarios.getAll())
                if (found == null && entry.def() != null && entry.def().id.equals(def.id) && entry.playable()
                        && _scenarios.startableBy(entry, player.getName(), player.hasType(Player.Type.ADMIN)))
                    found = entry;
        if (found == null || !_scenarios.startableBy(found, player.getName(), player.hasType(Player.Type.ADMIN))) {
            writeError(responseWriter, 404, "This sandbox is no longer offered.");
            return;
        }
        LotroGameMediator fresh;
        try {
            //(Reset is the sandbox started again from its page, whose opening has been read there)
            fresh = _lotroServer.createScenarioGame(player, found.def(), found.format(), _scenarios.textFor(found), false,
                    _scenarios.campaignInfo(found.id(), player.getName(), player.hasType(Player.Type.ADMIN)), null, false, true);
        } catch (RuntimeException exp) {
            _log.error("Sandbox " + def.id + " could not be reset for " + player.getName(), exp);
            writeError(responseWriter, 500, "The sandbox could not be started again.");
            return;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("gameId", fresh.getGameId());
        responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
    }

    /** Cards found with the deck builder's filter, for any logged-in player (ScenarioCardSearch). */
    private void search(HttpRequest request, ResponseWriter responseWriter) throws Exception {
        QueryStringDecoder query = new QueryStringDecoder(request.uri());
        getResourceOwnerSafely(request);
        int start = 0, count = 50;
        try {
            String asked = getQueryParameterSafely(query, "start");
            start = asked == null ? 0 : Integer.parseInt(asked.trim());
            asked = getQueryParameterSafely(query, "count");
            count = asked == null ? 50 : Integer.parseInt(asked.trim());
        } catch (NumberFormatException exp) {
            writeError(responseWriter, 400, "start and count are numbers");
            return;
        }
        String pool = getQueryParameterSafely(query, "pool");
        String bound = getQueryParameterSafely(query, "bound");
        boolean strict = "true".equals(getQueryParameterSafely(query, "strict"));
        if (pool == null && bound == null && !strict) {
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(_search.search(getQueryParameterSafely(query, "filter"), start, count)));
            return;
        }
        //Kept inside a bound that cannot be widened: the pool, the bound and the typed filter each searched with by itself
        try {
            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(_search.search(getQueryParameterSafely(query, "filter"), pool, bound, strict, start, count)));
        } catch (ScenarioCardSearch.Refused exp) {
            writeError(responseWriter, 400, exp.getMessage());
        }
    }

    private Integer number(HttpPostRequestDecoder form, String name) throws Exception {
        String value = getFormParameterSafely(form, name);
        if (value == null || value.isBlank())
            return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException exp) {
            return null;
        }
    }

    private Boolean flag(HttpPostRequestDecoder form, String name) throws Exception {
        String value = getFormParameterSafely(form, name);
        return value == null || value.isBlank() ? null : Boolean.valueOf(value.trim());
    }

    private static void writeError(ResponseWriter responseWriter, int status, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("error", message);
        responseWriter.writeJsonResponse(status, JsonUtils.SerializeWithNulls(error));
    }
}
