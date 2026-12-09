package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

/**
 * A bot that sometimes moves again where the bot it wraps would stay. For games to learn from, not to win: bots that
 * always stay never show what being ahead on the site path is worth, and a judge fitted on their games cannot know.
 */
public final class Daring implements BotPlayer, ReadsLiveGame {
    private final BotPlayer inner;
    private final double rate;

    /** @param rate how often it moves again where the wrapped bot would stay */
    public Daring(BotPlayer inner, double rate) {
        this.inner = inner;
        this.rate = rate;
    }

    @Override
    public String getName() {
        return inner.getName();
    }

    @Override
    public void readLiveGameUnder(java.util.concurrent.locks.Lock lock) {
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
        String move = MoveAgain.isAsked(d) ? MoveAgain.answer(d, true) : null;
        if (move != null && !move.equals(own) && BotRandom.current().nextDouble() < rate)
            return move;
        return own;
    }
}
