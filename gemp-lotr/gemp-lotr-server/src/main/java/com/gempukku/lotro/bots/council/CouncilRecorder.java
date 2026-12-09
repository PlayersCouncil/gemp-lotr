package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.io.PrintWriter;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * A bot whose boards are written down as it plays, as the council reads them: one line per sampled decision and one
 * per player as each turn opens, with the game's id, the player and the phase (START for a turn's opening board),
 * for fitting the council to how the games ended (scripts/council_fit.py).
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

    /** -Dcouncil.cards=true: each line ends with the cards the player can see, by where they are ({@link CouncilJudge#cards}). */
    private static final boolean CARDS = Boolean.getBoolean("council.cards");

    /** The turn of each game whose opening board has been written, by game id. */
    private static final java.util.Map<String, Integer> STARTED = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public String chooseAction(GameState gameState, AwaitingDecision decision) {
        return chooseAction(gameState, decision, com.gempukku.lotro.bots.AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gameState, AwaitingDecision decision, com.gempukku.lotro.bots.AssignmentLegality legality) {
        if (gameState.isInit() && gameState.getCurrentPhase() != null) {
            try {
                // The board as a turn opens, as both players read it, at whichever of them is asked first in the
                // turn: where a council bot's copies are judged, so every one of these is written, as START.
                String game = gameId.get();
                Integer before = game == null ? null : STARTED.put(game, gameState.getTurnNumber());
                if (game != null && gameState.getTurnNumber() >= 1 && (before == null || before != gameState.getTurnNumber())) {
                    write(gameState, getName(), "START");
                    write(gameState, CouncilJudge.opponent(gameState, getName()), "START");
                }
                if (ThreadLocalRandom.current().nextDouble() < rate)
                    write(gameState, getName(), String.valueOf(gameState.getCurrentPhase()));
            } catch (RuntimeException ignored) {
                // a board that cannot be read is left out
            }
        }
        return inner.chooseAction(gameState, decision, legality);
    }

    private void write(GameState gameState, String player, String phase) {
        double[] read = CouncilJudge.read(gameState.getGame(), player);
        StringBuilder line = new StringBuilder(gameId.get()).append('\t').append(player).append('\t').append(phase);
        for (double v : read)
            line.append('\t').append(v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v));
        if (CARDS)
            line.append('\t').append(CouncilJudge.cards(gameState.getGame(), player));
        synchronized (out) {
            out.println(line);
        }
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
