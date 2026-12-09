package com.gempukku.lotro.bots.council;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.common.Zone;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.game.state.LotroGame;
import com.gempukku.lotro.logic.modifiers.ModifiersQuerying;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * How good a board is for one player, as a council of three would put it.
 * <p>
 * LotR is two games at once: each player runs a fellowship down the site path, and each plays Shadow against the
 * other's. So the council has two advocates and a driver:
 * <ul>
 * <li>The <b>Free Peoples advocate</b> only ever argues for this player's own fellowship: how far along it is, how
 *     healthy, what it holds to keep going, what stands against it on the table.</li>
 * <li>The <b>Shadow advocate</b> only ever argues for stopping the other fellowship: how far along and how healthy
 *     that one is, and what this player holds and has in play to throw at it.</li>
 * <li>The <b>driver</b> decides how much each advocate counts right now, from the race (who is ahead on the site
 *     path, and by how much), how far the game has gone, and whose turn it is. Far behind, the Shadow advocate is
 *     listened to even on this player's own turn; far ahead, the Free Peoples advocate even on the opponent's.</li>
 * </ul>
 * Each advocate is a weighted sum of what it reads off the board; the driver's weights are a table by race, stage
 * and turn. All of it is fitted to finished games (scripts/council_fit.py) and read from a file, so the numbers can
 * be looked at, argued with and changed by hand.
 * <p>
 * Only what this player could see at a table is read: the board, the piles' sizes, this player's own hand. The
 * opponent's hand is a count.
 */
public final class CouncilJudge {
    /** What the driver reads, in order. */
    public static final String[] CONTEXT = {"myTurn", "turn", "twilight", "mySite", "oppSite", "myDeck", "oppDeck", "oppHand"};

    /** The Free Peoples advocate's brief: this player's fellowship, and what faces it. */
    public static final String[] FREE_PEOPLES = {
            "site", "rbVitality", "rbResistance", "companions", "strength", "vitality", "exhausted", "allies",
            "attached", "dead", "threats", "burdens",
            "fpHand", "companionsInHand",
            "oppMinionsInPlay", "oppMinionStrengthInPlay", "oppShadowSupport",
    };

    /** The Shadow advocate's brief: the other fellowship, and what this player has against it. */
    public static final String[] SHADOW = {
            "oppSite", "oppRbVitality", "oppRbResistance", "oppCompanions", "oppStrength", "oppVitality",
            "oppExhausted", "oppAllies", "oppAttached", "oppDead", "oppThreats", "oppBurdens",
            "shadowHand", "minionsInHand", "minionStrengthInHand",
            "minionsInPlay", "minionStrengthInPlay", "shadowSupport",
    };

    private static final int FELLOWSHIP = 12, SHADOW_IN_PLAY = 3;

    /** Everything the council reads for {@code me}: {@link #CONTEXT}, then {@link #FREE_PEOPLES}, then {@link #SHADOW}. */
    public static double[] read(LotroGame game, String me) {
        GameState gs = game.getGameState();
        String opp = opponent(gs, me);
        double[] out = new double[CONTEXT.length + FREE_PEOPLES.length + SHADOW.length];
        out[0] = me.equals(gs.getCurrentPlayerId()) ? 1 : 0;
        out[1] = gs.getTurnNumber();
        out[2] = gs.getTwilightPool();
        out[3] = gs.getPlayerPosition(me);
        out[4] = opp == null ? 0 : gs.getPlayerPosition(opp);
        out[5] = gs.getDeck(me).size();
        out[6] = opp == null ? 0 : gs.getDeck(opp).size();
        out[7] = opp == null ? 0 : gs.getHand(opp).size();
        int fp = CONTEXT.length, sh = fp + FREE_PEOPLES.length;
        fellowship(game, me, out, fp);
        ownHand(gs, me, out, fp + FELLOWSHIP, sh + FELLOWSHIP);
        if (opp != null) {
            shadowInPlay(game, opp, out, fp + FELLOWSHIP + 2);
            fellowship(game, opp, out, sh);
        }
        shadowInPlay(game, me, out, sh + FELLOWSHIP + 3);
        return out;
    }

    /** One player's fellowship as anyone at the table sees it: twelve numbers from {@code at}. */
    private static void fellowship(LotroGame game, String player, double[] out, int at) {
        GameState gs = game.getGameState();
        ModifiersQuerying q = game.getModifiersQuerying();
        out[at] = gs.getPlayerPosition(player);
        PhysicalCard rb = gs.getRingBearer(player);
        if (rb != null && rb.getZone() != null && rb.getZone().isInPlay()) {
            out[at + 1] = q.getVitality(game, rb);
            out[at + 2] = Math.max(0, q.getResistance(game, rb));
        }
        for (PhysicalCard card : gs.getInPlay()) {
            if (!player.equals(card.getOwner()))
                continue;
            CardType type = card.getBlueprint().getCardType();
            if (type == CardType.COMPANION) {
                out[at + 3]++;
                out[at + 4] += q.getStrength(game, card);
                int vitality = q.getVitality(game, card);
                out[at + 5] += vitality;
                if (vitality <= 1)
                    out[at + 6]++;
            } else if (type == CardType.ALLY) {
                out[at + 7]++;
            } else if (card.getBlueprint().getSide() == Side.FREE_PEOPLE && card.getZone() == Zone.ATTACHED) {
                out[at + 8]++;
            }
        }
        for (PhysicalCard card : gs.getDeadPile(player))
            if (card.getBlueprint().getCardType() == CardType.COMPANION)
                out[at + 9]++;
        out[at + 10] = gs.getPlayerThreats(player);
        out[at + 11] = rb == null ? 0 : gs.getPlayerBurdens(player);
    }

    /** This player's own hand: two numbers for the Free Peoples advocate, three for the Shadow advocate. */
    private static void ownHand(GameState gs, String me, double[] out, int fpAt, int shadowAt) {
        for (PhysicalCard card : gs.getHand(me)) {
            if (card.getBlueprint().getSide() == Side.FREE_PEOPLE) {
                out[fpAt]++;
                if (card.getBlueprint().getCardType() == CardType.COMPANION)
                    out[fpAt + 1]++;
            } else if (card.getBlueprint().getSide() == Side.SHADOW) {
                out[shadowAt]++;
                if (card.getBlueprint().getCardType() == CardType.MINION) {
                    out[shadowAt + 1]++;
                    out[shadowAt + 2] += card.getBlueprint().getStrength();
                }
            }
        }
    }

    /** The Shadow cards {@code player} has in play: minions, their strength, and the rest. */
    private static void shadowInPlay(LotroGame game, String player, double[] out, int at) {
        ModifiersQuerying q = game.getModifiersQuerying();
        for (PhysicalCard card : game.getGameState().getInPlay()) {
            if (!player.equals(card.getOwner()) || card.getBlueprint().getSide() != Side.SHADOW)
                continue;
            if (card.getBlueprint().getCardType() == CardType.MINION) {
                out[at]++;
                out[at + 1] += q.getStrength(game, card);
            } else {
                out[at + 2]++;
            }
        }
    }

    static String opponent(GameState gs, String player) {
        for (String p : gs.getPlayerOrder().getAllPlayers())
            if (!p.equals(player))
                return p;
        return null;
    }

    // ---- the fitted council ----

    private final double[] fpWeights, shadowWeights, mean, scale;
    private final double fpBias, shadowBias;
    /** The driver's table: [bucket][how much the Free Peoples advocate counts, how much the Shadow one, offset]. */
    private final double[][] driver;

    private CouncilJudge(JSONObject file) {
        fpWeights = doubles(file.getJSONArray("freePeoples"));
        shadowWeights = doubles(file.getJSONArray("shadow"));
        mean = doubles(file.getJSONArray("mean"));
        scale = doubles(file.getJSONArray("scale"));
        fpBias = file.getDoubleValue("freePeoplesBias");
        shadowBias = file.getDoubleValue("shadowBias");
        JSONArray rows = file.getJSONArray("driver");
        driver = new double[rows.size()][];
        for (int i = 0; i < driver.length; i++)
            driver[i] = doubles(rows.getJSONArray(i));
        if (fpWeights.length != FREE_PEOPLES.length || shadowWeights.length != SHADOW.length
                || driver.length != BUCKETS || mean.length != FREE_PEOPLES.length + SHADOW.length)
            throw new IllegalArgumentException("council file does not fit this build's briefs");
    }

    public static CouncilJudge load(Path file) {
        try {
            return new CouncilJudge(JSON.parseObject(Files.readString(file)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What the council said of a board, for showing as well as for choosing. */
    public record Opinion(double freePeoples, double shadow, double fpCounts, double shadowCounts, double value) {
    }

    /** Race buckets: 3+ behind, 1-2 behind, level, 1-2 ahead, 3+ ahead. Stages: sites 1-3, 4-6, 7-9 (the leader's). */
    public static final int BUCKETS = 5 * 3 * 2;

    public static int bucket(double[] read) {
        int lead = (int) (read[3] - read[4]);
        int race = lead <= -3 ? 0 : lead < 0 ? 1 : lead == 0 ? 2 : lead < 3 ? 3 : 4;
        int far = (int) Math.max(read[3], read[4]);
        int stage = far <= 3 ? 0 : far <= 6 ? 1 : 2;
        return (race * 3 + stage) * 2 + (int) read[0];
    }

    /** The council's opinion of the board {@link #read} read: the chance this player wins from here, and why. */
    public Opinion opinion(double[] read) {
        int fp = CONTEXT.length, sh = fp + FREE_PEOPLES.length;
        double a = fpBias, b = shadowBias;
        for (int i = 0; i < fpWeights.length; i++)
            a += fpWeights[i] * (read[fp + i] - mean[i]) / scale[i];
        for (int i = 0; i < shadowWeights.length; i++)
            b += shadowWeights[i] * (read[sh + i] - mean[fpWeights.length + i]) / scale[fpWeights.length + i];
        double[] d = driver[bucket(read)];
        return new Opinion(a, b, d[0], d[1], 1 / (1 + Math.exp(-(d[0] * a + d[1] * b + d[2]))));
    }

    public double value(LotroGame game, String me) {
        return opinion(read(game, me)).value();
    }

    private static double[] doubles(JSONArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++)
            out[i] = a.getDoubleValue(i);
        return out;
    }

    public static List<String> names() {
        List<String> all = new ArrayList<>(List.of(CONTEXT));
        all.addAll(List.of(FREE_PEOPLES));
        all.addAll(List.of(SHADOW));
        return all;
    }
}
