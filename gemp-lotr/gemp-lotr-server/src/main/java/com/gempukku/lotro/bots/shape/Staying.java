package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot that does not move again, whatever the bot it wraps says, unless a condition named in its options holds.
 * <p>
 * Measured on 2026-12-09 (SHAPE-NOTES.md): a fellowship is lost on about 8% of first moves and on a third of second
 * moves when these are taken blindly or by the shipped bot's own model, so more than half of that bot's lost
 * fellowships are lost on a move it chose to make. {@code when=clear} lets the wrapped bot's yes stand where no
 * minion is in play as it is asked (the table a second move starts from is then empty of them).
 */
public final class Staying implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), refused = new AtomicLong();

    private final BotPlayer inner;
    private final boolean whenClear;

    public Staying(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        whenClear = "clear".equals(options.get("when"));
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
                || !d.getText().toLowerCase().contains("another move"))
            return own;
        asked.incrementAndGet();
        String[] results = d.getDecisionParameters().get("results");
        for (int i = 0; results != null && i < results.length; i++)
            if ("Yes".equalsIgnoreCase(results[i]) && String.valueOf(i).equals(own)) {
                if (whenClear) {
                    boolean minions = false;
                    for (PhysicalCard c : gs.getInPlay())
                        if (c.getBlueprint().getCardType() == CardType.MINION)
                            minions = true;
                    if (!minions)
                        return own;
                }
                refused.incrementAndGet();
                for (int j = 0; j < results.length; j++)
                    if ("No".equalsIgnoreCase(results[j]))
                        return String.valueOf(j);
            }
        return own;
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
