package com.gempukku.lotro.scenario;

import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.db.DeckDAO;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.GameRecorder;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.hall.GameTimer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.Assert.*;

/**
 * Scripted games (tutorials, puzzles, sandboxes, an author's draft) as the server seats them: the timer they run on.
 */
public class ScriptedGameTablesTest {
    private static final Player PLAYER = new Player(1, "Tester", "", "u", null, null, null, null, false);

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
}
