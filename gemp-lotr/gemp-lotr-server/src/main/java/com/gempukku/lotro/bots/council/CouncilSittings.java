package com.gempukku.lotro.bots.council;

import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.List;
import java.util.Map;

/**
 * A council's sitting as a line of JSON, for programs to read (the transcript is the same for people): where the
 * game stood, the board as the council reads it, and every answer tried with the card it belongs to and what came
 * of it. From many of these a bot can learn what an action on a card is usually worth without trying it. See
 * {@link CouncilBot#sittings}.
 *
 * <p>Fields: p player, t turn, ph phase, mine (1 on the player's own turn), site and oppSite, type (the decision's),
 * q (its text, numbers as N), read (the board, {@link CouncilJudge#read}), own and taken (which answers were the
 * wrapped bot's and the one given), answers: k kind (pass, act, choice, cards, assign, number), bp the blueprints
 * of the cards it names, txt its words, v the chance of winning it came to (absent if it could not be tried), fp
 * and sh the two advocates' scores; for an assignment, fights and f ({@link AssignmentIdeas#fights} and
 * {@link AssignmentIdeas#features}).
 */
final class CouncilSittings {
    private CouncilSittings() {
    }

    static String line(GameState gs, String me, AwaitingDecision d, List<String> answers, double[] fp, double[] shadow,
                       double[] value, String own, String taken) {
        JSONObject o = new JSONObject();
        double[] read = CouncilJudge.read(gs.getGame(), me);
        o.put("p", me);
        o.put("t", gs.getTurnNumber());
        o.put("ph", String.valueOf(gs.getCurrentPhase()));
        o.put("mine", me.equals(gs.getCurrentPlayerId()) ? 1 : 0);
        o.put("site", (int) read[3]);
        o.put("oppSite", (int) read[4]);
        o.put("type", String.valueOf(d.getDecisionType()));
        o.put("q", d.getText() == null ? "" : d.getText().replaceAll("<[^>]*>", "").replaceAll("\\d+", "N"));
        String context = Notes.context(gs.getGame(), me);
        if (!context.isEmpty())
            o.put("ctx", context);
        JSONArray board = new JSONArray();
        for (double v : read)
            board.add(v == Math.rint(v) ? (Object) (long) v : (Object) v);
        o.put("read", board);
        o.put("own", answers.indexOf(own));
        o.put("taken", answers.indexOf(taken));
        JSONArray list = new JSONArray();
        for (int i = 0; i < answers.size(); i++) {
            JSONObject a = answer(gs, d, answers.get(i));
            if (!Double.isNaN(value[i])) {
                a.put("v", round(value[i]));
                if (!Double.isNaN(fp[i])) {
                    a.put("fp", round(fp[i]));
                    a.put("sh", round(shadow[i]));
                }
            }
            list.add(a);
        }
        o.put("answers", list);
        return o.toJSONString();
    }

    private static double round(double v) {
        return Math.rint(v * 10000) / 10000;
    }

    private static JSONObject answer(GameState gs, AwaitingDecision d, String answer) {
        JSONObject a = new JSONObject();
        Map<String, String[]> p = d.getDecisionParameters();
        try {
            switch (d.getDecisionType()) {
                case CARD_ACTION_CHOICE, ACTION_CHOICE -> {
                    if (answer.isEmpty()) {
                        a.put("k", "pass");
                        return a;
                    }
                    a.put("k", "act");
                    boolean byIndex = d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ACTION_CHOICE;
                    String[] ids = p.get("actionId"), texts = p.get("actionText"), cards = p.get("cardId"), blueprints = p.get("blueprintId");
                    int n = ids != null ? ids.length : texts != null ? texts.length : 0;
                    for (int i = 0; i < n; i++)
                        if (byIndex ? String.valueOf(i).equals(answer) : ids[i].equals(answer)) {
                            if (texts != null && i < texts.length)
                                a.put("txt", texts[i].replaceAll("<[^>]*>", ""));
                            // (the decision's own blueprintId says "inPlay" for a card on the table)
                            String bp = cards != null && i < cards.length ? blueprint(gs, cards[i]) : null;
                            if (bp == null && blueprints != null && i < blueprints.length && isBlueprint(blueprints[i]))
                                bp = blueprints[i];
                            if (bp != null)
                                a.put("bp", List.of(bp));
                            return a;
                        }
                }
                case MULTIPLE_CHOICE -> {
                    a.put("k", "choice");
                    a.put("txt", p.get("results")[Integer.parseInt(answer)]);
                    return a;
                }
                case CARD_SELECTION, ARBITRARY_CARDS -> {
                    a.put("k", "cards");
                    JSONArray bps = new JSONArray();
                    String[] ids = p.get("cardId"), blueprints = p.get("blueprintId");
                    if (!answer.isEmpty())
                        for (String id : answer.split(",")) {
                            String bp = blueprint(gs, id);
                            for (int i = 0; bp == null && ids != null && blueprints != null && i < ids.length && i < blueprints.length; i++)
                                if (ids[i].equals(id) && isBlueprint(blueprints[i]))
                                    bp = blueprints[i];
                            if (bp != null)
                                bps.add(bp);
                        }
                    a.put("bp", bps);
                    return a;
                }
                case ASSIGN_MINIONS -> {
                    a.put("k", "assign");
                    a.put("txt", answer);
                    // the fights as the strengths stand (AssignmentIdeas.fights), and what the bot counts of them
                    List<int[]> fights = AssignmentIdeas.fights(gs.getGame(), d, answer);
                    if (fights != null) {
                        a.put("fights", fights);
                        a.put("f", AssignmentIdeas.features(fights));
                    }
                    return a;
                }
                case INTEGER -> {
                    a.put("k", "number");
                    a.put("txt", answer);
                    return a;
                }
                default -> {
                }
            }
        } catch (RuntimeException e) {
            // an answer this does not know how to read is written as it is
        }
        a.put("k", "other");
        a.put("txt", answer);
        return a;
    }

    private static boolean isBlueprint(String text) {
        return text != null && text.matches("\\d+_\\d+.*");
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
