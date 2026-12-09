package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.BotRandom;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;
import com.gempukku.lotro.logic.decisions.CardActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.function.Supplier;

/**
 * An audit of what a bot does and does not do, by experiment: in each game, each class of action (a phase, playing a
 * card or using one on the table, the kind of card: "FELLOWSHIP use SITE") is by a toss either left to the wrapped bot,
 * forced (taken whenever offered, once a turn for each card) or forbidden (struck from what the wrapped bot is offered).
 * <p>
 * The tosses are independent of each other and of the board, so over many games the games won with a class forced,
 * forbidden and left alone differ by that class alone (scripts/audit_fit.py): what the wrapped bot gains or loses by
 * how it treats that class today. A class it never takes whose forcing wins games is a hole in what it can do; a
 * class it always takes whose forbidding costs nothing is a habit worth nothing.
 * <p>
 * {@code audit[kind]?classes=<file>&rate=0.1}: the classes, one a line as "PHASE verb TYPE" (shape.ActionTally prints
 * them); {@code rate} the chance of each of forcing and forbidding, per class per game. -Dshape.audit=&lt;file&gt; gets a
 * line a game for each player (game, player, a digit a class: 0 left, 1 forced, 2 forbidden) and a line for each time
 * the wrapped bot's answer was changed.
 * <p>
 * {@code patch[kind]?force=MANEUVER.play.EVENT,...&forbid=SKIRMISH.use.THE_ONE_RING}: no tosses; the classes named are
 * forced or forbidden in every game. What an audit finds can be held to, and what it predicted checked.
 */
public final class Audit implements BotPlayer, ReadsLiveGame {
    private static final PrintWriter OUT = open(System.getProperty("shape.audit"));
    private static final Map<String, List<String>> CLASSES = new ConcurrentHashMap<>();

    private final BotPlayer inner;
    private final List<String> classes;
    private final double rate;
    private final boolean patch;
    private final Supplier<String> gameId;
    private int[] arms;
    private final Set<String> forced = new HashSet<>();
    private int forcedTurn = -1;

    public Audit(BotPlayer inner, Map<String, String> options, Supplier<String> gameId) {
        this.inner = inner;
        this.gameId = gameId;
        if (!options.containsKey("classes")) {
            // patch[kind]?force=MANEUVER.play.EVENT,FELLOWSHIP.use.SITE&forbid=SKIRMISH.use.THE_ONE_RING: no tosses,
            // the classes named are forced or forbidden in every game (what an audit found, held to)
            classes = new ArrayList<>();
            List<Integer> fixed = new ArrayList<>();
            for (int arm = 1; arm <= 2; arm++)
                for (String c : options.getOrDefault(arm == 1 ? "force" : "forbid", "").split(","))
                    if (!c.isBlank()) {
                        classes.add(c.trim().replace('.', ' '));
                        fixed.add(arm);
                    }
            arms = fixed.stream().mapToInt(Integer::intValue).toArray();
            rate = 0;
            patch = true;
            return;
        }
        patch = false;
        classes = CLASSES.computeIfAbsent(options.get("classes"), file -> {
            try {
                List<String> out = new ArrayList<>();
                for (String line : Files.readAllLines(Path.of(file)))
                    if (!line.isBlank() && !line.startsWith("#"))
                        out.add(String.join(" ", line.trim().split("\\s+")));
                return out;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        rate = Double.parseDouble(options.getOrDefault("rate", "0.1"));
    }

    private static PrintWriter open(String path) {
        try {
            return path == null ? null : new PrintWriter(new java.io.BufferedWriter(new java.io.FileWriter(path, true)), true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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

    private void write(String line) {
        if (OUT != null && !patch)
            synchronized (OUT) {
                OUT.println(line);
            }
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        if (arms == null) {
            arms = new int[classes.size()];
            StringBuilder line = new StringBuilder(gameId.get() + "\t" + getName() + "\t");
            for (int i = 0; i < arms.length; i++) {
                double toss = BotRandom.current().nextDouble();
                arms[i] = toss < rate ? 1 : toss < 2 * rate ? 2 : 0;
                line.append(arms[i]);
            }
            write(line.toString());
        }
        if (d.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE || !gs.isInit() || gs.getCurrentPhase() == null)
            return inner.chooseAction(gs, d, legality);
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), cards = p.getOrDefault("cardId", new String[0]),
                texts = p.getOrDefault("actionText", new String[0]), blueprints = p.getOrDefault("blueprintId", new String[0]);
        if (gs.getTurnNumber() != forcedTurn) {
            forcedTurn = gs.getTurnNumber();
            forced.clear();
        }
        int n = Math.min(ids.length, Math.min(cards.length, texts.length));
        int[] arm = new int[n], cls = new int[n];
        boolean anyForbidden = false;
        for (int i = 0; i < n; i++) {
            cls[i] = -1;
            PhysicalCard card;
            try {
                card = gs.findCardById(Integer.parseInt(cards[i]));
            } catch (NumberFormatException e) {
                continue;
            }
            if (card == null)
                continue;
            cls[i] = classes.indexOf(gs.getCurrentPhase() + " " + (texts[i].startsWith("Play") ? "play" : "use") + " " + card.getBlueprint().getCardType());
            arm[i] = cls[i] < 0 ? 0 : arms[cls[i]];
            anyForbidden |= arm[i] == 2;
        }
        // forced: the first such action not yet forced this turn for its card
        for (int i = 0; i < n; i++)
            if (arm[i] == 1 && forced.add(gs.getCurrentPhase() + ":" + cards[i] + ":" + texts[i])) {
                write(gameId.get() + "\t" + getName() + "\t" + cls[i] + "\t1");
                return ids[i];
            }
        if (!anyForbidden || blueprints.length < n)
            return inner.chooseAction(gs, d, legality);
        // forbidden: the wrapped bot is asked with those actions struck out
        List<String> keptCards = new ArrayList<>(), keptBlueprints = new ArrayList<>(), keptTexts = new ArrayList<>();
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i < n; i++)
            if (arm[i] != 2) {
                kept.add(i);
                keptCards.add(cards[i]);
                keptBlueprints.add(blueprints[i]);
                keptTexts.add(texts[i]);
            }
        for (int i = 0; i < n; i++)
            if (arm[i] == 2 && forced.add("forbidden:" + gs.getCurrentPhase() + ":" + cards[i] + ":" + texts[i]))
                write(gameId.get() + "\t" + getName() + "\t" + cls[i] + "\t2");
        if (kept.isEmpty())
            return "";
        AwaitingDecision filtered = new CardActionSelectionDecision(d.getAwaitingDecisionId(), d.getText(), keptCards, keptBlueprints, keptTexts) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
            }
        };
        String answer = inner.chooseAction(gs, filtered, legality);
        if (answer == null || answer.isEmpty())
            return "";
        try {
            return ids[kept.get(Integer.parseInt(answer))];
        } catch (RuntimeException e) {
            return "";
        }
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
