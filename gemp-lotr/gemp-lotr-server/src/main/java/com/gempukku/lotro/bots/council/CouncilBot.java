package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.BotDecisionFallback;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.simulation.GameCopier;
import com.gempukku.lotro.game.PhysicalCard;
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
 * A copy is made as this player sees the game: the opponent's hand goes back into their deck and is dealt again, and
 * both decks are shuffled, so no copy knows what the opponent really holds or what either player draws next. Every
 * answer is tried in the same handful of such worlds, so they are compared on the same luck.
 * <p>
 * The bot it wraps answers first. That answer is always one of those tried, and stands unless another comes out
 * better by {@link #MARGIN}; it also answers alone before the game is under way (the bid, the starting fellowship,
 * mulligans), where there is no board to judge yet, and wherever a decision has too many answers to try.
 */
public final class CouncilBot implements BotPlayer {
    /** council.worlds: copies an answer is tried in. council.answers: answers tried at most, the wrapped bot's first. */
    static final int WORLDS = Integer.getInteger("council.worlds", 3), ANSWERS = Integer.getInteger("council.answers", 5);
    /** council.margin: how much better (in chance of winning) another answer must look to be taken over the wrapped bot's. */
    static final double MARGIN = Double.parseDouble(System.getProperty("council.margin", "0.02"));
    /** council.perGame: decisions thought over in one game, at most. */
    static final int PER_GAME = Integer.getInteger("council.perGame", 400);
    private static final int MAX_STEPS = 600;

    public static final AtomicLong considered = new AtomicLong(), changed = new AtomicLong(), playOuts = new AtomicLong(),
            failed = new AtomicLong(), nanos = new AtomicLong();

    private final BotPlayer inner;
    private final CouncilJudge judge;
    private final GameCopier copier;
    private final Function<String, BotPlayer> policy;
    private int used;

    /**
     * @param inner  the bot that answers first, and alone where the council does not sit
     * @param policy makes the quick bot that plays a copy out, for a player's name
     */
    public CouncilBot(BotPlayer inner, CouncilJudge judge, GameCopier copier, Function<String, BotPlayer> policy) {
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
        String own = inner.chooseAction(gs, d);
        if (own == null || !gs.isInit() || gs.getCurrentPhase() == null || used >= PER_GAME
                || !(gs.getGame() instanceof DefaultLotroGame) || GameCopier.isCopy(gs.getGame()))
            return own;
        List<String> answers = answers(d, own);
        if (answers.size() < 2)
            return own;
        used++;
        considered.incrementAndGet();
        long t0 = System.nanoTime();
        try {
            long[] worlds = new SplittableRandom(BotRandom.current().nextLong()).longs(WORLDS).toArray();
            String best = own;
            double ownValue = Double.NaN, bestValue = Double.NEGATIVE_INFINITY;
            for (String answer : answers) {
                double sum = 0;
                int n = 0;
                for (long world : worlds) {
                    Double v = playOut(gs, answer, world);
                    if (v != null) {
                        sum += v;
                        n++;
                    }
                }
                if (n == 0)
                    continue;
                double value = sum / n;
                if (answer.equals(own))
                    ownValue = value;
                if (value > bestValue) {
                    bestValue = value;
                    best = answer;
                }
            }
            if (best.equals(own) || !(bestValue >= ownValue + MARGIN)) // (also when own could not be played out)
                return Double.isNaN(ownValue) && !best.equals(own) && bestValue > Double.NEGATIVE_INFINITY ? best : own;
            changed.incrementAndGet();
            return best;
        } finally {
            nanos.addAndGet(System.nanoTime() - t0);
        }
    }

    /** The answers worth trying: the wrapped bot's, then the decision's own, up to {@link #ANSWERS}. */
    static List<String> answers(AwaitingDecision d, String own) {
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
                // assignments: the wrapped bot's alone, for now
            }
        }
        List<String> list = new ArrayList<>(out);
        return list.size() > ANSWERS ? list.subList(0, ANSWERS) : list;
    }

    private static int number(String[] value, int otherwise) {
        try {
            return value == null || value.length == 0 ? otherwise : Integer.parseInt(value[0]);
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    /**
     * {@code answer} tried in one world: the chance of winning the council gives the board at the start of the next
     * turn, or 1 or 0 if the game ends first. Null if the copy could not be played.
     */
    private Double playOut(GameState live, String answer, long world) {
        String me = getName();
        Random previous = BotRandom.use(new Random(world ^ 0x5DEECE66DL));
        try {
            DefaultLotroGame copy = copier.copy((DefaultLotroGame) live.getGame());
            GameState gs = copy.getGameState();
            gs.setDeckShuffler(null);
            gs.setRandomSeed(world);
            for (String p : gs.getPlayerOrder().getAllPlayers()) {
                if (!p.equals(me)) {
                    List<PhysicalCard> hand = new ArrayList<>(gs.getHand(p));
                    gs.removeCardsFromZone(null, hand);
                    gs.shuffleCardsIntoDeck(hand, p);
                    for (int i = 0; i < hand.size(); i++)
                        gs.playerDrawsCard(p);
                }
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
