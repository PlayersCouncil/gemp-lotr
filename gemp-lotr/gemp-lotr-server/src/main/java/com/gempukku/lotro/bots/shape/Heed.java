package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;

/**
 * A bot that heeds what the game says of an action before offering it: one the game has tagged as doing nothing is
 * not taken, whatever the bot it wraps would do.
 * <p>
 * The game marks each action of a card-action decision in "noEffect": "false", or why it would do nothing ("effect":
 * its effect changes nothing as the board stands; "limit": at its limit; "skirmish": nobody in this skirmish for it to
 * act on), and in "loopBanned" an ability barred for the phase after a loop. The cost of such an action is still paid.
 * The shipped bot's models are not shown either mark. Ketura, 2026-12-09: The One Ring, Answer to All Riddles is the
 * known pothole: its first use in a skirmish puts the Ring on for a burden, and every use after is a burden for
 * nothing, which the tag says.
 * <p>
 * As of 2026-12-09 the game does not in fact mark that second use: the effect that puts the Ring on can say it will
 * do nothing while the Ring is worn, but says so only to the rule that withholds offers which pay nothing
 * (TaughtForecast, Q-0224), not to this flag, and Answer to All Riddles pays a burden. {@code ring=worn} has this
 * bot read it off the game itself (a use of the Ring while the Ring is worn, marked "worn"), which is what heeding
 * the flag would do if the game set it.
 * <p>
 * {@code heed[kind]}: every marked action struck from what the wrapped bot is shown. {@code heed[kind]?words=effect}:
 * only those marked with one of the words named. {@code heed[kind]?watch=1}: nothing struck, only counted. BotVsBot
 * prints {@link #report()}: by mark, the prompts that offered such an action and the times the wrapped bot wanted one,
 * and the cards most wanted (-Dheed.report=N for more of them; -Dheed.ring=true adds, for every use of the Ring
 * offered, whether the Ring was worn and how the game marked it).
 */
public final class Heed implements BotPlayer, ReadsLiveGame {
    /** mark -> prompts offering one, times the wrapped bot's own answer was one; and the same by card. */
    private static final Map<String, long[]> MARKS = new ConcurrentHashMap<>(), CARDS = new ConcurrentHashMap<>();

    private static final boolean RING_DETAIL = Boolean.getBoolean("heed.ring");

    private final BotPlayer inner;
    private final Set<String> words;
    private final boolean watch, ringWorn;

    public Heed(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        words = options.containsKey("words") ? Set.of(options.get("words").split(",")) : null;
        watch = "1".equals(options.get("watch"));
        ringWorn = "worn".equals(options.get("ring"));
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
        if (d.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE)
            return own;
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), idle = p.get("noEffect"), banned = p.get("loopBanned"),
                cards = p.getOrDefault("cardId", new String[0]);
        if (idle == null && banned == null)
            return own;
        boolean[] keep = new boolean[ids.length];
        boolean any = false, wanted = false;
        java.util.Set<String> offered = new java.util.HashSet<>();
        for (int i = 0; i < ids.length; i++) {
            String mark = banned != null && i < banned.length && "true".equals(banned[i]) ? "loop"
                    : idle != null && i < idle.length && !"false".equals(idle[i]) ? idle[i] : null;
            if (mark == null && ringWorn && gs.isWearingRing()) {
                // what the game could say and today does not: a use of the Ring while it is worn puts nothing on
                try {
                    PhysicalCard ring = i < cards.length ? gs.findCardById(Integer.parseInt(cards[i])) : null;
                    if (ring != null && ring.getBlueprint().getCardType() == com.gempukku.lotro.common.CardType.THE_ONE_RING)
                        mark = "worn";
                } catch (RuntimeException ignored) {
                }
            }
            keep[i] = mark == null || words != null && !words.contains(mark);
            if (RING_DETAIL) {
                // how the game marks a use of the Ring, by whether it is already worn
                try {
                    PhysicalCard ring = i < cards.length ? gs.findCardById(Integer.parseInt(cards[i])) : null;
                    if (ring != null && ring.getBlueprint().getCardType() == com.gempukku.lotro.common.CardType.THE_ONE_RING) {
                        long[] c = CARDS.computeIfAbsent("ring\t" + gs.getCurrentPhase() + " " + ring.getBlueprintId() + (gs.isWearingRing() ? " worn" : " not worn")
                                + " marked " + (mark == null ? "false" : mark), k -> new long[2]);
                        synchronized (c) {
                            c[0]++;
                            if (ids[i].equals(own)) c[1]++;
                        }
                    }
                } catch (RuntimeException ignored) {
                }
            }
            if (mark == null)
                continue;
            String title = mark;
            try {
                PhysicalCard card = i < cards.length ? gs.findCardById(Integer.parseInt(cards[i])) : null;
                if (card != null)
                    title = mark + "\t" + gs.getCurrentPhase() + " " + card.getBlueprint().getTitle() + " (" + card.getBlueprintId() + ")";
            } catch (RuntimeException ignored) {
            }
            boolean took = ids[i].equals(own);
            if (offered.add(mark))
                MARKS.computeIfAbsent(mark, k -> new long[2])[0]++;
            if (offered.add(title))
                CARDS.computeIfAbsent(title, k -> new long[2])[0]++;
            if (took) {
                synchronized (MARKS) {
                    MARKS.get(mark)[1]++;
                    CARDS.get(title)[1]++;
                }
            }
            if (!keep[i]) {
                any = true;
                wanted |= took;
            }
        }
        if (watch || !any || !wanted)
            return own; // the wrapped bot's answer stands unless it was one of the struck actions
        return Offers.without(inner, gs, d, keep, legality);
    }

    public static String report() {
        if (MARKS.isEmpty())
            return null;
        StringBuilder out = new StringBuilder("heed: actions the game marked, by mark: prompts offering one, times the wrapped bot wanted one\n");
        for (Map.Entry<String, long[]> e : new TreeMap<>(MARKS).entrySet())
            out.append(String.format("  %-10s %8d %8d%n", e.getKey(), e.getValue()[0], e.getValue()[1]));
        out.append("heed: the marked actions most wanted\n");
        CARDS.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1])).limit(Integer.getInteger("heed.report", 25))
                .forEach(e -> out.append(String.format("  %-72s %8d %8d%n", e.getKey().replace('\t', ' '), e.getValue()[0], e.getValue()[1])));
        return out.toString();
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
