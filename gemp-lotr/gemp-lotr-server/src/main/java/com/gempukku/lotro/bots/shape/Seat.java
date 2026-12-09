package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot that bids and chooses its seat by rule, whatever the bot it wraps would do.
 * <p>
 * Measured on 2026-12-09 (SHAPE-NOTES.md): among people the player going first wins 58% of Fellowship Block games
 * (the first site is theirs to use, and they are a move ahead in the race); the shipped bot against itself, the
 * player going first wins 33%, because its fellowships are lost at 8% a turn and the first to move is the first in
 * danger. Which seat is right is a consequence of how safe the bot's fellowships are, not a fact about the game.
 * <p>
 * {@code go=first|second}: the seat taken when the choice is this bot's. {@code bid=N}: the burdens bid for the
 * choice (left to the wrapped bot unless given).
 */
public final class Seat implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong chose = new AtomicLong(), innerFirst = new AtomicLong(), bids = new AtomicLong(), innerBid = new AtomicLong();

    private final BotPlayer inner;
    private final String go;
    private final Integer bid;

    public Seat(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        go = options.get("go");
        bid = options.containsKey("bid") ? Integer.valueOf(options.get("bid")) : null;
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
        if (d.getText() == null)
            return own;
        if (d.getDecisionType() == AwaitingDecisionType.INTEGER && d.getText().toLowerCase().contains("burdens to bid")) {
            bids.incrementAndGet();
            try {
                innerBid.addAndGet(Long.parseLong(own.trim()));
            } catch (RuntimeException ignored) {
            }
            return bid == null ? own : String.valueOf(bid);
        }
        if (d.getDecisionType() != AwaitingDecisionType.MULTIPLE_CHOICE)
            return own;
        String[] results = d.getDecisionParameters().get("results");
        int firstAt = -1, secondAt = -1;
        for (int i = 0; results != null && i < results.length; i++) {
            if ("Go first".equalsIgnoreCase(results[i])) firstAt = i;
            if ("Go second".equalsIgnoreCase(results[i])) secondAt = i;
        }
        if (firstAt < 0 || secondAt < 0)
            return own;
        chose.incrementAndGet();
        if (String.valueOf(firstAt).equals(own)) innerFirst.incrementAndGet();
        return go == null ? own : String.valueOf("second".equals(go) ? secondAt : firstAt);
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
