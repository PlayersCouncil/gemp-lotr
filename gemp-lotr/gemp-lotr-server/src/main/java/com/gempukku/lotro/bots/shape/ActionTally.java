package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;

/**
 * A bot whose offers are counted: of the actions it is offered in each phase, by what kind of card offers them and
 * whether the action plays a card or uses one already on the table, how many prompts held one and how many times it
 * was taken. For finding what a bot never does. {@code tally[kind]}; BotVsBot prints {@link #report()}.
 */
public final class ActionTally implements BotPlayer, ReadsLiveGame {
    /** phase, kind of card, verb -> prompts that offered one, times one was taken; and by the card's title. */
    private static final Map<String, long[]> KINDS = new ConcurrentHashMap<>(), CARDS = new ConcurrentHashMap<>();

    private final BotPlayer inner;

    public ActionTally(BotPlayer inner) {
        this.inner = inner;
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
        if (d.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE || !gs.isInit() || gs.getCurrentPhase() == null)
            return own;
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), cards = p.getOrDefault("cardId", new String[0]),
                texts = p.getOrDefault("actionText", new String[0]);
        java.util.Set<String> offeredKinds = new java.util.HashSet<>(), offeredCards = new java.util.HashSet<>();
        String takenKind = null, takenCard = null;
        for (int i = 0; i < ids.length && i < cards.length && i < texts.length; i++) {
            PhysicalCard card;
            try {
                card = gs.findCardById(Integer.parseInt(cards[i]));
            } catch (NumberFormatException e) {
                continue;
            }
            if (card == null)
                continue;
            String verb = texts[i].startsWith("Play") ? "play" : "use";
            String kind = gs.getCurrentPhase() + "\t" + verb + "\t" + card.getBlueprint().getCardType();
            String title = kind + "\t" + card.getBlueprint().getTitle() + " (" + card.getBlueprintId() + ")";
            offeredKinds.add(kind);
            offeredCards.add(title);
            if (ids[i].equals(own)) {
                takenKind = kind;
                takenCard = title;
            }
        }
        for (String k : offeredKinds)
            KINDS.computeIfAbsent(k, x -> new long[2])[0]++;
        for (String k : offeredCards)
            CARDS.computeIfAbsent(k, x -> new long[2])[0]++;
        if (takenKind != null) {
            synchronized (KINDS) {
                KINDS.get(takenKind)[1]++;
                CARDS.get(takenCard)[1]++;
            }
        }
        return own;
    }

    public static String report() {
        if (KINDS.isEmpty())
            return null;
        StringBuilder out = new StringBuilder("tally: prompts offering, times taken, by phase, verb and kind of card\n");
        for (Map.Entry<String, long[]> e : new TreeMap<>(KINDS).entrySet())
            out.append(String.format("  %-44s %8d %8d%n", e.getKey().replace('\t', ' '), e.getValue()[0], e.getValue()[1]));
        out.append("tally: the cards most offered for use (not play), and how often taken\n");
        CARDS.entrySet().stream().filter(e -> e.getKey().contains("\tuse\t"))
                .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0])).limit(60)
                .forEach(e -> out.append(String.format("  %-70s %8d %8d%n", e.getKey().replace('\t', ' '), e.getValue()[0], e.getValue()[1])));
        return out.toString();
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
