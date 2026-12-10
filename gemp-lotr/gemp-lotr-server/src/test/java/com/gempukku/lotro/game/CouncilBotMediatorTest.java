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
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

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
            assertNotNull(player, "nobody is asked and the game is not over");
            AwaitingDecision decision = sitting.mediator.awaitingDecision(player);
            String before = sitting.board();
            String answer = bots.get(player).chooseAction(sitting.mediator.getGame().getGameState(), decision,
                    new AssignmentLegality(sitting.mediator.getGame()));
            assertEquals(before, sitting.board(), "choosing an answer changed the table");
            assertSame(decision, sitting.mediator.awaitingDecision(player), "choosing an answer answered the game itself");
            sitting.mediator.botAnswered(player, decision.getAwaitingDecisionId(), answer);
        }
        System.out.println("game at a mediator: " + sitting.endings + ", council sat " + (CouncilBot.considered.get() - consideredBefore)
                + " times, " + CouncilBot.playOuts.get() + " play-outs, " + CouncilBot.changed.get() + " answers changed");
        assertTrue(sitting.mediator.isFinished(), "the game did not end");
        assertEquals(1, sitting.endings.size(), sitting.endings.toString());
        assertTrue(CouncilBot.considered.get() > consideredBefore + 2, "the council hardly sat");
        assertEquals(failedBefore, CouncilBot.failed.get(), "copies of the game that could not be played");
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
     * As the server seats it: a solo game whose bot BotService makes with -Dbot.council, asked on a thread of its own
     * by the mediator's listener while the person's seat answers on this one.
     */
    @Test
    public void satByTheServerItAnswersInTimeAndPlaysTheGameOut() throws Exception {
        satByTheServer("council.json", null);
    }

    /** The same with the race judge, and the notes bot as what the council wraps and what plays its copies (-Dbot.notes). */
    @Test
    public void satByTheServerWithItsNotesItAnswersInTimeAndPlaysTheGameOut() throws Exception {
        satByTheServer("council-race.json", "council-notes.json");
    }

    private static void satByTheServer(String judgeName, String notesName) throws Exception {
        File judge = new File("../bot-models/" + judgeName);
        if (!judge.exists())
            judge = new File("bot-models/" + judgeName);
        System.setProperty(BotService.COUNCIL_PROPERTY, judge.getPath());
        if (notesName != null)
            System.setProperty(BotService.NOTES_PROPERTY, new File(judge.getParentFile(), notesName).getPath());
        BotService service;
        try {
            service = new BotService(LoadedLibraries._cardLibrary, LoadedLibraries._formatLibrary,
                    org.mockito.Mockito.mock(com.gempukku.lotro.db.PlayerDAO.class));
        } finally {
            System.clearProperty(BotService.COUNCIL_PROPERTY);
            System.clearProperty(BotService.NOTES_PROPERTY);
        }
        // the server finds its models in the folder it is started in; a test is started somewhere else
        java.lang.reflect.Field registry = BotService.class.getDeclaredField("modelRegistry");
        registry.setAccessible(true);
        File models = judge.getParentFile();
        for (var trainer : BotService.allTrainers()) {
            var model = com.gempukku.lotro.bots.rl.fotrstarters.models.ModelIO.loadModel(models, trainer.getClass());
            if (model != null)
                ((com.gempukku.lotro.bots.rl.fotrstarters.models.ModelRegistry) registry.get(service)).registerModel(trainer.getClass(), model);
        }
        LotroGameParticipant[] people = {new LotroGameParticipant("Alice",
                DeckSerialization.buildDeckFromContents("Alice's", Boards.ARAGORN_STARTER, MediatorSitting.FORMAT, "Alice's"))};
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
                + " times, longest " + CouncilBot.longest.get() / 1_000_000 + " ms");
        assertTrue(mediator.isFinished(), "the game did not end");
        assertEquals(1, endings.size(), endings.toString());
        assertFalse(endings.get(0).contains("stuck") || endings.get(0).contains("loop"), endings.get(0));
        assertTrue(CouncilBot.considered.get() > consideredBefore + 2, "the council hardly sat");
        assertEquals(failedBefore, CouncilBot.failed.get(), "copies of the game that could not be played");
        assertTrue(CouncilBot.longest.get() < 4_000_000_000L, "a decision was thought over for longer than a table waits");
    }
}
