package com.gempukku.lotro.scenario;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * A scenario's opening (the file's top-level 'opening'): what the scenario is, read before anything is asked.  How it
 * is read and written, what a message in it may not say, what is checked in it, and when the page is sent it to show
 * by itself.
 */
public class ScenarioOpeningTest {
    private static final String OPENING = """
            	opening: [
            		{
            			header: The Ford
            			text: "Aragorn stands at the ford with [[gandalf]] behind him."
            			anchor: card:aragorn
            			side: right
            		}
            		"**Keep Aragorn alive.**"
            		{
            			text: Open Aragorn's card to read on.
            			advance: inspect(aragorn)
            		}
            	]
            """;

    /** A puzzle with one slot, a card for the hand, and the opening. */
    private static final String HELD = OPENING + """
            	kind: puzzle
            	coverage: guided
            	options: {
            		opponentDelayMs: 0
            		autoPass: true
            	}
            	opponent: {
            		fallback: pass
            	}
            	pool: set:1
            	slots: {
            		trick: {
            			zone: hand
            			filter: cardtype:EVENT
            		}
            	}
            	setup: {
            		freeps: {
            			characters: aragorn, gandalf
            		}
            	}
            """;

    /* ---------------------------------------------------------------- the file */

    @Test
    public void theOpeningIsReadAndWrittenBackAsWritten() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(HELD);
        assertEquals(3, def.opening.size());
        ScenarioDefinition.Message first = def.opening.getFirst();
        assertEquals("The Ford", first.header);
        assertEquals(List.of("card:aragorn"), first.anchor);
        assertEquals("right", first.side);
        assertEquals("**Keep Aragorn alive.**", def.opening.get(1).text);
        assertEquals(ScenarioDefinition.Advance.INSPECT, def.opening.get(2).advance);
        assertEquals("aragorn", def.opening.get(2).advanceCard);

        ScenarioDefinition again = ScenarioPuzzleTest.roundTrip(def);
        assertEquals(3, again.opening.size());
        String written = ScenarioWriter.toHjson(again, ScenarioTesting.library());
        assertTrue(written, written.contains("\topening: [\n"));
        //(read first, so written before the steps)
        assertTrue(written, written.indexOf("\topening:") < written.indexOf("\tsteps:"));
        assertEquals(List.of(), ScenarioValidator.validate(def, ScenarioTesting.library()));
    }

    @Test
    public void aScenarioWithNoOpeningWritesNone() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse("");
        assertTrue(def.opening.isEmpty());
        assertFalse(ScenarioWriter.toHjson(def, null).contains("opening:"));
    }

    @Test
    public void whatAMessageCanDoOnlyWithADecisionIsRefusedInTheOpening() {
        ScenarioPuzzleTest.assertRejected("opening: [\n{\ntext: x\nadvance: decision\n}\n]", "opening[1]: the opening is read before anything is asked");
        ScenarioPuzzleTest.assertRejected("opening: [\n{\ntext: x\non: ready\n}\n]", "opening[1]: the opening is read before anything is asked");
        ScenarioPuzzleTest.assertRejected("opening: [\n{\ntext: x\nchoices: {\na: A\nb: B\n}\n}\n]", "opening[1].choices: ");
        ScenarioPuzzleTest.assertRejected("opening: [\nx\n{\ntext: y\nrequire: {\ntype: canSpot\nfilter: aragorn\n}\n}\n]", "opening[2].require: ");
        ScenarioPuzzleTest.assertRejected("opening: [\n{\ntext: x\nonce: false\n}\n]", "opening[1].once: ");
        //(and what names no card, as anywhere)
        ScenarioPuzzleTest.assertRejected("opening: [\n{\ntext: x\nanchor: card:nobody\n}\n]", "opening[1].anchor");
    }

    @Test
    public void theOpeningsTextIsCheckedAsAStepsIs() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse("opening: [\n\"Look out for [[Nobody In Particular]].\"\n]");
        List<String> problems = new ScenarioText(def, ScenarioTesting.library(), ScenarioTesting.format(def.format), null).check(def);
        assertEquals(problems.toString(), 1, problems.size());
        assertTrue(problems.getFirst(), problems.getFirst().startsWith("opening[1]: "));
        assertTrue(problems.getFirst(), problems.getFirst().contains("Nobody In Particular"));

        //A printed part of a slot's card is checked as a step's is
        ScenarioDefinition slotted = ScenarioTesting.parse(HELD.replace("anchor: card:aragorn", "anchor: card:trick:strength"));
        List<String> found = ScenarioValidator.validate(slotted, ScenarioTesting.library());
        assertTrue(found.toString(), found.stream().anyMatch(problem -> problem.startsWith("opening[1]: card:trick:strength: 'trick' is a slot")));
    }

    /* ---------------------------------------------------------------- the page */

    static ScenarioPuzzleTest.Client connect(LiveScenario live) throws Exception {
        LotroGameMediator mediator = new LotroGameMediator("1", live, LotroServer.SCENARIO_TIMER, false);
        mediator.startGame();
        ScenarioPuzzleTest.Client client = new ScenarioPuzzleTest.Client(mediator);
        Thread.sleep(50);
        client.poll();
        return client;
    }

    @Test
    public void aHeldPuzzlesPageIsSentItsOpeningToShowAndTheGameBuiltWithPicksIsNot() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(HELD);
        LiveScenario held = ScenarioPuzzleTest.live(def, Map.of());
        assertTrue(held.Holding());
        ScenarioPuzzleTest.Client client = connect(held);
        assertEquals("edit", client.info.getString("mode"));
        JSONObject briefing = client.briefing;
        assertNotNull("The held page is sent the opening", briefing);
        assertTrue(briefing.getBooleanValue("shows"));
        JSONArray messages = briefing.getJSONArray("messages");
        assertEquals(3, messages.size());
        JSONObject first = messages.getJSONObject(0);
        assertEquals("The Ford", first.getString("header"));
        assertEquals("next", first.getString("advance"));
        assertEquals(0, first.getIntValue("index"));
        assertTrue(first.getString("html"), first.getString("html").contains("Gandalf"));
        assertEquals("card:aragorn", first.getJSONArray("anchors").getString(0));
        assertTrue(messages.getJSONObject(1).getString("html"), messages.getJSONObject(1).getString("html").contains("<strong>Keep Aragorn alive.</strong>"));
        assertEquals("inspect", messages.getJSONObject(2).getString("advance"));
        //(the cards it points at, by their ids on the table)
        assertEquals(held.Table().Card("aragorn").getCardId(), briefing.getJSONObject("cards").getIntValue("aragorn"));
        assertEquals(0, client.decisionsSeen);

        //Submit: the game built with the picks still has the opening (for the menu's Briefing), but not to show by itself
        LiveScenario picked = ScenarioPuzzleTest.live(def, Map.of("trick", "1_108"));
        ScenarioPuzzleTest.Client playing = connect(picked);
        assertEquals("play", playing.info.getString("mode"));
        assertNotNull(playing.briefing);
        assertFalse(playing.briefing.getBooleanValue("shows"));
        assertEquals(3, playing.briefing.getJSONArray("messages").size());
    }

    @Test
    public void aGameStartedAgainFromThePageOrTakenBackDoesNotShowItAgain() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(HELD);
        //Change cards: the held puzzle again, from a page that has read it
        LiveScenario changing = ScenarioPuzzleTest.live(def, Map.of());
        changing.SetBriefed(true);
        assertFalse(connect(changing).briefing.getBooleanValue("shows"));
        //A take-back is the same game again
        LiveScenario fresh = ScenarioPuzzleTest.live(def, Map.of());
        assertTrue(fresh.BriefingShows());
        assertFalse(fresh.Again(fresh.Table().Journal().upTo(0)).BriefingShows());
    }

    @Test
    public void aScenarioThatIsNotHeldIsSentItsOpeningBeforeItsFirstStep() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(OPENING + """
                	options: {
                		opponentDelayMs: 0
                	}
                	setup: {
                		freeps: {
                			characters: aragorn, gandalf
                		}
                	}
                	steps: [
                		{
                			when: human, action, phase(fellowship)
                			messages: The first step.
                		}
                	]
                """);
        LiveScenario live = ScenarioPuzzleTest.live(def, Map.of());
        assertFalse(live.Holding());
        ScenarioPuzzleTest.Client client = connect(live);
        assertNotNull(client.briefing);
        assertTrue(client.briefing.getBooleanValue("shows"));
        assertNotNull(client.step);
        assertTrue(client.kinds.toString(), client.kinds.indexOf("briefing") < client.kinds.indexOf("step"));
        //(nothing in the game waited for it: the first step is up as it would be without one)
        assertEquals(1, client.step.getIntValue("step"));
    }

    @Test
    public void aScenarioWithNoOpeningSendsNone() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(HELD.replace(OPENING, ""));
        ScenarioPuzzleTest.Client client = connect(ScenarioPuzzleTest.live(def, Map.of()));
        assertNull(client.briefing);
        assertNotNull(client.info);
    }
}
