package com.gempukku.lotro.builder;

import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.collection.CollectionSerializer;
import com.gempukku.lotro.argonauth.ArgonauthClient;
import com.gempukku.lotro.argonauth.ArgonauthConfig;
import com.gempukku.lotro.argonauth.PcAccountService;
import com.gempukku.lotro.common.AppConfig;
import com.gempukku.lotro.collection.CollectionsManager;
import com.gempukku.lotro.collection.TransferDAO;
import com.gempukku.lotro.cache.CacheManager;
import com.gempukku.lotro.db.*;
import com.gempukku.lotro.events.EventHistoryService;
import com.gempukku.lotro.draft2.SoloDraftDefinitions;
import com.gempukku.lotro.draft3.TableDraftDefinitions;
import com.gempukku.lotro.game.*;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.hall.HallServer;
import com.gempukku.lotro.league.LeagueFactory;
import com.gempukku.lotro.league.LeagueScheduleService;
import com.gempukku.lotro.league.LeagueService;
import com.gempukku.lotro.merchant.MerchantService;
import com.gempukku.lotro.packs.DraftPackStorage;
import com.gempukku.lotro.packs.ProductLibrary;
import com.gempukku.lotro.packs.ProductLibraryPackOpener;
import com.gempukku.lotro.patchnotes.LibraryCardLookup;
import com.gempukku.lotro.patchnotes.PatchNoteAnnouncer;
import com.gempukku.lotro.patchnotes.PatchNotesLibrary;
import com.gempukku.lotro.prizes.PrizeService;
import com.gempukku.lotro.scenario.ScenarioAuthoring;
import com.gempukku.lotro.scenario.ScenarioLibrary;
import com.gempukku.lotro.scenario.ScenarioRunLog;
import com.gempukku.lotro.scenario.ScenarioShelf;
import com.gempukku.lotro.service.AdminService;
import com.gempukku.lotro.service.LoggedUserHolder;
import com.gempukku.lotro.service.LoginThrottle;
import com.gempukku.lotro.bots.BotService;
import com.gempukku.lotro.tournament.TournamentDAO;
import com.gempukku.lotro.tournament.TournamentMatchDAO;
import com.gempukku.lotro.tournament.TournamentPlayerDAO;
import com.gempukku.lotro.tournament.TournamentService;

import java.io.File;
import java.lang.reflect.Type;
import java.util.Map;

public class ServerBuilder {
    private static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(ServerBuilder.class);

    public static void CreatePrerequisites(Map<Type, Object> objectMap) {
        final LotroCardBlueprintLibrary library = new LotroCardBlueprintLibrary();
        objectMap.put(LotroCardBlueprintLibrary.class, library);
        objectMap.put(ProductLibrary.class, new ProductLibrary(library));

        LoggedUserHolder loggedUserHolder = new LoggedUserHolder();
        loggedUserHolder.start();
        objectMap.put(LoggedUserHolder.class, loggedUserHolder);
        // Password checks (POST /login, linking an old account to a PC account) share one count of failures
        objectMap.put(LoginThrottle.class, new LoginThrottle());

        CollectionSerializer collectionSerializer = new CollectionSerializer();
        objectMap.put(CollectionSerializer.class, collectionSerializer);

        MarkdownParser parser = new MarkdownParser();
        objectMap.put(MarkdownParser.class, parser);
    }

    public static void CreateServices(Map<Type, Object> objectMap) {
        objectMap.put(AdventureLibrary.class,
                new DefaultAdventureLibrary());

        objectMap.put(LotroFormatLibrary.class,
                new LotroFormatLibrary(
                        extract(objectMap, AdventureLibrary.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class)));

        objectMap.put(GameHistoryService.class,
                new GameHistoryService(
                        extract(objectMap, GameHistoryDAO.class)));
        objectMap.put(GameRecorder.class,
                new GameRecorder(
                        extract(objectMap, GameHistoryService.class),
                        extract(objectMap, PlayerDAO.class)));

        objectMap.put(CollectionsManager.class,
                new CollectionsManager(
                        extract(objectMap, PlayerDAO.class),
                        extract(objectMap, CollectionDAO.class),
                        extract(objectMap, TransferDAO.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, ProductLibrary.class)));

        objectMap.put(SoloDraftDefinitions.class,
                new SoloDraftDefinitions(
                    extract(objectMap, CollectionsManager.class),
                    extract(objectMap, LotroCardBlueprintLibrary.class),
                    extract(objectMap, LotroFormatLibrary.class)
                ));

        objectMap.put(TableDraftDefinitions.class,
                new TableDraftDefinitions(
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class)
                ));

        objectMap.put(PrizeService.class,
                new PrizeService(
                        extract(objectMap, CollectionsManager.class),
                        extract(objectMap, PlayerDAO.class),
                        extract(objectMap, CollectionDAO.class),
                        extract(objectMap, PrizePlaceholderDAO.class),
                        extract(objectMap, PrizeAwardDAO.class),
                        extract(objectMap, LeagueDAO.class),
                        extract(objectMap, LeagueMatchDAO.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, ProductLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, SoloDraftDefinitions.class)));

        objectMap.put(LeagueService.class,
                new LeagueService(
                        extract(objectMap, LeagueDAO.class),
                        extract(objectMap, LeagueMatchDAO.class),
                        extract(objectMap, LeagueParticipationDAO.class),
                        extract(objectMap, CollectionsManager.class),
                        extract(objectMap, TransferDAO.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, ProductLibrary.class),
                        extract(objectMap, SoloDraftDefinitions.class),
                        extract(objectMap, PrizeService.class)));

        objectMap.put(LeagueFactory.class,
                new LeagueFactory(
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, ProductLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, SoloDraftDefinitions.class),
                        extract(objectMap, LeagueDAO.class),
                        extract(objectMap, LeagueService.class)));
        extract(objectMap, LeagueFactory.class).setPrizeService(extract(objectMap, PrizeService.class));

        objectMap.put(LeagueScheduleService.class,
                new LeagueScheduleService(
                        extract(objectMap, LeagueScheduleDAO.class),
                        extract(objectMap, LeagueFactory.class),
                        extract(objectMap, LeagueService.class)));

        objectMap.put(EventHistoryService.class,
                new EventHistoryService(
                        extract(objectMap, LeagueDAO.class),
                        extract(objectMap, TournamentDAO.class),
                        extract(objectMap, ProductLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, SoloDraftDefinitions.class)));
        // The intended extension point: CacheManager is already in the object map by the time services are built,
        // so the admin panel's "Clear Server Cache" picks this up without AdminRequestHandler naming it.
        extract(objectMap, CacheManager.class).addCache(extract(objectMap, EventHistoryService.class));

        // Server Info > Patch Notes: the Markdown files in the web root's patchnotes/ folder, shipped with each deploy.
        // [[card links]] in them are looked up in the card library (and again after it is reloaded).  The newest page
        // is read and rendered in the background now, so the first visitor does not wait for it.
        LibraryCardLookup patchNoteCards = new LibraryCardLookup(extract(objectMap, LotroCardBlueprintLibrary.class));
        PatchNotesLibrary patchNotes = new PatchNotesLibrary(new File(AppConfig.getWebPath(), "patchnotes"),
                patchNoteCards);
        objectMap.put(PatchNotesLibrary.class, patchNotes);
        // past server announcements show in the feed too (re-read every couple of minutes)
        patchNotes.setAnnouncements(extract(objectMap, TransferDAO.class)::getPastAnnouncements);
        extract(objectMap, CacheManager.class).addCache(patchNotes);
        extract(objectMap, LotroCardBlueprintLibrary.class).subscribeToRefreshes(patchNotes::cardsChanged);
        Thread patchNotesWarmUp = new Thread(() -> patchNotes.warmUp(5), "patch-notes-warm-up");
        patchNotesWarmUp.setDaemon(true);
        patchNotesWarmUp.start();
        // Each new patch note is announced in the hall's announcement popup for two weeks from its date (checked
        // shortly after start-up and then every minute; see PatchNoteAnnouncer).
        PatchNoteAnnouncer patchNoteAnnouncer = new PatchNoteAnnouncer(patchNotes, extract(objectMap, TransferDAO.class),
                patchNoteCards);
        objectMap.put(PatchNoteAnnouncer.class, patchNoteAnnouncer);
        patchNoteAnnouncer.start(PatchNoteAnnouncer.DEFAULT_FIRST_CHECK_DELAY_MS, PatchNoteAnnouncer.DEFAULT_CHECK_INTERVAL_MS);

        // Scenarios (tutorials, puzzles, sandboxes): the public ones and the ones players have written, which live in
        // a data folder of their own outside the repository (scenarios.user.path); the ones that ship in the cards
        // module's scenarios/ folder are brought into its public/ folder without undoing what was done on the server.
        // Once the server is serving (StartBackgroundWork), the library's own thread reads them, plays each through,
        // and keeps looking for files that change, so a scenario can be edited in place on a running server and no
        // request waits for any of it.
        String userScenarios = AppConfig.getProperty("scenarios.user.path");
        ScenarioLibrary scenarios = new ScenarioLibrary(AppConfig.getResourceFile("scenarios"),
                userScenarios == null || userScenarios.isBlank() ? null : new File(userScenarios),
                extract(objectMap, LotroCardBlueprintLibrary.class),
                extract(objectMap, LotroFormatLibrary.class)::getFormat,
                patchNoteCards);
        objectMap.put(ScenarioLibrary.class, scenarios);
        extract(objectMap, CacheManager.class).addCache(scenarios);
        // a scenario is checked against the cards, so it is checked again when they change
        extract(objectMap, LotroCardBlueprintLibrary.class).subscribeToRefreshes(scenarios::clearCache);

        objectMap.put(AdminService.class,
                new AdminService(
                        extract(objectMap, PlayerDAO.class),
                        extract(objectMap, IpBanDAO.class),
                        extract(objectMap, LoggedUserHolder.class)
                ));

        objectMap.put(MerchantService.class,
                new MerchantService(
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, CollectionsManager.class)));

        objectMap.put(ChatServer.class, new ChatServer(
                extract(objectMap, IgnoreDAO.class),
                extract(objectMap, PlayerDAO.class)));

        objectMap.put(TournamentService.class,
                new TournamentService(
                        extract(objectMap, CollectionsManager.class),
                        extract(objectMap, ProductLibrary.class),
                        new DraftPackStorage(),
                        extract(objectMap, TournamentDAO.class),
                        extract(objectMap, TournamentPlayerDAO.class),
                        extract(objectMap, TournamentMatchDAO.class),
                        extract(objectMap, GameHistoryDAO.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, SoloDraftDefinitions.class),
                        extract(objectMap, TableDraftDefinitions.class),
                        extract(objectMap, ChatServer.class),
                        extract(objectMap, PrizeService.class)));

        objectMap.put(BotService.class,
                new BotService(
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, PlayerDAO.class)
                ));

        objectMap.put(LotroServer.class,
                new LotroServer(
                        extract(objectMap, DeckDAO.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, ChatServer.class),
                        extract(objectMap, GameRecorder.class),
                        extract(objectMap, MarkdownParser.class),
                        extract(objectMap, BotService.class),
                        new ProductLibraryPackOpener(extract(objectMap, ProductLibrary.class))));

        ScenarioRunLog scenarioRunLog = new ScenarioRunLog(extract(objectMap, ScenarioDAO.class), extract(objectMap, GameRecorder.class));
        objectMap.put(ScenarioRunLog.class, scenarioRunLog);
        extract(objectMap, LotroServer.class).setScenarioRunLog(scenarioRunLog);
        // Writing scenarios by playing them: each author's draft, and the game it is being written in
        ScenarioAuthoring authoring = new ScenarioAuthoring(
                extract(objectMap, ScenarioLibrary.class),
                extract(objectMap, LotroCardBlueprintLibrary.class),
                extract(objectMap, LotroFormatLibrary.class)::getFormat,
                patchNoteCards,
                extract(objectMap, LotroServer.class)::seatAuthoringGame,
                new File(AppConfig.getWebPath(), "images/scenarios"));
        objectMap.put(ScenarioAuthoring.class, authoring);
        // My Scenarios and Scenario Admin: copying, submitting for review, approving, the archive
        ScenarioShelf shelf = new ScenarioShelf(scenarios, extract(objectMap, LotroCardBlueprintLibrary.class));
        // (a scenario submitted for review is not to be changed: a draft of it open in the authoring tool is closed)
        shelf.onLocked(authoring::closeOn);
        objectMap.put(ScenarioShelf.class, shelf);

        objectMap.put(HallServer.class,
                new HallServer(
                        extract(objectMap, IgnoreDAO.class),
                        extract(objectMap, LotroServer.class),
                        extract(objectMap, ChatServer.class),
                        extract(objectMap, LeagueService.class),
                        extract(objectMap, TournamentService.class),
                        extract(objectMap, LotroCardBlueprintLibrary.class),
                        extract(objectMap, LotroFormatLibrary.class),
                        extract(objectMap, CollectionsManager.class),
                        extract(objectMap, AdminService.class),
                        extract(objectMap, LeagueScheduleService.class)
                ));

        // The PC account (PC-ACCOUNT.md). In test mode, the default, there is none, and Argonauth is never reached for.
        ArgonauthConfig argonauth = ArgonauthConfig.read(AppConfig::getProperty);
        LOGGER.info("PC accounts: sso.mode is " + argonauth.mode().name().toLowerCase()
                + (argonauth.enabled() ? ", at " + argonauth.issuer() + " as " + argonauth.clientId() : ""));
        objectMap.put(ArgonauthConfig.class, argonauth);
        LoginThrottle loginThrottle = extract(objectMap, LoginThrottle.class);
        objectMap.put(PcAccountService.class,
                new PcAccountService(
                        argonauth,
                        argonauth.enabled() ? new ArgonauthClient(argonauth) : null,
                        extract(objectMap, PlayerDAO.class),
                        extract(objectMap, PlayerArgonauthDAO.class),
                        extract(objectMap, LoggedUserHolder.class),
                        extract(objectMap, HallServer.class)::isPlayerBusy,
                        new PcAccountService.Leaving() {
                            private final HallServer _hall = extract(objectMap, HallServer.class);

                            @Override
                            public HallServer.LogOutEnds wouldEnd(String playerName) {
                                return _hall.whatLoggingOutEnds(playerName);
                            }

                            @Override
                            public void loggedOut(Player player) throws Exception {
                                _hall.playerLoggedOut(player);
                            }

                            @Override
                            public void shutOut(Player player) throws Exception {
                                _hall.playerShutOut(player);
                            }
                        },
                        // a Gemp password guessed while linking counts with the ones guessed at the login form
                        new PcAccountService.Attempts() {
                            @Override
                            public boolean isBlocked(String name, String ip, long now) {
                                return loginThrottle.isBlocked(name, ip, now);
                            }

                            @Override
                            public void failed(String name, String ip, long now) {
                                loginThrottle.failed(name, ip, now);
                            }

                            @Override
                            public void succeeded(String name, String ip, long now) {
                                loginThrottle.succeeded(name, ip, now);
                            }
                        },
                        System::currentTimeMillis));
    }

    private static <T> T extract(Map<Type, Object> objectMap, Class<T> clazz) {
        T result = (T) objectMap.get(clazz);
        if (result == null)
            throw new RuntimeException("Unable to find class " + clazz.getName());
        return result;
    }

    public static void StartServers(Map<Type, Object> objectMap) {
        extract(objectMap, HallServer.class).startServer();
        extract(objectMap, LotroServer.class).startServer();
        extract(objectMap, ChatServer.class).startServer();
        extract(objectMap, PcAccountService.class).start();
    }

    /** What is started once the server is serving, so that it does not hold up the start: reading the scenarios. */
    public static void StartBackgroundWork(Map<Type, Object> objectMap) {
        extract(objectMap, ScenarioLibrary.class).startChecking(0, ScenarioLibrary.DEFAULT_CHECK_INTERVAL_MS);
    }

    public static void StopServers(Map<Type, Object> objectMap) {
        extract(objectMap, ScenarioLibrary.class).stopChecking();
        extract(objectMap, HallServer.class).stopServer();
        extract(objectMap, LotroServer.class).stopServer();
        extract(objectMap, ChatServer.class).stopServer();
    }
}
