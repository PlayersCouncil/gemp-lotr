package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot that mulligans as people do, whatever the bot it wraps would do: by the side it opens on.
 * <p>
 * Ketura, 2026-12-09: a player judges the hand by the starting position, and sends back a hand that cannot be worked
 * with (six Free Peoples cards when opening as the Shadow player, or the reverse). People's hands, Fellowship Block,
 * November 2022 (scripts/replay_mulligans.py, 6,188 hands, 19.5% sent back): the player going first sends back 74% of
 * hands with one Free Peoples card, 45% with two, 25% with three, 14% with four; the player going second 53% of hands
 * with no minion, 20% with one, 39% with seven Free Peoples cards. The shipped bot sends back 56% of all hands alike.
 * <p>
 * The rule: going first, send back a hand with {@code fp} (2) Free Peoples cards or fewer; going second, a hand with
 * no minion, or with {@code shadow} (1) Shadow cards or fewer. {@code never=1}: keep every hand.
 */
public final class Mulligan implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), sent = new AtomicLong(), innerSent = new AtomicLong();

    private final BotPlayer inner;
    private final int fp, shadow;
    private final boolean never;

    public Mulligan(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        fp = Integer.parseInt(options.getOrDefault("fp", "2"));
        shadow = Integer.parseInt(options.getOrDefault("shadow", "1"));
        never = "1".equals(options.get("never"));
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
                || !d.getText().toLowerCase().contains("mulligan"))
            return own;
        String[] results = d.getDecisionParameters().get("results");
        int yesAt = -1, noAt = -1;
        for (int i = 0; results != null && i < results.length; i++) {
            if ("Yes".equalsIgnoreCase(results[i])) yesAt = i;
            if ("No".equalsIgnoreCase(results[i])) noAt = i;
        }
        if (yesAt < 0 || noAt < 0)
            return own;
        int freePeoples = 0, shadowCards = 0, minions = 0;
        for (PhysicalCard c : gs.getHand(getName())) {
            if (c.getBlueprint().getSide() == Side.FREE_PEOPLE) freePeoples++;
            else if (c.getBlueprint().getSide() == Side.SHADOW) shadowCards++;
            if (c.getBlueprint().getCardType() == CardType.MINION) minions++;
        }
        // as the hands are dealt the player who goes second is the current player (MulliganProcess)
        boolean first = !getName().equals(gs.getCurrentPlayerId());
        boolean send = !never && (first ? freePeoples <= fp : minions == 0 || shadowCards <= shadow);
        asked.incrementAndGet();
        if (send) sent.incrementAndGet();
        if (String.valueOf(yesAt).equals(own)) innerSent.incrementAndGet();
        return String.valueOf(send ? yesAt : noAt);
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
