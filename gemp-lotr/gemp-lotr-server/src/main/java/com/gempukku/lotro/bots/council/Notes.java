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
 */
public final class Notes {
    private final Map<String, double[]> act = new HashMap<>(), choice = new HashMap<>(), cards = new HashMap<>();
    /** How many sightings the general note counts for beside a card's own. */
    private final double lean;

    private Notes(JSONObject file) {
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
        String verb = verb(actionText);
        double[] own = act.get(card(blueprintId) + "|" + verb + "|" + when(phase, mine));
        if (own == null || own[0] < least)
            return null;
        double[] general = act.get("*|" + verb + "|" + when(phase, mine));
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
