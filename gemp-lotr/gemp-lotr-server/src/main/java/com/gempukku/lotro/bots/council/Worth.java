package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotDecisionFallback;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.simulation.GameCopier;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Token;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Finds out what harm is worth by doing it. As a turn opens, a copy of the game is played to its end several
 * times as it stands, and again with one thing changed: a wound on a Ring-bearer, a wound on another companion, a
 * burden, two more twilight in the pool. The copies of one round share their shuffles, so the difference in who
 * wins is the change's doing. What boards of finished games cannot say (the decks that win are not the ones with
 * the most vitality, and a bot that exerts for a purpose carries wounds it chose) this says outright, for the bots
 * that play the copies out.
 *
 * <p>One line a round and change: game, turn, the change, 1 if it was done to the player whose turn it is, the
 * round, whether the player it was done to won as things stood and with the change, then that player's site,
 * Ring-bearer's vitality, companions, burdens, wounds on the Ring-bearer and on the other companions.
 */
public final class Worth implements BotPlayer {
    private static final Map<String, Integer> STARTED = new ConcurrentHashMap<>();
    private static final int MAX_STEPS = 6000;

    private final BotPlayer inner;
    private final GameCopier copier;
    private final Function<String, BotPlayer> policy;
    private final PrintWriter out;
    private final double rate;
    private final int rounds;
    private final Supplier<String> gameId;

    public Worth(BotPlayer inner, GameCopier copier, Function<String, BotPlayer> policy, PrintWriter out, double rate,
                 int rounds, Supplier<String> gameId) {
        this.inner = inner;
        this.copier = copier;
        this.policy = policy;
        this.out = out;
        this.rate = rate;
        this.rounds = rounds;
        this.gameId = gameId;
    }

    @Override
    public String getName() {
        return inner.getName();
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d) {
        return chooseAction(gs, d, AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        if (gs.isInit() && gs.getCurrentPhase() != null && gs.getTurnNumber() >= 1
                && gs.getGame() instanceof DefaultLotroGame game && !GameCopier.isCopy(game)) {
            String id = gameId.get();
            Integer before = id == null ? null : STARTED.put(id, gs.getTurnNumber());
            // the first question of a turn, to either player
            if (id != null && (before == null || before != gs.getTurnNumber()) && BotRandom.current().nextDouble() < rate) {
                Random previous = BotRandom.current();
                try {
                    measure(game, id);
                } catch (RuntimeException e) {
                    // a board that cannot be copied or played is left out
                } finally {
                    BotRandom.use(previous);
                }
            }
        }
        return inner.chooseAction(gs, d, legality);
    }

    private record Change(String name, String player, Consumer<GameState> change) {
    }

    private void measure(DefaultLotroGame live, String id) {
        DefaultLotroGame base = copier.copy(live);
        GameState gs = base.getGameState();
        Random pick = new Random(BotRandom.current().nextLong());
        long seeds = pick.nextLong();
        List<Change> changes = new ArrayList<>();
        String mover = gs.getCurrentPlayerId();
        for (String p : gs.getPlayerOrder().getAllPlayers()) {
            PhysicalCard rb = gs.getRingBearer(p);
            if (rb == null)
                continue;
            int rbId = rb.getCardId();
            if (base.getModifiersQuerying().getVitality(base, rb) >= 2)
                changes.add(new Change("rbWound", p, g -> g.addWound(g.findCardById(rbId))));
            if (base.getModifiersQuerying().getResistance(base, rb) >= 2)
                changes.add(new Change("burden", p, g -> g.addTokens(g.findCardById(rbId), Token.BURDEN, 1)));
            List<Integer> others = new ArrayList<>();
            for (PhysicalCard card : gs.getInPlay())
                if (p.equals(card.getOwner()) && card != rb && card.getBlueprint().getCardType() == CardType.COMPANION
                        && base.getModifiersQuerying().getVitality(base, card) >= 2)
                    others.add(card.getCardId());
            if (!others.isEmpty()) {
                int one = others.get(pick.nextInt(others.size()));
                changes.add(new Change("wound", p, g -> g.addWound(g.findCardById(one))));
            }
        }
        if (mover != null)
            changes.add(new Change("twilight2", mover, g -> g.addTwilight(2)));
        Map<String, double[]> facts = new HashMap<>();
        for (String p : gs.getPlayerOrder().getAllPlayers())
            facts.put(p, CouncilJudge.read(base, p));
        for (int round = 0; round < rounds; round++) {
            long seed = seeds + round * 0x9E3779B97F4A7C15L;
            String asItIs = playOut(base, null, seed);
            if (asItIs == null)
                continue;
            for (Change c : changes) {
                String changed = playOut(base, c.change(), seed);
                if (changed == null)
                    continue;
                double[] r = facts.get(c.player());
                int fp = CouncilJudge.CONTEXT.length, harm = r.length - CouncilJudge.HARM.length;
                String line = id + "\t" + gs.getTurnNumber() + "\t" + c.name() + "\t" + (c.player().equals(mover) ? 1 : 0)
                        + "\t" + round + "\t" + (asItIs.equals(c.player()) ? 1 : 0) + "\t" + (changed.equals(c.player()) ? 1 : 0)
                        + "\t" + (int) r[fp] + "\t" + (int) r[fp + 1] + "\t" + (int) r[fp + 3] + "\t" + (int) r[fp + 11]
                        + "\t" + (int) r[harm] + "\t" + (int) r[harm + 1];
                synchronized (out) {
                    out.println(line);
                }
            }
        }
    }

    /** The copy played to its end, with {@code change} made first if there is one: who won, or null. */
    private String playOut(DefaultLotroGame base, Consumer<GameState> change, long seed) {
        BotRandom.use(new Random(seed ^ 0x5DEECE66DL));
        DefaultLotroGame copy = copier.copy(base);
        GameState gs = copy.getGameState();
        gs.setDeckShuffler(null);
        gs.setRandomSeed(seed);
        for (String p : gs.getPlayerOrder().getAllPlayers())
            gs.shuffleDeck(p);
        if (change != null)
            change.accept(gs);
        var feedback = GameCopier.feedback(copy);
        Map<String, BotPlayer> bots = new HashMap<>();
        for (String p : gs.getPlayerOrder().getAllPlayers())
            bots.put(p, policy.apply(p));
        for (int step = 0; step < MAX_STEPS; step++) {
            if (copy.isFinished())
                return copy.getWinnerPlayerId();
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
            try {
                BotDecisionFallback.decide(copy, who, next, a);
            } catch (Exception e) {
                return null;
            }
            copy.carryOutPendingActionsUntilDecisionNeeded();
        }
        return null;
    }
}
