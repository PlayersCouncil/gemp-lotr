package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.game.state.LotroGame;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.modifiers.ModifiersQuerying;

import java.util.*;

/**
 * A handful of ways to answer "assign minions", for the council to try: there are far too many to try them all, so
 * these are the plans a player would think of first, and a few at random. Every one is made legal the way the
 * engine will check it ({@link AssignmentLegality}); which is best is not decided here.
 */
final class AssignmentIdeas {
    private AssignmentIdeas() {
    }

    static List<String> of(LotroGame game, String me, AwaitingDecision d, String own, int most, Random random) {
        Map<String, String[]> p = d.getDecisionParameters();
        String[] chars = p.get("freeCharacters"), minions = p.get("minions");
        LinkedHashSet<String> out = new LinkedHashSet<>();
        out.add(canonical(own));
        if (chars == null || minions == null || chars.length == 0 || minions.length == 0)
            return List.of(own);
        GameState gs = game.getGameState();
        ModifiersQuerying q = game.getModifiersQuerying();
        AssignmentLegality legality = new AssignmentLegality(game);
        Side side = AssignmentLegality.assigningSide(gs, me);
        Map<String, Integer> strength = new HashMap<>(), vitality = new HashMap<>();
        String ringBearer = null;
        for (String id : chars) {
            PhysicalCard c = gs.findCardById(Integer.parseInt(id));
            strength.put(id, q.getStrength(game, c));
            vitality.put(id, q.getVitality(game, c));
            if (c == gs.getRingBearer(c.getOwner()))
                ringBearer = id;
        }
        for (String id : minions)
            strength.put(id, q.getStrength(game, gs.findCardById(Integer.parseInt(id))));
        List<String> strongMinions = new ArrayList<>(List.of(minions));
        strongMinions.sort(Comparator.comparingInt((String id) -> -strength.get(id)));
        String rb = ringBearer;
        List<String> fighters = new ArrayList<>(List.of(chars)); // strongest first, the Ring-bearer last
        fighters.sort(Comparator.comparingInt((String id) -> id.equals(rb) ? 1 : 0).thenComparingInt(id -> -strength.get(id)));
        List<Map<String, List<String>>> plans = new ArrayList<>();
        if (side == Side.FREE_PEOPLE) {
            plans.add(new LinkedHashMap<>()); // assign nobody: the Shadow player places them all
            // the strongest against the strongest, down the line
            Map<String, List<String>> line = new LinkedHashMap<>();
            for (int i = 0; i < Math.min(fighters.size(), strongMinions.size()); i++)
                line.put(fighters.get(i), new ArrayList<>(List.of(strongMinions.get(i))));
            plans.add(line);
            // every minion to the weakest character who still beats it; one nobody beats, to whoever has most vitality
            Map<String, List<String>> win = new LinkedHashMap<>();
            Set<String> busy = new HashSet<>();
            for (String minion : strongMinions) {
                String pick = null;
                for (String c : fighters)
                    if (!busy.contains(c) && !c.equals(rb) && strength.get(c) > strength.get(minion)
                            && (pick == null || strength.get(c) < strength.get(pick)))
                        pick = c;
                if (pick == null)
                    for (String c : fighters)
                        if (!busy.contains(c) && !c.equals(rb) && (pick == null || vitality.get(c) > vitality.get(pick)))
                            pick = c;
                if (pick != null) {
                    busy.add(pick);
                    win.put(pick, new ArrayList<>(List.of(minion)));
                }
            }
            plans.add(win);
            // only fights that are won: the weakest minions to the strongest characters, the rest left alone
            Map<String, List<String>> safe = new LinkedHashMap<>();
            List<String> weakMinions = new ArrayList<>(strongMinions);
            Collections.reverse(weakMinions);
            Iterator<String> next = weakMinions.iterator();
            for (String c : fighters) {
                if (!next.hasNext() || c.equals(rb))
                    break;
                String minion = next.next();
                if (strength.get(c) > strength.get(minion))
                    safe.put(c, new ArrayList<>(List.of(minion)));
            }
            plans.add(safe);
        } else {
            // all on the Ring-bearer; all on whoever has least vitality left; each where it does most to win a fight
            if (rb != null)
                plans.add(pile(rb, strongMinions));
            String frail = Collections.min(List.of(chars), Comparator.comparingInt((String id) -> vitality.get(id))
                    .thenComparingInt(id -> strength.get(id)));
            plans.add(pile(frail, strongMinions));
            Map<String, List<String>> spread = new LinkedHashMap<>();
            Map<String, Integer> against = new HashMap<>();
            for (String minion : strongMinions) {
                String pick = Collections.min(List.of(chars), Comparator.comparingInt(
                        (String id) -> Math.abs(strength.get(id) - against.getOrDefault(id, 0) - strength.get(minion) + 1)));
                spread.computeIfAbsent(pick, k -> new ArrayList<>()).add(minion);
                against.merge(pick, strength.get(minion), Integer::sum);
            }
            plans.add(spread);
        }
        for (int i = 0; i < 3 + Math.max(0, most - 7); i++) { // and a few at random: three, and more where more are asked for
            List<String> cs = new ArrayList<>(List.of(chars)), ms = new ArrayList<>(List.of(minions));
            Collections.shuffle(cs, random);
            Collections.shuffle(ms, random);
            Map<String, List<String>> plan = new LinkedHashMap<>();
            for (int k = 0; k < ms.size(); k++) {
                String c = side == Side.FREE_PEOPLE ? (k < cs.size() ? cs.get(k) : null) : cs.get(random.nextInt(cs.size()));
                if (c != null)
                    plan.computeIfAbsent(c, x -> new ArrayList<>()).add(ms.get(k));
            }
            plans.add(plan);
        }
        for (Map<String, List<String>> plan : plans) {
            if (out.size() >= most)
                break;
            out.add(canonical(AssignmentLegality.format(legality.keepLegal(side, chars, minions, plan))));
        }
        List<String> list = new ArrayList<>(out);
        list.set(0, own); // the wrapped bot's answer as it gave it
        return list;
    }

    /**
     * Assignments one step away from {@code plan}: one minion moved to another character, taken off (for the Free
     * Peoples player, who may leave a minion for the Shadow player to place) or put on, or two minions changing
     * places. For looking around the best plan found so far. At most {@code most}, in no particular order.
     */
    static List<String> near(LotroGame game, String me, AwaitingDecision d, String plan, int most, Random random) {
        Map<String, String[]> p = d.getDecisionParameters();
        String[] chars = p.get("freeCharacters"), minions = p.get("minions");
        if (chars == null || minions == null || chars.length == 0 || minions.length == 0)
            return List.of();
        AssignmentLegality legality = new AssignmentLegality(game);
        Side side = AssignmentLegality.assigningSide(game.getGameState(), me);
        Map<String, List<String>> from;
        try {
            from = AssignmentLegality.parse(plan);
        } catch (RuntimeException e) {
            return List.of();
        }
        Map<String, String> where = new HashMap<>();
        from.forEach((c, ms) -> ms.forEach(m -> where.put(m, c)));
        List<Map<String, String>> steps = new ArrayList<>();
        for (String m : minions) {
            for (String c : chars)
                if (!c.equals(where.get(m))) { // moved, or put on
                    Map<String, String> next = new HashMap<>(where);
                    if (side == Side.FREE_PEOPLE)
                        next.values().removeIf(c::equals); // one minion a character: whoever was there is left free
                    next.put(m, c);
                    steps.add(next);
                }
            if (side == Side.FREE_PEOPLE && where.containsKey(m)) { // taken off
                Map<String, String> next = new HashMap<>(where);
                next.remove(m);
                steps.add(next);
            }
            for (String other : minions) // changing places
                if (m.compareTo(other) < 0 && where.containsKey(m) && where.containsKey(other)
                        && !where.get(m).equals(where.get(other))) {
                    Map<String, String> next = new HashMap<>(where);
                    next.put(m, where.get(other));
                    next.put(other, where.get(m));
                    steps.add(next);
                }
        }
        Collections.shuffle(steps, random);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String same = canonical(plan);
        for (Map<String, String> step : steps) {
            if (out.size() >= most)
                break;
            Map<String, List<String>> next = new LinkedHashMap<>();
            for (String m : minions)
                if (step.containsKey(m))
                    next.computeIfAbsent(step.get(m), k -> new ArrayList<>()).add(m);
            String answer = canonical(AssignmentLegality.format(legality.keepLegal(side, chars, minions, next)));
            if (!answer.equals(same))
                out.add(answer);
        }
        return new ArrayList<>(out);
    }

    private static Map<String, List<String>> pile(String on, List<String> minions) {
        Map<String, List<String>> plan = new LinkedHashMap<>();
        plan.put(on, new ArrayList<>(minions));
        return plan;
    }

    /** The same assignment always spelt the same way, so two ideas that agree are tried once. */
    private static String canonical(String answer) {
        try {
            TreeMap<String, List<String>> sorted = new TreeMap<>();
            for (Map.Entry<String, List<String>> e : AssignmentLegality.parse(answer).entrySet()) {
                List<String> ms = new ArrayList<>(e.getValue());
                Collections.sort(ms);
                if (!ms.isEmpty())
                    sorted.put(e.getKey(), ms);
            }
            return AssignmentLegality.format(sorted);
        } catch (NumberFormatException e) {
            return answer;
        }
    }
}
