package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Set;
import java.util.TreeSet;

/**
 * The regroup question "Do you want to make another move?", and the standing wisdom about it as Ketura put it:
 * from site 1 a fellowship always moves twice (to 3) unless something like the Balrog is waiting at 2; it doubles
 * again from 3 (to 5) or from 4 (to 6); the late game turns on doubling from 6 (to 8), which leaves only site 9
 * to survive; and a fellowship stopped at 7 has 8 and 9 to risk in one go.
 */
public final class MoveAgain {
    private MoveAgain() {
    }

    /** The sites a turn starts at from which that wisdom has the fellowship move twice. */
    public static final Set<Integer> BY_RULE = Set.of(1, 3, 4, 6, 7);

    public static boolean isAsked(AwaitingDecision d) {
        return d.getDecisionType() == AwaitingDecisionType.MULTIPLE_CHOICE && d.getText() != null
                && d.getText().toLowerCase().contains("another move");
    }

    /** The answer that moves ({@code true}) or stays; null if the question does not offer it. */
    public static String answer(AwaitingDecision d, boolean move) {
        String[] results = d.getDecisionParameters().get("results");
        for (int i = 0; results != null && i < results.length; i++)
            if ((move ? "Yes" : "No").equalsIgnoreCase(results[i]))
                return String.valueOf(i);
        return null;
    }

    /** The site the fellowship began this turn at. */
    public static int startedAt(GameState gs) {
        return gs.getCurrentSiteNumber() - gs.getMoveCount();
    }

    /**
     * What a second move may cost from {@code site} (the site the turn began at), as {@code text} has it: one
     * number for every site, or "1:0.3/3:0.15/*:0" by site, "*" standing for any site not named. Below 0: no price
     * is set (no check). {@code other}: only what "*" says, for a site a rule does not move from.
     */
    public static double price(String text, int site, boolean other) {
        if (text == null || text.isBlank())
            return -1;
        if (!text.contains(":"))
            return other ? -1 : Double.parseDouble(text.trim());
        double any = -1, named = Double.NaN;
        for (String part : text.split("[/;,]")) {
            String[] kv = part.trim().split(":");
            if (kv.length != 2)
                continue;
            if (kv[0].trim().equals("*"))
                any = Double.parseDouble(kv[1].trim());
            else if (Integer.parseInt(kv[0].trim()) == site)
                named = Double.parseDouble(kv[1].trim());
        }
        return other ? any : Double.isNaN(named) ? any : named;
    }

    /** "1,3,4,6" as a set of sites; {@link #BY_RULE} for null or "rule". */
    public static Set<Integer> sites(String text) {
        if (text == null || text.isBlank() || text.equals("rule"))
            return BY_RULE;
        Set<Integer> sites = new TreeSet<>();
        for (String s : text.split("[,.]"))
            if (!s.isBlank())
                sites.add(Integer.parseInt(s.trim()));
        return sites;
    }
}
