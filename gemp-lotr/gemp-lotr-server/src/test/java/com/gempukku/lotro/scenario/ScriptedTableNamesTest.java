package com.gempukku.lotro.scenario;

import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.game.CardNotFoundException;
import com.gempukku.lotro.db.DeckDAO;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.GameRecorder;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.game.LotroFormat;
import com.gempukku.lotro.hall.HallInfoVisitor;
import com.gempukku.lotro.hall.TableHolder;
import com.gempukku.lotro.league.LeagueService;
import com.gempukku.lotro.tournament.TournamentService;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.Mockito;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.*;

/**
 * A scripted game's table in the Game Hall, as it reads: its table info in sections as an ordinary table's
 * ("Puzzle - Decipher Puzzles - Like That Would Happen!"), the campaign the scenario is played as part of included,
 * and its scripted opponent marked with ~ so that nobody takes it for a person.
 */
public class ScriptedTableNamesTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File shipped;
    private File data;
    private ScenarioLibrary library;
    private LotroServer server;

    @Before
    public void setUp() throws Exception {
        shipped = temp.newFolder("shipped");
        data = temp.newFolder("data");
        library = new ScenarioLibrary(shipped, data, ScenarioTesting.library(), ScriptedTableNamesTest::format, null, 0, () -> 1_000_000L);
        server = new LotroServer(Mockito.mock(DeckDAO.class), ScenarioTesting.library(),
                new ChatServer(Mockito.mock(IgnoreDAO.class), Mockito.mock(PlayerDAO.class)),
                Mockito.mock(GameRecorder.class), new MarkdownParser(), null, null);
    }

    private static LotroFormat format(String code) {
        try {
            return ScenarioTesting.format(code);
        } catch (CardNotFoundException exp) {
            return null;
        }
    }

    private static void write(File folder, String path, String text) throws Exception {
        File file = new File(folder, path);
        file.getParentFile().mkdirs();
        Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
    }

    /** A scenario file: a puzzle or a tutorial, under its id and title, its opponent named as given (null: unnamed). */
    private static String scenario(String id, String kind, String title, String opponentName) {
        //(one that plays through, as the server checks each file before it lets one be started)
        String text = ScenarioTesting.scenario("""
                	steps: [
                		{
                			when: freeps, action, phase(fellowship)
                			allow: pass
                			end: complete
                		}
                	]
                """)
                .replace("id: test", "id: " + id)
                .replace("title: Test", "title: \"" + title + "\"\n\tkind: " + kind);
        return opponentName == null ? text
                : text.replace("\tformat: scenario", "\tformat: scenario\n\topponent: {\n\t\tname: \"" + opponentName + "\"\n\t}");
    }

    private static String campaign(String id, String title, int order, String... scenarios) {
        return "{\n\tid: " + id + "\n\ttitle: \"" + title + "\"\n\torder: " + order + "\n\tscenarios: [\n\t\t"
                + String.join("\n\t\t", scenarios) + "\n\t]\n}";
    }

    private record Row(String format, String info, List<String> players) { }

    /** The hall's row for a game of the scenario, started as the Play list starts it (its campaign looked up). */
    private Row playing(String playerName, String scenarioId) throws Exception {
        Player player = new Player(1, playerName, "", "u", null, null, null, null, false);
        ScenarioLibrary.Entry entry = library.get(scenarioId);
        assertNotNull(scenarioId, entry);
        entry.def().opponentDelayMs = 0;
        server.createScenarioGame(player, entry.def(), entry.format(), text -> text, false,
                library.campaignInfo(entry.id(), playerName, false));

        //(the player's own row: each player has one scripted game at a time)
        Row[] row = new Row[1];
        HallInfoVisitor visitor = Mockito.mock(HallInfoVisitor.class);
        Mockito.doAnswer(invocation -> {
            List<String> players = invocation.getArgument(8);
            if (players.getFirst().equals(playerName))
                row[0] = new Row(invocation.getArgument(5), invocation.getArgument(6), players);
            return null;
        }).when(visitor).visitTable(Mockito.anyString(), Mockito.anyString(), Mockito.anyBoolean(), Mockito.any(),
                Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyList(),
                Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.anyBoolean(), Mockito.any(), Mockito.anyLong(),
                Mockito.anyBoolean());
        new TableHolder(Mockito.mock(LeagueService.class), Mockito.mock(TournamentService.class), Mockito.mock(IgnoreDAO.class))
                .processScriptedTables(true, player, server.scriptedTables(), visitor);
        assertNotNull(row[0]);
        return row[0];
    }

    @Test
    public void aPuzzleInACampaignReadsAsKindCampaignAndTitle() throws Exception {
        write(shipped, "puzzles/like.hjson", scenario("like", "puzzle", "Like That Would Happen!", null));
        write(shipped, "campaigns/decipher.hjson", campaign("decipher", "Decipher Puzzles", 10, "like"));

        Row row = playing("ketura", "like");
        assertEquals("Puzzle", row.format());
        assertEquals("Puzzle - Decipher Puzzles - Like That Would Happen!", row.info());
        assertEquals("the scripted opponent is marked as no person", List.of("ketura", "~Puzzle"), row.players());
    }

    @Test
    public void aScenarioInNoCampaignLeavesThatSectionOut() throws Exception {
        write(shipped, "puzzles/alone.hjson", scenario("alone", "puzzle", "On Its Own", null));
        write(shipped, "tutorials/lesson.hjson", scenario("lesson", "tutorial", "A Lesson", "The Shadow"));

        assertEquals("Puzzle - On Its Own", playing("alice", "alone").info());
        Row tutorial = playing("bob", "lesson");
        assertEquals("Tutorial - A Lesson", tutorial.info());
        assertEquals("the scenario's own name for its opponent, marked", List.of("bob", "~The Shadow"), tutorial.players());
    }

    @Test
    public void aScenarioInSeveralCampaignsReadsAsTheFirstOfThem() throws Exception {
        write(shipped, "puzzles/shared.hjson", scenario("shared", "puzzle", "Shared", null));
        write(shipped, "campaigns/later.hjson", campaign("later", "Later Puzzles", 20, "shared"));
        write(shipped, "campaigns/earlier.hjson", campaign("earlier", "Earlier Puzzles", 10, "shared"));
        assertEquals("Puzzle - Earlier Puzzles - Shared", playing("ketura", "shared").info());
    }

    @Test
    public void aPlayersOwnScenarioInTheirOwnCampaignReadsAsThatCampaign() throws Exception {
        File own = new File(new File(data, "users"), "ketura");
        write(own, "puzzles/mine.hjson", scenario("mine", "puzzle", "My Puzzle", null));
        write(own, "campaigns/my-puzzles.hjson", campaign("my-puzzles", "My Puzzles", 10, "mine"));
        assertEquals("Puzzle - My Puzzles - My Puzzle", playing("ketura", "ketura/mine").info());
    }
}
