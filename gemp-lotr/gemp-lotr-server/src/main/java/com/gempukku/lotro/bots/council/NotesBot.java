package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A bot that plays from {@link Notes}: it takes the action its notes say is worth most, and passes when none is
 * worth taking. It tries nothing and copies nothing, so it is as quick as the bot it wraps, which answers
 * whatever the notes do not cover: cards seen too little, assignments, picking several cards at once, and
 * everything before the game.
 */
public final class NotesBot implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), answered = new AtomicLong(), differed = new AtomicLong();

    private final BotPlayer inner;
    private final Notes notes;
    private final int least;
    private final double worth;
    /** How often each action has been taken on the notes' word in the phase being played ({@link #REPEATS}). */
    private final Map<String, Integer> taken = new java.util.HashMap<>();
    private String takenIn = "";
    /**
     * An action the notes like is taken this many times in one phase of a turn and then no more on their word: the notes
     * know a card, not the board, and an ability that can be used again and again for nothing would otherwise be
     * used until the game calls it a loop.
     */
    private static final int REPEATS = 3;
    /** -Dnotes.assign=inner leaves assignments to the wrapped bot even where the notes have weights for them. */
    private static final boolean ASSIGNS = !"inner".equals(System.getProperty("notes.assign"));
    private final boolean assigns;

    /**
     * @param least how many times a note must have been taken to be gone by
     * @param worth how much an action must be worth against passing to be taken
     */
    public NotesBot(BotPlayer inner, Notes notes, int least, double worth) {
        this(inner, notes, least, worth, ASSIGNS);
    }

    /** @param assigns whether the Free Peoples player's assignments go by the notes' weights, where they have any */
    public NotesBot(BotPlayer inner, Notes notes, int least, double worth, boolean assigns) {
        this.assigns = assigns;
        this.inner = inner;
        this.notes = notes;
        this.least = least;
        this.worth = worth;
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
        if (own == null || !gs.isInit() || gs.getCurrentPhase() == null)
            return own;
        if (assigns && notes.assign() != null && d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS)
            return AssignmentIdeas.byWeights(gs.getGame(), getName(), d, own, notes.assign());
        asked.incrementAndGet();
        String noted;
        try {
            noted = noted(gs, d, own);
        } catch (RuntimeException e) {
            noted = null;
        }
        if (noted == null)
            return own;
        answered.incrementAndGet();
        if (!noted.equals(own))
            differed.incrementAndGet();
        return noted;
    }

    /** The answer the notes give, or null where they have none. */
    private String noted(GameState gs, AwaitingDecision d, String own) {
        Map<String, String[]> p = d.getDecisionParameters();
        boolean mine = getName().equals(gs.getCurrentPlayerId());
        switch (d.getDecisionType()) {
            case CARD_ACTION_CHOICE -> {
                String[] ids = p.get("actionId"), texts = p.get("actionText"), cards = p.get("cardId");
                if (ids == null || texts == null || cards == null)
                    return null;
                String best = null, bestKey = null;
                double bestWorth = worth;
                boolean any = false, ownKnown = own.isEmpty();
                String context = Notes.context(gs.getGame(), getName());
                String now = gs.getTurnNumber() + " " + gs.getCurrentPhase();
                if (!now.equals(takenIn)) {
                    taken.clear();
                    takenIn = now;
                }
                for (int i = 0; i < ids.length && i < texts.length && i < cards.length; i++) {
                    if (CouncilBot.loopBanned(p, i)) // the game would refuse it
                        continue;
                    Double v = notes.action(blueprint(gs, cards[i]), texts[i], gs.getCurrentPhase(), mine, least, context);
                    if (v == null)
                        continue;
                    any = true;
                    if (ids[i].equals(own))
                        ownKnown = true;
                    String key = cards[i] + " " + texts[i];
                    if (v > bestWorth && taken.getOrDefault(key, 0) < REPEATS) {
                        bestWorth = v;
                        best = ids[i];
                        bestKey = key;
                    }
                }
                if (!any)
                    return null;
                if (best != null)
                    taken.merge(bestKey, 1, Integer::sum);
                // nothing noted is worth taking: pass, unless the wrapped bot wants an action the notes know nothing of
                return best != null ? best : ownKnown ? "" : null;
            }
            case MULTIPLE_CHOICE -> {
                // The notes have no say on a second move: whether a fellowship can afford one is a matter of the
                // board, which a council's regroup check tries (CouncilBot.moveAgain); without a council the wrapped
                // bot answers. (Until 2026-12-15 a bot with notes answered no; Ketura: the point is to check whether
                // moving again kills the fellowship, not never to move.)
                if (MoveAgain.isAsked(d))
                    return null;
                String[] results = p.get("results");
                if (results == null || results.length < 2)
                    return null;
                int best = -1;
                double bestWorth = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < results.length; i++) {
                    Double v = notes.choice(d.getText(), results[i], gs.getCurrentPhase(), mine, least);
                    if (v == null)
                        return null;
                    if (v > bestWorth) {
                        bestWorth = v;
                        best = i;
                    }
                }
                return String.valueOf(best);
            }
            case CARD_SELECTION -> {
                String[] ids = p.get("cardId"), selectable = p.get("selectable");
                if (ids == null || ids.length < 2 || number(p.get("min")) != 1 || number(p.get("max")) != 1)
                    return null;
                String best = null;
                double bestWorth = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < ids.length; i++) {
                    if (selectable != null && i < selectable.length && !"true".equals(selectable[i]))
                        continue;
                    Double v = notes.picked(d.getText(), blueprint(gs, ids[i]), gs.getCurrentPhase(), mine, least);
                    if (v == null)
                        return null;
                    if (v > bestWorth) {
                        bestWorth = v;
                        best = ids[i];
                    }
                }
                return best;
            }
            default -> {
                return null;
            }
        }
    }

    private static int number(String[] value) {
        try {
            return value == null || value.length == 0 ? -1 : Integer.parseInt(value[0]);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String blueprint(GameState gs, String cardId) {
        try {
            PhysicalCard card = gs.findCardById(Integer.parseInt(cardId));
            return card == null ? null : card.getBlueprintId();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
