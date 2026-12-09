package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.io.PrintWriter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * A bot whose boards are written down as it plays, as the council reads them: one line per sampled decision, with the
 * game's id and the player, for fitting the council to how the games ended (scripts/council_fit.py).
 */
public final class CouncilRecorder implements BotPlayer {
    private final BotPlayer inner;
    private final PrintWriter out;
    private final double rate;
    private final Supplier<String> gameId;

    public CouncilRecorder(BotPlayer inner, PrintWriter out, double rate, Supplier<String> gameId) {
        this.inner = inner;
        this.out = out;
        this.rate = rate;
        this.gameId = gameId;
    }

    @Override
    public String chooseAction(GameState gameState, AwaitingDecision decision) {
        if (gameState.isInit() && gameState.getCurrentPhase() != null && ThreadLocalRandom.current().nextDouble() < rate) {
            try {
                double[] read = CouncilJudge.read(gameState.getGame(), getName());
                StringBuilder line = new StringBuilder(gameId.get()).append('\t').append(getName())
                        .append('\t').append(gameState.getCurrentPhase());
                for (double v : read)
                    line.append('\t').append(v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v));
                synchronized (out) {
                    out.println(line);
                }
            } catch (RuntimeException ignored) {
                // a board that cannot be read is left out
            }
        }
        return inner.chooseAction(gameState, decision);
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
