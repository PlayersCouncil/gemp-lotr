package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.GameUtils;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A council's sitting, written out for a person to read: where the game stood, whom the driver was listening to,
 * and what each advocate made of every answer tried. See {@link CouncilBot#transcript}.
 */
final class CouncilTranscript {
    private CouncilTranscript() {
    }

    private static final String[] RACE = {"3+ sites behind", "1-2 sites behind", "level", "1-2 sites ahead", "3+ sites ahead"};
    private static final String[] STAGE = {"sites 1-3", "sites 4-6", "sites 7-9"};

    /**
     * @param fp      each answer's board as the Free Peoples advocate scored it, averaged over the worlds it was
     *                judged in (NaN where every world ended the game); {@code shadow} the Shadow advocate's
     * @param value   each answer's chance of winning (NaN if it could not be played out)
     */
    static String of(CouncilJudge judge, GameState gs, String me, AwaitingDecision d, List<String> answers,
                     double[] fp, double[] shadow, double[] value, String own, String taken) {
        double[] read = CouncilJudge.read(gs.getGame(), me);
        CouncilJudge.Opinion now = judge.opinion(read);
        int bucket = CouncilJudge.bucket(read);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "%s: turn %d, %s, %s; site %d against %d (%s, %s). Driver: Free Peoples x%.2f, Shadow x%.2f. Board now %.0f%%.%n",
                me, gs.getTurnNumber(), gs.getCurrentPhase().getHumanReadable(),
                me.equals(gs.getCurrentPlayerId()) ? "own turn" : "opponent's turn",
                (int) read[3], (int) read[4], RACE[bucket / 6], STAGE[bucket / 2 % 3], now.fpCounts(), now.shadowCounts(),
                100 * now.value()));
        sb.append("  ").append(d.getText().replaceAll("<[^>]*>", "")).append('\n');
        for (int i = 0; i < answers.size(); i++) {
            String a = answers.get(i);
            sb.append(String.format(Locale.ROOT, "  %s %-44s ", a.equals(taken) ? "*" : " ", cut(label(gs, d, a), 44)));
            if (Double.isNaN(value[i]))
                sb.append("could not be tried");
            else {
                sb.append(String.format(Locale.ROOT, "%3.0f%%", 100 * value[i]));
                if (!Double.isNaN(fp[i]))
                    sb.append(String.format(Locale.ROOT, "   Free Peoples %+.2f   Shadow %+.2f", fp[i], shadow[i]));
            }
            if (a.equals(own))
                sb.append(a.equals(taken) ? "   (the wrapped bot's)" : "   (the wrapped bot's, overruled)");
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String cut(String s, int length) {
        return s.length() <= length ? s : s.substring(0, length - 1) + "~";
    }

    /** An answer in words: the card and what is done with it, where the decision says. */
    static String label(GameState gs, AwaitingDecision d, String answer) {
        Map<String, String[]> p = d.getDecisionParameters();
        try {
            switch (d.getDecisionType()) {
                case CARD_ACTION_CHOICE, ACTION_CHOICE -> {
                    if (answer.isEmpty())
                        return "pass";
                    String[] ids = p.get("actionId"), texts = p.get("actionText"), cards = p.get("cardId");
                    for (int i = 0; ids != null && i < ids.length; i++)
                        if (ids[i].equals(answer) || (d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ACTION_CHOICE
                                && String.valueOf(i).equals(answer))) {
                            String text = texts != null && i < texts.length ? texts[i].replaceAll("<[^>]*>", "") : "";
                            String card = cards != null && i < cards.length ? card(gs, cards[i]) : "";
                            return text.contains(card) || card.isEmpty() ? text : card + ": " + text;
                        }
                }
                case MULTIPLE_CHOICE -> {
                    String[] results = p.get("results");
                    return results[Integer.parseInt(answer)];
                }
                case CARD_SELECTION, ARBITRARY_CARDS -> {
                    if (answer.isEmpty())
                        return "none";
                    StringBuilder sb = new StringBuilder();
                    // cards shown for choosing are numbered for the decision alone (temp0, temp1): named by blueprint
                    String[] ids = p.get("cardId"), blueprints = p.get("blueprintId");
                    for (String id : answer.split(",")) {
                        String name = null;
                        if (d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ARBITRARY_CARDS)
                            for (int i = 0; ids != null && blueprints != null && i < ids.length && i < blueprints.length; i++)
                                if (ids[i].equals(id))
                                    name = GameUtils.getFullName(gs.getGame().getLotroCardBlueprintLibrary().getLotroCardBlueprint(blueprints[i]));
                        sb.append(sb.length() > 0 ? ", " : "").append(name != null ? name : card(gs, id));
                    }
                    return sb.toString();
                }
                case ASSIGN_MINIONS -> {
                    if (answer.isEmpty())
                        return "nobody assigned";
                    StringBuilder sb = new StringBuilder();
                    for (String fight : answer.split(",")) {
                        String[] ids = fight.trim().split(" ");
                        if (ids.length < 2)
                            continue;
                        sb.append(sb.length() > 0 ? "; " : "").append(card(gs, ids[0])).append(" v ");
                        for (int i = 1; i < ids.length; i++)
                            sb.append(i > 1 ? " + " : "").append(card(gs, ids[i]));
                    }
                    return sb.length() == 0 ? "nobody assigned" : sb.toString();
                }
                default -> {
                }
            }
        } catch (RuntimeException | com.gempukku.lotro.game.CardNotFoundException e) {
            // an answer this does not know how to read is shown as it is
        }
        return answer;
    }

    private static String card(GameState gs, String id) {
        try {
            PhysicalCard card = gs.findCardById(Integer.parseInt(id));
            return card == null ? id : GameUtils.getFullName(card);
        } catch (RuntimeException e) {
            return id;
        }
    }
}
