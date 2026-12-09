package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.BotDecisionFallback;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.simulation.GameCopier;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

/**
 * A bot that finds out what a card does by doing it. Given a decision, it tries each answer on a copy of the game,
 * lets a quick bot play both sides to the end of the turn, and asks the council ({@link CouncilJudge}) how each copy
 * came out. It knows nothing about any card: the engine does, and the council only reads boards.
 * <p>
 * A copy is made as this player sees the game: the opponent's hand and deck are replaced with what this player
 * supposes them to be ({@link Belief}) and both decks are shuffled, so no copy knows what the opponent really holds
 * or what either player draws next. Every
 * answer is tried in the same handful of such worlds, so they are compared on the same luck.
 * <p>
 * The bot it wraps answers first. That answer is always one of those tried, and stands unless another comes out
 * better by a margin; it also answers alone before the game is set up (the bid, who goes first), where there is no
 * board to judge yet, and wherever a decision has too many answers to try.
 */
public final class CouncilBot implements BotPlayer, com.gempukku.lotro.bots.ReadsLiveGame {
    /**
     * How hard the council thinks. {@code worlds}: copies an answer is tried in. {@code answers}: answers tried at
     * most, the wrapped bot's first. {@code assignments}: ways of assigning minions tried at most (1: the wrapped
     * bot's alone). {@code margin}: how much better, in chance of winning, another answer must look to be taken over
     * the wrapped bot's. {@code perGame}: decisions thought over in one game, at most. {@code millis}: how long one
     * decision may be thought over, after which the council goes by the worlds it has finished (0: as long as it
     * takes, which is what a measurement wants: the clock makes a seeded game play differently from run to run).
     * {@code opening}: turns played in a copy before judging it, for a decision made before the first turn (with
     * none, a starting fellowship is judged on the table as the first turn begins, before a card is played).
     * {@code late}: turns more for a decision in the regroup phase that does not end the turn, where the turn is
     * nearly over and what is being chosen (what to keep in hand) shows only in the turn after. {@code confirm}: worlds more in which an
     * answer that looks better than the wrapped bot's is tried against it before it is taken (0: taken at once).
     * {@code refine}: ways of assigning minions one step from the best found that are then tried too (0: none).
     */
    public record Options(int worlds, int answers, int assignments, double margin, int perGame, int millis,
                          int opening, int late, int confirm, int refine) {
        /** The defaults, each of which a system property council.&lt;name&gt; changes for the whole run. */
        public static final Options DEFAULT = new Options(Integer.getInteger("council.worlds", 3),
                Integer.getInteger("council.answers", 5), Integer.getInteger("council.assignments", 7),
                Double.parseDouble(System.getProperty("council.margin", "0.02")), Integer.getInteger("council.perGame", 400),
                Integer.getInteger("council.millis", 0), Integer.getInteger("council.opening", 0),
                Integer.getInteger("council.late", 0), Integer.getInteger("council.confirm", 0),
                Integer.getInteger("council.refine", 0));

        /** These options with those in {@code text} ("worlds=5&answers=8") changed; names it does not know are left to the caller. */
        public Options with(java.util.Map<String, String> text) {
            return new Options(Integer.parseInt(text.getOrDefault("worlds", "" + worlds)),
                    Integer.parseInt(text.getOrDefault("answers", "" + answers)),
                    Integer.parseInt(text.getOrDefault("assignments", "" + assignments)),
                    Double.parseDouble(text.getOrDefault("margin", "" + margin)),
                    Integer.parseInt(text.getOrDefault("perGame", "" + perGame)),
                    Integer.parseInt(text.getOrDefault("millis", "" + millis)),
                    Integer.parseInt(text.getOrDefault("opening", "" + opening)),
                    Integer.parseInt(text.getOrDefault("late", "" + late)),
                    Integer.parseInt(text.getOrDefault("confirm", "" + confirm)),
                    Integer.parseInt(text.getOrDefault("refine", "" + refine)));
        }
    }

    private static final int MAX_STEPS = 1200;

    public static final AtomicLong considered = new AtomicLong(), changed = new AtomicLong(), playOuts = new AtomicLong(),
            failed = new AtomicLong(), nanos = new AtomicLong();
    /** The longest any decision has been thought over, in nanoseconds. */
    public static final AtomicLong longest = new AtomicLong();

    /**
     * When set, every sitting is written out for a person to read and handed to it: where the game stood, whom the
     * driver was listening to, and what each advocate made of each answer (BotVsBot's -Dcouncil.transcript).
     */
    public static volatile java.util.function.Consumer<String> transcript;

    private final BotPlayer inner;
    private final CouncilJudge judge;
    private final GameCopier copier;
    private final Function<String, BotPlayer> policy;
    private final Belief belief;
    private final Options options;
    private int used;
    private volatile java.util.concurrent.locks.Lock liveGame;

    @Override
    public void readLiveGameUnder(java.util.concurrent.locks.Lock lock) {
        liveGame = lock;
    }

    /**
     * @param inner  the bot that answers first, and alone where the council does not sit
     * @param policy makes the quick bot that plays a copy out, for a player's name
     * @param belief what this bot supposes of the opponent's hidden cards in each copy
     */
    public CouncilBot(BotPlayer inner, CouncilJudge judge, GameCopier copier, Function<String, BotPlayer> policy,
                      Belief belief, Options options) {
        this.belief = belief;
        this.options = options;
        this.inner = inner;
        this.judge = judge;
        this.copier = copier;
        this.policy = policy;
    }

    @Override
    public String getName() {
        return inner.getName();
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d) {
        return chooseAction(gs, d, com.gempukku.lotro.bots.AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, com.gempukku.lotro.bots.AssignmentLegality legality) {
        String own = inner.chooseAction(gs, d, legality);
        if (own == null || !gs.isInit() || gs.getCurrentPhase() == null || used >= options.perGame()
                || !(gs.getGame() instanceof DefaultLotroGame) || GameCopier.isCopy(gs.getGame()))
            return own;
        boolean assigning = d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS;
        List<String> answers = assigning
                ? (options.assignments() > 1 ? AssignmentIdeas.of(gs.getGame(), getName(), d, own, options.assignments(), BotRandom.current()) : List.of(own))
                : answers(d, own, options.answers());
        if (answers.size() < 2)
            return own;
        used++;
        considered.incrementAndGet();
        long t0 = System.nanoTime();
        try {
            long deadline = options.millis() > 0 ? t0 + options.millis() * 1_000_000L : Long.MAX_VALUE;
            // the one reading of the played game: every world is a copy of this copy
            DefaultLotroGame base = snapshot((DefaultLotroGame) gs.getGame());
            if (base == null)
                return own;
            SplittableRandom luck = new SplittableRandom(BotRandom.current().nextLong());
            // how much further than the turn the answer leaves the game in a copy is played (see playOut)
            int[] horizon = {gs.getTurnNumber(), gs.getTurnNumber() == 0 ? options.opening() : 0,
                    gs.getCurrentPhase() == com.gempukku.lotro.common.Phase.REGROUP ? options.late() : 0};
            double[] sum = new double[answers.size()], fp = new double[answers.size()], shadow = new double[answers.size()];
            int[] n = new int[answers.size()], judged = new int[answers.size()];
            int[] all = new int[answers.size()];
            for (int i = 0; i < all.length; i++)
                all[i] = i;
            long[] worlds = luck.longs(options.worlds()).toArray();
            tryOut(base, answers, all, worlds, horizon, deadline, sum, n, fp, shadow, judged);
            int ownAt = answers.indexOf(own), bestAt = best(sum, n);
            if (assigning && options.refine() > 0 && bestAt >= 0) {
                // a second look, around the best way of assigning found: the ways one step from it, in the same worlds
                List<String> near = AssignmentIdeas.near(gs.getGame(), getName(), d, answers.get(bestAt), options.refine(),
                        BotRandom.current());
                near.removeAll(answers);
                if (!near.isEmpty()) {
                    int[] added = new int[near.size()];
                    for (int i = 0; i < added.length; i++)
                        added[i] = answers.size() + i;
                    answers = new ArrayList<>(answers);
                    answers.addAll(near);
                    sum = Arrays.copyOf(sum, answers.size());
                    fp = Arrays.copyOf(fp, answers.size());
                    shadow = Arrays.copyOf(shadow, answers.size());
                    n = Arrays.copyOf(n, answers.size());
                    judged = Arrays.copyOf(judged, answers.size());
                    tryOut(base, answers, added, worlds, horizon, deadline, sum, n, fp, shadow, judged);
                    bestAt = best(sum, n);
                }
            }
            String taken = own;
            if (bestAt >= 0 && bestAt != ownAt) {
                if (n[ownAt] == 0)
                    taken = answers.get(bestAt); // the wrapped bot's answer could not be played out, and this one could
                else if (sum[bestAt] / n[bestAt] >= sum[ownAt] / n[ownAt] + options.margin()) {
                    // an answer that looks better is heard again, against the wrapped bot's alone and on new luck,
                    // before it is taken: three worlds are few, and a lead of a few points among five answers
                    // is as often luck as not
                    if (options.confirm() > 0)
                        tryOut(base, answers, new int[]{ownAt, bestAt}, luck.longs(options.confirm()).toArray(), horizon,
                                deadline, sum, n, fp, shadow, judged);
                    if (sum[bestAt] / n[bestAt] >= sum[ownAt] / n[ownAt] + options.margin()) {
                        taken = answers.get(bestAt);
                        changed.incrementAndGet();
                    }
                }
            }
            java.util.function.Consumer<String> reader = transcript;
            if (reader != null) {
                double[] value = new double[n.length];
                for (int i = 0; i < n.length; i++) {
                    value[i] = n[i] == 0 ? Double.NaN : sum[i] / n[i];
                    fp[i] = judged[i] == 0 ? Double.NaN : fp[i] / judged[i];
                    shadow[i] = judged[i] == 0 ? Double.NaN : shadow[i] / judged[i];
                }
                reader.accept(CouncilTranscript.of(judge, gs, getName(), d, answers, fp, shadow, value, own, taken));
            }
            return taken;
        } finally {
            long took = System.nanoTime() - t0;
            nanos.addAndGet(took);
            longest.accumulateAndGet(took, Math::max);
        }
    }

    /** The answers worth trying: the wrapped bot's, then the decision's own, up to {@code most}. */
    static List<String> answers(AwaitingDecision d, String own, int most) {
        Map<String, String[]> p = d.getDecisionParameters();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        out.add(own);
        switch (d.getDecisionType()) {
            case CARD_ACTION_CHOICE -> {
                out.add(""); // pass
                String[] ids = p.getOrDefault("actionId", new String[0]);
                String[] idle = p.get("noEffect");
                // an action the game itself flags as changing nothing waits behind the ones that do something
                for (int pass = 0; pass < 2; pass++)
                    for (int i = 0; i < ids.length; i++)
                        if ((idle != null && i < idle.length && !"false".equals(idle[i])) == (pass == 1))
                            out.add(ids[i]);
            }
            case ACTION_CHOICE -> {
                String[] ids = p.getOrDefault("actionId", new String[0]);
                for (int i = 0; i < ids.length; i++)
                    out.add(String.valueOf(i));
            }
            case MULTIPLE_CHOICE -> {
                String[] results = p.getOrDefault("results", new String[0]);
                for (int i = 0; i < results.length; i++)
                    out.add(String.valueOf(i));
            }
            case CARD_SELECTION, ARBITRARY_CARDS -> {
                int min = number(p.get("min"), 0), max = number(p.get("max"), 0);
                if (max != 1)
                    return List.of(own); // several cards at once: too many ways to try, for now
                String[] ids = p.getOrDefault("cardId", new String[0]);
                String[] selectable = p.get("selectable");
                if (min == 0)
                    out.add("");
                for (int i = 0; i < ids.length; i++)
                    if (selectable == null || i >= selectable.length || "true".equals(selectable[i]))
                        out.add(ids[i]);
            }
            case INTEGER -> {
                int min = number(p.get("min"), 0), max = number(p.get("max"), min);
                out.add(String.valueOf(min));
                if (max > min && max - min <= 20)
                    out.add(String.valueOf(max));
            }
            default -> {
                // assignments have their own list (AssignmentIdeas)
            }
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > most ? list.subList(0, most) : list;
    }

    private static int number(String[] value, int otherwise) {
        try {
            return value == null || value.length == 0 ? otherwise : Integer.parseInt(value[0]);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /**
     * Tries the answers at {@code which} in each of {@code worlds}, a world at a time, so that when time runs out
     * every one of them has been tried on the same luck; adds what came of it to the tallies.
     */
    private void tryOut(DefaultLotroGame base, List<String> answers, int[] which, long[] worlds, int[] horizon, long deadline,
                        double[] sum, int[] n, double[] fp, double[] shadow, int[] judged) {
        for (long world : worlds) {
            double[][] v = new double[which.length][];
            for (int k = 0; k < which.length; k++) {
                if (System.nanoTime() > deadline)
                    return;
                v[k] = playOut(base, answers.get(which[k]), world, horizon);
            }
            for (int k = 0; k < which.length; k++)
                if (v[k] != null) {
                    int i = which[k];
                    sum[i] += v[k][0];
                    n[i]++;
                    if (v[k].length > 1) {
                        fp[i] += v[k][1];
                        shadow[i] += v[k][2];
                        judged[i]++;
                    }
                }
        }
    }

    /** The answer with the best average so far, or -1 if none has been played out. */
    private static int best(double[] sum, int[] n) {
        int bestAt = -1;
        for (int i = 0; i < n.length; i++)
            if (n[i] > 0 && (bestAt < 0 || sum[i] / n[i] > sum[bestAt] / n[bestAt]))
                bestAt = i;
        return bestAt;
    }

    private double[] judged(DefaultLotroGame copy, String me) {
        CouncilJudge.Opinion o = judge.opinion(CouncilJudge.read(copy, me));
        return new double[]{o.value(), o.freePeoples(), o.shadow()};
    }

    /** A copy of the played game, read under the table's lock if there is one. Null if it cannot be copied. */
    private DefaultLotroGame snapshot(DefaultLotroGame live) {
        java.util.concurrent.locks.Lock lock = liveGame;
        if (lock != null)
            lock.lock();
        try {
            return copier.copy(live);
        } catch (RuntimeException e) {
            if (failed.getAndIncrement() < 3)
                e.printStackTrace(System.out);
            return null;
        } finally {
            if (lock != null)
                lock.unlock();
        }
    }

    /**
     * {@code answer} tried in one world: the chance of winning the council gives the board a turn on ({@code horizon}:
     * the turn the decision is made in, {@link Options#opening} if that is before the first, {@link Options#late} if it
     * is in the regroup phase) (followed by the two advocates' scores of it), or 1 or 0 alone if the game ends first. Null if the copy
     * could not be played.
     */
    private double[] playOut(DefaultLotroGame base, String answer, long world, int[] horizon) {
        String me = getName();
        Random previous = BotRandom.use(new Random(world ^ 0x5DEECE66DL));
        try {
            DefaultLotroGame copy = copier.copy(base);
            GameState gs = copy.getGameState();
            gs.setDeckShuffler(null);
            gs.setRandomSeed(world);
            for (String p : gs.getPlayerOrder().getAllPlayers()) {
                if (!p.equals(me))
                    belief.deal(copy, me, p, new Random(world + 1));
                gs.shuffleDeck(p);
            }
            var feedback = GameCopier.feedback(copy);
            AwaitingDecision pending = feedback.getAwaitingDecision(me);
            if (pending == null)
                return null;
            feedback.participantDecided(me);
            BotDecisionFallback.decide(copy, me, pending, answer);
            copy.carryOutPendingActionsUntilDecisionNeeded();
            Map<String, BotPlayer> bots = new HashMap<>();
            for (String p : gs.getPlayerOrder().getAllPlayers())
                bots.put(p, policy.apply(p));
            // To the start of the turn after the one the answer leaves the game in: an answer that ends the turn (the
            // last card discarded in reconciling) is judged a whole turn on, any other when this turn is over.
            int turn = gs.getTurnNumber();
            int until = turn + 1;
            if (horizon[1] > 0)
                until = Math.max(until, 1 + horizon[1]); // before the first turn: that many turns are played
            if (turn == horizon[0])
                until += horizon[2]; // in the regroup phase, where the answer did not end the turn
            playOuts.incrementAndGet();
            for (int step = 0; step < MAX_STEPS; step++) {
                if (copy.isFinished())
                    return new double[]{me.equals(copy.getWinnerPlayerId()) ? 1.0 : 0.0};
                if (gs.getTurnNumber() >= until)
                    return judged(copy, me);
                String who = null;
                AwaitingDecision next = null;
                for (String p : gs.getPlayerOrder().getAllPlayers())
                    if ((next = feedback.getAwaitingDecision(p)) != null) {
                        who = p;
                        break;
                    }
                if (next == null)
                    return null;
                String a = bots.get(who).chooseAction(gs, next);
                feedback.participantDecided(who);
                BotDecisionFallback.decide(copy, who, next, a);
                copy.carryOutPendingActionsUntilDecisionNeeded();
            }
            return judged(copy, me);
        } catch (Exception e) {
            if (failed.getAndIncrement() < 3)
                e.printStackTrace(System.out);
            return null;
        } finally {
            BotRandom.use(previous);
        }
    }
}
