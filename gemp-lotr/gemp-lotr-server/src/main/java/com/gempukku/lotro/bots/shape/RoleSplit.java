package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.concurrent.locks.Lock;

/**
 * One player answered by two bots: one for the decisions of that player's own turns, when it is the Free Peoples
 * player, and one for the decisions of the opponent's turns, when it is the Shadow player. Decisions before the
 * first turn (the bid, who goes first, the starting fellowship, the mulligan) go to a third, the driver, which is
 * the Free Peoples bot unless another is given.
 * <p>
 * It is a measuring tool. Two bots that differ in strength differ on one side of the game or on both, and a match
 * between them cannot say which. A's Free Peoples play with B's Shadow play, against B whole, can.
 * <p>
 * The split is by whose turn it is, so a reconcile at the end of the player's own turn is the Free Peoples bot's and
 * the one in the opponent's regroup phase the Shadow bot's; "move again?" is the Free Peoples bot's.
 */
public final class RoleSplit implements BotPlayer, ReadsLiveGame {
    private final BotPlayer freePeoples, shadow, driver;

    public RoleSplit(BotPlayer freePeoples, BotPlayer shadow, BotPlayer driver) {
        this.freePeoples = freePeoples;
        this.shadow = shadow;
        this.driver = driver == null ? freePeoples : driver;
    }

    @Override
    public void readLiveGameUnder(Lock lock) {
        for (BotPlayer bot : new BotPlayer[]{freePeoples, shadow, driver})
            if (bot instanceof ReadsLiveGame reader)
                reader.readLiveGameUnder(lock);
    }

    private BotPlayer askedOf(GameState gs) {
        if (!gs.isInit() || gs.getCurrentPhase() == null || gs.getCurrentPlayerId() == null || gs.getTurnNumber() == 0)
            return driver;
        return getName().equals(gs.getCurrentPlayerId()) ? freePeoples : shadow;
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d) {
        return askedOf(gs).chooseAction(gs, d);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        return askedOf(gs).chooseAction(gs, d, legality);
    }

    @Override
    public String getName() {
        return freePeoples.getName();
    }
}
