package com.gempukku.lotro.hall;

import com.gempukku.lotro.chat.ChatRoomMediator;
import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.collection.CollectionsManager;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.league.LeagueService;
import com.gempukku.lotro.scenario.LiveScenario;
import com.gempukku.lotro.scenario.ScenarioDefinition;
import com.gempukku.lotro.service.AdminService;
import com.gempukku.lotro.tournament.TournamentService;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Scripted games (tutorials, puzzles, sandboxes) in the hall: each is a table being played, which anybody may watch
 * and nobody may join, and the hall hears of one begun or ended without being told.
 */
public class HallScriptedTablesTest {
    private HallServer _hall;
    private LotroServer _lotroServer;
    private final List<LotroServer.ScriptedTable> _scripted = new ArrayList<>();
    private final Player _alice = new Player(1, "alice", "pass", "u", null, null, null, null, false);
    private final Player _bob = new Player(2, "bob", "pass", "u", null, null, null, null, false);

    @Before
    public void setUp() {
        LotroFormatLibrary formatLibrary = Mockito.mock(LotroFormatLibrary.class);
        Mockito.when(formatLibrary.getHallFormats()).thenReturn(Map.of());

        ChatServer chatServer = Mockito.mock(ChatServer.class);
        Mockito.when(chatServer.createChatRoom(Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyInt(),
                Mockito.anyBoolean(), Mockito.any(), Mockito.any())).thenReturn(Mockito.mock(ChatRoomMediator.class));

        IgnoreDAO ignoreDAO = Mockito.mock(IgnoreDAO.class);
        Mockito.when(ignoreDAO.getIgnoredUsers(Mockito.anyString())).thenReturn(Collections.emptySet());

        _lotroServer = Mockito.mock(LotroServer.class);
        Mockito.when(_lotroServer.scriptedTables()).thenAnswer(invocation -> new ArrayList<>(_scripted));

        _hall = new HallServer(ignoreDAO, _lotroServer, chatServer,
                Mockito.mock(LeagueService.class), Mockito.mock(TournamentService.class),
                Mockito.mock(LotroCardBlueprintLibrary.class), formatLibrary, Mockito.mock(CollectionsManager.class),
                Mockito.mock(AdminService.class));
    }

    /** A scripted game of alice's, as LotroServer lists it. */
    private static LotroServer.ScriptedTable scripted(String gameId, ScenarioDefinition.Kind kind, String title,
                                                      String opponentName, boolean holding) {
        ScenarioDefinition def = new ScenarioDefinition();
        def.kind = kind;
        def.title = title;
        def.opponentName = opponentName;
        LiveScenario scenario = Mockito.mock(LiveScenario.class);
        Mockito.when(scenario.Definition()).thenReturn(def);
        Mockito.when(scenario.Holding()).thenReturn(holding);
        LotroGameMediator mediator = Mockito.mock(LotroGameMediator.class);
        Mockito.when(mediator.getScenario()).thenReturn(scenario);
        Mockito.when(mediator.getGameId()).thenReturn(gameId);
        Mockito.when(mediator.getGameStatus()).thenReturn("At sites: 1, 1");
        return new LotroServer.ScriptedTable(gameId, "alice", 1_000L, mediator);
    }

    private record Seen(Map<String, Map<String, String>> tables, HallChannelVisitor visitor, HallCommunicationChannel channel) { }

    private Seen signUp(Player player) throws Exception {
        Map<String, Map<String, String>> tables = new LinkedHashMap<>();
        HallChannelVisitor visitor = Mockito.mock(HallChannelVisitor.class);
        Mockito.doAnswer(invocation -> {
            tables.put(invocation.getArgument(0), invocation.getArgument(1));
            return null;
        }).when(visitor).addTable(Mockito.anyString(), Mockito.anyMap());
        _hall.signupUserForHall(player, visitor);
        ArgumentCaptor<Integer> number = ArgumentCaptor.forClass(Integer.class);
        Mockito.verify(visitor).channelNumber(number.capture());
        return new Seen(tables, visitor, _hall.getCommunicationChannel(player, number.getValue()));
    }

    @Test
    public void aScriptedGameIsATableBeingPlayedThatAnybodyMayWatch() throws Exception {
        _scripted.add(scripted("7", ScenarioDefinition.Kind.TUTORIAL, "Into the Wild", "The Shadow", false));
        _scripted.add(scripted("8", ScenarioDefinition.Kind.PUZZLE, "Like That Would Happen", null, true));

        Seen bob = signUp(_bob);
        Map<String, String> tutorial = bob.tables().get(TableHolder.SCRIPTED_TABLE + "7");
        assertNotNull("listed: " + bob.tables(), tutorial);
        assertEquals("7", tutorial.get("gameId"));
        assertEquals("PLAYING", tutorial.get("status"));
        assertEquals("true", tutorial.get("watchable"));
        assertEquals("Tutorial", tutorial.get("format"));
        //(in sections, as an ordinary table's: this one is in no campaign)
        assertEquals("Tutorial - Into the Wild", tutorial.get("tournament"));
        //(its opponent marked as no person, whatever the scenario calls it)
        assertEquals("alice,~The Shadow", tutorial.get("players"));
        assertEquals("At sites: 1, 1", tutorial.get("statusDescription"));
        assertEquals("false", tutorial.get("playing"));
        assertEquals("false", tutorial.get("isPrivate"));

        //A puzzle held for its cards says so; its opponent goes by the name the game shows it by
        Map<String, String> puzzle = bob.tables().get(TableHolder.SCRIPTED_TABLE + "8");
        assertEquals("Puzzle", puzzle.get("format"));
        assertEquals("Choosing cards", puzzle.get("statusDescription"));
        assertEquals("alice,~Puzzle", puzzle.get("players"));
        assertEquals("Puzzle - Like That Would Happen", puzzle.get("tournament"));

        //A name already marked is not marked again (a scenario file's cannot be: ScenarioParser holds it to letters and
        //the like; a sandbox's or a test's set in code can)
        _scripted.add(scripted("9", ScenarioDefinition.Kind.SANDBOX, "Sandbox", "~Gollum", false));
        Map<String, String> sandbox = signUp(_bob).tables().get(TableHolder.SCRIPTED_TABLE + "9");
        assertEquals("alice,~Gollum", sandbox.get("players"));
        assertEquals("Sandbox - Sandbox", sandbox.get("tournament"));

        //Its player sees it as their own table, and the hall does not open it for them as a game just started
        Seen alice = signUp(_alice);
        assertEquals("true", alice.tables().get(TableHolder.SCRIPTED_TABLE + "7").get("playing"));
        Mockito.verify(alice.visitor(), Mockito.never()).newPlayerGame(Mockito.anyString());
    }

    @Test
    public void theHallHearsOfAScriptedGameBegunOrEnded() throws Exception {
        Seen bob = signUp(_bob);
        bob.channel().processCommunicationChannel(_hall, _bob, Mockito.mock(HallChannelVisitor.class));
        assertFalse(bob.channel().registerRequest(() -> { }));

        _scripted.add(scripted("7", ScenarioDefinition.Kind.SANDBOX, "Sandbox", null, false));
        _hall.cleanup();
        assertTrue("a scripted game begun wakes the hall", bob.channel().registerRequest(() -> { }));

        bob.channel().processCommunicationChannel(_hall, _bob, Mockito.mock(HallChannelVisitor.class));
        _hall.cleanup();
        assertFalse("nothing changed", bob.channel().registerRequest(() -> { }));

        _scripted.clear();
        _hall.cleanup();
        assertTrue("a scripted game ended wakes the hall", bob.channel().registerRequest(() -> { }));
    }
}
