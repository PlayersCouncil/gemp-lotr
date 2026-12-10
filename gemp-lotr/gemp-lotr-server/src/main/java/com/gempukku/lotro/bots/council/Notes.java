package com.gempukku.lotro.bots.council;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.common.Phase;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a council has found actions to be worth, card by card: the notes a bot keeps so that it need not try an
 * action to know roughly what it does. Each note is how much better or worse, in chance of winning, an answer came
 * out than the alternative when councils thought it over (for an action, against passing; for a choice or a card
 * picked, against the average of what was on offer), averaged over every time it was tried, with how many times
 * that was. scripts/council_notes.py writes the file from sittings ({@link CouncilSittings}).
 *
 * <p>A note is kept per card (by blueprint, whatever the printing), what is done with it (the first word of the
 * action: play, use, transfer...), the phase, and whose turn it is. Behind it stands the note for that kind of
 * action on any card, which a card seen only a few times leans on.
 *
 * <p>A note on an action may also know a little of the board it was taken on ({@link #context}): in a skirmish,
 * whether this player's side of it is winning, losing or about to be overwhelmed (or to overwhelm), and whether it
 * is the Ring-bearer's. Where a card has been seen often enough on such a board, that note answers; otherwise the
 * card's note for any board does.
 */
public final class Notes {
    private final Map<String, double[]> act = new HashMap<>(), choice = new HashMap<>(), cards = new HashMap<>();
    /** How many sightings the general note counts for beside a card's own. */
    private final double lean;

    /**
     * Weights for {@link AssignmentIdeas#FEATURES}, or null: how the Free Peoples player's assignments are told
     * apart (scripts/council_assign.py fits them to what a council's sittings made of each assignment it tried).
     */
    private final double[] assign;

    public double[] assign() {
        return assign;
    }

    private Notes(JSONObject file) {
        JSONObject assigning = file.getJSONObject("assign");
        double[] weights = null;
        if (assigning != null) {
            weights = new double[AssignmentIdeas.FEATURES.length];
            for (int i = 0; i < weights.length; i++)
                weights[i] = assigning.getDoubleValue(AssignmentIdeas.FEATURES[i]);
        }
        assign = weights;
        lean = file.getDoubleValue("lean");
        read(file.getJSONObject("act"), act);
        read(file.getJSONObject("choice"), choice);
        read(file.getJSONObject("cards"), cards);
    }

    private static void read(JSONObject from, Map<String, double[]> to) {
        if (from != null)
            for (String key : from.keySet()) {
                JSONArray v = from.getJSONArray(key);
                to.put(key, new double[]{v.getDoubleValue(0), v.getDoubleValue(1)});
            }
    }

    public static Notes load(Path file) {
        try {
            return new Notes(JSON.parseObject(Files.readString(file)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final Pattern CARD = Pattern.compile("^(\\d+_\\d+)");

    /** A blueprint id without what marks the printing (foil, tengwar, alternate image). */
    public static String card(String blueprintId) {
        if (blueprintId == null)
            return null;
        Matcher m = CARD.matcher(blueprintId);
        return m.find() ? m.group(1) : blueprintId;
    }

    /**
     * What a note on an action may know of the board, for {@code me}; "" where there is nothing to say. In a
     * skirmish: W if this player's side is winning as the strengths stand (a tie is the Shadow's), L if losing, O if
     * the fellowship's character is about to be overwhelmed (the Shadow has twice its strength), then R if that
     * character is the Ring-bearer.
     */
    public static String context(com.gempukku.lotro.game.state.LotroGame game, String me) {
        com.gempukku.lotro.game.state.GameState gs = game.getGameState();
        if (gs.getCurrentPhase() != Phase.SKIRMISH)
            return "";
        com.gempukku.lotro.game.state.Skirmish skirmish = gs.getSkirmish();
        if (skirmish == null || skirmish.getFellowshipCharacter() == null)
            return "";
        int fp = com.gempukku.lotro.logic.timing.RuleUtils.getFellowshipSkirmishStrength(game);
        int shadow = com.gempukku.lotro.logic.timing.RuleUtils.getShadowSkirmishStrength(game);
        boolean freePeoples = me.equals(gs.getCurrentPlayerId()), overwhelm = shadow > 0 && shadow >= 2 * fp;
        String how = overwhelm ? "O" : (fp > shadow) == freePeoples ? "W" : "L";
        com.gempukku.lotro.game.PhysicalCard character = skirmish.getFellowshipCharacter();
        return how + (character == gs.getRingBearer(character.getOwner()) ? "R" : "");
    }

    /** What an action does with its card, from its text as the game words it: "play", "use", "transfer"... */
    public static String verb(String actionText) {
        if (actionText == null)
            return "";
        String t = actionText.replaceAll("<[^>]*>", "").trim().toLowerCase(Locale.ROOT);
        int space = t.indexOf(' ');
        return space < 0 ? t : t.substring(0, space);
    }

    /** A question with its numbers written N, as the notes key it. */
    public static String question(String text) {
        return text == null ? "" : text.replaceAll("<[^>]*>", "").replaceAll("\\d+", "N");
    }

    private static String when(Phase phase, boolean mine) {
        return phase + "|" + (mine ? 1 : 0);
    }

    /**
     * What this action on this card has been worth against passing, or null if it has been seen fewer than
     * {@code least} times (the general note alone is not an answer about a card).
     */
    public Double action(String blueprintId, String actionText, Phase phase, boolean mine, int least) {
        return action(blueprintId, actionText, phase, mine, least, "");
    }

    /** The same on a board of {@link #context} {@code context}, where the card has been seen often enough on one. */
    public Double action(String blueprintId, String actionText, Phase phase, boolean mine, int least, String context) {
        String verb = verb(actionText), when = when(phase, mine);
        if (context != null && !context.isEmpty()) {
            double[] there = act.get(card(blueprintId) + "|" + verb + "|" + when + "|" + context);
            if (there != null && there[0] >= least) {
                double[] general = act.get("*|" + verb + "|" + when + "|" + context);
                return (there[0] * there[1] + lean * (general == null ? 0 : general[1])) / (there[0] + lean);
            }
        }
        double[] own = act.get(card(blueprintId) + "|" + verb + "|" + when);
        if (own == null || own[0] < least)
            return null;
        double[] general = act.get("*|" + verb + "|" + when);
        return (own[0] * own[1] + lean * (general == null ? 0 : general[1])) / (own[0] + lean);
    }

    /** What this answer to this question has been worth against the others offered, or null if seen too little. */
    public Double choice(String question, String answer, Phase phase, boolean mine, int least) {
        double[] own = choice.get(question(question) + "|" + answer + "|" + when(phase, mine));
        return own == null || own[0] < least ? null : own[0] * own[1] / (own[0] + lean);
    }

    /** What picking this card for this question has been worth against the others offered, or null if seen too little. */
    public Double picked(String question, String blueprintId, Phase phase, boolean mine, int least) {
        double[] own = cards.get(question(question) + "|" + card(blueprintId) + "|" + when(phase, mine));
        return own == null || own[0] < least ? null : own[0] * own[1] / (own[0] + lean);
    }

    public int size() {
        return act.size() + choice.size() + cards.size();
    }
}
