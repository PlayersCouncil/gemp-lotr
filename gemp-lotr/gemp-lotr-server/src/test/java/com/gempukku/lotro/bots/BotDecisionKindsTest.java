package com.gempukku.lotro.bots;

import com.gempukku.lotro.bots.rl.fotrstarters.models.ModelIO;
import com.gempukku.lotro.bots.rl.fotrstarters.models.ModelRegistry;
import com.gempukku.lotro.common.Culture;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.common.Race;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.framework.VirtualTableScenario;
import com.gempukku.lotro.game.CardNotFoundException;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.PhysicalCardImpl;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.game.state.LotroGame;
import com.gempukku.lotro.logic.decisions.ActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.ArbitraryCardsSelectionDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.CardActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.CardsSelectionDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.decisions.IntegerAwaitingDecision;
import com.gempukku.lotro.logic.decisions.MultipleChoiceAwaitingDecision;
import com.gempukku.lotro.logic.decisions.PlayerAssignMinionsDecision;
import com.gempukku.lotro.logic.decisions.YesNoDecision;
import com.gempukku.lotro.logic.timing.Action;
import com.gempukku.lotro.logic.timing.loops.LoopNegotiation;
import com.gempukku.lotro.logic.timing.loops.OnePlayerLoopTracker;
import com.gempukku.lotro.logic.vo.LotroDeck;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.*;

/**
 * Every kind of decision the game puts to a player, handed to each of the bots the server seats (Snaga, Goblin and
 * Uruk, built by BotService as a table gets them), in the shapes the engine sends: no options, a single forced one,
 * min 0, min = max, a max above what can be chosen, temporary ids for cards off the table, cards not in play.
 *
 * Each decision is built by hand on a real game (a test table with the bot seated under its own name) and its
 * answer is checked by the decision class's own validation. For each one the bot must answer without throwing,
 * within the time a table gives a bot, with an answer the decision accepts. Everything that goes wrong is reported
 * together, as "bot / case".
 */
public class BotDecisionKindsTest {
    /** How long a table waits for a bot (see BotService.newBot: the council is held to 1.5 s of it). */
    private static final long LIMIT_SECONDS = 5;

    private static final String OPPONENT = "Opponent";

    private static BotService service;
    /** A server that has the sp-m12 models, or null on a machine without them. */
    private static BotService withTheSet;
    /** The server that seats the bots of the test that is running. */
    private static BotService seating;

    /** A test table whose two players are seated under the names given. */
    private static final class Table extends VirtualTableScenario {
        Table(String freepsName, String shadowName) throws CardNotFoundException, DecisionResultInvalidException {
            super(new HashMap<>() {{
                      put("aragorn", "1_89");
                      put("aragorn2", "1_89");
                      put("sam", "1_311");
                      put("sam2", "1_311");
                      put("runner", "1_178");    // Goblin Runner
                      put("runner2", "1_178");
                      put("troop1", "1_177");    // Goblin Patrol Troop: a minion with no text
                      put("troop2", "1_177");
                  }},
                    FellowshipSites, FOTRFrodo, RulingRing, Multipath, null, null, null, null, freepsName, shadowName);
        }

        static LotroCardBlueprintLibrary library() {
            return _cardLibrary;
        }

        static LotroFormatLibrary formats() {
            return _formatLibrary;
        }
    }

    @BeforeClass
    public static void seatTheBots() throws Exception {
        File judge = new File("../bot-models/bot-notes/council-race.json");
        if (!judge.exists())
            judge = new File("bot-models/bot-notes/council-race.json");
        System.setProperty("bot.files", judge.getParent());
        File models = new File(judge.getParentFile().getParentFile(), "snaga");
        // a server without the set of models Goblin and Uruk are profiled on: they play on the shipped ones
        service = withShippedModels(new BotService(Table.library(), Table.formats(), org.mockito.Mockito.mock(PlayerDAO.class),
                null), models);
        if (ExternalModels.spM12() != null)
            withTheSet = withShippedModels(new BotService(Table.library(), Table.formats(),
                    org.mockito.Mockito.mock(PlayerDAO.class), ExternalModels.spM12()), models);
    }

    /** The server finds its shipped models in the folder it is started in; a test is started somewhere else. */
    private static BotService withShippedModels(BotService service, File models) throws Exception {
        Field registry = BotService.class.getDeclaredField("modelRegistry");
        registry.setAccessible(true);
        for (var trainer : BotService.allTrainers()) {
            var model = ModelIO.loadModel(models, trainer.getClass());
            if (model != null)
                ((ModelRegistry) registry.get(service)).registerModel(trainer.getClass(), model);
        }
        return service;
    }

    /** From here the test's bots are seated by a server that has the set, or the test is skipped where it is not. */
    private static void onTheSet() {
        org.junit.Assume.assumeNotNull(withTheSet);
        seating = withTheSet;
    }

    @org.junit.Before
    public void seatedWithoutTheSetUnlessTheTestSaysOtherwise() {
        seating = service;
    }

    @Test
    public void snagaAnswersEveryKindOfDecision() throws Exception {
        everyKind(BotProfile.SNAGA.name());
    }

    @Test
    public void goblinAnswersEveryKindOfDecision() throws Exception {
        everyKind(BotProfile.GOBLIN.name());
    }

    @Test
    public void urukAnswersEveryKindOfDecision() throws Exception {
        everyKind(BotProfile.URUK.name());
    }

    @Test
    public void goblinOnItsOwnModelsAnswersEveryKindOfDecision() throws Exception {
        onTheSet();
        everyKind(BotProfile.GOBLIN.name());
    }

    @Test
    public void urukOnItsOwnModelsAnswersEveryKindOfDecision() throws Exception {
        onTheSet();
        everyKind(BotProfile.URUK.name());
    }

    // ---- an action the game marks as doing nothing (Ketura, 2026-12-10)

    @Test
    public void snagaDoesNotTakeAnActionTheGameMarksAsDoingNothing() throws Exception {
        noMarkedActionIsTaken(BotProfile.SNAGA.name());
    }

    @Test
    public void goblinDoesNotTakeAnActionTheGameMarksAsDoingNothing() throws Exception {
        noMarkedActionIsTaken(BotProfile.GOBLIN.name());
    }

    @Test
    public void urukDoesNotTakeAnActionTheGameMarksAsDoingNothing() throws Exception {
        noMarkedActionIsTaken(BotProfile.URUK.name());
    }

    @Test
    public void goblinOnItsOwnModelsDoesNotTakeAnActionTheGameMarksAsDoingNothing() throws Exception {
        onTheSet();
        noMarkedActionIsTaken(BotProfile.GOBLIN.name());
    }

    @Test
    public void urukOnItsOwnModelsDoesNotTakeAnActionTheGameMarksAsDoingNothing() throws Exception {
        onTheSet();
        noMarkedActionIsTaken(BotProfile.URUK.name());
    }

    /**
     * Legolas fights an Uruk Guard, with Aragorn beside him and two copies of Noble Intentions 1_304 in hand
     * ("Skirmish: Exert a companion (except a Hobbit) to make a Hobbit strength +3"). No Hobbit is in the skirmish,
     * so the game offers both copies marked "skirmish": played, a companion exerts for nothing. This is the board
     * Ketura met against Uruk, where Legolas was exerted twice and died of it.
     */
    private static final class MarkedTable extends VirtualTableScenario {
        MarkedTable(String freepsName) throws CardNotFoundException, DecisionResultInvalidException {
            super(new HashMap<>() {{
                      put("legolas", "1_50");
                      put("aragorn", "1_89");
                      put("noble1", "1_304");
                      put("noble2", "1_304");
                      put("guard", "1_147");
                  }},
                    FellowshipSites, FOTRFrodo, RulingRing, Multipath, null, null, null, null, freepsName, OPPONENT);
        }
    }

    private static void noMarkedActionIsTaken(String botName) throws Exception {
        for (int time = 0; time < 3; time++) {
            MarkedTable t = new MarkedTable(botName);
            PhysicalCardImpl legolas = t.GetFreepsCard("legolas"), guard = t.GetShadowCard("guard");
            t.MoveCompanionsToTable(legolas, t.GetFreepsCard("aragorn"));
            t.MoveCardsToHand(t.GetFreepsCard("noble1"), t.GetFreepsCard("noble2"));
            t.MoveMinionsToTable(guard);
            t.StartGame();
            t.SkipToAssignments();
            t.FreepsAssignToMinions(new PhysicalCardImpl[]{legolas, guard});
            if (t.ShadowDecisionAvailable("Assign minions"))
                t.ShadowDeclineAssignments();
            if (t.gameState().getCurrentPhase() != Phase.SKIRMISH)
                t.FreepsResolveSkirmish(legolas);
            assertEquals(Phase.SKIRMISH, t.gameState().getCurrentPhase());

            AwaitingDecision decision = t.FreepsGetAwaitingDecision();
            Map<String, String[]> p = decision.getDecisionParameters();
            String[] ids = p.get("actionId"), texts = p.get("actionText"), marks = p.get("noEffect");
            List<String> marked = new ArrayList<>();
            for (int i = 0; i < ids.length; i++)
                if (!"false".equals(marks[i])) {
                    assertEquals("Play Noble Intentions", texts[i]);
                    assertEquals("skirmish", marks[i]);
                    marked.add(ids[i]);
                }
            assertEquals("both copies are offered, marked", 2, marked.size());

            List<String> thought = new ArrayList<>();
            com.gempukku.lotro.bots.council.CouncilBot.transcript = thought::add;
            String answer;
            try {
                BotRandom.use(new Random(time));
                answer = bot(botName).chooseAction(t.gameState(), decision, new AssignmentLegality(t.game()));
            } finally {
                com.gempukku.lotro.bots.council.CouncilBot.transcript = null;
            }
            assertFalse(botName + " played Noble Intentions for nothing", marked.contains(answer));
            // a council does not so much as try it
            for (String sitting : thought)
                assertFalse(sitting, sitting.contains("Noble Intentions"));
            // and the game takes the answer
            t.PlayerDecided(botName, answer);
            assertEquals(0, t.GetWoundsOn(legolas));
            assertEquals(0, t.GetWoundsOn(t.GetFreepsCard("aragorn")));
        }
    }

    private static void everyKind(String botName) throws Exception {
        List<String> failures = new ArrayList<>();

        Table freePeoples = freePeoplesBoard(botName);
        for (Map.Entry<String, AwaitingDecision> c : freePeoplesCases(freePeoples, botName).entrySet())
            ask(failures, botName, c.getKey(), freePeoples, c.getValue());

        Table shadow = shadowBoard(botName);
        for (Map.Entry<String, AwaitingDecision> c : shadowCases(shadow).entrySet())
            ask(failures, botName, c.getKey(), shadow, c.getValue());

        Table skirmish = skirmishBoard(botName);
        for (Map.Entry<String, AwaitingDecision> c : skirmishCases(skirmish, botName).entrySet())
            ask(failures, botName, c.getKey(), skirmish, c.getValue());

        assertTrue(failures.size() + " decision(s) went wrong:\n" + String.join("\n", failures), failures.isEmpty());
    }

    // ---- the boards

    /**
     * The bot is the Free Peoples player, in its own Fellowship phase: Sam in the fellowship, Aragorn and a Goblin
     * Runner in hand, two Troops and a Runner in its discard, an Aragorn and a Sam still in its deck, and two of the
     * opponent's Troops on the table.
     */
    private static Table freePeoplesBoard(String botName) throws Exception {
        Table t = new Table(botName, OPPONENT);
        t.MoveCompanionsToTable(t.GetFreepsCard("sam"));
        t.MoveCardsToHand(t.GetFreepsCard("aragorn"), t.GetFreepsCard("runner"));
        t.MoveCardsToDiscard(t.GetFreepsCard("troop1"), t.GetFreepsCard("troop2"), t.GetFreepsCard("runner2"));
        t.MoveMinionsToTable(t.GetShadowCard("troop1"), t.GetShadowCard("troop2"));
        t.StartGame();
        assertEquals(Phase.FELLOWSHIP, t.gameState().getCurrentPhase());
        return t;
    }

    /** The same table with the bot as the Shadow player, in the opponent's Fellowship phase. */
    private static Table shadowBoard(String botName) throws Exception {
        Table t = new Table(OPPONENT, botName);
        t.MoveCompanionsToTable(t.GetFreepsCard("sam"));
        t.MoveMinionsToTable(t.GetShadowCard("troop1"), t.GetShadowCard("troop2"));
        t.StartGame();
        assertEquals(Phase.FELLOWSHIP, t.gameState().getCurrentPhase());
        return t;
    }

    /**
     * The bot is the Free Peoples player in the first of two skirmishes: Aragorn against one Troop, now being fought,
     * and Sam against the other, still to come (so an assignment is still standing).
     */
    private static Table skirmishBoard(String botName) throws Exception {
        Table t = new Table(botName, OPPONENT);
        PhysicalCardImpl aragorn = t.GetFreepsCard("aragorn"), sam = t.GetFreepsCard("sam");
        PhysicalCardImpl troop1 = t.GetShadowCard("troop1"), troop2 = t.GetShadowCard("troop2");
        t.MoveCompanionsToTable(aragorn, sam);
        t.MoveMinionsToTable(troop1, troop2);
        t.StartGame();
        t.SkipToAssignments();
        t.FreepsAssignToMinions(new PhysicalCardImpl[]{aragorn, troop1}, new PhysicalCardImpl[]{sam, troop2});
        if (t.ShadowDecisionAvailable("Assign minions"))
            t.ShadowDeclineAssignments();
        t.FreepsResolveSkirmish(aragorn);
        assertEquals(Phase.SKIRMISH, t.gameState().getCurrentPhase());
        assertFalse("no other assignment is standing", t.gameState().getAssignments().isEmpty());
        return t;
    }

    // ---- the cases

    private static Map<String, AwaitingDecision> freePeoplesCases(Table t, String botName) {
        PhysicalCard frodo = t.GetRingBearer(), sam = t.GetFreepsCard("sam");
        PhysicalCard aragorn = t.GetFreepsCard("aragorn"), runner = t.GetFreepsCard("runner");      // in hand
        PhysicalCard troop1 = t.GetFreepsCard("troop1"), troop2 = t.GetFreepsCard("troop2"),
                runner2 = t.GetFreepsCard("runner2");                                                // in discard
        PhysicalCard aragorn2 = t.GetFreepsCard("aragorn2"), sam2 = t.GetFreepsCard("sam2");         // in deck
        PhysicalCard minion1 = t.GetShadowCard("troop1"), minion2 = t.GetShadowCard("troop2");     // in play
        LotroGame game = t.game();
        List<Action> actions = game.getActionsEnvironment().getPhaseActions(botName);
        assertFalse("the bot has nothing it could do in its Fellowship phase", actions.isEmpty());

        Map<String, AwaitingDecision> cases = new LinkedHashMap<>();

        cases.put("integer: burden bid, no max", integer("Choose a number of burdens to bid", 0, null, null));
        cases.put("integer: burden bid, minimum raised to 2", integer("Choose a number of burdens to bid", 2, null, null));
        cases.put("integer: how many burdens to spot 0..3", integer("Choose how many burdens to spot", 0, 3, 3));
        cases.put("integer: how many to spot 0..0", integer("Choose how many to spot", 0, 0, 0));
        cases.put("integer: twilight to add 0..MAX_VALUE", integer("Choose how much twilight to add", 0, Integer.MAX_VALUE, null));
        cases.put("integer: threats to remove 1..3", integer("Choose how many threats to remove", 1, 3, null));
        cases.put("integer: a card's number, no max", integer("Choose a number", 1, null, 1));
        cases.put("integer: loop count (Free Peoples) 1..99", integer(LoopNegotiation.freePeoplesPrompt("Sam"), 1,
                LoopNegotiation.MOST_ITERATIONS, LoopNegotiation.DEFAULT_ITERATIONS));
        cases.put("integer: one-player loop 0..99", integer(OnePlayerLoopTracker.PROMPT, 0,
                LoopNegotiation.MOST_ITERATIONS, LoopNegotiation.DEFAULT_ITERATIONS));

        cases.put("choice: seat", choice("Choose one", "Go first", "Go second"));
        cases.put("choice: mulligan", choice("Do you wish to mulligan? (Shuffle cards back and draw 6)", "No", "Yes"));
        cases.put("choice: another move", choice("Do you want to make another move?", "Yes", "No"));
        cases.put("choice: optional effect", choice("Do you wish to draw a card?", "Yes", "No"));
        cases.put("choice: yes/no from a card", new YesNoDecision("Would you like to heal Sam?"));
        cases.put("choice: prevention", new YesNoDecision("Would you like to exert Sam to prevent this?"));
        cases.put("choice: a card's choice of effects", choice("Choose action to perform", "Exert Frodo", "Exert 2 other companions"));
        cases.put("choice: one option only", choice("The scenario begins", "Begin"));
        cases.put("choice: culture", choice("Choose a culture", Arrays.stream(Culture.values()).map(Culture::getHumanReadable).toArray(String[]::new)));
        cases.put("choice: race", choice("Choose a race", Arrays.stream(Race.values()).map(Race::getHumanReadable).toArray(String[]::new)));
        cases.put("choice: sanctuary heal or remove a burden", choice(
                "Sanctuary healing - remaining heals: 5 - heal the Ring-bearer or remove a burden?", "Heal a wound", "Remove a burden"));
        cases.put("choice: archery target player", choice("Choose shadow player to assign archery damage to", OPPONENT, "Third Player"));
        cases.put("choice: opponent", choice("Choose an opponent", OPPONENT, "Third Player"));

        cases.put("arbitrary: starting fellowship, next character or DONE", arbitrary(
                "Starting fellowship - Choose next character or press DONE", list(aragorn2, sam2), list(aragorn2, sam2), 0, 1));
        cases.put("arbitrary: revealed cards, nothing selectable 0..0", arbitrary("Revealed card(s)", list(aragorn, runner), list(), 0, 0));
        cases.put("arbitrary: card from discard 1..1", arbitrary("Choose card from discard", list(troop1, runner2), list(troop1, runner2), 1, 1));
        cases.put("arbitrary: twin copies, only the second selectable", arbitrary(
                "Choose card from discard", list(troop1, troop2), list(troop2), 1, 1));
        cases.put("arbitrary: max above what can be chosen (0..3 of 2)", arbitrary(
                "Choose cards from deck", list(aragorn2, sam2), list(aragorn2, sam2), 0, 3));
        cases.put("arbitrary: order prompt, card to put on top of deck", arbitrary(
                "Choose card to put on top of deck", list(troop1, troop2, runner2), list(troop1, troop2, runner2), 1, 1));
        cases.put("arbitrary: exactly two of three", arbitrary(
                "Choose cards to remove", list(troop1, troop2, runner2), list(troop1, troop2, runner2), 2, 2));
        cases.put("arbitrary: the card drawn", arbitrary(
                "Choose the card " + botName + " draws", list(aragorn2, sam2), list(aragorn2, sam2), 1, 1));

        cases.put("cards: discard down to hand size 1..1", cards("Choose cards to discard down to 8", list(aragorn, runner), 1, 1));
        cases.put("cards: reconcile 0..1", cards("Reconcile - choose card to discard or press DONE", list(aragorn, runner), 0, 1));
        cases.put("cards: muster 0..2", cards("Choose cards to discard to Muster (all at once)", list(aragorn, runner), 0, 2));
        cases.put("cards: archery wound 1..1", cards("Choose character to assign archery wound to - remaining wounds: 1", list(frodo, sam), 1, 1));
        cases.put("cards: sanctuary heal 0..1", cards("Sanctuary healing - Choose companion to heal - remaining heals: 5", list(frodo, sam), 0, 1));
        cases.put("cards: follower transfer 1..1", cards("Choose character to transfer follower to", list(frodo, sam), 1, 1));
        cases.put("cards: a single forced option 1..1", cards("Choose character to exert", list(sam), 1, 1));
        cases.put("cards: all of them 2..2", cards("Choose characters to exert", list(frodo, sam), 2, 2));
        cases.put("cards: nothing to choose 0..0", cards("Choose character to heal", list(), 0, 0));
        cases.put("cards: the opponent's minions 1..1", cards("Choose minion to assign archery wound to - remaining wounds: 2", list(minion1, minion2), 1, 1));

        cases.put("card action: phase actions", cardActions(game, "Play Fellowship action or Pass", actions, null, null));
        cases.put("card action: nothing to play", cardActions(game, "Play Fellowship action or Pass", new ArrayList<>(), null, null));
        cases.put("card action: optional responses", cardActions(game, "Optional responses", actions, null, null));
        cases.put("card action: every action loop-banned", cardActions(game, "Play Fellowship action or Pass", actions,
                repeated("true", actions.size()), null));
        cases.put("card action: every action marked as doing nothing", cardActions(game, "Play Fellowship action or Pass", actions,
                null, repeated("effect", actions.size())));

        cases.put("action: required responses", requiredActions(game, "Required responses", actions));
        cases.put("action: required responses, one only", requiredActions(game, "Required responses", actions.subList(0, 1)));

        cases.put("assign: Free Peoples, two minions", assign(list(frodo, sam), list(minion1, minion2), 2));
        cases.put("assign: Free Peoples, no minions", assign(list(frodo, sam), list(), 0));
        cases.put("assign: Free Peoples, one character", assign(list(frodo), list(minion1, minion2), 1));
        return cases;
    }

    private static Map<String, AwaitingDecision> shadowCases(Table t) {
        PhysicalCard frodo = t.GetRingBearer(), sam = t.GetFreepsCard("sam");
        PhysicalCard minion1 = t.GetShadowCard("troop1"), minion2 = t.GetShadowCard("troop2");
        LotroGame game = t.game();

        Map<String, AwaitingDecision> cases = new LinkedHashMap<>();
        cases.put("shadow: assign two minions", assign(list(frodo, sam), list(minion1, minion2), null));
        cases.put("shadow: assign one minion", assign(list(frodo, sam), list(minion1), null));
        cases.put("shadow: loop, agree or go lower", choice(LoopNegotiation.shadowPrompt("Sam", 3),
                LoopNegotiation.agreeChoice(3), LoopNegotiation.lowerChoice()));
        cases.put("shadow: loop, lower count 0..2", integer(LoopNegotiation.lowerPrompt("Sam", 3), 0, 2, null));
        cases.put("shadow: nothing to play", cardActions(game, "Play Shadow action or Pass", new ArrayList<>(), null, null));
        cases.put("shadow: archery wound to own minion 1..1", cards(
                "Choose minion to assign archery wound to - remaining wounds: 1", list(minion1, minion2), 1, 1));
        cases.put("shadow: seat", choice("Choose one", "Go first", "Go second"));
        cases.put("shadow: mulligan", choice("Do you wish to mulligan? (Shuffle cards back and draw 6)", "No", "Yes"));
        return cases;
    }

    private static Map<String, AwaitingDecision> skirmishCases(Table t, String botName) {
        PhysicalCard frodo = t.GetRingBearer(), sam = t.GetFreepsCard("sam"), aragorn = t.GetFreepsCard("aragorn");
        LotroGame game = t.game();
        List<Action> actions = game.getActionsEnvironment().getPhaseActions(botName);

        Map<String, AwaitingDecision> cases = new LinkedHashMap<>();
        cases.put("skirmish: card selection with nothing to choose (0..0)", cards("Choose character to exert", list(), 0, 0));
        cases.put("skirmish: up to one of two 0..1", cards("Choose character to heal", list(frodo, sam), 0, 1));
        cases.put("skirmish: the character skirmishing or another 1..1", cards("Choose character to exert", list(aragorn, sam), 1, 1));
        cases.put("skirmish: next skirmish to resolve, one left", cards("Choose next skirmish to resolve", list(sam), 1, 1));
        cases.put("skirmish: skirmish actions", cardActions(game, "Choose action to play or Pass", actions, null, null));
        return cases;
    }

    // ---- asking

    private static BotPlayer bot(String name) {
        return seating.getBotForDeck(name, new LotroDeck(name + "'s deck")).getBotPlayer();
    }

    /**
     * Hands one decision to a fresh bot of that name on a thread of its own, and notes in {@code failures} anything
     * that goes wrong: an exception, no answer in time, or an answer the decision refuses.
     */
    private static void ask(List<String> failures, String botName, String caseName, Table table, AwaitingDecision decision) {
        String label = botName + " / " + caseName;
        BotPlayer bot = bot(botName);
        ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "bot: " + label);
            thread.setDaemon(true);
            return thread;
        });
        try {
            Future<String> asked = worker.submit(() -> {
                // seeded by the case, so that a failure comes back the same each run
                BotRandom.use(new Random(label.hashCode()));
                return bot.chooseAction(table.gameState(), decision, new AssignmentLegality(table.game()));
            });
            String answer;
            try {
                answer = asked.get(LIMIT_SECONDS, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                asked.cancel(true);
                failures.add(label + ": no answer within " + LIMIT_SECONDS + " s");
                return;
            } catch (ExecutionException e) {
                e.getCause().printStackTrace(System.out);
                failures.add(label + ": the bot threw " + describe(e.getCause()));
                return;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                failures.add(label + ": interrupted");
                return;
            }
            if (answer == null) {
                failures.add(label + ": no answer (null)");
                return;
            }
            try {
                decision.decisionMade(answer);
            } catch (DecisionResultInvalidException e) {
                failures.add(label + ": answer \"" + answer + "\" refused: " + e.getWarningMessage());
            } catch (RuntimeException e) {
                failures.add(label + ": answer \"" + answer + "\" broke the decision: " + describe(e));
            }
        } finally {
            worker.shutdownNow();
        }
    }

    /** The exception and the first line of Gemp's own code it came from. */
    private static String describe(Throwable t) {
        StringBuilder sb = new StringBuilder(String.valueOf(t));
        for (StackTraceElement frame : t.getStackTrace())
            if (frame.getClassName().startsWith("com.gempukku")) {
                sb.append(" at ").append(frame);
                break;
            }
        return sb.toString();
    }

    // ---- decisions, each answered through its class's own validation

    private static List<PhysicalCard> list(PhysicalCard... cards) {
        return new ArrayList<>(Arrays.asList(cards));
    }

    private static String[] repeated(String value, int times) {
        String[] result = new String[times];
        Arrays.fill(result, value);
        return result;
    }

    private static AwaitingDecision integer(String text, Integer min, Integer max, Integer defaultValue) {
        return new IntegerAwaitingDecision(1, text, min, max, defaultValue) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getValidatedResult(result);
            }
        };
    }

    private static AwaitingDecision choice(String text, String... results) {
        // (MultipleChoiceAwaitingDecision.decisionMade is final and validates the index itself)
        return new MultipleChoiceAwaitingDecision(1, text, results) {
            @Override
            protected void validDecisionMade(int index, String result) {
            }
        };
    }

    private static AwaitingDecision arbitrary(String text, List<? extends PhysicalCard> shown, List<? extends PhysicalCard> selectable,
                                              int min, int max) {
        return new ArbitraryCardsSelectionDecision(1, text, shown, selectable, min, max) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getSelectedCardsByResponse(result);
            }
        };
    }

    private static AwaitingDecision cards(String text, List<? extends PhysicalCard> cards, int min, int max) {
        return new CardsSelectionDecision(1, text, cards, min, max) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getSelectedCardsByResponse(result);
            }
        };
    }

    /**
     * @param loopBanned Null, or the "loopBanned" marks to show in place of the game's own; an action so marked is
     *                   refused as the game refuses it.
     * @param noEffect   Null, or the "noEffect" marks to show in place of the game's own.
     */
    private static AwaitingDecision cardActions(LotroGame game, String text, List<Action> actions, String[] loopBanned, String[] noEffect) {
        return new CardActionSelectionDecision(game, 1, text, actions) {
            {
                if (loopBanned != null)
                    setParam("loopBanned", loopBanned);
                if (noEffect != null)
                    setParam("noEffect", noEffect);
            }

            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getSelectedAction(result);
                if (loopBanned != null && !result.isEmpty() && "true".equals(loopBanned[Integer.parseInt(result)]))
                    throw new DecisionResultInvalidException("That ability was used in a loop, and cannot be used again this phase");
            }
        };
    }

    private static AwaitingDecision requiredActions(LotroGame game, String text, List<Action> actions) {
        return new ActionSelectionDecision(game, 1, text, actions) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getSelectedAction(result);
            }
        };
    }

    private static AwaitingDecision assign(List<PhysicalCard> freeCharacters, List<PhysicalCard> minions, Integer maxAssignable) {
        return new PlayerAssignMinionsDecision(1, "Assign minions to companions or allies at home", freeCharacters, minions, maxAssignable) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                getAssignmentsBasedOnResponse(result);
            }
        };
    }
}
