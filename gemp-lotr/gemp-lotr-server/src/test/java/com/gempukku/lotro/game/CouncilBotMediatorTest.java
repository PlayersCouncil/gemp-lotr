package com.gempukku.lotro.game;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotService;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.db.DeckSerialization;
import com.gempukku.lotro.hall.GameTimer;
import com.gempukku.lotro.logic.timing.GameResultListener;
import com.gempukku.lotro.bots.council.Belief;
import com.gempukku.lotro.bots.council.CouncilBot;
import com.gempukku.lotro.bots.council.CouncilJudge;
import com.gempukku.lotro.bots.random.RandomDecisionBot;
import com.gempukku.lotro.bots.simulation.GameCopier;
import com.gempukku.lotro.framework.LoadedLibraries;
import com.gempukku.lotro.game.state.GameCommunicationChannel;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import org.junit.Test;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.*;

/**
 * The council bot at a real table: a game run by a mediator, with a player's channel listening, as on the server.
 * Its copies of the game must be playable (none fails), and trying answers on them must leave the game itself alone.
 */
public class CouncilBotMediatorTest {
    private static CouncilJudge judge() {
        File file = new File("../bot-models/council.json");
        return CouncilJudge.load((file.exists() ? file : new File("bot-models/council.json")).toPath());
    }

    private static void playWith(Belief belief) {
        MediatorSitting sitting = new MediatorSitting();
        for (String player : MediatorSitting.PLAYERS)
            sitting.mediator.addGameStateListener(player,
                    new GameCommunicationChannel(player, 0, false, sitting.mediator.getGame().getFormat()));
        GameCopier copier = new GameCopier(LoadedLibraries._cardLibrary, LoadedLibraries._formatLibrary);
        Random chance = new Random(7);
        // (the worlds an answer is tried in are drawn from this thread's chance: seeded, the game is the same every run)
        com.gempukku.lotro.bots.BotRandom.use(new Random(3));
        BotPlayer alice = new CouncilBot(new RandomDecisionBot("Alice", chance), judge(), copier,
                name -> new RandomDecisionBot(name, new Random(11)), belief, new CouncilBot.Options(2, 4, 4, 0.02,
                400, 0, 0, 0, 2, 3, "rules", "rule", "1:0.3/3:0.1/*:0", 2, 1, "", "0", "rule", "FELLOWSHIP", 4, "SKIRMISH", 1, "", 0.06, 1));
        Map<String, BotPlayer> bots = Map.of("Alice", alice, "Bob", new RandomDecisionBot("Bob", chance));
        long failedBefore = CouncilBot.failed.get(), consideredBefore = CouncilBot.considered.get();

        sitting.mediator.startGame();
        for (int answers = 0; answers < 3000 && !sitting.mediator.isFinished(); answers++) {
            String player = sitting.asked();
            assertNotNull("nobody is asked and the game is not over", player);
            AwaitingDecision decision = sitting.mediator.awaitingDecision(player);
            String before = sitting.board();
            String answer = bots.get(player).chooseAction(sitting.mediator.getGame().getGameState(), decision,
                    new AssignmentLegality(sitting.mediator.getGame()));
            assertEquals("choosing an answer changed the table", before, sitting.board());
            assertSame("choosing an answer answered the game itself", decision, sitting.mediator.awaitingDecision(player));
            sitting.mediator.botAnswered(player, decision.getAwaitingDecisionId(), answer);
        }
        System.out.println("game at a mediator: " + sitting.endings + ", council sat " + (CouncilBot.considered.get() - consideredBefore)
                + " times, " + CouncilBot.playOuts.get() + " play-outs, " + CouncilBot.changed.get() + " answers changed");
        assertTrue("the game did not end", sitting.mediator.isFinished());
        assertEquals(sitting.endings.toString(), 1, sitting.endings.size());
        assertTrue("the council hardly sat", CouncilBot.considered.get() > consideredBefore + 2);
        assertEquals("copies of the game that could not be played", failedBefore, CouncilBot.failed.get());
    }

    @Test
    public void playsAWholeGameAtAMediatorKnowingTheDecklist() {
        playWith(Belief.KNOWS_DECK);
    }

    @Test
    public void playsAWholeGameAtAMediatorSupposingTheHiddenCards() {
        playWith(new Belief.Seen(LoadedLibraries._cardLibrary, Map.of(MediatorSitting.FORMAT, List.of(
                com.gempukku.lotro.db.DeckSerialization.buildDeckFromContents("a", Boards.ARAGORN_STARTER, MediatorSitting.FORMAT, "a").getDrawDeckCards()))));
    }

    /**
     * A council whose copies are slow to play (each answer of the bot playing them takes a quarter of a second) and
     * which has no time limit of its own: told to answer within a second, it does, with an answer the game takes,
     * and the thinking it left behind stops instead of running on.
     */
    @Test
    public void answersInTimeWithItsBestSoFarWhenItsCopiesAreSlow() throws Exception {
        MediatorSitting sitting = new MediatorSitting();
        GameCopier copier = new GameCopier(LoadedLibraries._cardLibrary, LoadedLibraries._formatLibrary);
        com.gempukku.lotro.bots.BotRandom.use(new Random(3));
        Random chance = new Random(7);
        BotPlayer slow = new CouncilBot(new RandomDecisionBot("Alice", chance), judge(), copier,
                name -> new RandomDecisionBot(name, new Random(11)) {
                    @Override
                    public String chooseAction(com.gempukku.lotro.game.state.GameState gs, AwaitingDecision d) {
                        try {
                            Thread.sleep(250);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        return super.chooseAction(gs, d);
                    }
                }, Belief.KNOWS_DECK, new CouncilBot.Options(3, 5, 5, 0.02,
                400, 0, 0, 0, 0, 0, "never", "rule", "0", 2, 1, "", "0", "rule", "FELLOWSHIP", 0, "", 1, "", -1, 1))
                .answerWithin(1000);
        Map<String, BotPlayer> bots = Map.of("Alice", slow, "Bob", new RandomDecisionBot("Bob", chance));
        long cutShortBefore = CouncilBot.cutShort.get(), longestAsked = 0;

        sitting.mediator.startGame();
        for (int answers = 0; answers < 400 && !sitting.mediator.isFinished() && CouncilBot.cutShort.get() < cutShortBefore + 3; answers++) {
            String player = sitting.asked();
            assertNotNull("nobody is asked and the game is not over", player);
            AwaitingDecision decision = sitting.mediator.awaitingDecision(player);
            long asked = System.nanoTime();
            String answer = bots.get(player).chooseAction(sitting.mediator.getGame().getGameState(), decision,
                    new AssignmentLegality(sitting.mediator.getGame()));
            longestAsked = Math.max(longestAsked, System.nanoTime() - asked);
            assertSame("choosing an answer answered the game itself", decision, sitting.mediator.awaitingDecision(player));
            sitting.mediator.botAnswered(player, decision.getAwaitingDecisionId(), answer);
            assertNotSame("the answer was not taken: " + answer, decision, sitting.mediator.awaitingDecision(player));
        }
        assertTrue("no answer was cut short: the copies were not slow enough for the test to mean anything",
                CouncilBot.cutShort.get() > cutShortBefore);
        assertTrue("an answer took " + longestAsked / 1_000_000 + " ms where it was to take a second",
                longestAsked < 2_000_000_000L);
        // the thinking left behind stops at its next step: no play-out is begun a moment later
        Thread.sleep(1500);
        long playOuts = CouncilBot.playOuts.get();
        Thread.sleep(1500);
        assertEquals("thinking that was abandoned went on playing copies", playOuts, CouncilBot.playOuts.get());
        System.out.println("slow copies: " + (CouncilBot.cutShort.get() - cutShortBefore) + " answers cut short, the longest wait "
                + longestAsked / 1_000_000 + " ms");
    }

    /**
     * As the server seats it: a solo game against the bot BotService makes for a profile's name, asked on a thread
     * of its own by the mediator's listener while the person's seat answers on this one.
     */
    /**
     * The game goes on as soon as the bot has answered, so thinking that is left behind must not be reading it: a
     * game asked a question by two threads at once is left broken. Here the reading of the played game is held up
     * (the table's lock for readers takes most of a second to give) past the time the bot is to answer in. The
     * answer waits for that reading to end, and nothing reads the game once the answer is given.
     */
    @Test
    public void givesNoAnswerWhileItsThinkingStillReadsThePlayedGame() throws Exception {
        MediatorSitting sitting = new MediatorSitting();
        GameCopier copier = new GameCopier(LoadedLibraries._cardLibrary, LoadedLibraries._formatLibrary);
        com.gempukku.lotro.bots.BotRandom.use(new Random(3));
        Random chance = new Random(7);
        java.util.concurrent.atomic.AtomicInteger reading = new java.util.concurrent.atomic.AtomicInteger(),
                readings = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.locks.Lock heldUp = new java.util.concurrent.locks.Lock() {
            @Override
            public void lock() {
                readings.incrementAndGet();
                if (reading.getAndIncrement() == 0)
                    try {
                        Thread.sleep(700);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
            }

            @Override
            public void unlock() {
                reading.decrementAndGet();
            }

            @Override
            public void lockInterruptibly() {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean tryLock() {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean tryLock(long time, java.util.concurrent.TimeUnit unit) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.util.concurrent.locks.Condition newCondition() {
                throw new UnsupportedOperationException();
            }
        };
        CouncilBot council = new CouncilBot(new RandomDecisionBot("Alice", chance), judge(), copier,
                name -> new RandomDecisionBot(name, new Random(11)), Belief.KNOWS_DECK, new CouncilBot.Options(3, 5, 5, 0.02,
                400, 200, 0, 0, 0, 0, "never", "rule", "0", 2, 1, "", "0", "rule", "FELLOWSHIP", 0, "", 1, "", -1, 1))
                .answerWithin(250);
        council.readLiveGameUnder(heldUp);
        Map<String, BotPlayer> bots = Map.of("Alice", council, "Bob", new RandomDecisionBot("Bob", chance));
        long cutShortBefore = CouncilBot.cutShort.get();
        int heldUpAnswers = 0;

        sitting.mediator.startGame();
        for (int answers = 0; answers < 400 && !sitting.mediator.isFinished() && heldUpAnswers < 3; answers++) {
            String player = sitting.asked();
            assertNotNull("nobody is asked and the game is not over", player);
            AwaitingDecision decision = sitting.mediator.awaitingDecision(player);
            int readingsBefore = readings.get();
            long asked = System.nanoTime();
            String answer = bots.get(player).chooseAction(sitting.mediator.getGame().getGameState(), decision,
                    new AssignmentLegality(sitting.mediator.getGame()));
            long took = (System.nanoTime() - asked) / 1_000_000;
            assertEquals("the answer was given while the thinking was still reading the game", 0, reading.get());
            int readingsAtAnswer = readings.get();
            if (readingsAtAnswer > readingsBefore) {
                heldUpAnswers++;
                assertTrue("the answer came after " + took + " ms, before the reading of the game (700 ms) had ended", took >= 700);
                Thread.sleep(300); // thinking left behind has had its chance to read the game again
            }
            assertEquals("the game was read after the answer was given", readingsAtAnswer, readings.get());
            assertEquals("the game was being read after the answer was given", 0, reading.get());
            sitting.mediator.botAnswered(player, decision.getAwaitingDecisionId(), answer);
            assertNotSame("the answer was not taken: " + answer, decision, sitting.mediator.awaitingDecision(player));
        }
        assertEquals("the council never read the game: the test means nothing", 3, heldUpAnswers);
        assertTrue("no answer was cut short: the reading was not slow enough for the test to mean anything",
                CouncilBot.cutShort.get() > cutShortBefore);
    }

    @Test
    public void urukSatByTheServerAnswersInTimeAndPlaysTheGameOut() throws Exception {
        satByTheServer(com.gempukku.lotro.bots.BotProfile.URUK.name(), null);
    }

    /** The same for the bot whose council only checks a second move in the regroup phase. */
    @Test
    public void goblinSatByTheServerAnswersInTimeAndPlaysTheGameOut() throws Exception {
        satByTheServer(com.gempukku.lotro.bots.BotProfile.GOBLIN.name(), null);
    }

    /** Uruk as it is released, on the sp-m12 models; skipped on a machine that has not got them. */
    @Test
    public void urukOnItsOwnModelsSatByTheServerAnswersInTimeAndPlaysTheGameOut() throws Exception {
        org.junit.Assume.assumeNotNull(com.gempukku.lotro.bots.ExternalModels.spM12());
        satByTheServer(com.gempukku.lotro.bots.BotProfile.URUK.name(), com.gempukku.lotro.bots.ExternalModels.spM12());
    }

    /** Goblin as it is released: the sp-m12 models and no council. */
    @Test
    public void goblinOnItsOwnModelsSatByTheServerPlaysTheGameOut() throws Exception {
        org.junit.Assume.assumeNotNull(com.gempukku.lotro.bots.ExternalModels.spM12());
        satByTheServer(com.gempukku.lotro.bots.BotProfile.GOBLIN.name(), com.gempukku.lotro.bots.ExternalModels.spM12());
    }

    /**
     * {@code external}: the set of models Goblin and Uruk are profiled on, or null for a server that has not got
     * it, where they play on the shipped models as they did before.
     */
    private static void satByTheServer(String botName, java.nio.file.Path external) throws Exception {
        File judge = new File("../bot-models/bot-notes/council-race.json");
        if (!judge.exists())
            judge = new File("bot-models/bot-notes/council-race.json");
        System.setProperty("bot.files", judge.getParent());
        BotService service = new BotService(LoadedLibraries._cardLibrary, LoadedLibraries._formatLibrary,
                org.mockito.Mockito.mock(com.gempukku.lotro.db.PlayerDAO.class), external);
        // the server finds its models in the folder it is started in; a test is started somewhere else
        java.lang.reflect.Field registry = BotService.class.getDeclaredField("modelRegistry");
        registry.setAccessible(true);
        File models = new File(judge.getParentFile().getParentFile(), "snaga");
        for (var trainer : BotService.allTrainers()) {
            var model = com.gempukku.lotro.bots.rl.fotrstarters.models.ModelIO.loadModel(models, trainer.getClass());
            if (model != null)
                ((com.gempukku.lotro.bots.rl.fotrstarters.models.ModelRegistry) registry.get(service)).registerModel(trainer.getClass(), model);
        }
        LotroGameParticipant[] people = {new LotroGameParticipant("Alice",
                DeckSerialization.buildDeckFromContents("Alice's", Boards.ARAGORN_STARTER, MediatorSitting.FORMAT, "Alice's")),
                new LotroGameParticipant(botName,
                        DeckSerialization.buildDeckFromContents("the bot's", Boards.GANDALF_STARTER, MediatorSitting.FORMAT, "the bot's"))};
        LotroGameMediator mediator = new LotroGameMediator("1", LoadedLibraries._formatLibrary.getFormat(MediatorSitting.FORMAT),
                people, LoadedLibraries._cardLibrary, new GameTimer(false, "Test", 60 * 80, 60 * 5), true, false, false,
                "Casual", new MarkdownParser(), service, true, null, new com.gempukku.lotro.packs.PackOpener() {
                    // the server always gives a game one; through it the game holds on to its mediator
                    @Override
                    public List<String> getAvailablePackIds() {
                        return List.of();
                    }

                    @Override
                    public List<String> openPack(String packId) {
                        return List.of();
                    }
                });
        List<String> endings = new java.util.concurrent.CopyOnWriteArrayList<>();
        mediator.addGameResultListener(new GameResultListener() {
            @Override
            public void gameFinished(String winnerPlayerId, String winReason, Map<String, String> losers) {
                endings.add(winnerPlayerId + " won: " + winReason + " " + losers);
            }

            @Override
            public void gameCancelled() {
                endings.add("cancelled");
            }
        });
        long playOutsBefore = CouncilBot.playOuts.get();
        RandomDecisionBot alice = new RandomDecisionBot("Alice", new Random(5));
        long failedBefore = CouncilBot.failed.get(), consideredBefore = CouncilBot.considered.get();
        CouncilBot.longest.set(0);

        mediator.startGame();
        long until = System.currentTimeMillis() + 240_000;
        while (!mediator.isFinished() && System.currentTimeMillis() < until) {
            AwaitingDecision decision = mediator.awaitingDecision("Alice");
            if (decision == null) {
                Thread.sleep(2); // the bot is thinking, on its own thread
                continue;
            }
            String answer = alice.chooseAction(mediator.getGame().getGameState(), decision, new AssignmentLegality(mediator.getGame()));
            mediator.botAnswered("Alice", decision.getAwaitingDecisionId(), answer);
        }
        System.out.println("solo game: " + endings + ", council sat " + (CouncilBot.considered.get() - consideredBefore)
                + " times, " + (CouncilBot.playOuts.get() - playOutsBefore) + " play-outs, longest "
                + CouncilBot.longest.get() / 1_000_000 + " ms");
        assertTrue("the game did not end", mediator.isFinished());
        assertEquals(endings.toString(), 1, endings.size());
        assertFalse(endings.get(0), endings.get(0).contains("stuck") || endings.get(0).contains("loop"));
        // a council that only checks second moves thinks over nothing else, and a bot without one nothing at all
        String council = com.gempukku.lotro.bots.BotProfile.of(botName).on(external != null).council();
        if (council != null && council.isEmpty())
            assertTrue("the council hardly sat", CouncilBot.considered.get() > consideredBefore + 2);
        else
            assertEquals("a bot that has no council, or one told to think in no phase, thought a decision over",
                    consideredBefore, CouncilBot.considered.get());
        assertEquals("copies of the game that could not be played", failedBefore, CouncilBot.failed.get());
        assertTrue("a decision was thought over for longer than a table waits", CouncilBot.longest.get() < 4_000_000_000L);
    }
}
