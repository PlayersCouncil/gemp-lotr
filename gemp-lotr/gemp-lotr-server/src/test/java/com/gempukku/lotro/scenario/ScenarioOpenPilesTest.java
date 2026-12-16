package com.gempukku.lotro.scenario;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.game.LotroGameMediator;
import com.gempukku.lotro.game.LotroServer;
import com.gempukku.lotro.game.PhysicalCard;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The hidden piles a scenario lets the person look in (options.openPiles): how the file says it, and what the person,
 * and nobody else, is given of them, while a puzzle is held for its picks and while its game is played.  Looking
 * changes nothing: no deck is shuffled or put in another order, and nothing is revealed (rules.forbid sees nothing).
 */
public class ScenarioOpenPilesTest {
    /** A puzzle whose solver may look in the opponent's hand and their own draw deck, with a slot in that deck. */
    private static final String PUZZLE = """
            	kind: puzzle
            	coverage: guided
            	options: {
            		opponentDelayMs: 0
            		autoPass: true
            		openPiles: opp.hand, self.deck
            	}
            	opponent: {
            		fallback: pass
            	}
            	rules: {
            		forbid: shuffle, reveal
            	}
            	pool: set:1
            	slots: {
            		deep: {
            			zone: deck
            			position: 2
            		}
            	}
            	setup: {
            		freeps: {
            			characters: aragorn
            			deck: gandalf, boromir, servant1
            		}
            		shadow: {
            			hand: runner1, bowman, marksman
            		}
            	}
            """;

    /* ---------------------------------------------------------------- the file */

    @Test
    public void thePilesAreReadInTheirOwnOrderAndWrittenBack() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(PUZZLE);
        assertEquals(List.of(ScenarioDefinition.OpenPile.SELF_DECK, ScenarioDefinition.OpenPile.OPP_HAND), def.openPiles);
        String written = ScenarioWriter.toHjson(ScenarioPuzzleTest.roundTrip(def), null);
        assertTrue(written, written.contains("\t\topenPiles: self.deck, opp.hand\n"));
        assertEquals(List.of(), ScenarioValidator.validate(def, ScenarioTesting.library()));
        //Every one, in any case, as a [list]
        ScenarioDefinition all = ScenarioTesting.parse("options: {\n openPiles: [ \"OPP.ADVENTUREDECK\", \"opp.deck\", \"Opp.Hand\", \"self.deck\" ]\n}");
        assertEquals(List.of(ScenarioDefinition.OpenPile.values()), all.openPiles);
        assertTrue(ScenarioWriter.toHjson(all, null).contains("openPiles: self.deck, opp.deck, opp.hand, opp.adventureDeck"));
        //Left out, or false: none, and nothing is written
        for (String none : List.of("", "options: {\n openPiles: false\n}")) {
            ScenarioDefinition plain = ScenarioTesting.parse(none);
            assertEquals(List.of(), plain.openPiles);
            assertFalse(ScenarioWriter.toHjson(plain, null).contains("openPiles"));
        }
    }

    @Test
    public void aPileThatIsNotHiddenOrNotAPileIsRefusedSayingTheOnesThereAre() {
        ScenarioPuzzleTest.assertRejected("options: {\n openPiles: opp.discard\n}",
                "options.openPiles: 'opp.discard' is not a pile the person can be let look in.  The hidden piles are self.deck, "
                        + "opp.deck, opp.hand, opp.adventureDeck (your own draw deck, and the opponent's draw deck, hand and "
                        + "adventure deck)");
        ScenarioPuzzleTest.assertRejected("options: {\n openPiles: hand\n}", "'hand' is not a pile the person can be let look in");
    }

    /* ---------------------------------------------------------------- the game */

    private static List<String> blueprints(Map<String, Object> piles, String zone) {
        JSONArray cards = JSON.parseObject(JSON.toJSONString(piles)).getJSONArray("cards");
        List<String> found = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            JSONObject card = cards.getJSONObject(i);
            if (card.getString("zone").equals(zone)) {
                assertEquals("each card's place in its pile", found.size(), card.getIntValue("at"));
                found.add(card.getString("owner") + ":" + card.getString("blueprintId"));
            }
        }
        return found;
    }

    private static List<String> deck(LiveScenario live, Seat seat) {
        List<String> order = new ArrayList<>();
        for (PhysicalCard card : live.Table().gameState().getDeck(live.Table().Player(seat)))
            order.add(card.getBlueprintId());
        return order;
    }

    @Test
    public void thePersonIsGivenThePilesCardsWhileHeldAndWhilePlayingAndNothingChanges() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse(PUZZLE);
        //Held for its picks: the deck as it is laid out, its slot still empty
        LiveScenario held = ScenarioPuzzleTest.live(def, Map.of());
        assertTrue(held.Holding());
        LotroGameMediator mediator = new LotroGameMediator("1", held, LotroServer.SCENARIO_TIMER, false);
        mediator.startGame();
        ScenarioPuzzleTest.Client client = new ScenarioPuzzleTest.Client(mediator);
        Thread.sleep(50);
        client.poll();
        assertEquals(List.of("self.deck", "opp.hand"), client.info.getJSONArray("openPiles").toJavaList(String.class));
        List<String> before = deck(held, Seat.FREEPS);
        Map<String, Object> piles = mediator.scenarioPiles(ScenarioPuzzleTest.HUMAN);
        //(the deck as the setup lays it, its undeclared cards after: as the game has it, top first)
        assertEquals(List.of("freeps:0_64", "freeps:0_65", "freeps:1_83", "freeps:1_83", "freeps:1_116"), blueprints(piles, "deck"));
        assertEquals(List.of("0_64", "0_65", "1_83", "1_83", "1_116"), before);
        assertEquals(List.of("shadow:1_178", "shadow:2_60", "shadow:1_176"), blueprints(piles, "hand"));
        //(read again: the same, and the deck as it was)
        assertEquals(JSON.toJSONString(piles), JSON.toJSONString(mediator.scenarioPiles(ScenarioPuzzleTest.HUMAN)));
        assertEquals(before, deck(held, Seat.FREEPS));
        //Nobody else is given them: the opponent's player, a spectator, a stranger
        assertNull(mediator.scenarioPiles(held.OpponentPlayer()));
        assertNull(mediator.scenarioPiles("somebody watching"));

        //Played with its pick: the picked card in its place, read as often as liked, and nothing forbidden happened
        LiveScenario playing = ScenarioPuzzleTest.live(def, Map.of("deep", "1_102"));
        assertFalse(playing.Holding());
        LotroGameMediator game = new LotroGameMediator("2", playing, LotroServer.SCENARIO_TIMER, false);
        game.startGame();
        Thread.sleep(50);
        before = deck(playing, Seat.FREEPS);
        assertEquals(List.of("0_64", "1_102", "0_65", "1_83", "1_83", "1_116"), before);
        for (int i = 0; i < 3; i++)
            assertEquals(List.of("freeps:0_64", "freeps:1_102", "freeps:0_65", "freeps:1_83", "freeps:1_83", "freeps:1_116"),
                    blueprints(game.scenarioPiles(ScenarioPuzzleTest.HUMAN), "deck"));
        assertEquals(before, deck(playing, Seat.FREEPS));
        assertNull("not ended by a shuffle or a reveal", playing.Result());
    }

    @Test
    public void theOpponentsPilesAreTheOtherSeatsFromTheShadowSeatToo() throws Exception {
        ScenarioDefinition def = ScenarioTesting.parse("""
                	human: shadow
                	options: {
                		opponentDelayMs: 0
                		openPiles: opp.deck, opp.hand, self.deck
                	}
                	setup: {
                		freeps: {
                			hand: gandalf
                			deck: boromir, servant1
                		}
                		shadow: {
                			deck: bowman
                		}
                	}
                """);
        LiveScenario live = ScenarioPuzzleTest.live(def, Map.of());
        LotroGameMediator mediator = new LotroGameMediator("3", live, LotroServer.SCENARIO_TIMER, false);
        mediator.startGame();
        Thread.sleep(50);
        Map<String, Object> piles = mediator.scenarioPiles(ScenarioPuzzleTest.HUMAN);
        //(self.deck first, as OpenPile has them, then the opponent's deck: one "deck" list, pile by pile, each as the game
        // has it, its undeclared cards after the declared)
        List<String> both = new ArrayList<>();
        for (String id : deck(live, Seat.SHADOW))
            both.add("shadow:" + id);
        for (String id : deck(live, Seat.FREEPS))
            both.add("freeps:" + id);
        assertEquals(both, blueprints2(piles, "deck"));
        assertEquals("shadow:2_60", both.getFirst());
        assertEquals("the opponent's deck from its top", "freeps:0_65", both.get(both.size() - deck(live, Seat.FREEPS).size()));
        assertEquals(List.of("freeps:0_64"), blueprints(piles, "hand"));
    }

    /** The cards of a zone in every pile listed, each pile counting its own places. */
    private static List<String> blueprints2(Map<String, Object> piles, String zone) {
        JSONArray cards = JSON.parseObject(JSON.toJSONString(piles)).getJSONArray("cards");
        List<String> found = new ArrayList<>();
        for (int i = 0; i < cards.size(); i++) {
            JSONObject card = cards.getJSONObject(i);
            if (card.getString("zone").equals(zone))
                found.add(card.getString("owner") + ":" + card.getString("blueprintId"));
        }
        return found;
    }

    @Test
    public void aScenarioThatOpensNoPileGivesNobodyAnything() throws Exception {
        LiveScenario live = ScenarioPuzzleTest.live(ScenarioTesting.parse("options: {\n opponentDelayMs: 0\n}"), Map.of());
        LotroGameMediator mediator = new LotroGameMediator("4", live, LotroServer.SCENARIO_TIMER, false);
        mediator.startGame();
        assertNull(mediator.scenarioPiles(ScenarioPuzzleTest.HUMAN));
    }
}
