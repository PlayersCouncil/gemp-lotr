package com.gempukku.lotro.scenario;

import com.gempukku.lotro.PrivateInformationException;
import com.gempukku.lotro.chat.ChatMessage;
import com.gempukku.lotro.chat.ChatRoomMediator;
import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.db.DeckDAO;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.GameNotices;
import com.gempukku.lotro.game.GameRecorder;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.ParticipantCommunicationVisitor;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.game.state.GameEvent;
import com.gempukku.lotro.hall.GameTimer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.Assert.*;

/**
 * Scripted games (tutorials, puzzles, sandboxes, an author's draft) as the server seats them: the timer they run on,
 * and the table they are in the hall: listed, watched by anybody, whose room nobody but the player talks in and where
 * nobody's coming or going is said.
 */
public class ScriptedGameTablesTest {
    private static final Player PLAYER = new Player(1, "Tester", "", "u", null, null, null, null, false);
    private static final Player WATCHER = new Player(2, "Watcher", "", "u", null, null, null, null, false);

    private ScheduledExecutorService _timer;
    private ChatServer _chat;
    private LotroServer _server;

    @Before
    public void setUp() {
        _timer = Executors.newScheduledThreadPool(1);
        _chat = new ChatServer(Mockito.mock(IgnoreDAO.class), Mockito.mock(PlayerDAO.class));
        _server = new LotroServer(Mockito.mock(DeckDAO.class), ScenarioTesting.library(), _chat,
                Mockito.mock(GameRecorder.class), new MarkdownParser(), null, null);
    }

    @After
    public void tearDown() {
        _timer.shutdownNow();
    }

    static ScenarioDefinition tutorial() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse("title: A Tutorial");
        def.opponentDelayMs = 0;
        return def;
    }

    static ScenarioDefinition heldPuzzle() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse("""
                kind: puzzle
                title: A Puzzle
                pool: set:1
                slots: {
                	trick: hand
                }
                """);
        def.opponentDelayMs = 0;
        return def;
    }

    /** A tutorial with a script, whose first step is a bubble for the person to read. */
    static ScenarioDefinition scriptedTutorial() throws Exception {
        ScenarioDefinition def = ScenarioParser.parse(ScenarioTesting.read(new File("src/test/resources/scenarios/into-the-wild-opening.hjson").toPath()));
        def.opponentDelayMs = 0;
        return def;
    }

    /** What a page connected to a game is sent of it. */
    static class Page implements ParticipantCommunicationVisitor {
        final List<GameEvent> events = new ArrayList<>();
        int channel;

        @Override
        public void visitChannelNumber(int channelNumber) {
            channel = channelNumber;
        }

        @Override
        public void visitClock(Map<String, Integer> secondsLeft) { }

        @Override
        public void visitGameEvent(GameEvent event) {
            events.add(event);
        }

        long scenarioEvents() {
            return events.stream().filter(event -> event.getType() == GameEvent.Type.SCENARIO).count();
        }
    }

    LotroGameMediator start(ScenarioDefinition def) throws Exception {
        return _server.createScenarioGame(PLAYER, def, ScenarioTesting.format(def.format), text -> text, false);
    }

    @Test
    public void everyScriptedGameRunsOnTheGlacialTimer() throws Exception {
        assertSame(GameTimer.GLACIAL_TIMER, start(tutorial()).getTimeSettings());

        LotroGameMediator held = start(heldPuzzle());
        assertTrue(held.getScenario().Holding());
        assertSame(GameTimer.GLACIAL_TIMER, held.getTimeSettings());

        ScenarioDefinition def = tutorial();
        LiveScenario draft = new LiveScenario(def, ScenarioTesting.library(), ScenarioTesting.format(def.format),
                PLAYER.getName(), text -> text, _timer);
        assertSame(GameTimer.GLACIAL_TIMER, _server.seatAuthoringGame(PLAYER, draft).getTimeSettings());
    }

    @Test
    public void aScriptedGameIsListedAsATableAndAnAuthorsDraftIsNot() throws Exception {
        LotroGameMediator game = start(scriptedTutorial());
        List<LotroServer.ScriptedTable> tables = _server.scriptedTables();
        assertEquals(1, tables.size());
        assertEquals(game.getGameId(), tables.getFirst().gameId());
        assertEquals(PLAYER.getName(), tables.getFirst().player());
        assertTrue(game.isAllowSpectators());

        ScenarioDefinition def = tutorial();
        LiveScenario draft = new LiveScenario(def, ScenarioTesting.library(), ScenarioTesting.format(def.format),
                PLAYER.getName(), text -> text, _timer);
        LotroGameMediator authoring = _server.seatAuthoringGame(PLAYER, draft);
        assertFalse(authoring.isAllowSpectators());
        assertEquals("the draft takes the player's place, and is not listed", List.of(), _server.scriptedTables());
    }

    @Test
    public void aSpectatorWatchesWithoutTheScenariosBubbles() throws Exception {
        LotroGameMediator game = start(scriptedTutorial());
        Page player = new Page();
        game.signupUserForGame(PLAYER, player);
        assertTrue("the player is shown the scenario", player.scenarioEvents() > 0);

        Page watcher = new Page();
        game.signupUserForGame(WATCHER, watcher);
        assertFalse("the watcher is shown the game", watcher.events.isEmpty());
        //Of the scenario, only the scripted opponent's name, as the hall's table shows it
        List<com.alibaba.fastjson2.JSONObject> said = watcher.events.stream()
                .filter(event -> event.getType() == GameEvent.Type.SCENARIO)
                .map(event -> com.alibaba.fastjson2.JSON.parseObject(event.getScenario())).toList();
        assertEquals(1, said.size());
        com.alibaba.fastjson2.JSONObject names = said.getFirst();
        assertEquals(java.util.Set.of("type", "opponent", "opponentName", "human"), names.keySet());
        assertEquals("the person, whose side a spectator watches from", PLAYER.getName(), names.getString("human"));
        assertEquals("names", names.getString("type"));
        assertEquals(LiveScenario.OPPONENT_PLAYER, names.getString("opponent"));
        assertEquals(game.getScenario().Definition().opponentTableName(), names.getString("opponentName"));
        assertEquals("as the hall's table names it", "~The Shadow", names.getString("opponentName"));
        //(the person's own page names it as the scenario does)
        assertEquals("The Shadow", game.getScenario().Definition().opponentDisplayName());
    }

    @Test
    public void aSpectatorOfAPuzzleIsToldTheOpponentsDefaultName() throws Exception {
        LotroGameMediator held = start(heldPuzzle());
        Page watcher = new Page();
        held.signupUserForGame(WATCHER, watcher);
        List<String> said = watcher.events.stream()
                .filter(event -> event.getType() == GameEvent.Type.SCENARIO).map(GameEvent::getScenario).toList();
        //(and, the puzzle being held, its slots: see ScriptedPuzzleWatchingTest)
        assertEquals("{\"type\":\"names\",\"opponent\":\"" + LiveScenario.OPPONENT_PLAYER
                + "\",\"opponentName\":\"~Puzzle\",\"human\":\"" + PLAYER.getName() + "\"}", said.getFirst());
    }

    @Test
    public void aSpectatorComesAndGoesWithoutAWordInTheRoomAndCannotTalkThere() throws Exception {
        LotroGameMediator game = start(scriptedTutorial());
        ChatRoomMediator room = _chat.getChatRoom("Game" + game.getGameId());
        room.joinUser(PLAYER.getName(), false);
        room.getChatRoomListener(PLAYER.getName()).consumeMessages();

        List<ChatMessage> watcherSees = room.joinUser(WATCHER.getName(), false);
        assertFalse("the watcher reads what was said before", watcherSees.isEmpty());
        room.partUser(WATCHER.getName());
        room.joinUser(WATCHER.getName(), false);
        assertEquals("nothing is said of the watcher's coming or going", List.of(),
                room.getChatRoomListener(PLAYER.getName()).consumeMessages());

        assertFalse(room.canPost(WATCHER.getName()));
        try {
            room.sendMessage(WATCHER.getName(), "hello", false);
            fail("A spectator's message is refused");
        } catch (PrivateInformationException expected) {
            // refused
        }
        try {
            room.sendMessage(WATCHER.getName(), "hello", true);
            fail("An admin watching is a spectator too");
        } catch (PrivateInformationException expected) {
            // refused
        }
        assertEquals(List.of(), room.getChatRoomListener(PLAYER.getName()).consumeMessages());

        assertTrue(room.canPost(PLAYER.getName()));
        room.sendMessage(PLAYER.getName(), "hello", false);
        assertEquals("hello", room.getChatRoomListener(WATCHER.getName()).consumeMessages().getLast().getMessage());
    }

    @Test
    public void aSpectatorIsToldWhereTheTablesNextGameIs() throws Exception {
        LotroGameMediator held = start(heldPuzzle());
        held.getNotices().know(WATCHER.getName());
        int seen = held.getNotices().latest(WATCHER.getName());

        //Submit: the same puzzle, built with the picks
        LotroGameMediator submitted = start(heldPuzzle());
        assertTrue(held.isFinished());
        List<GameNotices.Notice> notices = held.getNotices().after(WATCHER.getName(), seen);
        GameNotices.Notice moved = notices.stream().filter(notice -> notice.type().equals(GameNotices.MOVED)).findFirst().orElse(null);
        assertNotNull("told: " + notices, moved);
        assertEquals(submitted.getGameId(), moved.fields().get("gameId"));
        assertTrue("the player's own page goes there by itself",
                held.getNotices().after(PLAYER.getName(), 0).stream().noneMatch(notice -> notice.type().equals(GameNotices.MOVED)));
    }
}
