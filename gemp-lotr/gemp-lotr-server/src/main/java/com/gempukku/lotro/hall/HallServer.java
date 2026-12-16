package com.gempukku.lotro.hall;

import com.gempukku.lotro.AbstractServer;
import com.gempukku.lotro.PrivateInformationException;
import com.gempukku.lotro.SubscriptionConflictException;
import com.gempukku.lotro.SubscriptionExpiredException;
import com.gempukku.lotro.bots.BotService;
import com.gempukku.lotro.chat.ChatCommandCallback;
import com.gempukku.lotro.chat.ChatCommandErrorException;
import com.gempukku.lotro.chat.ChatRoomMediator;
import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.collection.CollectionsManager;
import com.gempukku.lotro.common.DateUtils;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.vo.CollectionType;
import com.gempukku.lotro.db.vo.League;
import com.gempukku.lotro.game.*;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.game.state.GameExtraInfo;
import com.gempukku.lotro.league.LeagueSerieInfo;
import com.gempukku.lotro.league.LeagueScheduleService;
import com.gempukku.lotro.league.LeagueService;
import com.gempukku.lotro.logic.GameSeed;
import com.gempukku.lotro.logic.GameUtils;
import com.gempukku.lotro.logic.timing.GameResultListener;
import com.gempukku.lotro.logic.vo.LotroDeck;
import com.gempukku.lotro.service.AdminService;
import com.gempukku.lotro.service.IgnoreListService;
import com.gempukku.lotro.tournament.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class HallServer extends AbstractServer {
    private static final int _playerTableInactivityPeriod = 1000 * 20; // 20 seconds

    private static final int _playerChatInactivityPeriod = 1000 * 60 * 5; // 5 minutes

    private final ChatServer _chatServer;
    private final LeagueService _leagueService;
    private final TournamentService _tournamentService;
    private final LotroCardBlueprintLibrary _library;
    private final LotroFormatLibrary _formatLibrary;
    private final CollectionsManager _collectionsManager;
    private final LotroServer _lotroServer;
    private final AdminService _adminService;

    private final CollectionType _defaultCollectionType = CollectionType.ALL_CARDS;

    private String _motd;

    private boolean _shutdown;

    private final ReadWriteLock _hallDataAccessLock = new ReentrantReadWriteLock(false);

    private final TableHolder tableHolder;

    private final Map<Player, HallCommunicationChannel> _playerChannelCommunication = new ConcurrentHashMap<>();
    private int _nextChannelNumber = 0;

    private final ChatRoomMediator _hallChat;
    private final GameResultListener _notifyHallListeners = new NotifyHallListenersGameResultListener();

    private final LeagueScheduleService _leagueScheduleService;

    private static final Logger _log = LogManager.getLogger(HallServer.class);

    public HallServer(IgnoreDAO ignoreDAO, LotroServer lotroServer, ChatServer chatServer, LeagueService leagueService, TournamentService tournamentService, LotroCardBlueprintLibrary library,
                      LotroFormatLibrary formatLibrary, CollectionsManager collectionsManager, AdminService adminService) {
        this(ignoreDAO, lotroServer, chatServer, leagueService, tournamentService, library, formatLibrary, collectionsManager, adminService, null);
    }

    public HallServer(IgnoreDAO ignoreDAO, LotroServer lotroServer, ChatServer chatServer, LeagueService leagueService, TournamentService tournamentService, LotroCardBlueprintLibrary library,
                      LotroFormatLibrary formatLibrary, CollectionsManager collectionsManager, AdminService adminService, LeagueScheduleService leagueScheduleService) {
        _leagueScheduleService = leagueScheduleService;
        _lotroServer = lotroServer;
        _chatServer = chatServer;
        _leagueService = leagueService;
        _tournamentService = tournamentService;
        _library = library;
        _formatLibrary = formatLibrary;
        _collectionsManager = collectionsManager;
        _adminService = adminService;

        tableHolder = new TableHolder(leagueService, tournamentService, ignoreDAO);

        _hallChat = _chatServer.createChatRoom("Game Hall", true, 300, true,
                "You're now in the Legacy chat.  Use this if Discord goes down.",
                null);
        _hallChat.addChatCommandCallback("ban",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) throws ChatCommandErrorException {
                        if (admin) {
                            _adminService.banUser(parameters.trim());
                        } else {
                            throw new ChatCommandErrorException("Only administrator can ban users");
                        }
                    }
                });
        _hallChat.addChatCommandCallback("banIp",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) throws ChatCommandErrorException {
                        if (admin) {
                            _adminService.banIp(parameters.trim());
                        } else {
                            throw new ChatCommandErrorException("Only administrator can ban users");
                        }
                    }
                });
        _hallChat.addChatCommandCallback("banIpRange",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) throws ChatCommandErrorException {
                        if (admin) {
                            _adminService.banIpPrefix(parameters.trim());
                        } else {
                            throw new ChatCommandErrorException("Only administrator can ban users");
                        }
                    }
                });
        _hallChat.addChatCommandCallback("ignore",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        final String playerName = parameters.trim();
                        if (playerName.length() >= IgnoreListService.MIN_NAME_LENGTH && playerName.length() <= IgnoreListService.MAX_NAME_LENGTH) {
                            if (!from.equals(playerName) && ignoreDAO.addIgnoredUser(from, playerName)) {
                                _hallChat.sendToUser("System", from, "User " + playerName + " added to ignore list");
                            } else if (from.equals(playerName)) {
                                _hallChat.sendToUser(from, from, "You don't have any friends. Nobody likes you.");
                                _hallChat.sendToUser(from, from, "Not listening. Not listening!");
                                _hallChat.sendToUser(from, from, "You're a liar and a thief.");
                                _hallChat.sendToUser(from, from, "Nope.");
                                _hallChat.sendToUser(from, from, "Murderer!");
                                _hallChat.sendToUser(from, from, "Go away. Go away!");
                                _hallChat.sendToUser(from, from, "Hahahaha!");
                                _hallChat.sendToUser(from, from, "I hate you, I hate you.");
                                _hallChat.sendToUser(from, from, "Where would you be without me? Gollum, Gollum. I saved us. It was me. We survived because of me!");
                                _hallChat.sendToUser(from, from, "Not anymore.");
                                _hallChat.sendToUser(from, from, "What did you say?");
                                _hallChat.sendToUser(from, from, "Master looks after us now. We don't need you.");
                                _hallChat.sendToUser(from, from, "What?");
                                _hallChat.sendToUser(from, from, "Leave now and never come back.");
                                _hallChat.sendToUser(from, from, "No!");
                                _hallChat.sendToUser(from, from, "Leave now and never come back!");
                                _hallChat.sendToUser(from, from, "Argh!");
                                _hallChat.sendToUser(from, from, "Leave NOW and NEVER COME BACK!");
                                _hallChat.sendToUser(from, from, "...");
                                _hallChat.sendToUser(from, from, "We... We told him to go away! And away he goes, preciouss! Gone, gone, gone! Smeagol is free!");
                            } else {
                                _hallChat.sendToUser("System", from, "User " + playerName + " is already on your ignore list");
                            }
                        } else {
                            _hallChat.sendToUser("System", from, playerName + " is not a valid username");
                        }
                    }
                });
        // /unignore follows the same rules as My Account's "Remove" (IgnoreListService): any name up to the /ignore
        // limit of 30 characters, matched exactly or else ignoring case
        final IgnoreListService ignoreList = new IgnoreListService(ignoreDAO);
        _hallChat.addChatCommandCallback("unignore",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        IgnoreListService.Result result = ignoreList.unignore(from, parameters);
                        switch (result.outcome()) {
                            case REMOVED -> _hallChat.sendToUser("System", from, "User " + result.name() + " removed from ignore list");
                            case NOT_IGNORED -> _hallChat.sendToUser("System", from, "User " + result.name() + " wasn't on your ignore list. Try ignoring them first.");
                            default -> _hallChat.sendToUser("System", from, result.name() + " is not a valid username");
                        }
                    }
                });
        _hallChat.addChatCommandCallback("listIgnores",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        final Set<String> ignoredUsers = ignoreDAO.getIgnoredUsers(from);
                        _hallChat.sendToUser("System", from, "Your ignores: " + Arrays.toString(ignoredUsers.toArray(new String[0])));
                    }
                });
        _hallChat.addChatCommandCallback("incognito",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        _hallChat.setIncognito(from, true);
                        _hallChat.sendToUser("System", from, "You are now incognito (do not appear in user list)");
                    }
                });
        _hallChat.addChatCommandCallback("endIncognito",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        _hallChat.setIncognito(from, false);
                        _hallChat.sendToUser("System", from, "You are no longer incognito");
                    }
                });
        _hallChat.addChatCommandCallback("help",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        //_hallChat.sendToUser("System", from,
                        String message = """
                                List of available commands:
                                /ignore username - Adds user 'username' to list of your ignores
                                /unignore username - Removes user 'username' from list of your ignores
                                /listIgnores - Lists all your ignored users
                                /incognito - Makes you incognito (not visible in user list)
                                /endIncognito - Turns your visibility 'on' again""";
                        if (admin) {
                            message += """
                                                                
                                                                
                                    Admin only commands:
                                    /ban username - Bans user 'username' permanently
                                    /banIp ip - Bans specified ip permanently
                                    /banIpRange ip - Bans ips with the specified prefix, ie. 10.10.10.""";
                        }

                        _hallChat.sendToUser("System", from, message.replace("\n", "<br />"));
                    }
                });
        _hallChat.addChatCommandCallback("nocommand",
                new ChatCommandCallback() {
                    @Override
                    public void commandReceived(String from, String parameters, boolean admin) {
                        _hallChat.sendToUser("System", from, "\"" + parameters + "\" is not a recognized command.");
                    }
                });
    }

    private void hallChanged() {
        for (var hallCommunicationChannel : _playerChannelCommunication.values())
            hallCommunicationChannel.hallChanged();
    }

    @Override
    protected void doAfterStartup() {
        _hallDataAccessLock.writeLock().lock();
        try {
            _tournamentService.reloadTournaments(tableHolder);
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void setShutdown(boolean shutdown) throws SQLException, IOException {
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean cancelMessage = _shutdown && !shutdown;
            _shutdown = shutdown;
            if (shutdown) {
                cancelWaitingTables();
                _tournamentService.cancelAllTournamentQueues();
                _chatServer.sendSystemMessageToAllChatRooms("@everyone System is entering shutdown mode and will be restarted when all games are finished.");
                hallChanged();
            } else if (cancelMessage) {
                _chatServer.sendSystemMessageToAllChatRooms("@everyone Shutdown mode canceled; games may now resume.");
                // the hall's connection readout shows shutdown mode, so it has to hear that it is over too
                hallChanged();
            }
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public String getMOTD() {
        _hallDataAccessLock.readLock().lock();
        try {
            return _motd;
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    public void setMOTD(String motd) {
        _hallDataAccessLock.writeLock().lock();
        try {
            _motd = motd;
            hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public int getTablesCount() {
        _hallDataAccessLock.readLock().lock();
        try {
            return tableHolder.getTableCount();
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    private void cancelWaitingTables() {
        tableHolder.cancelWaitingTables();
    }

    /** The longest table description accepted (the Casual form's maxlength). */
    public static final int MAX_TABLE_DESCRIPTION_LENGTH = 100;

    /**
     * Cleans a user-supplied table description before it is stored: angle brackets and control characters are
     * removed (so no client, old or new, can be handed markup through it), surrounding whitespace is trimmed and the
     * result is capped at {@link #MAX_TABLE_DESCRIPTION_LENGTH} characters.  It is not HTML-escaped here; the hall
     * escapes on render.
     */
    public static String sanitizeTableDescription(String description) {
        if (description == null)
            return "";
        StringBuilder clean = new StringBuilder(description.length());
        description.codePoints()
                .filter(cp -> cp != '<' && cp != '>' && !Character.isISOControl(cp)
                        && Character.getType(cp) != Character.LINE_SEPARATOR
                        && Character.getType(cp) != Character.PARAGRAPH_SEPARATOR)
                .forEach(clean::appendCodePoint);
        String result = clean.toString().trim();
        if (result.codePointCount(0, result.length()) > MAX_TABLE_DESCRIPTION_LENGTH)
            result = result.substring(0, result.offsetByCodePoints(0, MAX_TABLE_DESCRIPTION_LENGTH)).trim();
        return result;
    }

    public void createNewTable(String type, Player player, String deckName, String timer, String description, boolean isInviteOnly, boolean isPrivate, boolean isHidden) throws HallException {
        createNewTable(type, player, player, deckName, timer, description, isInviteOnly, isPrivate, isHidden);
    }

    /**
     * Opens a table for <code>player</code> using the deck <code>deckName</code> owned by <code>deckOwner</code>:
     * the player themselves, or the Librarian for a deck from the Deck Library.
     */
    public void createNewTable(String type, Player player, Player deckOwner, String deckName, String timer, String description, boolean isInviteOnly, boolean isPrivate, boolean isHidden) throws HallException {
        if (_shutdown)
            throw new HallException("Server is in shutdown mode. Server will be restarted after all running games are finished.");

        GameSettings gameSettings = createGameSettings(type, timer, sanitizeTableDescription(description), isInviteOnly, isPrivate, isHidden, false);

        LotroDeck lotroDeck = validateUserAndDeck(gameSettings.format(), deckOwner, deckName, gameSettings.collectionType(), gameSettings.league(), player);

        _hallDataAccessLock.writeLock().lock();
        try {
            final GameTable table = tableHolder.createTable(player, gameSettings, lotroDeck);
            if (table != null)
                createGameFromTable(table);

            hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void createNewSoloTable(String type, Player player, String deckName, String botDeckName, boolean isPrivate) throws  HallException {
        createNewSoloTable(type, player, player, deckName, botDeckName, isPrivate);
    }

    /**
     * A game against the bot.  The player's deck comes from <code>deckOwner</code> (the player, or the Librarian for a
     * Deck Library deck); the bot's deck, when one is named, is always one of the player's own decks.
     */
    public void createNewSoloTable(String type, Player player, Player deckOwner, String deckName, String botDeckName, boolean isPrivate) throws  HallException {
        createNewSoloTable(type, player, deckOwner, deckName, botDeckName, null, isPrivate);
    }

    /**
     * The same against the bot of that name (one of BotProfile.ALL); with no name, the bot there has always been:
     * ~bot with a deck named for it, a starter bot without.
     */
    public void createNewSoloTable(String type, Player player, Player deckOwner, String deckName, String botDeckName,
                                   String botName, boolean isPrivate) throws  HallException {
        if (_shutdown)
            throw new HallException("Server is in shutdown mode. Server will be restarted after all running games are finished.");

        GameSettings gameSettings = createGameSettings(type, "slow", "Solo game", false, isPrivate, false, true);

        LotroDeck lotroDeck = validateUserAndDeck(gameSettings.format(), deckOwner, deckName, gameSettings.collectionType(), gameSettings.league(), player);


        LotroDeck botDeck = null;
        if (botDeckName != null && !botDeckName.isEmpty()) {
            botDeck = validateUserAndDeck(gameSettings.format(), player, botDeckName, gameSettings.collectionType(), gameSettings.league());
        }
        else if (!_lotroServer.botHasOwnDeck(gameSettings.format())) {
            // Refused here, before the table exists: the game could not be created for it
            throw new HallException("The bot has no deck of its own for " + gameSettings.format().getName()
                    + ". Choose a Bot Deck for it to play, or a format the bot has decks for.");
        }

        String bot = BotService.GENERAL_BOT_NAME;
        if (botName != null && !botName.isEmpty()) {
            if (!com.gempukku.lotro.bots.BotProfile.isNamed(botName))
                throw new HallException("There is no bot named " + botName + ".");
            bot = botName;
            if (botDeck == null) // the bot's own deck for the format, which that bot plays under its own name
                botDeck = _lotroServer.botOwnDeck(gameSettings.format());
        }

        _hallDataAccessLock.writeLock().lock();
        try {
            final GameTable table = tableHolder.createTable(player, gameSettings, lotroDeck);
            if (table != null)
                createGameFromTable(table, botDeck, bot);

            hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void spoofNewTable(String type, Player player, Player librarian, String deckName, String timer, String description, boolean isInviteOnly, boolean isPrivate, boolean isHidden) throws HallException {
        createNewTable(type, player, librarian, deckName, timer, description, isInviteOnly, isPrivate, isHidden);
    }

    private GameSettings createGameSettings(String type, String timer, String description, boolean isInviteOnly, boolean isPrivate, boolean isHidden, boolean isSolo) throws HallException {
        League league = null;
        LeagueSerieInfo leagueSerie = null;
        CollectionType collectionType = _defaultCollectionType;
        LotroFormat format = _formatLibrary.getHallFormats().get(type);
        GameTimer gameTimer = GameTimer.ResolveTimer(timer);

        // Seeded test servers (GameRandom) also play the formats the hall doesn't offer, such as Debug, whose small
        // decks let a test start with exactly the cards it needs
        if (format == null && GameSeed.isSeeded())
            format = _formatLibrary.getFormat(type);

        if (format == null) {
            // Maybe it's a league format?
            league = _leagueService.getLeagueByType(type);
            if (league != null) {
                leagueSerie = _leagueService.getCurrentLeagueSerie(league);
                if (leagueSerie == null)
                    throw new HallException("There is no ongoing serie for that league");

                if (isInviteOnly) {
                    throw new HallException("League games cannot be invite-only");
                }

                if (isPrivate) {
                    throw new HallException("League games cannot be private");
                }

                //Don't want people getting around the anonymity for leagues.
                if (description != null)
                    description = "";

                format = leagueSerie.getFormat();
                collectionType = leagueSerie.getCollectionType();

                gameTimer = GameTimer.COMPETITIVE_TIMER;
            }
        }
        // It's not a normal format and also not a league one
        if (format == null)
            throw new HallException("This format is not supported: " + type);

        return new GameSettings(collectionType, format, null, league, leagueSerie,
                league != null, isPrivate, isInviteOnly, isHidden, gameTimer, description, isSolo);
    }

    public boolean joinQueue(String queueId, Player player, String deckName) throws HallException, SQLException, IOException {
        return joinQueue(queueId, player, player, deckName);
    }

    /**
     * Signs <code>player</code> up for a tournament queue, with the deck <code>deckName</code> owned by
     * <code>deckOwner</code> (the player, or the Librarian for a Deck Library deck) when the queue needs a deck.
     * @throws HallException with a message for the player whenever they did not end up in the queue (queue gone,
     * already joined, sign-up not open yet, queue full, not enough currency, invalid deck...)
     */
    public boolean joinQueue(String queueId, Player player, Player deckOwner, String deckName) throws HallException, SQLException, IOException {
        if (_shutdown)
            throw new HallException("Server is in shutdown mode. Server will be restarted after all running games are finished.");

        _hallDataAccessLock.writeLock().lock();
        try {
            TournamentQueue tournamentQueue = _tournamentService.getTournamentQueue(queueId);
            if (tournamentQueue == null)
                throw new HallException("Tournament queue already finished accepting players, try again in a few seconds");
            if (tournamentQueue.isPlayerSignedUp(player.getName()))
                throw new HallException("You have already joined that queue");

            LotroDeck lotroDeck = null;
            if (tournamentQueue.isRequiresDeck())
                lotroDeck = validateUserAndDeck(_formatLibrary.getFormat(tournamentQueue.getFormatCode()), deckOwner, deckName, tournamentQueue.getCollectionType());

            tournamentQueue.joinPlayer(player, lotroDeck);

            hallChanged();

            return true;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public boolean startQueueEarly(String queueId, Player player) throws HallException {
        if (_shutdown)
            throw new HallException("Server is in shutdown mode. Server will be restarted after all running games are finished.");

        _hallDataAccessLock.writeLock().lock();
        try {
            TournamentQueue tournamentQueue = _tournamentService.getTournamentQueue(queueId);
            if (tournamentQueue == null)
                throw new HallException("Tournament queue already finished accepting players, try again in a few seconds");
            if (!tournamentQueue.isStartable(player.getName()))
                throw new HallException("This queue cannot be started early by " + player.getName());
            if (!tournamentQueue.requestStart(player.getName())) {
                throw new HallException("This queue failed to be started early by " + player.getName());
            }

            _tournamentService.processTournamentQueues(); // Immediately refresh when start request was successful
            _tournamentService.processTournaments(this);

            hallChanged();

            return true;
        } catch (SQLException | IOException ex) {
            throw new RuntimeException("Error during server cleanup.", ex);
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }

    }

    /**
     * @return If table joined, otherwise <code>false</code> (if the user already is sitting at a table or playing).
     */
    public boolean joinTableAsPlayer(String tableId, Player player, String deckName) throws HallException {
        return joinTableAsPlayer(tableId, player, player, deckName);
    }

    /**
     * Seats <code>player</code> at a waiting table with the deck <code>deckName</code> owned by <code>deckOwner</code>:
     * the player themselves, or the Librarian for a deck from the Deck Library.
     */
    public boolean joinTableAsPlayer(String tableId, Player player, Player deckOwner, String deckName) throws HallException {
        if (_shutdown)
            throw new HallException("Server is in shutdown mode. Server will be restarted after all running games are finished.");

        GameSettings gameSettings = tableHolder.getGameSettings(tableId);
        // refuse an invite-only table before judging the deck (TableHolder.joinTable checks again under the lock)
        tableHolder.verifyMayTakeSeat(tableId, player);
        LotroDeck lotroDeck = validateUserAndDeck(gameSettings.format(), deckOwner, deckName, gameSettings.collectionType(), gameSettings.league(), player);

        _hallDataAccessLock.writeLock().lock();
        try {
            final GameTable runningTable = tableHolder.joinTable(tableId, player, lotroDeck);
            if (runningTable != null)
                createGameFromTable(runningTable);

            hallChanged();

            return true;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public boolean joinTableAsPlayerWithSpoofedDeck(String tableId, Player player, Player librarian, String deckName) throws HallException {
        return joinTableAsPlayer(tableId, player, librarian, deckName);
    }


    public boolean addPlayerMadeQueue(TournamentInfo info, Player player, String deckName, boolean startableEarly, int readyCheckTimeSecs) throws SQLException, IOException, HallException {
        return addPlayerMadeQueue(info, player, player, deckName, startableEarly, readyCheckTimeSecs);
    }

    /** As above, with the creator's deck owned by <code>deckOwner</code> (the player, or the Librarian). */
    public boolean addPlayerMadeQueue(TournamentInfo info, Player player, Player deckOwner, String deckName, boolean startableEarly, int readyCheckTimeSecs) throws SQLException, IOException, HallException {
        _hallDataAccessLock.writeLock().lock();
        try {
            LotroDeck lotroDeck = null;
            if (info.Parameters().requiresDeck) {
                lotroDeck = validateUserAndDeck(info.Format, deckOwner, deckName, info.Collection);
            }

            boolean success = _tournamentService.addPlayerMadeQueue(info, player, lotroDeck, startableEarly, readyCheckTimeSecs);
            if (success) {
                hallChanged();
            }
            return success;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }

    }

    public void leaveQueue(String queueId, Player player) throws SQLException, IOException {
        _hallDataAccessLock.writeLock().lock();
        try {
            TournamentQueue tournamentQueue = _tournamentService.getTournamentQueue(queueId);
            if (tournamentQueue != null && tournamentQueue.isPlayerSignedUp(player.getName())) {
                tournamentQueue.leavePlayer(player);
                hallChanged();
            }
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    /**
     * Admin: sets the stage of one started tournament (see {@link TournamentService#setTournamentStageByAdmin}).
     * @return false when there is no started tournament with this id
     */
    public boolean setTournamentStageByAdmin(String tournamentId, Tournament.Stage stage) {
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean done = _tournamentService.setTournamentStageByAdmin(tournamentId, stage);
            if (done)
                hallChanged();
            return done;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    /**
     * Admin: removes a player from a running tournament or a queue (see {@link TournamentService#removePlayerByAdmin}).
     * @throws IllegalStateException with a message for the admin when the player was not removed
     */
    public String removeTournamentPlayerByAdmin(String tournamentId, String playerName) {
        _hallDataAccessLock.writeLock().lock();
        try {
            String result = _tournamentService.removePlayerByAdmin(tournamentId, playerName);
            hallChanged();
            return result;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void confirmReadyCheck(String queueId, Player player) throws SQLException, IOException {
        _hallDataAccessLock.writeLock().lock();
        try {
            TournamentQueue tournamentQueue = _tournamentService.getTournamentQueue(queueId);
            if (tournamentQueue != null && tournamentQueue.isPlayerSignedUp(player.getName())) {
                tournamentQueue.confirmReadyCheck(player.getName());

                _tournamentService.processTournamentQueues(); // Immediately refresh
                _tournamentService.processTournaments(this);

                hallChanged();
            }
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    /**
     * Whether this player is in the middle of something: sits at a waiting table, is signed up in a queue, is still
     * in a running tournament, or is in a game that is not over. Being in a league is not counted, a league game
     * under way is. While one alias of a PC account is busy its other aliases cannot be entered (PC-ACCOUNT.md).
     */
    public boolean isPlayerBusy(String playerName) {
        _hallDataAccessLock.readLock().lock();
        try {
            if (tableHolder.isPlayerSeated(playerName))
                return true;
            for (TournamentQueue tournamentQueue : _tournamentService.getAllTournamentQueues()) {
                if (tournamentQueue.isPlayerSignedUp(playerName))
                    return true;
            }
            for (Tournament tournament : _tournamentService.getLiveTournaments()) {
                if (tournament.isPlayerInCompetition(playerName))
                    return true;
            }
            return false;
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    /** What logging out would end for a player (see {@link #playerLoggedOut}): how many of each. */
    public record LogOutEnds(int tables, int queues, int games) {
        public boolean nothing() {
            return tables == 0 && queues == 0 && games == 0;
        }
    }

    /** What {@link #playerLoggedOut} would end for this player right now, for asking whether that is meant. */
    public LogOutEnds whatLoggingOutEnds(String playerName) {
        _hallDataAccessLock.readLock().lock();
        try {
            int queues = 0;
            for (TournamentQueue tournamentQueue : _tournamentService.getAllTournamentQueues()) {
                if (tournamentQueue.isPlayerSignedUp(playerName))
                    queues++;
            }
            return new LogOutEnds(tableHolder.waitingTablesOf(playerName), queues, tableHolder.gamesPlayedBy(playerName).size());
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    /**
     * The player has logged out, which is leaving on purpose: off every table still waiting for players, out of
     * every queue, and every game being played at a table is conceded, so that nobody is left sitting across from
     * an empty seat. A running tournament keeps the player: the game in hand is lost, and the rounds to come are
     * there to log back in for. Games played alone (a scenario, a puzzle, the sandbox, a draft being written) are
     * not at the hall's tables (the hall only shows them) and are left as they are.
     */
    public void playerLoggedOut(Player player) throws SQLException, IOException {
        List<LotroGameMediator> playing;
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean left = tableHolder.leaveAwaitingTablesForPlayer(player);
            left |= leaveQueuesForLeavingPlayer(player);
            playing = tableHolder.gamesPlayedBy(player.getName());
            if (left)
                hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
        // Outside the hall's lock: a game that ends reports to the hall and to its tournament from inside its own.
        for (LotroGameMediator game : playing)
            game.concede(player);
    }

    /**
     * The player is not coming back (the PC account it belongs to has been switched off or erased): as
     * {@link #playerLoggedOut}, and dropped from every running tournament as well, so that no later round is
     * paired against an empty seat.
     */
    public void playerShutOut(Player player) throws SQLException, IOException {
        playerLoggedOut(player);
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean dropped = false;
            for (Tournament tournament : _tournamentService.getLiveTournaments()) {
                if (tournament.isPlayerInCompetition(player.getName())) {
                    tournament.dropPlayer(player.getName());
                    dropped = true;
                }
            }
            if (dropped)
                hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    private boolean leaveQueuesForLeavingPlayer(Player player) throws SQLException, IOException {
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean result = false;
            for (TournamentQueue tournamentQueue : _tournamentService.getAllTournamentQueues()) {
                if (tournamentQueue.isPlayerSignedUp(player.getName())) {
                    tournamentQueue.leavePlayer(player);
                    result = true;
                }
            }
            return result;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    /**
     * Drops the player from a running tournament.
     * @return the message to show the player on success
     * @throws HallException with a message for the player whenever they were not dropped (still playing a match,
     * already dropped, never joined, tournament over)
     */
    public String dropFromTournament(String tournamentId, Player player) throws HallException {
        _hallDataAccessLock.writeLock().lock();
        try {
            Tournament tournament = _tournamentService.getTournamentById(tournamentId);
            if (tournament == null)
                throw new HallException("That tournament is already over.");

            String result = tournament.dropPlayer(player.getName());
            if (!BaseTournament.DROPPED_MESSAGE.equals(result))
                throw new HallException(result);
            hallChanged();
            return result;
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public String joinTournamentLate(String tournamentId, Player player, String deckName) throws HallException {
        return joinTournamentLate(tournamentId, player, player, deckName);
    }

    /**
     * Joins a tournament that is already running (when it allows late joining).
     * @return the message to show the player on success
     * @throws HallException with a message for the player whenever they did not join
     */
    public String joinTournamentLate(String tournamentId, Player player, Player deckOwner, String deckName) throws HallException {
        _hallDataAccessLock.writeLock().lock();
        try {
            var tournament = _tournamentService.getTournamentById(tournamentId);
            if (tournament == null)
                throw new HallException("That tournament is already over.");
            if (!tournament.isJoinable())
                throw new HallException("That tournament does not allow late joining.");

            LotroDeck lotroDeck = null;
            if (tournament.getInfo().Parameters().requiresDeck) {
                lotroDeck = validateUserAndDeck(_formatLibrary.getFormat(tournament.getFormatCode()), deckOwner, deckName, tournament.getCollectionType());
            }
            if (!_tournamentService.joinTournamentLate(tournamentId, player.getName(), lotroDeck))
                throw new HallException("Joining tournament '" + tournament.getTournamentName() + "' failed. You may already be in it, or it has stopped taking players.");

            hallChanged();
            return "Joined tournament '" + tournament.getTournamentName() + "' successfully.";
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public String registerLimitedTournamentDeck(String tournamentId, Player player, String deckName) throws HallException {
        return registerLimitedTournamentDeck(tournamentId, player, player, deckName);
    }

    /**
     * Registers (or re-registers) the deck a player will use in a limited tournament's playing rounds.
     * @return the message to show the player on success
     * @throws HallException with a message for the player whenever the deck was not registered
     */
    public String registerLimitedTournamentDeck(String tournamentId, Player player, Player deckOwner, String deckName) throws HallException {
        _hallDataAccessLock.writeLock().lock();
        try {
            var tournament = _tournamentService.getTournamentById(tournamentId);
            if (tournament == null) {
                _log.trace("Player '" + player.getName() + "' attempted to register deck '" + deckName + "' for tournament '" + tournamentId + "', which was not found.");
                throw new HallException("That tournament was not found; it may already be over.");
            }

            LotroDeck lotroDeck = validateUserAndDeck(_formatLibrary.getFormat(tournament.getFormatCode()), deckOwner, deckName, tournament.getCollectionType());
            if (!tournament.playerSubmittedDeck(player.getName(), lotroDeck)) {
                _log.trace("Player '" + player.getName() + "' failed to register deck '" + deckName + "' for tournament '" + tournament.getTournamentName() + "'.");
                throw new HallException("Could not register your deck with tournament '" + tournament.getTournamentName() + "'. "
                        + "Deck registration may have closed, or you are not in this tournament. "
                        + "Please contact an administrator if you think this was in error.");
            }

            _log.trace("Player '" + player.getName() + "' registered deck '" + deckName + "' for tournament '" + tournament.getTournamentName() + "' successfully.");
            hallChanged();
            return "Registered deck '" + deckName + "' with tournament '" + tournament.getTournamentName() + "' successfully. "
                    + "If you make an update to your deck, you will need to register it here again for any changes to take effect.";
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void leaveAwaitingTable(Player player, String tableId) {
        _hallDataAccessLock.writeLock().lock();
        try {
            if (tableHolder.leaveAwaitingTable(player, tableId))
                hallChanged();
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public boolean leaveAwaitingTablesForLeavingPlayer(Player player) {
        _hallDataAccessLock.writeLock().lock();
        try {
            return tableHolder.leaveAwaitingTablesForPlayer(player);
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    public void signupUserForHall(Player player, HallChannelVisitor hallChannelVisitor) {
        _hallDataAccessLock.readLock().lock();
        try {
            HallCommunicationChannel channel = new HallCommunicationChannel(_nextChannelNumber++);
            channel.processCommunicationChannel(this, player, hallChannelVisitor);
            _playerChannelCommunication.put(player, channel);
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    public HallCommunicationChannel getCommunicationChannel(Player player, int channelNumber) throws SubscriptionExpiredException, SubscriptionConflictException {
        _hallDataAccessLock.readLock().lock();
        try {
            HallCommunicationChannel communicationChannel = _playerChannelCommunication.get(player);
            if (communicationChannel != null) {
                if (communicationChannel.getChannelNumber() == channelNumber) {
                    return communicationChannel;
                } else {
                    throw new SubscriptionConflictException();
                }
            } else {
                throw new SubscriptionExpiredException();
            }
        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    protected void processHall(Player player, HallInfoVisitor visitor) {
        //Commentators are users permitted to watch tournament matches for the purposes of stream broadcasting.
        //TODO: enhance this logic to not apply to tournaments that the commentator is themselves participating in
        final boolean isAdmin = player.hasType(Player.Type.ADMIN) || player.hasType(Player.Type.COMMENTATOR);

        _hallDataAccessLock.readLock().lock();
        try {
            visitor.serverTime(DateUtils.getStringDateWithHour());
            if (_motd != null)
                visitor.motd(_motd);
            visitor.shutdownMode(_shutdown);

            tableHolder.processTables(isAdmin, player, visitor);
            tableHolder.processScriptedTables(isAdmin, player, _lotroServer.scriptedTables(), visitor);
            _tournamentService.processTournamentsForHall(_formatLibrary, player, visitor);

        } finally {
            _hallDataAccessLock.readLock().unlock();
        }
    }

    private LotroDeck validateUserAndDeck(LotroFormat format, Player player, String deckName, CollectionType collectionType) throws HallException {
        return validateUserAndDeck(format, player, deckName, collectionType, null);
    }

    private LotroDeck validateUserAndDeck(LotroFormat format, Player player, String deckName, CollectionType collectionType, League league) throws HallException {
        return validateUserAndDeck(format, player, deckName, collectionType, league, player);
    }

    /**
     * @param player       the deck's owner (the Librarian for a Deck Library deck)
     * @param seatedPlayer the player who will play the deck; league deck rules (e.g. by standing) are worked out for them
     */
    private LotroDeck validateUserAndDeck(LotroFormat format, Player player, String deckName, CollectionType collectionType, League league, Player seatedPlayer) throws HallException {
        LotroDeck lotroDeck = _lotroServer.getParticipantDeck(player, deckName);
        if (lotroDeck == null) {
            _log.debug("Player '" + player.getName() + "' attempting to use deck '" + deckName + "' but failed.");
            throw new HallException("You don't have a deck registered yet");
        }

        try {
            lotroDeck = format.applyErrata(lotroDeck);
            DeckValidationContext context = null;
            if (league != null) {
                context = _leagueService.buildDeckValidationContext(league, seatedPlayer.getName());
            }
            lotroDeck = validateUserAndDeck(format, player, collectionType, lotroDeck, context);
        } catch (DeckInvalidException e) {
            throw new HallException("Your selected deck is not valid for this format: " + e.getMessage());
        }

        return lotroDeck;
    }

    private LotroDeck validateUserAndDeck(LotroFormat format, Player player, CollectionType collectionType, LotroDeck lotroDeck, DeckValidationContext context) throws HallException, DeckInvalidException {
        String validation = format.validateDeckForHall(lotroDeck, context);
        if (validation == null || !validation.isEmpty()) {
            throw new DeckInvalidException(validation);
        }

        // Now check if player owns all the cards
        if (collectionType.getCode().equals("default")) {
            CardCollection ownedCollection = _collectionsManager.getPlayerCollection(player, "permanent+trophy");

            LotroDeck filteredSpecialCardsDeck = new LotroDeck(lotroDeck.getDeckName());
            filteredSpecialCardsDeck.setNotes(lotroDeck.getNotes());
            filteredSpecialCardsDeck.setTargetFormat(lotroDeck.getTargetFormat());
            if (lotroDeck.getRing() != null)
                filteredSpecialCardsDeck.setRing(filterCard(lotroDeck.getRing(), ownedCollection));
            filteredSpecialCardsDeck.setRingBearer(filterCard(lotroDeck.getRingBearer(), ownedCollection));

            if (format.usesMaps() && lotroDeck.getMap() != null) {
                filteredSpecialCardsDeck.setMap(filterCard(lotroDeck.getMap(), ownedCollection));
            }

            for (String site : lotroDeck.getSites())
                filteredSpecialCardsDeck.addSite(filterCard(site, ownedCollection));

            for (Map.Entry<String, Integer> cardCount : CollectionUtils.getTotalCardCount(lotroDeck.getDrawDeckCards()).entrySet()) {
                String blueprintId = cardCount.getKey();
                int count = cardCount.getValue();

                int owned = ownedCollection.getItemCount(blueprintId);
                //Since the cards we are validating may be automatic errata IDs, we check and see
                // if the base version of the errata ID is owned in foil, and count that if so.
                if (blueprintId.endsWith("*")) {
                    var ids = format.findBaseCards(_library.getBaseBlueprintId(blueprintId));
                    if (ids.size() == 1) {
                        owned += ownedCollection.getItemCount(ids.stream().findFirst() + "*");
                    }
                }
                int fromOwned = Math.min(owned, count);

                int set = Integer.parseInt(blueprintId.split("_")[0]);

                for (int i = 0; i < fromOwned; i++)
                    filteredSpecialCardsDeck.addCard(blueprintId);
                if (count - fromOwned > 0) {
                    String baseBlueprintId = _library.getBaseBlueprintId(blueprintId);
                    for (int i = 0; i < (count - fromOwned); i++) {
                        //hacking in foil support for errata foils
                        if (set > 19 && blueprintId.endsWith("*")) {
                            filteredSpecialCardsDeck.addCard(blueprintId);
                        } else {
                            filteredSpecialCardsDeck.addCard(baseBlueprintId);
                        }
                    }
                }
            }

            lotroDeck = filteredSpecialCardsDeck;
        } else {
            CardCollection collection = _collectionsManager.getPlayerCollection(player, collectionType.getCode());
            if (collection == null)
                throw new HallException("You are not registered for this league; go to the Events tab to sign up.  If this is a Draft, make sure to click on 'Go to Draft' to get your cards.");

            Map<String, Integer> deckCardCounts = CollectionUtils.getTotalCardCountForDeck(lotroDeck);

            for (Map.Entry<String, Integer> cardCount : deckCardCounts.entrySet()) {
                String overtID = cardCount.getKey();
                String errataID = format.applyErrata(cardCount.getKey());
                var baseIDs = format.findBaseCards(cardCount.getKey());

                int collectionCount = collection.getItemCount(cardCount.getKey());

                if (!errataID.equals(overtID)) {
                    collection.getItemCount(errataID);
                }

                var alts = _library.getAllAlternates(cardCount.getKey());
                if (alts != null) {
                    for (String id : alts) {
                        collectionCount += collection.getItemCount(id);
                    }
                }

                if (collectionCount < cardCount.getValue()) {
                    String cardName = null;
                    try {
                        cardName = GameUtils.getFullName(_library.getLotroCardBlueprint(cardCount.getKey()));
                        throw new HallException("You cannot use this deck for this League; your collection for this League does not contain one or more cards: " + cardName + " required " + cardCount.getValue() + ", owned " + collectionCount + " (and others)");
                    } catch (CardNotFoundException e) {
                        // Ignore, card player has in a collection, should not disappear
                    }
                }
            }
        }
        return lotroDeck;
    }

    private String filterCard(String blueprintId, CardCollection ownedCollection) {
        if (ownedCollection.getItemCount(blueprintId) == 0)
            return _library.getBaseBlueprintId(blueprintId);
        return blueprintId;
    }

    private String getTournamentName(GameTable table) {
        final League league = table.getGameSettings().league();
        if (league != null)
            return league.getName() + " - " + table.getGameSettings().leagueSerie().getName();
        else
            return "Casual - " + table.getGameSettings().timeSettings().name();
    }

    private void createGameFromTable(GameTable gameTable) {
        createGameFromTable(gameTable, null, BotService.GENERAL_BOT_NAME);
    }

    private void createGameFromTable(GameTable gameTable, LotroDeck botDeck, String botName) {
        Set<LotroGameParticipant> players = new HashSet<>(gameTable.getPlayers());
        if (botDeck != null) {
            players.add(new LotroGameParticipant(botName, botDeck));
        }
        LotroGameParticipant[] participants = players.toArray(new LotroGameParticipant[0]);
        if (GameSeed.isSeeded()) {
            // Seeded test servers: the same players give the same game, so their order can't depend on object hashes
            Arrays.sort(participants, Comparator.comparing(LotroGameParticipant::getPlayerId));
        }
        final League league = gameTable.getGameSettings().league();
        final LeagueSerieInfo leagueSerie = gameTable.getGameSettings().leagueSerie();

        GameResultListener listener = null;
        if (league != null) {
            listener = new GameResultListener() {
                @Override
                public void gameFinished(String winnerPlayerId, String winReason, Map<String, String> loserPlayerIdsWithReasons) {
                    _leagueService.reportLeagueGameResult(league, leagueSerie, winnerPlayerId, loserPlayerIdsWithReasons.keySet().iterator().next());
                }

                @Override
                public void gameCancelled() {
                    // Do nothing...
                }
            };
        }

        LotroGameMediator mediator = createGameMediator(participants, listener, getTournamentName(gameTable), gameTable.getGameSettings());
        gameTable.startGame(mediator);
    }

    private LotroGameMediator createGameMediator(LotroGameParticipant[] participants, GameResultListener listener, String tournamentName, GameSettings gameSettings) {
        // Build RTMD game info if this is an RTMD league game
        GameExtraInfo extraInfo = null;
        if (gameSettings.league() != null) {
            var playerNames = new ArrayList<String>();
            for (var p : participants) playerNames.add(p.getPlayerId());
            extraInfo = _leagueService.buildRTMDGameInfo(gameSettings.league(), playerNames);
        }

        final LotroGameMediator lotroGameMediator = _lotroServer.createNewGame(tournamentName, participants, gameSettings, extraInfo);
        if (listener != null)
            lotroGameMediator.addGameResultListener(listener);
        lotroGameMediator.startGame();
        lotroGameMediator.addGameResultListener(_notifyHallListeners);

        return lotroGameMediator;
    }

    private class NotifyHallListenersGameResultListener implements GameResultListener {
        @Override
        public void gameCancelled() {
            hallChanged();
        }

        @Override
        public void gameFinished(String winnerPlayerId, String winReason, Map<String, String> loserPlayerIdsWithReasons) {
            hallChanged();
        }
    }

    public TournamentCallback getTournamentCallback(Tournament tourney) {
        return new HallTournamentCallback(tourney);
    }

    private int _tickCounter = 60;
    /** The scripted games the hall last listed (see cleanup), by game id. */
    private Set<String> _scriptedShown = Set.of();

    public void cleanup(boolean forceRefresh) throws SQLException, IOException {
        _hallDataAccessLock.writeLock().lock();
        try {
            boolean changed = tableHolder.removeFinishedGames();
            //The scripted games are not the hall's tables: it looks for one begun or ended each time round
            Set<String> scripted = new HashSet<>();
            for (LotroServer.ScriptedTable table : _lotroServer.scriptedTables())
                scripted.add(table.gameId());
            if (!scripted.equals(_scriptedShown)) {
                _scriptedShown = scripted;
                changed = true;
            }

            long currentTime = System.currentTimeMillis();
            Map<Player, HallCommunicationChannel> visitCopy = new LinkedHashMap<>(_playerChannelCommunication);
            for (Map.Entry<Player, HallCommunicationChannel> lastVisitedPlayer : visitCopy.entrySet()) {
                if (currentTime > lastVisitedPlayer.getValue().getLastAccessed() + _playerTableInactivityPeriod) {
                    Player player = lastVisitedPlayer.getKey();
                    boolean leftTables = leaveAwaitingTablesForLeavingPlayer(player);
                    boolean leftQueues = leaveQueuesForLeavingPlayer(player);
                    changed |= (leftTables || leftQueues);
                }

                if (currentTime > lastVisitedPlayer.getValue().getLastAccessed() + _playerChatInactivityPeriod) {
                    Player player = lastVisitedPlayer.getKey();
                    _playerChannelCommunication.remove(player);
                }
            }

            if (forceRefresh) {
                _tournamentService.reloadTournaments(tableHolder);
            }

            changed |= _tournamentService.processTournamentQueues();
            changed |= _tournamentService.processTournaments(this);

            // Materialise any scheduled leagues that are within their lead time (cheap: real work once a day)
            if (_leagueScheduleService != null) {
                _leagueScheduleService.processDueSchedulesDaily();
            }

            if (_tickCounter == 60 || forceRefresh) {
                _tickCounter = 0;
                changed |= _tournamentService.refreshQueues();
            }
            _tickCounter++;

            if (changed) {
                hallChanged();
            }

        } catch (Exception ex) {
            throw new RuntimeException("Error during server cleanup.", ex);
        } finally {
            _hallDataAccessLock.writeLock().unlock();
        }
    }

    @Override
    public void cleanup() throws SQLException, IOException {
        cleanup(false);
    }

    public class HallTournamentCallback implements TournamentCallback {
        private final String tournamentId;
        private final String tournamentName;
        private final GameSettings gameSettings;

        private HallTournamentCallback(Tournament tournament) {
            tournamentId = tournament.getTournamentId();
            tournamentName = tournament.getTournamentName();
            // Tournaments with no prizes or with 'casual' in their names are not competitive
            boolean casual = tournament.getInfo().Parameters().prizes == Tournament.PrizeType.NONE
                            || tournamentName.toLowerCase().contains("casual");

            if (tournament.isWC()) {
                gameSettings = new GameSettings(null, _formatLibrary.getFormat(tournament.getFormatCode()),
                        tournamentId, null, null, true, true, false,
                        false, GameTimer.CHAMPIONSHIP_TIMER, null, false);
            } else {
                gameSettings = new GameSettings(null, _formatLibrary.getFormat(tournament.getFormatCode()),
                        tournamentId, null, null, !casual, !casual, false,
                        false, GameTimer.TOURNAMENT_TIMER, null, false);
            }
        }

        @Override
        public void createGame(String playerOne, LotroDeck deckOne, String playerTwo, LotroDeck deckTwo) {
            final LotroGameParticipant[] participants = new LotroGameParticipant[2];
            participants[0] = new LotroGameParticipant(playerOne, deckOne);
            participants[1] = new LotroGameParticipant(playerTwo, deckTwo);
            createGameInternal(participants);
        }

        private void createGameInternal(final LotroGameParticipant[] participants) {
            _hallDataAccessLock.writeLock().lock();
            try {
                if (!_shutdown) {
                    final GameTable gameTable = tableHolder.setupTournamentTable(gameSettings, participants);
                    final LotroGameMediator mediator = createGameMediator(participants,
                            new GameResultListener() {
                                @Override
                                public void gameFinished(String winnerPlayerId, String winReason, Map<String, String> loserPlayerIdsWithReasons) {
                                    _tournamentService.getTournamentById(tournamentId).reportGameFinished(winnerPlayerId, loserPlayerIdsWithReasons.keySet().iterator().next());
                                }

                                @Override
                                public void gameCancelled() {
                                    createGameInternal(participants);
                                }
                            }, tournamentName, gameSettings);
                    gameTable.startGame(mediator);
                }
            } finally {
                _hallDataAccessLock.writeLock().unlock();
            }
        }

        @Override
        public void broadcastMessage(String message, Collection<String> toWhom) {
            try {
                //check-in callback
                if (toWhom == null ) {
                    _hallChat.sendMessageNoHistory("TournamentSystem", message, true);
                } else {
                    StringBuilder builder = new StringBuilder("TournamentSystemTo:");
                    toWhom.forEach(player -> builder.append(player).append(";"));
                    _hallChat.sendMessageNoHistory(builder.substring(0, builder.length() - 1), message, true);
                }
            } catch (PrivateInformationException exp) {
                // Ignore, sent as admin
            } catch (ChatCommandErrorException e) {
                // Ignore, no command
            }
        }
    }

    public ManualGameSpawner createManualGameSpawner(Tournament tourney, LotroFormat format, GameTimer timer, String description) {
        // admin-made tables (Tournament Admin > manual tables) go through the same cleaning as players' descriptions
        return new ManualGameSpawner(tourney, format, timer, sanitizeTableDescription(description));
    }

    public class ManualGameSpawner implements TournamentCallback {
        private final String _tournamentName;
        private final GameSettings _settings;

        private ManualGameSpawner(Tournament tourney, LotroFormat format, GameTimer timer, String description) {
            _tournamentName = tourney.getTournamentName();
            _settings = new GameSettings(null, format,
                    tourney.getTournamentId(), null, null, true, false, false, false, timer, description, false);
        }

        @Override
        public void createGame(String playerOne, LotroDeck deckOne, String playerTwo, LotroDeck deckTwo) {
            final LotroGameParticipant[] participants = new LotroGameParticipant[2];
            participants[0] = new LotroGameParticipant(playerOne, deckOne);
            participants[1] = new LotroGameParticipant(playerTwo, deckTwo);
            createGameInternal(participants);
        }

        private void createGameInternal(final LotroGameParticipant[] participants) {
            _hallDataAccessLock.writeLock().lock();
            try {
                if (!_shutdown) {
                    final GameTable gameTable = tableHolder.setupTournamentTable(_settings, participants);
                    final LotroGameMediator mediator = createGameMediator(participants,
                            _notifyHallListeners, _tournamentName, _settings);
                    gameTable.startGame(mediator);
                }
            } finally {
                _hallDataAccessLock.writeLock().unlock();
            }
        }

        @Override
        public void broadcastMessage(String message, Collection<String> toWhom) {
            try {
                //check-in callback
                if (toWhom == null) {
                    _hallChat.sendMessageNoHistory("TournamentSystem", message, true);
                } else {
                    StringBuilder builder = new StringBuilder("TournamentSystemTo:");
                    toWhom.forEach(player -> builder.append(player).append(";"));
                    _hallChat.sendMessageNoHistory(builder.substring(0, builder.length() - 1), message, true);
                }
            } catch (PrivateInformationException exp) {
                // Ignore, sent as admin
            } catch (ChatCommandErrorException e) {
                // Ignore, no command
            }
        }
    }
}
