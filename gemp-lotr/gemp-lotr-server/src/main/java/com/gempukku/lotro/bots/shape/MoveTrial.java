package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.bots.council.CouncilJudge;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.io.PrintWriter;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.function.Supplier;

/**
 * A bot whose answer to "another move?" is a coin toss, written down: a trial of that one decision.
 * <p>
 * A judge fitted to who won cannot say what a second move is worth, because the bots whose games it is fitted on chose
 * when to make one. Here every ask is answered yes with the same chance ({@code rate}), whatever the wrapped bot says
 * and whatever the board, and each ask is written to {@code -Dshape.moves=<file>} with the board as the council reads
 * it, what the wrapped bot would have said and what was answered. Joined to who won (-Dbvb.outcomes), the asks answered
 * yes and the asks answered no differ by the toss alone, so the difference in games won is what the move was worth, on
 * any kind of board there are enough asks for (scripts/move_trial.py).
 * <p>
 * {@code ask=mulligan} tries another yes-or-no question the same way: any whose text holds those words ("another
 * move" unless said).
 * <p>
 * {@code policy=<file>} is the other half: the model that script fits, answering yes where it finds the move worth
 * more than {@code margin} (0) in chance of winning; tosses and writing are then off unless {@code rate} is given, in
 * which case that share of asks is still tossed (and only those are written), to go on learning from.
 */
public final class MoveTrial implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), yes = new AtomicLong(), tossed = new AtomicLong();
    private static final PrintWriter OUT = open(System.getProperty("shape.moves"));

    private final BotPlayer inner;
    private final double rate, toss;
    private final MovePolicy policy;
    private final Supplier<String> gameId;
    private final String ask;

    public MoveTrial(BotPlayer inner, Map<String, String> options, Supplier<String> gameId) {
        this.inner = inner;
        this.gameId = gameId;
        ask = options.getOrDefault("ask", "another move").toLowerCase();
        policy = options.containsKey("policy")
                ? MovePolicy.load(options.get("policy"), Double.parseDouble(options.getOrDefault("margin", "0"))) : null;
        // with a policy, rate is the share of asks still tossed (at even odds); without one, the chance of a yes
        rate = Double.parseDouble(options.getOrDefault("rate", policy == null ? "0.25" : "0"));
        toss = Double.parseDouble(options.getOrDefault("toss", policy == null ? String.valueOf(rate) : "0.5"));
    }

    private static PrintWriter open(String path) {
        try {
            return path == null ? null : new PrintWriter(new java.io.BufferedWriter(new java.io.FileWriter(path, true)), true);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Override
    public void readLiveGameUnder(Lock lock) {
        if (inner instanceof ReadsLiveGame reader)
            reader.readLiveGameUnder(lock);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d) {
        return chooseAction(gs, d, AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        String own = inner.chooseAction(gs, d, legality);
        if (d.getDecisionType() != AwaitingDecisionType.MULTIPLE_CHOICE || d.getText() == null
                || !d.getText().toLowerCase().contains(ask))
            return own;
        String[] results = d.getDecisionParameters().get("results");
        int yesAt = -1, noAt = -1;
        for (int i = 0; results != null && i < results.length; i++) {
            if ("Yes".equalsIgnoreCase(results[i])) yesAt = i;
            if ("No".equalsIgnoreCase(results[i])) noAt = i;
        }
        if (yesAt < 0 || noAt < 0)
            return own;
        asked.incrementAndGet();
        double[] read;
        try {
            read = CouncilJudge.read(gs.getGame(), getName());
        } catch (RuntimeException e) {
            return own; // a board that cannot be read is left to the wrapped bot
        }
        boolean innerYes = String.valueOf(yesAt).equals(own);
        boolean isTossed = policy == null || BotRandom.current().nextDouble() < rate;
        boolean answer = isTossed ? BotRandom.current().nextDouble() < toss : policy.moves(read, innerYes);
        if (isTossed) {
            tossed.incrementAndGet();
            if (OUT != null) {
                StringBuilder line = new StringBuilder(String.valueOf(gameId.get())).append('\t').append(getName())
                        .append('\t').append(toss).append('\t').append(innerYes ? 1 : 0).append('\t').append(answer ? 1 : 0);
                for (double v : read)
                    line.append('\t').append(v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v));
                synchronized (OUT) {
                    OUT.println(line);
                }
            }
        }
        if (answer) yes.incrementAndGet();
        return String.valueOf(answer ? yesAt : noAt);
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
