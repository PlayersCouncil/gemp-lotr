package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.CardActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** What the wrappers here share: asking a bot about a card-action decision with some of its actions struck out. */
final class Offers {
    private Offers() {
    }

    /**
     * The wrapped bot's answer to {@code d} with the actions not marked in {@code keep} left out of what it is shown:
     * an action id of the decision as the game sent it, or "" for passing (also where nothing is left to show).
     */
    static String without(BotPlayer inner, GameState gs, AwaitingDecision d, boolean[] keep, AssignmentLegality legality) {
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), cards = p.getOrDefault("cardId", new String[0]),
                texts = p.getOrDefault("actionText", new String[0]), blueprints = p.getOrDefault("blueprintId", new String[0]);
        int n = Math.min(Math.min(ids.length, cards.length), Math.min(texts.length, blueprints.length));
        List<String> keptCards = new ArrayList<>(), keptBlueprints = new ArrayList<>(), keptTexts = new ArrayList<>();
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i < n; i++)
            if (i < keep.length && keep[i]) {
                kept.add(i);
                keptCards.add(cards[i]);
                keptBlueprints.add(blueprints[i]);
                keptTexts.add(texts[i]);
            }
        if (kept.isEmpty())
            return "";
        AwaitingDecision filtered = new CardActionSelectionDecision(d.getAwaitingDecisionId(), d.getText(), keptCards, keptBlueprints, keptTexts) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
            }
        };
        String answer = inner.chooseAction(gs, filtered, legality);
        if (answer == null || answer.isEmpty())
            return "";
        try {
            return ids[kept.get(Integer.parseInt(answer))];
        } catch (RuntimeException e) {
            return "";
        }
    }
}
