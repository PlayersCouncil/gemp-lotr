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
     * {@code reply}: when this bot assigns as the Free Peoples player and minions are left for the Shadow player to
     * place, that many ways of placing them are tried in each copy (the policy bot's, all on the Ring-bearer, all on
     * whoever has least vitality, spread to win fights: {@link AssignmentIdeas}) and the assignment is worth what
     * the worst of them leaves. Everyone at the table can see the whole of that choice, so there is nothing to
     * guess: a player who leaves a minion free must expect it where it hurts most. 0 or 1: the policy bot's alone.
     * {@code replyIn}: phases ("SKIRMISH,MANEUVER", or "all") in which every answer of this bot's is tried that way:
     * if the next thing asked in the phase is asked of the opponent, up to {@code reply} of the opponent's answers
     * are tried (from the hand that copy deals it) and the bot's answer is worth what the worst leaves. The policy
     * bot plays a skirmish worse than the opponent at the table will, and an answer that only works against it
     * (piling minions on a Ring-bearer who is then saved) otherwise looks better than it is.
     *
     * {@code sound}: 1 holds every assigning, at the table and in the copies, to two rules of Ketura's
     * ({@link AssignmentIdeas#sound}): the Free Peoples player leaves no minion free that someone could take, and
     * the Shadow player's first thought is everything on the Ring-bearer. The wrapped bot and the policy bot do
     * neither, and a copy in which the opponent places loose minions gently makes leaving them loose look safe.
     * {@code stay}: 1 (the default) has the bot's own side answer "another move?" with no inside the copies, where
     * otherwise the policy bot answers it. The shipped bot moves again 13% of the times it is asked, minions on
     * the table or not, and a copy in which it does so with this bot's fellowship says nothing about the answer
     * being tried. 0: the policy bot answers, as before.
     * {@code build}: in its own Fellowship phase, how much better passing must look than the action the wrapped
     * bot wants before the council passes instead (below 0: {@code margin}, as for any other answer). Ketura: a
     * Free Peoples player's cards are resources to spend, not alternatives, and it is seldom right to hold a
     * permanent back; the council left to itself refuses a third of the companions the wrapped bot would play.
     * {@code side}: "fp" or "shadow" has the council think on this player's own turns alone, or on the opponent's
     * alone, and leave the other to the wrapped bot: for finding out which half of the game its thinking wins.
     *
     * <p>Moving again ({@link MoveAgain}). {@code run}: how "another move?" is answered. "search": like any other
     * question. "never". "random:0.25": yes that often. "rules": yes from the sites in {@code runFrom} (the site
     * the turn started at; "rule" for {@link MoveAgain#BY_RULE}), no from any other. "price": yes from every site.
     * For "rules" and "price" a {@code veto} of 0 or more is a check at the question itself, on the board as it
     * then stands (the minions still there, the twilight left, what the fellowship has spent): moving and staying
     * are both played out in {@code checkWorlds} worlds, and the fellowship stays if moving costs more than
     * {@code veto} in chance of winning as the council judges it. The judge gives a site of progress no value of
     * its own, so {@code veto} is the price the bot will pay for one. Below 0 there is no check. The price may
     * differ by the site the turn began at: "1:0.3/3:0.15/4:0.15/6:0.15/*:0" pays 30 points to leave site 1 twice
     * over ("always", short of the Balrog), 15 from 3, 4 and 6, and from any other site moves only where moving
     * costs nothing; a site the list leaves out (with no "*") is answered by the rule alone. {@code plan}: 1
     * has the bot's own side answer "another move?" by the same rule inside the copies, so that everything
     * earlier in the turn is thought over as part of a turn that moves twice.
     *
     * <p>{@code skip}: phases whose decisions are left to the wrapped bot ("FELLOWSHIP,REGROUP"), for finding out
     * what thinking in each phase is worth.
     *
     * <p>{@code marginal}: phases ("FELLOWSHIP,SHADOW", or "all") in which an answer is tried on its own: in the
     * copy the bot's side passes on every "play an action or pass" for the rest of that phase, where otherwise the
     * policy bot goes on and plays whatever else it would. With the shipped bot as the policy, which plays all it
     * can, every card in the Fellowship phase otherwise comes to the same thing ("this and then everything else")
     * and the only question the council really answers is when to stop.
     *
     * <p>Before the game. {@code bid}: the burdens bid; "inner" leaves it to the wrapped bot, a number bids that
     * (or the least allowed, if that is more). {@code seat}: what the bid's winner chooses; "inner", "first",
     * "second", or "rule": first, unless the Ring-bearer's resistance is under 8 (among people going first is
     * worth nothing to those decks).
     */
    public record Options(int worlds, int answers, int assignments, double margin, int perGame, int millis,
                          int opening, int late, int confirm, int refine, String run, String runFrom, String veto,
                          int checkWorlds, int plan, String skip, String bid, String seat, String marginal, int reply,
                          String replyIn, int sound, String side, double build, int stay) {
        /**
         * The defaults, each of which a system property council.&lt;name&gt; changes for the whole run. They are what
         * measured best on the second day (COUNCIL-NOTES.md): Ketura's assigning rules held, each Fellowship answer
         * tried alone, "another move?" answered by its price on the board as it stands and taken where it is free.
         */
        public static final Options DEFAULT = new Options(Integer.getInteger("council.worlds", 3),
                Integer.getInteger("council.answers", 5), Integer.getInteger("council.assignments", 7),
                Double.parseDouble(System.getProperty("council.margin", "0.02")), Integer.getInteger("council.perGame", 400),
                Integer.getInteger("council.millis", 0), Integer.getInteger("council.opening", 0),
                Integer.getInteger("council.late", 0), Integer.getInteger("council.confirm", 0),
                Integer.getInteger("council.refine", 0), System.getProperty("council.run", "price"),
                System.getProperty("council.runFrom", "rule"), System.getProperty("council.veto", "0"),
                Integer.getInteger("council.checkWorlds", 6), Integer.getInteger("council.plan", 0),
                System.getProperty("council.skip", ""), System.getProperty("council.bid", "inner"),
                System.getProperty("council.seat", "inner"), System.getProperty("council.marginal", "FELLOWSHIP"),
                Integer.getInteger("council.reply", 0), System.getProperty("council.replyIn", ""),
                Integer.getInteger("council.sound", 1), System.getProperty("council.side", ""),
                Double.parseDouble(System.getProperty("council.build", "-1")), Integer.getInteger("council.stay", 1));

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
                    Integer.parseInt(text.getOrDefault("refine", "" + refine)),
                    text.getOrDefault("run", run), text.getOrDefault("runFrom", runFrom),
                    text.getOrDefault("veto", veto),
                    Integer.parseInt(text.getOrDefault("checkWorlds", "" + checkWorlds)),
                    Integer.parseInt(text.getOrDefault("plan", "" + plan)), text.getOrDefault("skip", skip),
                    text.getOrDefault("bid", bid), text.getOrDefault("seat", seat), text.getOrDefault("marginal", marginal),
                    Integer.parseInt(text.getOrDefault("reply", "" + reply)), text.getOrDefault("replyIn", replyIn),
                    Integer.parseInt(text.getOrDefault("sound", "" + sound)), text.getOrDefault("side", side),
                    Double.parseDouble(text.getOrDefault("build", "" + build)),
                    Integer.parseInt(text.getOrDefault("stay", "" + stay)));
        }
    }

    private static final int MAX_STEPS = 1200;

    public static final AtomicLong considered = new AtomicLong(), changed = new AtomicLong(), playOuts = new AtomicLong(),
            failed = new AtomicLong(), nanos = new AtomicLong();
    /** Answers tried against more than one reply ({@link Options#reply}), and those a reply other than the policy bot's made worse. */
    public static final AtomicLong replied = new AtomicLong(), repliedWorse = new AtomicLong();
    /** The longest any decision has been thought over, in nanoseconds. */
    public static final AtomicLong longest = new AtomicLong();
    /** How many answers took more than four seconds to give. */
    public static final AtomicLong slow = new AtomicLong();

    /**
     * When set, every sitting is written out for a person to read and handed to it: where the game stood, whom the
     * driver was listening to, and what each advocate made of each answer (BotVsBot's -Dcouncil.transcript).
     */
    public static volatile java.util.function.Consumer<String> transcript;

    /** When set, every sitting is handed to it as a line of JSON, for programs to read ({@link CouncilSittings}). */
    public static volatile java.util.function.Consumer<String> sittings;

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
        if (own != null && !gs.isInit() && !GameCopier.isCopy(gs.getGame())) {
            String before = beforeTheGame(gs, d);
            if (before != null)
                return before;
        }
        if (own == null || !gs.isInit() || gs.getCurrentPhase() == null
                || !(gs.getGame() instanceof DefaultLotroGame) || GameCopier.isCopy(gs.getGame()))
            return own;
        long asked = System.nanoTime();
        Sitting sitting = new Sitting(options.millis() > 0 ? asked + options.millis() * 1_000_000L : Long.MAX_VALUE, own, liveGame);
        try {
            if (answerWithin <= 0)
                return thinkOver(gs, d, own, sitting);
            // At a table: the thinking is done on another thread and waited for only so long. Thinking stops itself
            // at Options.millis, but only between the steps of a play-out, and on some boards one step of a copy
            // takes seconds; a bot that has not answered when the table's own patience runs out loses the game.
            // What is given then is the best answer so far (the wrapped bot's own, until a copy has said otherwise).
            // The game goes on as soon as the answer is given, so the thinking left behind must not be reading it:
            // see Sitting.abandon.
            Random luck = BotRandom.current();
            java.util.concurrent.Future<String> thought = THINKING.submit(() -> {
                Random before = BotRandom.use(luck);
                try {
                    return thinkOver(gs, d, own, sitting);
                } finally {
                    BotRandom.use(before);
                }
            });
            try {
                return thought.get(answerWithin, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                sitting.abandon();
                cutShort.incrementAndGet();
                return sitting.guess;
            } catch (InterruptedException e) {
                sitting.abandon();
                Thread.currentThread().interrupt();
                return sitting.guess;
            } catch (java.util.concurrent.ExecutionException e) {
                sitting.abandon();
                if (failed.getAndIncrement() < 3)
                    e.getCause().printStackTrace(System.out);
                return sitting.guess;
            }
        } finally {
            long took = System.nanoTime() - asked;
            longest.accumulateAndGet(took, Math::max);
            if (took > 4_000_000_000L)
                slow.incrementAndGet();
        }
    }

    /**
     * One decision being thought over. {@code deadline}: when no new play-out is begun and one in hand is given up
     * ({@link Options#millis}). {@code abandoned}: the answer has been given without waiting for the thinking to end,
     * which must then stop and touch nothing of the game being played. {@code guess}: the best answer so far.
     * <p>
     * The game being played is not the thinking's own: once the answer is given it goes on, on another thread, and a
     * game asked a question by two threads at once is left broken (what it is working out is kept in the game). So
     * the thinking reads it only between {@link #reads} and {@link #hasRead}, which is before its copy of the game is
     * made, and everything after that is asked of the copy; and {@link #abandon} waits for such a reading to end.
     */
    private static final class Sitting {
        final long deadline;
        final String own;
        volatile boolean abandoned;
        volatile String guess;
        /** Where the wrapped bot's answer is among those tried, and what another must be better by; -1 not to guess. */
        int ownAt = -1;
        double needed;

        /** Held by the thinking while it reads the game being played. */
        private final java.util.concurrent.locks.ReentrantLock reading = new java.util.concurrent.locks.ReentrantLock();
        /** The table's own lock for those who read its game, if the game is at a table. */
        private final java.util.concurrent.locks.Lock table;

        Sitting(long deadline, String own, java.util.concurrent.locks.Lock table) {
            this.deadline = deadline;
            this.own = own;
            this.guess = own;
            this.table = table;
        }

        /** Before the thinking reads the game being played. False once the answer has been given: it must not. */
        boolean reads() {
            reading.lock();
            if (abandoned) {
                reading.unlock();
                return false;
            }
            if (table != null)
                table.lock();
            return true;
        }

        /** The thinking has read what it needs of the game being played (its copy is made), or has ended. */
        void hasRead() {
            if (!reading.isHeldByCurrentThread())
                return;
            if (table != null)
                table.unlock();
            reading.unlock();
        }

        /**
         * The answer is given without the thinking. When this returns the game being played is not being read and
         * will not be: a reading under way is waited for (it is short: the copy is what takes the thinking's time).
         */
        void abandon() {
            abandoned = true;
            reading.lock();
            reading.unlock();
        }

        boolean over() {
            return abandoned || System.nanoTime() > deadline;
        }

        /** After a world has been played for every answer: the answer that would be taken if thinking stopped here. */
        void note(List<String> answers, double[] sum, int[] n) {
            if (ownAt < 0 || ownAt >= n.length)
                return;
            int bestAt = best(sum, n);
            guess = bestAt >= 0 && bestAt != ownAt && bestAt < answers.size()
                    && (n[ownAt] == 0 || sum[bestAt] / n[bestAt] >= sum[ownAt] / n[ownAt] + needed) ? answers.get(bestAt) : own;
        }
    }

    /** The threads thinking is done on where an answer is waited for only so long ({@link #answerWithin}). */
    private static final java.util.concurrent.ExecutorService THINKING = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "council-thinking");
        thread.setDaemon(true);
        return thread;
    });

    /** How many answers were given before the thinking had ended ({@link #answerWithin}). */
    public static final AtomicLong cutShort = new AtomicLong();

    /**
     * The most this bot takes over an answer, in milliseconds; 0, as the harness has it, thinks on the thread that
     * asks and takes as long as {@link Options#millis} and the play-out in hand allow. -Dcouncil.answerWithin sets
     * it for a harness run.
     */
    private int answerWithin = Integer.getInteger("council.answerWithin", 0);

    /** At a table: answer within this many milliseconds, with the best answer so far if the thinking is not done. */
    public CouncilBot answerWithin(int millis) {
        answerWithin = millis;
        return this;
    }

    /** What {@link #chooseAction} does once the wrapped bot has answered: the second-move check, then the council. */
    private String thinkOver(GameState gs, AwaitingDecision d, String own, Sitting sitting) {
        if (!sitting.reads())
            return own;
        try {
            return thinkOverReading(gs, d, own, sitting);
        } finally {
            sitting.hasRead();
        }
    }

    /**
     * {@link #thinkOver} with the game being played held for reading: {@code gs} is that game until the copy of it is
     * made ({@link #copyToThinkOn}) and the copy from then on.
     */
    private String thinkOverReading(GameState gs, AwaitingDecision d, String own, Sitting sitting) {
        if (!options.run().equals("search") && MoveAgain.isAsked(d)) {
            String answer = moveAgain(gs, d, own, sitting);
            if (answer != null)
                return answer;
        }
        boolean mine = getName().equals(gs.getCurrentPlayerId());
        if (options.sound() > 0 && d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS)
            own = AssignmentIdeas.sound(gs.getGame(), getName(), d, own);
        if ((options.side().equalsIgnoreCase("fp") && !mine) || (options.side().equalsIgnoreCase("shadow") && mine))
            return own;
        if (used >= options.perGame() || (!options.skip().isEmpty()
                && java.util.Arrays.asList(options.skip().toUpperCase().split("[,.]")).contains(gs.getCurrentPhase().name())))
            return own;
        boolean assigning = d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS;
        List<String> answers = assigning
                ? (options.assignments() > 1 ? AssignmentIdeas.of(gs.getGame(), getName(), d, own, options.assignments(), BotRandom.current(),
                options.sound() > 0) : List.of(own))
                : answers(d, own, options.answers());
        if (answers.size() < 2)
            return own;
        used++;
        considered.incrementAndGet();
        long t0 = System.nanoTime();
        try {
            // the one reading of the played game: every world is a copy of this copy
            DefaultLotroGame base = copyToThinkOn(gs, sitting);
            if (base == null)
                return own;
            gs = base.getGameState();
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
            int replies = options.reply() > 1 && ((assigning && com.gempukku.lotro.bots.AssignmentLegality.assigningSide(gs, getName())
                    == com.gempukku.lotro.common.Side.FREE_PEOPLE) || options.replyIn().equals("all")
                    || Arrays.asList(options.replyIn().toUpperCase().split("[,.]")).contains(gs.getCurrentPhase().name()))
                    ? options.reply() : 0;
            sitting.ownAt = answers.indexOf(own);
            sitting.needed = options.margin();
            tryOut(base, answers, all, worlds, horizon, sitting, sum, n, fp, shadow, judged, replies);
            if (sitting.abandoned)
                return own; // nobody is waiting, and the game has moved on: nothing more of it is read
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
                    tryOut(base, answers, added, worlds, horizon, sitting, sum, n, fp, shadow, judged, replies);
                    bestAt = best(sum, n);
                }
            }
            if (sitting.abandoned)
                return own;
            String taken = own;
            // what another answer must be better by: more, for passing on what the wrapped bot would play in its own Fellowship phase
            double needed = options.build() >= 0 && mine && gs.getCurrentPhase() == com.gempukku.lotro.common.Phase.FELLOWSHIP
                    && d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.CARD_ACTION_CHOICE
                    && !own.isEmpty() && bestAt >= 0 && answers.get(bestAt).isEmpty() ? options.build() : options.margin();
            if (bestAt >= 0 && bestAt != ownAt) {
                if (n[ownAt] == 0)
                    taken = answers.get(bestAt); // the wrapped bot's answer could not be played out, and this one could
                else if (sum[bestAt] / n[bestAt] >= sum[ownAt] / n[ownAt] + needed) {
                    // an answer that looks better is heard again, against the wrapped bot's alone and on new luck,
                    // before it is taken: three worlds are few, and a lead of a few points among five answers
                    // is as often luck as not
                    if (options.confirm() > 0)
                        tryOut(base, answers, new int[]{ownAt, bestAt}, luck.longs(options.confirm()).toArray(), horizon,
                                sitting, sum, n, fp, shadow, judged, replies);
                    if (sum[bestAt] / n[bestAt] >= sum[ownAt] / n[ownAt] + needed) {
                        taken = answers.get(bestAt);
                        changed.incrementAndGet();
                    }
                }
            }
            if (sitting.abandoned)
                return own;
            sitting.guess = taken;
            java.util.function.Consumer<String> reader = transcript, program = sittings;
            if (reader != null || program != null) {
                double[] value = new double[n.length];
                for (int i = 0; i < n.length; i++) {
                    value[i] = n[i] == 0 ? Double.NaN : sum[i] / n[i];
                    fp[i] = judged[i] == 0 ? Double.NaN : fp[i] / judged[i];
                    shadow[i] = judged[i] == 0 ? Double.NaN : shadow[i] / judged[i];
                }
                if (reader != null)
                    reader.accept(CouncilTranscript.of(judge, gs, getName(), d, answers, fp, shadow, value, own, taken));
                if (program != null)
                    program.accept(CouncilSittings.line(gs, getName(), d, answers, fp, shadow, value, own, taken));
            }
            return taken;
        } finally {
            nanos.addAndGet(System.nanoTime() - t0);
        }
    }

    /** The answers worth trying: the wrapped bot's, then the decision's own, up to {@code most}. */
    /** The bid and the seat as {@link Options#bid} and {@link Options#seat} have them; null to leave it to the wrapped bot. */
    private String beforeTheGame(GameState gs, AwaitingDecision d) {
        String text = d.getText() == null ? "" : d.getText();
        if (!options.bid().equals("inner") && d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.INTEGER
                && text.contains("burdens to bid"))
            return String.valueOf(Math.max(Integer.parseInt(options.bid()), number(d.getDecisionParameters().get("min"), 0)));
        if (!options.seat().equals("inner") && d.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.MULTIPLE_CHOICE) {
            String[] results = d.getDecisionParameters().get("results");
            boolean first = !options.seat().equals("second");
            if (options.seat().equals("rule"))
                try {
                    first = gs.getGame().getLotroCardBlueprintLibrary().getLotroCardBlueprint(
                            gs.getLotroDeck(getName()).getRingBearer()).getResistance() >= 8;
                } catch (Exception e) {
                    // no deck or no such card: as for Frodo
                }
            for (int i = 0; results != null && i < results.length; i++)
                if (results[i].equalsIgnoreCase(first ? "Go first" : "Go second"))
                    return String.valueOf(i);
        }
        return null;
    }

    /**
     * How often "another move?" was asked of a council bot that does not leave it to the search, by how it runs
     * (the {@code run} option and its {@code veto}): asked, wanted by its rule, checked, vetoed, moved.
     */
    public static final Map<String, long[]> moves = new java.util.concurrent.ConcurrentHashMap<>();

    /** The answer to "another move?" as {@link Options#run} has it; null to leave it to the search. */
    private String moveAgain(GameState gs, AwaitingDecision d, String own, Sitting sitting) {
        String yes = MoveAgain.answer(d, true), no = MoveAgain.answer(d, false);
        if (yes == null || no == null)
            return null;
        String run = options.run();
        int from = MoveAgain.startedAt(gs);
        double veto = MoveAgain.price(options.veto(), from, false), other = MoveAgain.price(options.veto(), from, true);
        long[] tally = moves.computeIfAbsent(run + (options.veto().startsWith("-") ? "" : " veto " + options.veto()), k -> new long[5]);
        boolean wants;
        if (run.equals("never"))
            wants = false;
        else if (run.startsWith("random:"))
            wants = BotRandom.current().nextDouble() < Double.parseDouble(run.substring(7));
        else if (run.equals("rules")) {
            wants = MoveAgain.sites(options.runFrom()).contains(from);
            if (!wants && other >= 0) { // not a site the rule moves from, but the list has a price for any site
                wants = true;
                veto = other;
            }
        }
        else if (run.equals("price"))
            wants = true;
        else
            throw new IllegalArgumentException("run=" + run + ": search, never, random:<chance>, rules or price");
        boolean checked = wants && veto >= 0 && !run.startsWith("random:");
        String taken = wants ? yes : no;
        if (checked) {
            // The board as it stands now that the site has been played: what moving costs, tried on it.
            DefaultLotroGame base = copyToThinkOn(gs, sitting);
            if (base != null) {
                gs = base.getGameState();
                List<String> answers = List.of(no, yes);
                double[] sum = new double[2], fp = new double[2], shadow = new double[2];
                int[] n = new int[2], judged = new int[2];
                long t0 = System.nanoTime();
                // until the check has been made the answer to give, if nobody waits for it, is to stay
                sitting.guess = no;
                tryOut(base, answers, new int[]{0, 1}, new SplittableRandom(BotRandom.current().nextLong())
                        .longs(options.checkWorlds()).toArray(), new int[]{gs.getTurnNumber(), 0, 0}, sitting, sum, n, fp, shadow, judged, 0);
                nanos.addAndGet(System.nanoTime() - t0);
                if (sitting.abandoned)
                    return no;
                if (n[0] > 0 && n[1] > 0 && sum[0] / n[0] - sum[1] / n[1] > veto)
                    taken = no;
                sitting.guess = taken;
                java.util.function.Consumer<String> reader = transcript, program = sittings;
                if (reader != null || program != null) {
                    double[] value = new double[2];
                    for (int i = 0; i < 2; i++) {
                        value[i] = n[i] == 0 ? Double.NaN : sum[i] / n[i];
                        fp[i] = judged[i] == 0 ? Double.NaN : fp[i] / judged[i];
                        shadow[i] = judged[i] == 0 ? Double.NaN : shadow[i] / judged[i];
                    }
                    if (program != null)
                        program.accept(CouncilSittings.line(gs, getName(), d, answers, fp, shadow, value, own, taken));
                    if (reader != null)
                        reader.accept("(started the turn at site " + MoveAgain.startedAt(gs) + "; staying is kept if moving costs more than "
                            + options.veto() + ")\n" + CouncilTranscript.of(judge, gs, getName(), d, answers, fp, shadow, value, own, taken));
                }
            }
        }
        synchronized (tally) {
            tally[0]++;
            tally[1] += wants ? 1 : 0;
            tally[2] += checked ? 1 : 0;
            tally[3] += wants && taken.equals(no) ? 1 : 0;
            tally[4] += taken.equals(yes) ? 1 : 0;
        }
        return taken;
    }

    /**
     * The bot's own side inside a copy: it answers "another move?" by the rule alone when it plans its turn
     * ({@link Options#plan}), and otherwise stays ({@link Options#stay}).
     */
    private final class Planned implements BotPlayer {
        private final BotPlayer policy;
        private final boolean byRule;

        Planned(BotPlayer policy, boolean byRule) {
            this.policy = policy;
            this.byRule = byRule;
        }

        @Override
        public String getName() {
            return policy.getName();
        }

        @Override
        public String chooseAction(GameState gs, AwaitingDecision d) {
            if (MoveAgain.isAsked(d)) {
                String answer = MoveAgain.answer(d, byRule && MoveAgain.sites(options.runFrom()).contains(MoveAgain.startedAt(gs)));
                if (answer != null)
                    return answer;
            }
            return policy.chooseAction(gs, d);
        }
    }

    /**
     * Whether the game marks the {@code i}th action of a card-action decision "loopBanned": an ability barred for
     * the phase after a loop, still offered and refused if taken (CardActionSelectionDecision). Not an answer.
     */
    static boolean loopBanned(Map<String, String[]> parameters, int i) {
        String[] banned = parameters.get("loopBanned");
        return banned != null && i < banned.length && "true".equals(banned[i]);
    }

    static List<String> answers(AwaitingDecision d, String own, int most) {
        Map<String, String[]> p = d.getDecisionParameters();
        LinkedHashSet<String> out = new LinkedHashSet<>();
        out.add(own);
        switch (d.getDecisionType()) {
            case CARD_ACTION_CHOICE -> {
                out.add(""); // pass
                String[] ids = p.getOrDefault("actionId", new String[0]);
                String[] idle = p.get("noEffect");
                // An action the game itself marks as doing nothing is not an answer to try (Ketura, 2026-12-10): it
                // was tried behind the others, came out within a few points of passing, and now and then was
                // taken. The wrapped bot's own answer stays first whatever it is.
                for (int i = 0; i < ids.length; i++)
                    if (!loopBanned(p, i) && (idle == null || i >= idle.length || "false".equals(idle[i])))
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
     * every one of them has been tried on the same luck; adds what came of it to the tallies. With {@code replies}
     * ({@link Options#reply}) an answer is worth the least it comes to over that many replies of the opponent's.
     */
    private void tryOut(DefaultLotroGame base, List<String> answers, int[] which, long[] worlds, int[] horizon, Sitting sitting,
                        double[] sum, int[] n, double[] fp, double[] shadow, int[] judged, int replies) {
        long deadline = sitting.deadline;
        for (long world : worlds) {
            double[][] v = new double[which.length][];
            for (int k = 0; k < which.length; k++) {
                if (sitting.over())
                    return;
                boolean[] asked = new boolean[1];
                v[k] = playOut(base, answers.get(which[k]), world, horizon, replies > 1 ? 0 : -1, asked, sitting);
                boolean worse = false;
                for (int r = 1; r < replies && v[k] != null && asked[0] && System.nanoTime() <= deadline; r++) {
                    double[] other = playOut(base, answers.get(which[k]), world, horizon, r, new boolean[1], sitting);
                    if (other == null)
                        break; // no such reply: fewer ways of placing them than were asked for
                    if (other[0] < v[k][0]) {
                        v[k] = other;
                        worse = true;
                    }
                }
                if (asked[0] && replies > 1) {
                    replied.incrementAndGet();
                    if (worse)
                        repliedWorse.incrementAndGet();
                }
            }
            // a world in which the time ran out on an answer is no world at all: the others were not tried on it alone
            if (sitting.over() && Arrays.asList(v).contains(null))
                return;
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
            sitting.note(answers, sum, n);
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
        CouncilJudge.Opinion o = judge.opinion(copy, me);
        return new double[]{o.value(), o.freePeoples(), o.shadow()};
    }

    /**
     * The copy of the played game the thinking goes on with, and the end of its reading of the played game: from here
     * on everything is asked of the copy. Null if the game cannot be copied.
     */
    private DefaultLotroGame copyToThinkOn(GameState played, Sitting sitting) {
        try {
            return snapshot((DefaultLotroGame) played.getGame());
        } finally {
            sitting.hasRead();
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
     * {@code answer} tried in one world: the chance of winning the council gives the board a turn on ({@code horizon}:
     * the turn the decision is made in, {@link Options#opening} if that is before the first, {@link Options#late} if it
     * is in the regroup phase) (followed by the two advocates' scores of it), or 1 or 0 alone if the game ends first. Null if the copy
     * could not be played. {@code reply}: which of its answers the opponent gives if the next thing asked of anyone
     * in this phase is asked of the opponent (0: the policy bot's; -1: not looked for; for assigning, the answers
     * are {@link AssignmentIdeas}); {@code replied} is set if that was asked, and null comes back if there is no
     * such answer.
     */
    private double[] playOut(DefaultLotroGame base, String answer, long world, int[] horizon, int reply, boolean[] replied,
                             Sitting sitting) {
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
            // the answer on its own: nothing more of the bot's own choosing in this phase (Options.marginal)
            com.gempukku.lotro.common.Phase alone = gs.getCurrentPhase();
            int aloneTurn = gs.getTurnNumber();
            boolean onItsOwn = alone != null && !options.marginal().isEmpty() && (options.marginal().equals("all")
                    || Arrays.asList(options.marginal().toUpperCase().split("[,.]")).contains(alone.name()));
            feedback.participantDecided(me);
            BotDecisionFallback.decide(copy, me, pending, answer);
            copy.carryOutPendingActionsUntilDecisionNeeded();
            Map<String, BotPlayer> bots = new HashMap<>();
            for (String p : gs.getPlayerOrder().getAllPlayers())
                bots.put(p, p.equals(me) && (options.stay() > 0 || (options.plan() > 0 && options.run().equals("rules")))
                        ? new Planned(policy.apply(p), options.plan() > 0 && options.run().equals("rules")) : policy.apply(p));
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
                // a copy that is still being played when the time is up is given up, not finished: on some boards
                // one play-out is hundreds of slow steps, and a table does not wait for it
                if (sitting.over())
                    return null;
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
                if (onItsOwn && (gs.getCurrentPhase() != alone || gs.getTurnNumber() != aloneTurn))
                    onItsOwn = false;
                String a = onItsOwn && who.equals(me)
                        && next.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.CARD_ACTION_CHOICE
                        ? "" : bots.get(who).chooseAction(gs, next);
                if (options.sound() > 0 && next.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS)
                    a = AssignmentIdeas.sound(copy, who, next, a);
                if (reply >= 0) {
                    boolean theirs = step == 0 && !who.equals(me) && gs.getCurrentPhase() == alone && gs.getTurnNumber() == aloneTurn;
                    if (theirs) {
                        List<String> ideas = next.getDecisionType() == com.gempukku.lotro.logic.decisions.AwaitingDecisionType.ASSIGN_MINIONS
                                ? AssignmentIdeas.of(copy, who, next, a, options.reply(), new Random(world), options.sound() > 0)
                                : answers(next, a, options.reply());
                        replied[0] = ideas.size() > 1;
                        if (reply > 0) {
                            if (reply >= ideas.size())
                                return null;
                            a = ideas.get(reply);
                        }
                    }
                    reply = -1; // only the very next thing asked
                }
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
