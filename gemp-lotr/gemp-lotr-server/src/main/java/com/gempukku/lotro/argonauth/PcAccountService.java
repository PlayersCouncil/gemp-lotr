package com.gempukku.lotro.argonauth;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONWriter;
import com.gempukku.lotro.argonauth.ArgonauthClient.Assertion;
import com.gempukku.lotro.argonauth.ArgonauthClient.SignIn;
import com.gempukku.lotro.db.LoginInvalidException;
import com.gempukku.lotro.db.PlayerArgonauthDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.hall.HallServer;
import com.gempukku.lotro.service.LoggedUserHolder;
import com.gempukku.lotro.service.LoggedUserHolder.PcAccount;
import com.gempukku.lotro.service.LoggedUserHolder.PendingSignIn;
import com.gempukku.lotro.service.LoggedUserHolder.Session;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * What a PC account does in Gemp: sign in, and enter, create and link aliases (PC-ACCOUNT.md, which is the
 * contract for every answer here). The request handler turns these into HTTP and nothing more.
 *
 * Almost everything here may wait on Argonauth, and none of it is called on one of the server's IO threads.
 */
public class PcAccountService {
    private static final Logger _log = LogManager.getLogger(PcAccountService.class);

    /** The Angular app, which every landing is a place in. */
    public static final String APP = "/gemp-lotr/ng";
    /** As the app's own isReturnPath: a path inside the app and nothing that could lead out of it. */
    private static final Pattern APP_PATH = Pattern.compile("^/(?!/)[A-Za-z0-9_\\-/?=&%.+]{1,200}$");

    /** Aliases one PC account may create in an hour. Argonauth takes 20 links an hour from a person, creating and linking together. */
    static final int CREATED_PER_HOUR = 10;
    private static final long HOUR_MILLIS = 1000L * 60 * 60;

    /** Password guesses, counted the same way wherever a Gemp password is tried. */
    public interface Attempts {
        boolean isBlocked(String name, String ip, long now);

        void failed(String name, String ip, long now);

        void succeeded(String name, String ip, long now);
    }

    /** An action that is refused: the HTTP status and the `error` of PC-ACCOUNT.md. */
    public static class Refusal extends Exception {
        private final int _status;

        public Refusal(int status, String error) {
            super(error);
            _status = status;
        }

        public int getStatus() {
            return _status;
        }

        public String toJson() {
            JSONObject json = new JSONObject();
            json.put("error", getMessage());
            return json.toJSONString();
        }
    }

    public record Alias(int id, String name, boolean current, boolean busy) {
    }

    /** `GET /session`: who a browser is, as far as PC accounts go. */
    public record View(String mode, String player, String pcAccountName, String manageUrl, boolean fresh,
                       Boolean linked, List<Alias> aliases, String blockedBy) {
        public String toJson() {
            JSONObject json = new JSONObject(new LinkedHashMap<>());
            json.put("mode", mode);
            json.put("player", player);
            if (pcAccountName == null) {
                json.put("pcAccount", null);
            } else {
                JSONObject pcAccount = new JSONObject(new LinkedHashMap<>());
                pcAccount.put("name", pcAccountName);
                pcAccount.put("manageUrl", manageUrl);
                pcAccount.put("fresh", fresh);
                json.put("pcAccount", pcAccount);
            }
            json.put("linked", linked);
            JSONArray list = new JSONArray();
            for (Alias alias : aliases) {
                JSONObject item = new JSONObject(new LinkedHashMap<>());
                item.put("id", alias.id());
                item.put("name", alias.name());
                item.put("current", alias.current());
                item.put("busy", alias.busy());
                list.add(item);
            }
            json.put("aliases", list);
            json.put("blockedBy", blockedBy);
            return json.toJSONString(JSONWriter.Feature.WriteMapNullValue);
        }
    }

    /** Where a sign-in ends: the session to give the browser (null to leave its cookie alone) and where to send it. */
    public record Landing(Session session, String location) {
    }

    private final ArgonauthConfig _config;
    private final ArgonauthClient _client;
    private final PlayerDAO _playerDao;
    private final PlayerArgonauthDAO _linkDao;
    private final LoggedUserHolder _sessions;
    private final Predicate<String> _busy;
    private final Leaving _leaving;
    private final Attempts _attempts;
    private final LongSupplier _clock;
    private final Map<String, Deque<Long>> _created = new ConcurrentHashMap<>();

    /**
     * @param client null in test mode, where nothing here reaches for it
     * @param busy    whether the player of this name is at a table, in a queue, in a running tournament or in a game
     * @param leaving what the hall does about a player who logs out
     */
    public PcAccountService(ArgonauthConfig config, ArgonauthClient client, PlayerDAO playerDao,
                            PlayerArgonauthDAO linkDao, LoggedUserHolder sessions, Predicate<String> busy,
                            Leaving leaving, Attempts attempts, LongSupplier clock) {
        _config = config;
        _client = client;
        _playerDao = playerDao;
        _linkDao = linkDao;
        _sessions = sessions;
        _busy = busy;
        _leaving = leaving;
        _attempts = attempts;
        _clock = clock;
    }

    public ArgonauthConfig getConfig() {
        return _config;
    }

    // ---- who this browser is

    public View view(Session session) throws SQLException {
        String mode = _config.mode().name().toLowerCase(Locale.ROOT);
        String playerName = session == null ? null : session.getPlayer();
        PcAccount pcAccount = !_config.enabled() || session == null ? null : session.getPcAccount();
        Boolean linked = null;
        if (playerName != null) {
            Player player = _playerDao.getPlayer(playerName);
            linked = _config.enabled() && player != null && _linkDao.getSub(player.getId()) != null;
        }
        if (pcAccount == null)
            return new View(mode, playerName, null, null, false, linked, List.of(), null);

        List<Alias> aliases = new ArrayList<>();
        for (Player alias : aliasesOf(pcAccount.sub()))
            aliases.add(new Alias(alias.getId(), alias.getName(), alias.getName().equals(playerName), _busy.test(alias.getName())));
        // The gate is this browser's own: the alias it plays, while that alias is in the middle of something.
        String blockedBy = playerName != null && _busy.test(playerName) ? playerName : null;
        return new View(mode, playerName, pcAccount.name(), _config.issuer() + "/", pcAccount.isFresh(_clock.getAsLong()),
                linked, aliases, blockedBy);
    }

    /** The accounts this PC account owns by Gemp's copy, by name. */
    private List<Player> aliasesOf(String sub) throws SQLException {
        List<Player> aliases = new ArrayList<>();
        for (int playerId : _linkDao.getPlayerIds(sub)) {
            Player player = _playerDao.getPlayer(playerId);
            if (player != null)
                aliases.add(player);
        }
        aliases.sort((one, other) -> one.getName().compareToIgnoreCase(other.getName()));
        return aliases;
    }

    // ---- signing in

    /**
     * Starts a sign-in for this session and returns Argonauth's address to send the browser to.
     *
     * @param then       "link" or "create": land on the alias list with that form open. Anything else is a plain sign-in
     * @param returnPath a place in the app to go to once an alias is entered; anything else is dropped
     */
    public String startSignIn(Session session, String then, String returnPath) throws ArgonauthException {
        return startSignIn(session, then, returnPath, false);
    }

    /** As above; with `signUp`, Argonauth is asked for its sign-up page: Register PC Account. */
    public String startSignIn(Session session, String then, String returnPath, boolean signUp) throws ArgonauthException {
        return begin(session, then != null && List.of("link", "create").contains(then) ? then : "", returnPath, signUp);
    }

    /**
     * Connect PC Account: starts the sign-in that links the account this browser is logged in to, by its password,
     * to the PC account that then signs in. Returns Argonauth's address to send the browser to.
     *
     * The password is asked for again here. A browser that is merely logged in (a shared computer, a borrowed
     * cookie) must not be able to make the account somebody's for good, and nothing another site can send a
     * browser to (a link, a form) starts this.
     */
    public String startConnect(Session session, String password, String remoteIp) throws Refusal, SQLException {
        String playing = session == null ? null : session.getPlayer();
        // Only a password login connects. A PC account's own aliases are linked already, and one it has lost
        // (an admin's unlink) is not to be taken back this way.
        if (playing == null || session.getPcAccount() != null)
            throw new Refusal(403, "not-allowed");
        proveByPassword(playing, password, remoteIp);
        try {
            return begin(session, "connect", null, false);
        } catch (ArgonauthException exp) {
            _log.warn("A PC sign-in could not be started (" + exp.getReason() + "): " + exp.getMessage());
            throw new Refusal(503, "unavailable");
        }
    }

    private String begin(Session session, String purpose, String returnPath, boolean signUp) throws ArgonauthException {
        String state = ArgonauthClient.randomToken();
        String nonce = ArgonauthClient.randomToken();
        String codeVerifier = ArgonauthClient.randomToken();
        String address = _client.signInAddress(state, nonce, codeVerifier, signUp);
        session.setPending(new PendingSignIn(state, nonce, codeVerifier, purpose,
                isAppPath(returnPath) ? returnPath : "", _clock.getAsLong()));
        return address;
    }

    /**
     * The player `name` is, proved by its password, with guesses counted as at the login form. An account without
     * a password proves nothing by one, and an account that cannot log in is not proved by logging in. Neither is
     * told apart from a wrong password.
     */
    private Player proveByPassword(String name, String password, String remoteIp) throws Refusal, SQLException {
        long now = _clock.getAsLong();
        if (_attempts.isBlocked(name, remoteIp, now))
            throw new Refusal(429, "slow-down");
        Player player = name.isEmpty() || password == null || password.isEmpty() ? null : _playerDao.loginUser(name, password);
        if (player == null || player.getPassword() == null || player.getPassword().isEmpty() || !player.hasType(Player.Type.USER)) {
            _attempts.failed(name, remoteIp, now);
            throw new Refusal(401, "bad-credentials");
        }
        _attempts.succeeded(name, remoteIp, now);
        return player;
    }

    static boolean isAppPath(String path) {
        // No ".." either: the browser would resolve it, and "/../../x" is a place on this site outside the app.
        return path != null && APP_PATH.matcher(path).matches() && !path.startsWith("/login") && !path.contains("..");
    }

    /**
     * Argonauth's answer to a sign-in this session started. Never throws: whatever happens, the browser is sent
     * somewhere in the app that can say what happened.
     */
    public Landing completeSignIn(Session session, String code, String state, String error, String remoteIp) {
        if (session == null)
            return new Landing(null, APP + "/login?pc=failed");
        // The answer is taken once and only by the session that asked: a `state` from anywhere else finds nothing.
        PendingSignIn pending = session.takePending(state, _clock.getAsLong());
        if (pending == null)
            return new Landing(null, APP + "/login?pc=failed");
        // Connecting was started from My Account, and whatever comes of it is said there.
        boolean connecting = pending.then().equals("connect");
        String page = APP + (connecting ? "/account" : "/login");
        String failed = page + "?pc=failed";
        if (error != null && !error.isEmpty())
            return new Landing(null, error.equals("access_denied") ? page + "?pc=cancelled" : failed);
        if (code == null || code.isEmpty())
            return new Landing(null, failed);

        try {
            SignIn signIn = _client.completeSignIn(code, pending.codeVerifier(), pending.nonce());
            PcAccount pcAccount = new PcAccount(signIn.sub(), signIn.displayName(), signIn.accessToken(),
                    signIn.tokenExpiresAt(), signIn.idToken());

            // What Argonauth says this person owns replaces whatever Gemp thought.
            Map<Integer, String> owned = takeLinks(signIn.sub(), signIn.links(), session);

            Player playing = session.getPlayer() == null ? null : _playerDao.getPlayer(session.getPlayer());
            if (connecting) {
                // Still the password login that gave its password to start this (startConnect).
                if (playing == null || session.getPcAccount() != null)
                    return new Landing(null, failed);
                if (!owned.containsKey(playing.getId())) {
                    Assertion assertion = _client.assertLink(signIn.accessToken(), playing.getId(), playing.getName(), "password");
                    // The session stays a password login: it is not handed a PC account that does not own its alias.
                    if (assertion == Assertion.LINKED_ELSEWHERE)
                        return new Landing(null, APP + "/account?pc=linked-elsewhere");
                    if (assertion != Assertion.LINKED)
                        return new Landing(null, failed);
                    _linkDao.setLink(playing.getId(), signIn.sub(), "password");
                    putDownElsewhere(playing.getName(), signIn.sub(), session);
                }
                session.setPcAccount(pcAccount);
                return new Landing(_sessions.renew(session), APP + "/account?pc=connected");
            }

            // The session is this PC account's now. An alias it was playing stays only if it is one of theirs.
            if (playing == null || !owned.containsKey(playing.getId()))
                session.setPlayer(null);
            session.setPcAccount(pcAccount);
            Session renewed = _sessions.renew(session);

            // Wherever it lands on the list, the place the sign-in was asked from goes along, for after an alias is entered.
            String andBack = pending.returnPath().isEmpty() ? ""
                    : "&return=" + java.net.URLEncoder.encode(pending.returnPath(), java.nio.charset.StandardCharsets.UTF_8);
            if (pending.then().equals("link") || pending.then().equals("create"))
                return new Landing(renewed, APP + "/login?open=" + pending.then() + andBack);
            // Nothing to enter yet (a PC account just registered, most of all): straight to making one
            // (Ketura, 2026-11-24). The list is there round the form, with linking an old account beside it.
            if (owned.isEmpty())
                return new Landing(renewed, APP + "/login?open=create" + andBack);

            // With one alias there is nothing to choose: straight in. Argonauth has just said it is theirs.
            if (owned.size() == 1) {
                Player only = _playerDao.getPlayer(owned.keySet().iterator().next());
                try {
                    play(renewed, only, remoteIp);
                    return new Landing(renewed, APP + (pending.returnPath().isEmpty() ? "/hall" : pending.returnPath()));
                } catch (Refusal refusal) {
                    // Banned: the list will say so when it is tried.
                }
            }
            return new Landing(renewed, APP + "/login");
        } catch (ArgonauthException exp) {
            _log.warn("A PC sign-in failed (" + exp.getReason() + "): " + exp.getMessage());
            return new Landing(null, failed);
        } catch (Exception exp) {
            _log.error("A PC sign-in failed", exp);
            return new Landing(null, failed);
        }
    }

    // ---- the alias list's actions

    public View enter(Session session, int playerId, String remoteIp) throws Refusal, SQLException {
        PcAccount pcAccount = pcAccountOf(session);
        Player player = _playerDao.getPlayer(playerId);
        if (player == null)
            throw new Refusal(403, "not-linked");

        // Gemp's copy only draws the list. Whether this account is theirs is Argonauth's to say, every time: an
        // admin's unlink there is not sent here.
        ArgonauthClient.Owner owner;
        try {
            owner = _client.ownerOf(playerId);
        } catch (ArgonauthException exp) {
            _log.warn("Argonauth could not be asked who owns player " + playerId + " (" + exp.getReason() + "): " + exp.getMessage());
            throw new Refusal(503, "unavailable");
        }
        String copy = _linkDao.getSub(playerId);
        if (owner == null) {
            if (copy != null)
                _linkDao.removeLink(playerId);
            throw new Refusal(403, "not-linked");
        }
        if (!owner.sub().equals(copy)) {
            _linkDao.setLink(playerId, owner.sub(), owner.proof());
            putDownElsewhere(player.getName(), owner.sub(), session);
        }
        if (!owner.sub().equals(pcAccount.sub()))
            throw new Refusal(403, "not-linked");
        if (!owner.active()) {
            // switched off or erased at Argonauth, and its call about that has not come (yet): as if it had
            switchedOff(pcAccount.sub());
            throw new Refusal(401, "no-pc-account");
        }

        leavingIsAllowed(session, player.getName());
        play(session, player, remoteIp);
        return view(session);
    }

    /**
     * The switching gate (Ketura, 2026-11-23): a browser does not leave the alias it is playing for another while
     * that alias sits at a table, in a queue, in a running tournament or in a game. It is this browser's alone:
     * what the PC account's other aliases are doing elsewhere does not come into it, since playing oneself with two
     * of one's own accounts, in two browsers, is a thing people do. Logging out is never gated.
     *
     * @param to the alias being entered, or null for one about to be created
     */
    private void leavingIsAllowed(Session session, String to) throws Refusal {
        String playing = session.getPlayer();
        if (playing != null && !playing.equals(to) && _busy.test(playing))
            throw new Refusal(409, "busy");
    }

    /** The checks a password login makes, and then the session plays as this player. */
    private void play(Session session, Player asked, String remoteIp) throws Refusal, SQLException {
        // Read again: Argonauth may have been waited on since `asked` was, and a ban may have landed meanwhile.
        Player player = _playerDao.getPlayer(asked.getId());
        if (player == null || !player.hasType(Player.Type.USER) || player.isTemporarilyBannedAt(new Date(_clock.getAsLong())))
            throw new Refusal(403, "banned");
        session.setPlayer(player.getName());
        _playerDao.updateLastLoginIp(player.getName(), remoteIp);
    }

    public View create(Session session, String name, String remoteIp) throws Refusal, SQLException {
        PcAccount pcAccount = freshPcAccountOf(session);
        // A new alias is entered at once, which is a switch like any other.
        leavingIsAllowed(session, null);
        long now = _clock.getAsLong();
        Deque<Long> created = _created.computeIfAbsent(pcAccount.sub(), sub -> new ArrayDeque<>());
        // The place in the hour is taken before anything is waited on, and given back if nothing comes of it:
        // any number asking at once still get ten between them.
        synchronized (created) {
            while (!created.isEmpty() && created.peekFirst() <= now - HOUR_MILLIS)
                created.removeFirst();
            if (created.size() >= CREATED_PER_HOUR)
                throw new Refusal(429, "slow-down");
            created.addLast(now);
        }
        boolean made = false;
        try {
            View view = createReserved(session, pcAccount, name, remoteIp);
            made = true;
            return view;
        } finally {
            if (!made) {
                synchronized (created) {
                    created.removeLastOccurrence(now);
                }
            }
        }
    }

    private View createReserved(Session session, PcAccount pcAccount, String name, String remoteIp) throws Refusal, SQLException {
        Player player;
        try {
            player = _playerDao.registerAlias(name == null ? "" : name.trim(), remoteIp);
        } catch (LoginInvalidException exp) {
            throw new Refusal(400, "invalid-name");
        }
        if (player == null)
            throw new Refusal(409, "name-taken");

        Refusal refusal;
        try {
            Assertion assertion = _client.assertLink(pcAccount.accessToken(), player.getId(), player.getName(), "created");
            refusal = switch (assertion) {
                case LINKED -> null;
                case TOKEN_LAPSED -> new Refusal(401, "reauth");
                case RATE_LIMITED -> new Refusal(429, "slow-down");
                case LINKED_ELSEWHERE -> {
                    // An account made a moment ago cannot be anybody's, unless this Gemp's ids are another Gemp's
                    // too: a test server pointed at an Argonauth that is not its own.
                    _log.error("Argonauth says the new player " + player.getId() + " already belongs to someone:"
                            + " is this Gemp registered at an Argonauth that another Gemp uses?");
                    yield new Refusal(503, "unavailable");
                }
            };
        } catch (ArgonauthException exp) {
            _log.warn("A new alias could not be recorded at Argonauth (" + exp.getReason() + "): " + exp.getMessage());
            refusal = new Refusal(503, "unavailable");
            // No answer is not a no: Argonauth may have recorded the link and the answer been lost. Ask before
            // taking the account back, or Argonauth is left with a link to an account that is gone.
            try {
                ArgonauthClient.Owner owner = _client.ownerOf(player.getId());
                if (owner != null && owner.sub().equals(pcAccount.sub()))
                    refusal = null;
            } catch (ArgonauthException again) {
                _log.error("Player " + player.getId() + " (" + player.getName() + ") is being taken back unrecorded, and Argonauth"
                        + " cannot be asked whether it recorded the link after all. If it did, unlink gemp " + player.getId() + " there.");
            }
        }
        if (refusal != null) {
            // Unrecorded, nobody could ever enter it: the name goes back.
            _playerDao.removeUnusedAlias(player.getId());
            throw refusal;
        }

        _linkDao.setLink(player.getId(), pcAccount.sub(), "created");
        play(session, player, remoteIp);
        return view(session);
    }

    public View link(Session session, String login, String password, String remoteIp) throws Refusal, SQLException {
        PcAccount pcAccount = freshPcAccountOf(session);
        String name = login == null ? "" : login.trim();
        // An account a PC account has claimed is not to be had by its password, right or wrong: the password is not
        // even looked at, so nothing can be learned about it here either.
        String claimedBy = name.isEmpty() ? null : claimedBy(name);
        if (claimedBy != null) {
            if (claimedBy.equals(pcAccount.sub()))
                return view(session);
            throw new Refusal(409, "linked-elsewhere");
        }
        Player player = proveByPassword(name, password, remoteIp);

        Assertion assertion;
        try {
            assertion = _client.assertLink(pcAccount.accessToken(), player.getId(), player.getName(), "password");
        } catch (ArgonauthException exp) {
            _log.warn("A link could not be recorded at Argonauth (" + exp.getReason() + "): " + exp.getMessage());
            throw new Refusal(503, "unavailable");
        }
        switch (assertion) {
            case LINKED -> {
                _linkDao.setLink(player.getId(), pcAccount.sub(), "password");
                putDownElsewhere(player.getName(), pcAccount.sub(), session);
            }
            case LINKED_ELSEWHERE -> throw new Refusal(409, "linked-elsewhere");
            case TOKEN_LAPSED -> throw new Refusal(401, "reauth");
            case RATE_LIMITED -> throw new Refusal(429, "slow-down");
        }
        return view(session);
    }

    private PcAccount pcAccountOf(Session session) throws Refusal {
        PcAccount pcAccount = session == null ? null : session.getPcAccount();
        if (pcAccount == null)
            throw new Refusal(401, "no-pc-account");
        return pcAccount;
    }

    /** Creating and linking are said to Argonauth with the person's own token, which lasts ten minutes. */
    private PcAccount freshPcAccountOf(Session session) throws Refusal {
        PcAccount pcAccount = pcAccountOf(session);
        if (!pcAccount.isFresh(_clock.getAsLong()))
            throw new Refusal(401, "reauth");
        return pcAccount;
    }

    // ---- an account a PC account has claimed has no password login (Ketura, 2026-11-24)

    /**
     * Whether Gemp's copy has this account as some PC account's. Waits on nothing: the login form asks this of
     * every name, and goes on to {@link #claimedBy} only for one it says yes to.
     */
    public boolean isClaimedByCopy(String name) throws SQLException {
        if (!_config.enabled() || name == null || name.isEmpty())
            return false;
        Player player = _playerDao.getPlayer(name);
        return player != null && _linkDao.getSub(player.getId()) != null;
    }

    /**
     * The PC account that has claimed this account, or null: such an account is entered through its PC account,
     * and by its password not at all. Gemp's copy can say an account is claimed after an admin has unlinked it at
     * Argonauth, which is not sent here, so a yes from the copy is put to Argonauth, and the copy corrected. May
     * wait on Argonauth; when it cannot be asked, the copy stands.
     */
    public String claimedBy(String name) throws SQLException {
        if (!_config.enabled())
            return null;
        Player player = _playerDao.getPlayer(name);
        String copy = player == null ? null : _linkDao.getSub(player.getId());
        if (copy == null)
            return null;
        try {
            ArgonauthClient.Owner owner = _client.ownerOf(player.getId());
            if (owner == null) {
                _linkDao.removeLink(player.getId());
                return null;
            }
            if (!owner.sub().equals(copy)) {
                _linkDao.setLink(player.getId(), owner.sub(), owner.proof());
                putDownElsewhere(player.getName(), owner.sub(), null);
            }
            return owner.sub();
        } catch (ArgonauthException exp) {
            _log.warn("Argonauth could not be asked who owns player " + player.getId() + " (" + exp.getReason() + "): " + exp.getMessage());
            return copy;
        }
    }

    /**
     * What Argonauth says a PC account owns, written over what Gemp thought: at its sign-in, and when Argonauth
     * calls to say its links have changed. An account that is no longer its is let go, and takes its password
     * again. One that is its stops taking a password: whoever is logged in to it by one is out, and another PC
     * account playing it puts it down.
     *
     * @param except the session signing in, which its caller deals with; null when nobody is
     * @return the accounts that are its now, each with how it was proved
     */
    private Map<Integer, String> takeLinks(String sub, List<ArgonauthClient.Link> links, Session except) throws SQLException {
        Map<Integer, String> owned = new LinkedHashMap<>();
        for (ArgonauthClient.Link link : links) {
            if (_playerDao.getPlayer(link.playerId()) != null)
                owned.put(link.playerId(), link.proof() == null ? "unknown" : link.proof());
            else
                _log.warn("Argonauth links PC account " + sub + " to player " + link.playerId() + ", which this Gemp does not have");
        }
        _linkDao.replaceLinks(sub, owned);
        for (int playerId : owned.keySet())
            putDownElsewhere(_playerDao.getPlayer(playerId).getName(), sub, except);
        return owned;
    }

    /**
     * What becoming a PC account's ends for an account: a browser logged in to it by its password is logged out
     * (that login no longer exists), and another PC account playing it puts it down.
     *
     * @param except the session through which it became theirs, which is dealt with by its caller
     */
    private void putDownElsewhere(String playerName, String sub, Session except) {
        for (Session other : _sessions.sessions()) {
            if (other == except || !playerName.equals(other.getPlayer()))
                continue;
            PcAccount pcAccount = other.getPcAccount();
            if (pcAccount == null)
                _sessions.end(other.getId());
            else if (!pcAccount.sub().equals(sub))
                other.setPlayer(null);
        }
    }

    // ---- an alias being played, looked at again

    /** How often the aliases being played are looked at again. */
    static final long RECHECK_MILLIS = 1000L * 60 * 5;
    private volatile long _lastRecheck;

    /** Starts looking again, every few minutes, at who owns the alias each PC account's browser is playing. */
    public void start() {
        if (!_config.enabled())
            return;
        Thread.ofVirtual().name("pc-account-recheck").start(() -> {
            while (true) {
                try {
                    Thread.sleep(RECHECK_MILLIS);
                } catch (InterruptedException exp) {
                    return;
                }
                try {
                    recheckAliases();
                } catch (Exception exp) {
                    _log.error("Looking again at the aliases being played failed", exp);
                }
            }
        });
    }

    /**
     * Entering is checked with Argonauth, and Argonauth calls when an account or its links change ({@link #told}),
     * but a session lasts for months and a call can be lost. So each alias a PC account's browser is playing, in a
     * session used since the last look, is asked about again: one that is no longer theirs is put down, and the
     * browser is back at the alias list at its next request; one whose PC account has been switched off has its
     * sessions ended. An Argonauth that cannot be asked ends the look, and changes nothing.
     */
    void recheckAliases() throws SQLException {
        // by the wall clock, as the sessions' own record of their use is
        long since = _lastRecheck;
        _lastRecheck = System.currentTimeMillis();
        Map<Integer, ArgonauthClient.Owner> asked = new LinkedHashMap<>();
        for (Session session : _sessions.sessions()) {
            PcAccount pcAccount = session.getPcAccount();
            String playing = session.getPlayer();
            if (pcAccount == null || playing == null || !session.usedSince(since))
                continue;
            Player player = _playerDao.getPlayer(playing);
            if (player == null)
                continue;
            if (!asked.containsKey(player.getId())) {
                try {
                    asked.put(player.getId(), _client.ownerOf(player.getId()));
                } catch (ArgonauthException exp) {
                    _log.warn("Argonauth could not be asked who owns player " + player.getId() + " (" + exp.getReason() + "): " + exp.getMessage());
                    return;
                }
            }
            ArgonauthClient.Owner owner = asked.get(player.getId());
            if (owner != null && owner.sub().equals(pcAccount.sub())) {
                // Argonauth's call about a switched-off account is the usual way to learn of it; this is the net
                // under a call that never got through
                if (!owner.active())
                    switchedOff(owner.sub());
                continue;
            }
            _log.info(playing + " no longer belongs to the PC account playing it, by Argonauth: put down");
            if (owner == null) {
                _linkDao.removeLink(player.getId());
            } else {
                _linkDao.setLink(player.getId(), owner.sub(), owner.proof());
                putDownElsewhere(playing, owner.sub(), null);
            }
            // only if it is still what the session plays: it may have switched while Argonauth was asked
            if (playing.equals(session.getPlayer()))
                session.setPlayer(null);
        }
    }

    // ---- what Argonauth tells this Gemp (PC-ACCOUNT.md, "What Argonauth Tells Gemp")

    /** What Argonauth calls to say has happened to a PC account. */
    public enum Notice {
        ACCOUNT(""), DISABLED("disabled"), ERASED("erased"), SIGNED_OUT("signed-out"), PASSWORD("password"), LINKS("links");

        private final String _path;

        Notice(String path) {
            _path = path;
        }

        /** The notice an address ends in after the account ("" for the account itself); null when it is none of them. */
        public static Notice named(String path) {
            for (Notice notice : values()) {
                if (notice._path.equals(path))
                    return notice;
            }
            return null;
        }
    }

    private static final Runnable NOTHING_MORE = () -> {
    };

    /** Whether Argonauth's calls are taken at all: only with PC accounts on and a secret set for it to call with. */
    public boolean takesNotices() {
        return _config.takesNotices();
    }

    /** Whether this is the secret Argonauth calls with. A wrong one takes as long to refuse as the right one to accept. */
    public boolean isNotifySecret(String presented) {
        return takesNotices() && presented != null && MessageDigest.isEqual(
                presented.getBytes(StandardCharsets.UTF_8), _config.notifySecret().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Argonauth says this has happened to this PC account. A call says what is true now, may come more than once,
     * and may be about an account nobody has ever used here: each is acted on the same way however often it comes,
     * and for an account unknown here that is nothing.
     *
     * What must not wait is done before this returns: the account's sessions are ended (switched off, erased,
     * signed out of everything, or its password changed, which ends every session since Gemp cannot tell which
     * browser changed it), and changed links are asked for and written over the copy. What may take a while is
     * returned, to be run once Argonauth has its answer, which it waits only seconds for: taking a switched-off
     * account's players out of the hall.
     *
     * @param name for ACCOUNT, what the person is called now (null when the call did not say); otherwise unused
     * @throws ArgonauthException for LINKS, when Argonauth could not be asked what they are now: nothing was
     *                            done, and Argonauth is to be told so, so that it calls again
     */
    public Runnable told(String sub, Notice notice, String name) throws SQLException, ArgonauthException {
        switch (notice) {
            case ACCOUNT -> {
                rename(sub, name);
                return NOTHING_MORE;
            }
            case SIGNED_OUT, PASSWORD -> {
                endSessionsOf(sub, notice);
                return NOTHING_MORE;
            }
            case DISABLED, ERASED -> {
                Set<String> played = endSessionsOf(sub, notice);
                return () -> shutOut(sub, played);
            }
            default -> {
                return linksChanged(sub);
            }
        }
    }

    /** The name a PC account's browsers show for it ("Signed in as"), changed at Argonauth. Nothing else of it is kept. */
    private void rename(String sub, String name) {
        if (name == null || name.isBlank())
            return;
        for (Session session : _sessions.sessions()) {
            PcAccount pcAccount = session.getPcAccount();
            if (pcAccount != null && sub.equals(pcAccount.sub()) && !name.equals(pcAccount.name()))
                session.setPcAccount(new PcAccount(sub, name, pcAccount.accessToken(), pcAccount.tokenExpiresAt(), pcAccount.idToken()));
        }
    }

    /** The names of the accounts Gemp's copy has as this PC account's. */
    private Set<String> accountsOf(String sub) throws SQLException {
        Set<String> names = new LinkedHashSet<>();
        for (int playerId : _linkDao.getPlayerIds(sub)) {
            Player player = _playerDao.getPlayer(playerId);
            if (player != null)
                names.add(player.getName());
        }
        return names;
    }

    /**
     * Ends every session of this PC account: its own, and any password login to one of its accounts left from
     * before the account was claimed.
     *
     * @return the players those sessions were playing
     */
    private Set<String> endSessionsOf(String sub, Object why) throws SQLException {
        Set<String> theirs = accountsOf(sub);
        Set<String> played = new LinkedHashSet<>();
        int ended = 0;
        for (Session session : _sessions.sessions()) {
            PcAccount pcAccount = session.getPcAccount();
            String playing = session.getPlayer();
            boolean its = pcAccount != null ? sub.equals(pcAccount.sub()) : playing != null && theirs.contains(playing);
            if (!its)
                continue;
            if (playing != null)
                played.add(playing);
            _sessions.end(session.getId());
            ended++;
        }
        if (ended > 0)
            _log.info("PC account " + sub + " (" + why + "): " + ended + " session(s) ended" + (played.isEmpty() ? "" : ", playing " + played));
        return played;
    }

    /**
     * A PC account switched off or erased: its players leave the hall for good, those its sessions were playing
     * and every other account of its, which may be sitting at a table from a browser long closed.
     */
    private void shutOut(String sub, Set<String> played) {
        // In the order of their names, so that the log reads the same each time
        Set<String> names = new TreeSet<>(played);
        try {
            names.addAll(accountsOf(sub));
        } catch (Exception exp) {
            _log.error("The accounts of PC account " + sub + ", switched off, could not be read: only those it was playing leave the hall", exp);
        }
        for (String name : names) {
            // One that cannot be taken out does not keep the others in
            try {
                Player player = _playerDao.getPlayer(name);
                if (player != null)
                    _leaving.shutOut(player);
            } catch (Exception exp) {
                _log.error(name + ", of PC account " + sub + " (switched off), could not be taken out of the hall", exp);
            }
        }
    }

    /** A PC account found switched off by asking, where Argonauth's call about it has not been taken: as if it had. */
    private void switchedOff(String sub) throws SQLException {
        shutOut(sub, endSessionsOf(sub, "found switched off"));
    }

    /**
     * The links of a PC account have changed at Argonauth, which does not say how: Argonauth is asked what they are
     * now, and its answer is written over the copy ({@link #takeLinks}), so that a link made there takes effect
     * here as one made at a sign-in does. A browser of this PC account playing an account that is no longer its is
     * back at its list. A PC account the answer says nobody can sign in to is treated as Argonauth's call to say
     * so would be.
     *
     * Unlike the hall's part of the other calls this is done before Argonauth has its answer. If Argonauth cannot
     * be asked, the call has not been acted on, and saying so has Argonauth send it again. What Argonauth refuses
     * to answer it would refuse again: that is logged, the copy is left as it was, and the call is done with.
     *
     * @return what is left to do once Argonauth has its answer
     */
    private Runnable linksChanged(String sub) throws SQLException, ArgonauthException {
        ArgonauthClient.AccountLinks now;
        try {
            now = _client.linksOf(sub);
        } catch (ArgonauthException exp) {
            if (exp.getReason() == ArgonauthException.Reason.UNAVAILABLE)
                throw exp;
            _log.error("Argonauth would not say what the links of PC account " + sub + " are now (" + exp.getMessage() + "): the copy here is left as it was");
            return NOTHING_MORE;
        }
        Set<String> had = accountsOf(sub);
        Runnable more = NOTHING_MORE;
        if (!now.active()) {
            // Read before the copy is written over: an account Argonauth no longer has at all comes back with no links
            Set<String> leaving = new TreeSet<>(had);
            leaving.addAll(endSessionsOf(sub, "found switched off"));
            more = () -> shutOut(sub, leaving);
        }
        takeLinks(sub, now.links(), null);
        Set<String> has = accountsOf(sub);
        if (!has.equals(had))
            _log.info("PC account " + sub + " has " + has + " now, by Argonauth (had " + had + ")");
        for (Session session : _sessions.sessions()) {
            PcAccount pcAccount = session.getPcAccount();
            String playing = session.getPlayer();
            if (pcAccount != null && sub.equals(pcAccount.sub()) && playing != null && !has.contains(playing))
                session.setPlayer(null);
        }
        return more;
    }

    // ---- logging out

    /**
     * What logging out of this session would end in the hall, for the browser to ask whether that is meant before
     * it is done: nothing for a session nobody is being played in.
     */
    public HallServer.LogOutEnds logOutEnds(Session session) {
        String playing = session == null ? null : session.getPlayer();
        return playing == null ? new HallServer.LogOutEnds(0, 0, 0) : _leaving.wouldEnd(playing);
    }

    /**
     * Ends the alias ("alias": a PC account stays signed in, and its list is where the browser goes) or everything
     * ("all": Argonauth's session too, by way of its sign-out page). A password login has only the one thing to end.
     * Either way the player being played leaves the hall: its tables, its queues and its games (HallServer.playerLoggedOut).
     *
     * @return where to send the browser
     */
    public String logOut(Session session, String scope) {
        String loginPage = APP + "/login";
        if (session == null)
            return loginPage;
        String playing = session.getPlayer();
        PcAccount pcAccount = _config.enabled() ? session.getPcAccount() : null;
        if (pcAccount != null && !"all".equals(scope)) {
            session.setPlayer(null);
            leaveTheHall(playing);
            return loginPage;
        }
        _sessions.end(session.getId());
        leaveTheHall(playing);
        if (pcAccount == null)
            return loginPage;
        try {
            return _client.signOutAddress(pcAccount.idToken());
        } catch (ArgonauthException exp) {
            // Gemp's session is over either way. Argonauth's stays until it lapses or is ended there.
            _log.warn("Argonauth's sign-out address could not be had (" + exp.getReason() + "): " + exp.getMessage());
            return loginPage;
        }
    }

    /** Logging out is never stopped by what the hall makes of it. */
    private void leaveTheHall(String playing) {
        if (playing == null)
            return;
        try {
            Player player = _playerDao.getPlayer(playing);
            if (player != null)
                _leaving.loggedOut(player);
        } catch (Exception exp) {
            _log.error("Player " + playing + " logged out, and could not be taken off the hall's tables", exp);
        }
    }

    /** What the hall does about a player who logs out, or whose PC account is switched off. */
    public interface Leaving {
        /** What logging out would end for the player of this name right now. */
        HallServer.LogOutEnds wouldEnd(String playerName);

        void loggedOut(Player player) throws Exception;

        /** As logged out, and out of every running tournament too: the player is not coming back. */
        void shutOut(Player player) throws Exception;
    }
}
