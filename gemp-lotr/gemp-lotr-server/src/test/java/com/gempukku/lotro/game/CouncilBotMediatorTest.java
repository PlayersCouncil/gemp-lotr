package com.gempukku.lotro.game;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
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
        BotPlayer alice = new CouncilBot(new RandomDecisionBot("Alice", chance), judge(), copier,
                name -> new RandomDecisionBot(name, new Random(11)), belief, new CouncilBot.Options(2, 4, 4, 0.02, 400));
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
        assertTrue(sitting.mediator.isFinished(), "the game did not end");
        assertEquals(1, sitting.endings.size(), sitting.endings.toString());
        assertTrue(CouncilBot.considered.get() > consideredBefore + 20, "the council hardly sat");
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
}
