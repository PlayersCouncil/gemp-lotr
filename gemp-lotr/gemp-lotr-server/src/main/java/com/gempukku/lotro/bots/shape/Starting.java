package com.gempukku.lotro.bots.shape;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.game.LotroCardBlueprint;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot whose starting fellowship is chosen by a rule, whatever the bot it wraps would start.
 * <p>
 * Measured on 2026-12-09 (SHAPE-NOTES.md): the shipped bot starts 87% of its games on the decks people play with
 * Frodo and one companion; people start with Frodo and two in six games of ten, and spend all four twilight in
 * nine of ten. Every turn after is played with the fellowship that choice left.
 * <p>
 * {@code by=count}: the most companions four twilight buys, the stronger of equals. {@code by=<file>}: the likeliest
 * start by what people do (scripts/start_people.py: how often each companion is started by the decks that could, and
 * how much of the four twilight people leave unspent), a companion the file does not know taken at its average.
 * Each time the game asks for the next character the best whole fellowship still open is worked out afresh and one
 * of its members is named; DONE when it is empty.
 */
public final class Starting implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong asked = new AtomicLong(), changed = new AtomicLong();
    private static final Map<String, JSONObject> TABLES = new java.util.concurrent.ConcurrentHashMap<>();

    private final BotPlayer inner;
    private final JSONObject table; // null: by count

    public Starting(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        String by = options.getOrDefault("by", "count");
        table = by.equals("count") ? null : TABLES.computeIfAbsent(by, file -> {
            try {
                return JSON.parseObject(Files.readString(Path.of(file)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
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

    private record Option(String cardId, String title, int cost, int strength, boolean unique) {
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        String own = inner.chooseAction(gs, d, legality);
        if (d.getDecisionType() != AwaitingDecisionType.ARBITRARY_CARDS || d.getText() == null
                || !d.getText().startsWith("Starting fellowship - Choose next character"))
            return own;
        String[] ids = d.getDecisionParameters().get("cardId"), blueprints = d.getDecisionParameters().get("blueprintId");
        if (ids == null || blueprints == null || ids.length == 0)
            return own;
        Map<String, LotroCardBlueprint> known = new HashMap<>();
        for (PhysicalCard c : gs.getDeck(getName()))
            known.putIfAbsent(c.getBlueprintId(), c.getBlueprint());
        List<Option> options = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < ids.length; i++) {
            LotroCardBlueprint b = known.get(blueprints[i]);
            if (b == null)
                return own; // a card the deck does not show: left to the wrapped bot
            if (seen.add(blueprints[i]))
                options.add(new Option(ids[i], b.getTitle(), b.getTwilightCost(), b.getStrength(), b.isUnique()));
        }
        if (options.size() > 16)
            options = options.subList(0, 16);
        int spent = gs.getTwilightPool(), n = options.size(), best = 0;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int set = 0; set < 1 << n; set++) {
            int cost = spent, strength = 0, count = 0;
            boolean legal = true;
            Set<String> titles = new HashSet<>();
            for (int i = 0; i < n && legal; i++)
                if ((set >> i & 1) != 0) {
                    Option o = options.get(i);
                    cost += o.cost;
                    strength += o.strength;
                    count++;
                    legal = cost <= 4 && (titles.add(o.title) || !o.unique);
                }
            if (!legal)
                continue;
            double score;
            if (table == null)
                score = count * 100 + strength;
            else {
                score = Math.log(table.getJSONArray("cost").getDoubleValue(Math.min(cost, 4)));
                double fallback = table.getDoubleValue("default");
                JSONObject rate = table.getJSONObject("rate");
                Set<String> counted = new HashSet<>();
                for (int i = 0; i < n; i++) {
                    Option o = options.get(i);
                    boolean in = (set >> i & 1) != 0;
                    if (!in && (titles.contains(o.title) || !counted.add(o.title)))
                        continue; // another printing of a companion that is in, or one already counted as left out
                    double r = Math.min(Math.max(rate.containsKey(o.title) ? rate.getDoubleValue(o.title) : fallback, 0.01), 0.99);
                    score += Math.log(in ? r : 1 - r);
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = set;
            }
        }
        String answer = "";
        int cheapest = Integer.MAX_VALUE;
        for (int i = 0; i < n; i++)
            if ((best >> i & 1) != 0 && options.get(i).cost < cheapest) {
                // the dearest last: a companion that needs another spotted finds it already there more often
                cheapest = options.get(i).cost;
                answer = options.get(i).cardId;
            }
        asked.incrementAndGet();
        if (!answer.equals(own == null ? "" : own))
            changed.incrementAndGet();
        return answer;
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
