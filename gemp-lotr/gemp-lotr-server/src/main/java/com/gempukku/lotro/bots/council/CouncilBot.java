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
 * better by a margin; it also answers alone before the game is under way (the bid, the starting fellowship,
 * mulligans), where there is no board to judge yet, and wherever a decision has too many answers to try.
 */
public final class CouncilBot implements BotPlayer, com.gempukku.lotro.bots.ReadsLiveGame {
    /**
     * How hard the council thinks. {@code worlds}: copies an answer is tried in. {@code answers}: answers tried at
     * most, the wrapped bot's first. {@code assignments}: ways of assigning minions tried at most (1: the wrapped
     * bot's alone). {@code margin}: how much better, in chance of winning, another answer must look to be taken over
     * the wrapped bot's. {@code perGame}: decisions thought over in one game, at most. {@code millis}: how long one
     * decision may be thought over, after which the council goes by the worlds it has finished (0: as long as it
     * takes, which is what a measurement wants: the clock makes a seeded game play differently from run to run).
     */
    public record Options(int worlds, int answers, int assignments, double margin, int perGame, int millis) {
        /** The defaults, each of which a system property council.&lt;name&gt; changes for the whole run. */
        public static final Options DEFAULT = new Options(Integer.getInteger("council.worlds", 3),
                Integer.getInteger("council.answers", 5), Integer.getInteger("council.assignments", 7),
                Double.parseDouble(System.getProperty("council.margin", "0.02")), Integer.getInteger("council.perGame", 400),
                Integer.getInteger("council.millis", 0));

        /** These options with those in {@code text} ("worlds=5&answers=8") changed; names it does not know are left to the caller. */
        public Options with(java.util.Map<String, String> text) {
            return new Options(Integer.parseInt(text.getOrDefault("worlds", "" + worlds)),
                    Integer.parseInt(text.getOrDefault("answers", "" + answers)),
                    Integer.parseInt(text.getOrDefault("assignments", "" + assignments)),
                    Double.parseDouble(text.getOrDefault("margin", "" + margin)),
                    Integer.parseInt(text.getOrDefault("perGame", "" + perGame)),
                    Integer.parseInt(text.getOrDefault("millis", "" + millis)));
        }
    }

    private static final int MAX_STEPS = 600;

    public static final AtomicLong considered = new AtomicLong(), changed = new AtomicLong(), playOuts = new AtomicLong(),
            failed = new AtomicLong(), nanos = new AtomicLong();
    /** The longest any decision has been thought over, in nanoseconds. */
    public static final AtomicLong longest = new AtomicLong();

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
        List<String> answers = d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS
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
            long[] worlds = new SplittableRandom(BotRandom.current().nextLong()).longs(options.worlds()).toArray();
            double[] sum = new double[answers.size()];
            int[] n = new int[answers.size()];
            // a world at a time, so that when time runs out every answer has been tried on the same luck
            thinking:
            for (long world : worlds) {
                Double[] v = new Double[answers.size()];
                for (int i = 0; i < v.length; i++) {
                    if (System.nanoTime() > deadline)
                        break thinking;
                    v[i] = playOut(base, answers.get(i), world);
                }
                for (int i = 0; i < v.length; i++)
                    if (v[i] != null) {
                        sum[i] += v[i];
                        n[i]++;
                    }
            }
            String best = own;
            double ownValue = Double.NaN, bestValue = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < n.length; i++) {
                if (n[i] == 0)
                    continue;
                String answer = answers.get(i);
                double value = sum[i] / n[i];
                if (answer.equals(own))
                    ownValue = value;
                if (value > bestValue) {
                    bestValue = value;
                    best = answer;
                }
            }
            if (best.equals(own) || !(bestValue >= ownValue + options.margin())) // (also when own could not be played out)
                return Double.isNaN(ownValue) && !best.equals(own) && bestValue > Double.NEGATIVE_INFINITY ? best : own;
            changed.incrementAndGet();
            return best;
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
     * {@code answer} tried in one world: the chance of winning the council gives the board at the start of the next
     * turn, or 1 or 0 if the game ends first. Null if the copy could not be played.
     */
    private Double playOut(DefaultLotroGame base, String answer, long world) {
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
            int turn = gs.getTurnNumber();
            playOuts.incrementAndGet();
            for (int step = 0; step < MAX_STEPS; step++) {
                if (copy.isFinished())
                    return me.equals(copy.getWinnerPlayerId()) ? 1.0 : 0.0;
                if (gs.getTurnNumber() > turn)
                    return judge.value(copy, me);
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
            return judge.value(copy, me);
        } catch (Exception e) {
            if (failed.getAndIncrement() < 3)
                e.printStackTrace(System.out);
            return null;
        } finally {
            BotRandom.use(previous);
        }
    }
}
