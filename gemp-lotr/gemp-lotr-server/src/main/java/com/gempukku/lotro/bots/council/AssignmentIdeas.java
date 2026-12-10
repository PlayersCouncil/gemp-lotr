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
        return of(game, me, d, own, most, random, false);
    }

    /**
     * {@code sound}: the Free Peoples player's plans leave no minion for the Shadow player to place while a
     * character could still take one ({@link #sound}), and "assign nobody" and "only the fights that are won" are
     * not among them.
     */
    static List<String> of(LotroGame game, String me, AwaitingDecision d, String own, int most, Random random, boolean sound) {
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
            if (!sound)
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
            if (!sound)
                plans.add(safe);
            // one who can take several (defender, most of it first) takes the strongest it may, to die in the others' place
            String shield = null;
            int room = 1;
            for (String c : fighters) {
                int takes = 1 + q.getKeywordCount(game, gs.findCardById(Integer.parseInt(c)), com.gempukku.lotro.common.Keyword.DEFENDER);
                if (!c.equals(rb) && takes > room) {
                    shield = c;
                    room = takes;
                }
            }
            if (shield != null)
                plans.add(pile(shield, strongMinions.subList(0, Math.min(room, strongMinions.size()))));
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
            Map<String, List<String>> legal = legality.keepLegal(side, chars, minions, plan);
            if (sound && side == Side.FREE_PEOPLE)
                legal = complete(legality, chars, minions, legal, fighters, strongMinions, rb);
            out.add(canonical(AssignmentLegality.format(legal)));
        }
        List<String> list = new ArrayList<>(out);
        list.set(0, own); // the wrapped bot's answer as it gave it
        return list;
    }

    /**
     * {@code answer} made sound, as Ketura has it. For the Free Peoples player: no minion is left for the Shadow
     * player to place while a character could still take one (it is very seldom right to let the opponent choose
     * who fights what), the Ring-bearer taking one only when everyone else has, and then the weakest. For the
     * Shadow player placing what was left: all of it on the Ring-bearer, which is seldom wrong. The answer comes
     * back as it was if it cannot be read or nothing can be done.
     */
    static String sound(LotroGame game, String me, AwaitingDecision d, String answer) {
        Map<String, String[]> p = d.getDecisionParameters();
        String[] chars = p.get("freeCharacters"), minions = p.get("minions");
        if (chars == null || minions == null || chars.length == 0 || minions.length == 0)
            return answer;
        try {
            GameState gs = game.getGameState();
            ModifiersQuerying q = game.getModifiersQuerying();
            AssignmentLegality legality = new AssignmentLegality(game);
            Side side = AssignmentLegality.assigningSide(gs, me);
            Map<String, Integer> strength = new HashMap<>();
            String ringBearer = null;
            for (String id : chars) {
                PhysicalCard c = gs.findCardById(Integer.parseInt(id));
                strength.put(id, q.getStrength(game, c));
                if (c == gs.getRingBearer(c.getOwner()))
                    ringBearer = id;
            }
            for (String id : minions)
                strength.put(id, q.getStrength(game, gs.findCardById(Integer.parseInt(id))));
            List<String> strongMinions = new ArrayList<>(List.of(minions));
            strongMinions.sort(Comparator.comparingInt((String id) -> -strength.get(id)));
            String rb = ringBearer;
            if (side != Side.FREE_PEOPLE) {
                if (rb == null)
                    return answer;
                Map<String, List<String>> all = legality.keepLegal(side, chars, minions, pile(rb, strongMinions));
                return all.isEmpty() ? answer : AssignmentLegality.format(all);
            }
            List<String> fighters = new ArrayList<>(List.of(chars));
            fighters.sort(Comparator.comparingInt((String id) -> id.equals(rb) ? 1 : 0).thenComparingInt(id -> -strength.get(id)));
            Map<String, List<String>> given = legality.keepLegal(side, chars, minions, AssignmentLegality.parse(answer == null ? "" : answer));
            return AssignmentLegality.format(complete(legality, chars, minions, given, fighters, strongMinions, rb));
        } catch (RuntimeException e) {
            return answer;
        }
    }

    /**
     * {@code plan} with every minion it leaves given to someone, as far as the rules allow: the strongest first, to
     * the strongest character who has none (the Ring-bearer apart); then to whoever may take another (a defender);
     * and last the weakest still left to the Ring-bearer, if nothing is on him.
     */
    private static Map<String, List<String>> complete(AssignmentLegality legality, String[] chars, String[] minions,
                                                      Map<String, List<String>> plan, List<String> fighters,
                                                      List<String> strongMinions, String rb) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        plan.forEach((c, ms) -> out.put(c, new ArrayList<>(ms)));
        List<String> left = new ArrayList<>(strongMinions);
        out.values().forEach(left::removeAll);
        for (int pass = 0; pass < 2 && !left.isEmpty(); pass++)
            for (Iterator<String> it = left.iterator(); it.hasNext(); ) {
                String minion = it.next();
                for (String c : fighters) {
                    if (c.equals(rb) || (pass == 0 && out.containsKey(c)))
                        continue;
                    if (put(legality, chars, minions, out, c, minion)) {
                        it.remove();
                        break;
                    }
                }
            }
        if (rb != null && !out.containsKey(rb))
            for (int i = left.size() - 1; i >= 0; i--)
                if (put(legality, chars, minions, out, rb, left.get(i)))
                    break;
        return out;
    }

    private static boolean put(AssignmentLegality legality, String[] chars, String[] minions, Map<String, List<String>> plan,
                               String on, String minion) {
        List<String> there = plan.computeIfAbsent(on, k -> new ArrayList<>());
        there.add(minion);
        if (legality.isLegal(Side.FREE_PEOPLE, chars, minions, plan))
            return true;
        there.remove(there.size() - 1);
        if (there.isEmpty())
            plan.remove(on);
        return false;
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

    /**
     * The fights of an assignment as the strengths stand, one row each:
     * {character's strength, its vitality left, the minions' strength together, how many minions, 1 if it is the
     * Ring-bearer, 1 if an ally, the strongest minion's strength, the minions' damage bonuses together, the least
     * vitality among the minions, the character's damage bonus}; and last a row of the strengths of the minions the
     * assignment leaves for the Shadow player to place (an empty row if none). Null if it cannot be read.
     */
    static List<int[]> fights(LotroGame game, AwaitingDecision d, String answer) {
        try {
            GameState gs = game.getGameState();
            ModifiersQuerying q = game.getModifiersQuerying();
            String[] minions = d.getDecisionParameters().get("minions");
            Set<String> left = new LinkedHashSet<>(minions == null ? List.of() : List.of(minions));
            List<int[]> rows = new ArrayList<>();
            for (Map.Entry<String, List<String>> e : AssignmentLegality.parse(answer == null ? "" : answer).entrySet()) {
                if (e.getValue().isEmpty())
                    continue;
                PhysicalCard c = gs.findCardById(Integer.parseInt(e.getKey()));
                int against = 0, top = 0, damage = 0, frail = Integer.MAX_VALUE;
                for (String id : e.getValue()) {
                    PhysicalCard m = gs.findCardById(Integer.parseInt(id));
                    int s = q.getStrength(game, m);
                    against += s;
                    top = Math.max(top, s);
                    damage += q.getKeywordCount(game, m, com.gempukku.lotro.common.Keyword.DAMAGE);
                    frail = Math.min(frail, q.getVitality(game, m));
                    left.remove(id);
                }
                rows.add(new int[]{q.getStrength(game, c), q.getVitality(game, c), against, e.getValue().size(),
                        c == gs.getRingBearer(c.getOwner()) ? 1 : 0,
                        c.getBlueprint().getCardType() == com.gempukku.lotro.common.CardType.ALLY ? 1 : 0, top, damage, frail,
                        q.getKeywordCount(game, c, com.gempukku.lotro.common.Keyword.DAMAGE)});
            }
            int[] unassigned = new int[left.size()];
            int i = 0;
            for (String id : left)
                unassigned[i++] = q.getStrength(game, gs.findCardById(Integer.parseInt(id)));
            rows.add(unassigned);
            return rows;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** What {@link #features} counts, in its order; scripts/council_assign.py works the same out from {@link #fights}. */
    static final String[] FEATURES = {"wins", "losses", "overwhelmed", "rbFights", "rbLosses", "rbOverwhelmed", "deaths",
            "rbDeath", "winMargin", "lossDeficit", "closeLosses", "closeWins", "absorbed", "unassigned", "kills",
            "woundsTaken", "allyFights", "unassignedStrength"};

    /**
     * An assignment in numbers, for the Free Peoples player, from its {@link #fights}: a fight is won if the
     * character is stronger (a tie is the Shadow's), and the character overwhelmed at twice its strength. Nothing
     * here knows what will be played in the skirmishes: that is in the weights a council's sittings give these.
     */
    static double[] features(List<int[]> fights) {
        double[] f = new double[FEATURES.length];
        for (int[] x : fights.subList(0, fights.size() - 1)) {
            int s = x[0], v = x[1], m = x[2], k = x[3], damage = x[7];
            boolean rb = x[4] == 1, won = s > m, overwhelmed = !won && m >= 2 * s, dies = overwhelmed || (!won && v <= 1 + damage);
            if (won) {
                f[0]++;
                f[8] += Math.min(s - m, 6);
                if (s - m <= 2)
                    f[11]++;
                if (k == 1 && x[8] <= 1 + x[9])
                    f[14]++;
            } else {
                f[overwhelmed ? 2 : 1]++;
                f[9] += Math.min(m - s, 8);
                if (m - s <= 2)
                    f[10]++;
                f[12] += k - 1;
                if (!overwhelmed)
                    f[15] += Math.min(v, 1 + damage);
            }
            if (rb) {
                f[3]++;
                if (!won)
                    f[4]++;
                if (overwhelmed)
                    f[5]++;
                if (dies)
                    f[7]++;
            } else if (dies)
                f[6]++;
            f[16] += x[5];
        }
        int[] unassigned = fights.get(fights.size() - 1);
        f[13] = unassigned.length;
        for (int s : unassigned)
            f[17] += s;
        return f;
    }

    /**
     * The Free Peoples player's assignment that {@code weights} (one for each of {@link #FEATURES}) like best among
     * {@code own} and the sound ideas of {@link #of}; {@code own} where it is not the Free Peoples player assigning,
     * nothing can be read, or nothing scores higher.
     */
    static String byWeights(LotroGame game, String me, AwaitingDecision d, String own, double[] weights) {
        try {
            GameState gs = game.getGameState();
            if (weights == null || weights.length != FEATURES.length || AssignmentLegality.assigningSide(gs, me) != Side.FREE_PEOPLE)
                return own;
            // the same few "at random" for the same board, so that the answer is the board's and not the dice's
            List<String> ideas = of(game, me, d, own, 10, new Random(31L * gs.getTurnNumber() + own.hashCode()), true);
            String best = own;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (String idea : ideas) {
                List<int[]> fights = fights(game, d, idea);
                if (fights == null)
                    continue;
                double[] f = features(fights);
                double score = 0;
                for (int i = 0; i < f.length; i++)
                    score += weights[i] * f[i];
                if (score > bestScore + 1e-9) {
                    bestScore = score;
                    best = idea;
                }
            }
            return best;
        } catch (RuntimeException e) {
            return own;
        }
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
