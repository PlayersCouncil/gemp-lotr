package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.common.Zone;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot whose Fellowship phase plays every Free Peoples permanent it is offered from hand before it passes, and
 * leaves every other decision to the bot it wraps. Ketura's default for the Free Peoples player: the cards in hand
 * are resources to spend, in any order, and playing a permanent is right unless there is a reason against it
 * (2026-12-09). The reasons against are the {@code veto}es, off unless named:
 * <ul>
 * <li>{@code six}: no companion that would be the sixth in play (the "rule of 6": Úlairë Enquëa 1_231 and the
 *     other cards that spot six companions).</li>
 * <li>{@code five}: the same at five.</li>
 * <li>{@code pool=N}: no play that would take the twilight pool over N before the move.</li>
 * </ul>
 * {@code types} names the card types it plays unasked (default: all six permanents).
 * <p>
 * Which permanent first: the wrapped bot's own choice if that is one of them, else companions, allies, followers,
 * artifacts, possessions, conditions, in the order offered. Where a play asks something more (whom a possession goes
 * on), the wrapped bot answers.
 */
public final class EagerFellowship implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), offered = new AtomicLong(), agreed = new AtomicLong(),
            overruled = new AtomicLong(), vetoed = new AtomicLong();

    private static final List<CardType> ORDER = List.of(CardType.COMPANION, CardType.ALLY, CardType.FOLLOWER,
            CardType.ARTIFACT, CardType.POSSESSION, CardType.CONDITION);

    private final BotPlayer inner;
    private final Set<CardType> types;
    private final int companionCap, poolCap;

    /** @param options "veto" (comma-separated: six, five), "pool" (a number), "types" (comma-separated card types) */
    public EagerFellowship(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        Set<String> veto = new HashSet<>(Arrays.asList(options.getOrDefault("veto", "").split(",")));
        companionCap = veto.contains("five") ? 4 : veto.contains("six") ? 5 : Integer.MAX_VALUE;
        poolCap = Integer.parseInt(options.getOrDefault("pool", "" + Integer.MAX_VALUE));
        if (options.containsKey("types")) {
            types = EnumSet.noneOf(CardType.class);
            for (String name : options.get("types").split(","))
                types.add(CardType.valueOf(name.trim().toUpperCase()));
        } else {
            types = EnumSet.copyOf(ORDER);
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
        if (d.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE || !gs.isInit()
                || gs.getCurrentPhase() != Phase.FELLOWSHIP || !getName().equals(gs.getCurrentPlayerId()))
            return own;
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), cards = p.getOrDefault("cardId", new String[0]),
                texts = p.getOrDefault("actionText", new String[0]);
        asked.incrementAndGet();
        int companions = 0;
        for (PhysicalCard c : gs.getInPlay())
            if (getName().equals(c.getOwner()) && c.getBlueprint().getCardType() == CardType.COMPANION)
                companions++;
        String best = null;
        int bestRank = Integer.MAX_VALUE;
        boolean any = false;
        for (int i = 0; i < ids.length && i < cards.length && i < texts.length; i++) {
            if (!texts[i].startsWith("Play"))
                continue;
            PhysicalCard card;
            try {
                card = gs.findCardById(Integer.parseInt(cards[i]));
            } catch (NumberFormatException e) {
                continue;
            }
            if (card == null || card.getZone() != Zone.HAND || card.getBlueprint().getSide() != Side.FREE_PEOPLE)
                continue;
            CardType type = card.getBlueprint().getCardType();
            if (!types.contains(type))
                continue;
            any = true;
            if (type == CardType.COMPANION && companions >= companionCap
                    || gs.getTwilightPool() + Math.max(0, card.getBlueprint().getTwilightCost()) > poolCap) {
                vetoed.incrementAndGet();
                if (ids[i].equals(own))
                    own = ""; // the wrapped bot's own play is vetoed too
                continue;
            }
            if (ids[i].equals(own)) {
                offered.incrementAndGet();
                agreed.incrementAndGet();
                return own;
            }
            int rank = ORDER.indexOf(type);
            if (rank < bestRank) {
                bestRank = rank;
                best = ids[i];
            }
        }
        if (any)
            offered.incrementAndGet();
        if (best == null)
            return own;
        overruled.incrementAndGet();
        return best;
    }

    @Override
    public String getName() {
        return inner.getName();
    }

    public static String tally() {
        return "eager: " + asked.get() + " Fellowship prompts, a permanent on offer at " + offered.get()
                + ", the wrapped bot already playing one at " + agreed.get() + ", overruled at " + overruled.get()
                + ", " + vetoed.get() + " plays vetoed";
    }
}
