package com.gempukku.lotro.scenario;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.chat.ChatServer;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.db.DeckDAO;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.GameRecorder;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.Player;
import com.gempukku.lotro.game.state.GameEvent;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * A held puzzle watched: whoever watches is shown its slots and the solver's picks as they change, and its opening,
 * and nothing else of the scenario (its steps and their messages, its solutions, its outcome, its opponent's orders,
 * what its slots may hold).
 */
public class ScriptedPuzzleWatchingTest {
    private static final Player SOLVER = new Player(1, "Tester", "", "u", null, null, null, null, false);
    private static final Player WATCHER = new Player(2, "Watcher", "", "u", null, null, null, null, false);
    private static final String PARAPET = "5_87";
    private static final String ALDOR = "4_262";
    private static final String ARMORY = "5_79";

    private LotroServer _server;

    @Before
    public void setUp() {
        _server = new LotroServer(Mockito.mock(DeckDAO.class), ScenarioTesting.library(),
                new ChatServer(Mockito.mock(IgnoreDAO.class), Mockito.mock(PlayerDAO.class)),
                Mockito.mock(GameRecorder.class), new MarkdownParser(), null, null);
    }

    /** Decipher's puzzle 10 with an opening and a step of its own, each of whose words is easy to look for. */
    static ScenarioDefinition puzzle() throws Exception {
        String text = ScenarioTesting.read(new File("src/test/resources/scenarios/puzzles/10-defending-the-keep.hjson").toPath());
        text = text.replace("\tsteps: [\n\t]", """
                \topening: [
                \t\t{
                \t\t\theader: Helm's Deep
                \t\t\ttext: The siege has begun.
                \t\t}
                \t\t{
                \t\t\theader: The objective
                \t\t\ttext: Keep every companion alive.
                \t\t}
                \t]
                \tsteps: [
                \t\t{
                \t\t\twhen: human, archeryWound
                \t\t\tmessages: Wound Aldor, as the secret step says.
                \t\t\tallow: choose(ally)
                \t\t}
                \t]""");
        assertTrue("the fixture has the steps it had", text.contains("as the secret step says"));
        ScenarioDefinition def = ScenarioParser.parse(text);
        def.opponentDelayMs = 0;
        return def;
    }

    private LotroGameMediator start(ScenarioDefinition def) throws Exception {
        return _server.createScenarioGame(SOLVER, def, ScenarioTesting.format(def.format), t -> t, false);
    }

    /** The scenario's events a page has been sent so far, by kind, the latest of each. */
    private static Map<String, JSONObject> said(ScriptedGameTablesTest.Page page) {
        Map<String, JSONObject> said = new java.util.LinkedHashMap<>();
        for (GameEvent event : page.events)
            if (event.getType() == GameEvent.Type.SCENARIO) {
                JSONObject json = JSON.parseObject(event.getScenario());
                said.put(json.getString("type"), json);
            }
        return said;
    }

    private static ScriptedGameTablesTest.Page watch(LotroGameMediator game) throws Exception {
        ScriptedGameTablesTest.Page page = new ScriptedGameTablesTest.Page();
        game.signupUserForGame(WATCHER, page);
        return page;
    }

    private static void poll(LotroGameMediator game, ScriptedGameTablesTest.Page page) throws Exception {
        game.processVisitor(game.getCommunicationChannel(WATCHER, page.channel), page.channel, WATCHER.getName(), page);
    }

    @Test
    public void aSpectatorIsShownTheSlotsTheOpeningAndTheNamesAndNothingElse() throws Exception {
        LotroGameMediator held = start(puzzle());
        assertTrue(held.getScenario().Holding());
        ScriptedGameTablesTest.Page page = watch(held);
        Map<String, JSONObject> said = said(page);
        assertEquals(Set.of("names", "opening", "held"), said.keySet());

        JSONObject opening = said.get("opening");
        assertEquals(Set.of("type", "messages"), opening.keySet());
        assertEquals(2, opening.getJSONArray("messages").size());
        JSONObject objective = opening.getJSONArray("messages").getJSONObject(1);
        assertEquals(Set.of("header", "html"), objective.keySet());
        assertEquals("The objective", objective.getString("header"));
        assertTrue(objective.getString("html").contains("Keep every companion alive."));

        JSONObject heldEvent = said.get("held");
        assertEquals(Set.of("type", "additionalCards", "slots", "picks", "change"), heldEvent.keySet());
        assertEquals("support", heldEvent.getString("additionalCards"));
        assertEquals(0, heldEvent.getJSONObject("picks").size());
        List<String> ids = heldEvent.getJSONArray("slots").stream().map(slot -> ((JSONObject) slot).getString("id")).toList();
        assertEquals(List.of("condition", "ally"), ids);
        for (Object slot : heldEvent.getJSONArray("slots")) {
            JSONObject json = (JSONObject) slot;
            assertTrue("a slot is drawn from its place and label alone: " + json.keySet(),
                    Set.of("id", "label", "zone", "seat", "on", "position", "siteNumber", "comes").containsAll(json.keySet()));
        }
        assertEquals("a Rohan ally", heldEvent.getJSONArray("slots").getJSONObject(1).getString("label"));

        //Nothing of what is the solver's alone, wherever it might hide
        String all = page.events.stream().filter(event -> event.getType() == GameEvent.Type.SCENARIO)
                .map(GameEvent::getScenario).reduce("", String::concat);
        for (String secret : List.of("secret step", "archeryWound", "published", "Parapet makes",
                "Every companion came through", "A companion fell", "canSpot", "eager", "culture:ROHAN",
                "set:1-6", "cardtype:", "solutions", "steps", "outcome", "mode", "level", "info"))
            assertFalse("a spectator is sent '" + secret + "': " + all, all.contains(secret));
    }

    @Test
    public void aSpectatorSeesThePicksAsTheSolverMakesChangesAndClearsThem() throws Exception {
        LotroGameMediator held = start(puzzle());
        ScriptedGameTablesTest.Page page = watch(held);

        assertNull(held.scenarioHoldPicks(SOLVER.getName(), Map.of("ally", ALDOR)));
        poll(held, page);
        JSONObject picks = said(page).get("held").getJSONObject("picks");
        assertEquals(Set.of("ally"), picks.keySet());
        assertEquals(ALDOR, picks.getJSONObject("ally").getString("blueprintId"));
        assertTrue(picks.getJSONObject("ally").getString("name").startsWith("Aldor"));

        assertNull(held.scenarioHoldPicks(SOLVER.getName(), Map.of("ally", ALDOR, "condition", ARMORY)));
        assertNull(held.scenarioHoldPicks(SOLVER.getName(), Map.of("ally", ALDOR, "condition", PARAPET)));
        poll(held, page);
        picks = said(page).get("held").getJSONObject("picks");
        assertEquals(PARAPET, picks.getJSONObject("condition").getString("blueprintId"));

        //Cleared: a slot not named is empty
        assertNull(held.scenarioHoldPicks(SOLVER.getName(), Map.of("condition", PARAPET)));
        poll(held, page);
        assertEquals(Set.of("condition"), said(page).get("held").getJSONObject("picks").keySet());

        //Somebody who comes now is shown the picks as they stand
        ScriptedGameTablesTest.Page late = new ScriptedGameTablesTest.Page();
        held.signupUserForGame(new Player(3, "Late", "", "u", null, null, null, null, false), late);
        assertEquals(Set.of("condition"), said(late).get("held").getJSONObject("picks").keySet());
        assertEquals(Map.of("condition", PARAPET), held.getScenario().HeldPicks());
    }

    @Test
    public void onlyTheSolverSaysThePicksAndOnlyCardsThatFitAreKept() throws Exception {
        LotroGameMediator held = start(puzzle());
        assertNotNull(held.scenarioHoldPicks(WATCHER.getName(), Map.of("ally", ALDOR)));
        assertEquals(Map.of(), held.getScenario().HeldPicks());

        //(Parapet is a condition, not an ally; and there is no such slot as 'deep')
        assertNotNull(held.scenarioHoldPicks(SOLVER.getName(), Map.of("ally", PARAPET, "condition", ARMORY, "deep", ALDOR)));
        assertEquals(Map.of("condition", ARMORY), held.getScenario().HeldPicks());

        //A game built with the picks is not held: it takes no more
        LotroGameMediator built = _server.createScenarioGame(SOLVER, held.getScenario().Definition(),
                ScenarioTesting.format("scenario"), t -> t, false, null, Map.of("ally", ALDOR, "condition", PARAPET), false);
        assertFalse(built.getScenario().Holding());
        assertNotNull(built.scenarioHoldPicks(SOLVER.getName(), Map.of("ally", ALDOR)));
        ScriptedGameTablesTest.Page page = watch(built);
        assertEquals("a game in play shows no slots", Set.of("names", "opening"), said(page).keySet());
    }

    private LotroGameMediator start(ScenarioDefinition def, Map<String, String> picks, boolean chooseAgain) throws Exception {
        return _server.createScenarioGame(SOLVER, def, ScenarioTesting.format(def.format), t -> t, false, null, picks,
                false, true, chooseAgain);
    }

    @Test
    public void changeCardsHoldsThePuzzleAgainWithTheCardsItWasBuiltWith() throws Exception {
        ScenarioDefinition def = puzzle();
        Map<String, String> tried = Map.of("ally", ALDOR, "condition", ARMORY);
        LotroGameMediator built = start(def, tried, false);
        assertFalse(built.getScenario().Holding());

        LotroGameMediator again = start(def, null, true);
        assertTrue(again.getScenario().Holding());
        assertEquals(tried, again.getScenario().HeldPicks());
        //...as the solver's page and whoever watches are told it from the first
        assertEquals(Set.of("ally", "condition"), ((Map<?, ?>) again.scenarioHeld(SOLVER.getName()).get("picks")).keySet());
        ScriptedGameTablesTest.Page page = watch(again);
        JSONObject picks = said(page).get("held").getJSONObject("picks");
        assertEquals(ALDOR, picks.getJSONObject("ally").getString("blueprintId"));
        assertEquals(ARMORY, picks.getJSONObject("condition").getString("blueprintId"));

        //Submit with nothing touched: the same game
        LotroGameMediator resubmitted = start(def, again.getScenario().HeldPicks(), false);
        assertEquals(tried, resubmitted.getScenario().Picks());

        //A puzzle opened afresh (not Change cards) starts empty
        LotroGameMediator fresh = start(def, null, false);
        assertTrue(fresh.getScenario().Holding());
        assertEquals(Map.of(), fresh.getScenario().HeldPicks());
        assertEquals(0, said(watch(fresh)).get("held").getJSONObject("picks").size());
    }

    @Test
    public void changeCardsLeavesOutACardThatNoLongerFitsItsSlot() throws Exception {
        LotroGameMediator built = start(puzzle(), Map.of("ally", ALDOR, "condition", PARAPET), false);
        assertFalse(built.getScenario().Holding());
        //The file changed since: the ally slot now takes a Gondor ally, which Aldor is not
        String text = ScenarioWriter.toHjson(puzzle(), ScenarioTesting.library())
                .replace("culture:ROHAN cardtype:ALLY", "culture:GONDOR cardtype:ALLY");
        ScenarioDefinition changed = ScenarioParser.parse(text);
        changed.opponentDelayMs = 0;
        assertNotEquals(puzzle().slots.get("ally").filter(), changed.slots.get("ally").filter());
        LotroGameMediator again = start(changed, null, true);
        assertEquals(Map.of("condition", PARAPET), again.getScenario().HeldPicks());
    }
}
