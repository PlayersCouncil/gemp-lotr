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
import java.util.Arrays;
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
 * Each advocate is a weighted sum of what it reads off the board; the driver's weights follow a law in the lead,
 * the turn and how far along the game is (or, in older files, a table by race, stage and turn). All of it is fitted
 * to finished games (scripts/council_fit.py) and read from a file, so the numbers can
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
    /**
     * The driver's law, where the file has one (and then the table is not used): how much the Free Peoples advocate
     * counts, how much the Shadow one, and the offset, each as a weight on every one of {@link #lawTerms}.
     */
    private final double[][] law;
    /** What each advocate makes of the dangers in {@link #cliffs}, where the file has them. */
    private final double[] fpCliffs, shadowCliffs;

    /** The race, where the file has one (and then it, not the advocates and the driver, gives the chance of winning). */
    private final Race race;

    /**
     * A chance of winning worked out, not fitted to who won (scripts/race_fit.py). Each fellowship is lost in a turn
     * with a chance that goes by the site it moves to, the turns it has had and how it stands as the turn opens (the
     * hazard), and stands a turn later as the attrition says; the two are carried turn by turn to site 9 and the
     * chances multiplied out. What is fitted is local, a turn at a time, with the rules' signs held on the hazard.
     */
    static final class Race {
        /** How many numbers say how a fellowship stands: both briefs give them after the site, in this order. */
        static final int STAND = 11;
        final double[] siteBias, weights, mean, scale, attMean, low, high, extraWeights, extraMean, extraScale;
        final double turnSlope, ownShift;
        final double[][] siteOffset, turnOffset, matrix;

        Race(JSONObject o) {
            JSONObject h = o.getJSONObject("hazard"), a = o.getJSONObject("attrition");
            siteBias = doubles(h.getJSONArray("siteBias"));
            weights = doubles(h.getJSONArray("weights"));
            mean = doubles(h.getJSONArray("mean"));
            scale = doubles(h.getJSONArray("scale"));
            turnSlope = h.getDoubleValue("turnSlope");
            ownShift = h.containsKey("ownShift") ? h.getDoubleValue("ownShift") : 0;
            extraWeights = h.containsKey("extraWeights") ? doubles(h.getJSONArray("extraWeights")) : new double[0];
            extraMean = h.containsKey("extraMean") ? doubles(h.getJSONArray("extraMean")) : new double[0];
            extraScale = h.containsKey("extraScale") ? doubles(h.getJSONArray("extraScale")) : new double[0];
            siteOffset = rows(a.getJSONArray("siteOffset"));
            turnOffset = rows(a.getJSONArray("turnOffset"));
            matrix = rows(a.getJSONArray("matrix"));
            attMean = doubles(a.getJSONArray("mean"));
            low = doubles(a.getJSONArray("low"));
            high = doubles(a.getJSONArray("high"));
            if (weights.length != STAND || siteBias.length != 8 || matrix.length != STAND)
                throw new IllegalArgumentException("race does not fit this build's briefs");
        }

        private static double[][] rows(JSONArray a) {
            double[][] out = new double[a.size()][];
            for (int i = 0; i < out.length; i++)
                out[i] = doubles(a.getJSONArray(i));
            return out;
        }

        /** Which of its own turns a player is on at a game turn: the first player's are 1, 3, 5 ..., the second's 2, 4 ... */
        static int ownTurn(int turn) {
            return (turn + 1) / 2;
        }

        /** {@code extra}: what is known to be in hand for that turn (race_fit.py's EXTRA; NaN where not known), or null. */
        double hazard(int site, int k, double[] stand, double[] extra, boolean own) {
            double z = siteBias[Math.min(Math.max(site + 1, 2), 9) - 2] + turnSlope * (Math.min(k, 9) - 4) / 2.0;
            if (own)
                z += ownShift; // the bot this judge is for plays its Free Peoples side better or worse than its opponents do
            for (int i = 0; i < STAND; i++)
                z += weights[i] * (stand[i] - mean[i]) / scale[i];
            if (extra != null)
                for (int i = 0; i < extraWeights.length; i++)
                    if (!Double.isNaN(extra[i]))
                        z += extraWeights[i] * (extra[i] - extraMean[i]) / extraScale[i];
            return 1 / (1 + Math.exp(-z));
        }

        double[] carry(int site, int k, double[] stand) {
            double[] s = siteOffset[Math.min(Math.max(site + 1, 2), 9) - 2], t = turnOffset[Math.min(Math.max(k, 1), 8) - 1];
            double[] next = new double[STAND];
            for (int i = 0; i < STAND; i++) {
                double v = s[i] + t[i];
                for (int j = 0; j < STAND; j++)
                    v += matrix[i][j] * (stand[j] - attMean[j]);
                next[i] = Math.min(Math.max(v, low[i]), high[i]);
            }
            return next;
        }

        /** {the chance this player wins, the chance its fellowship comes through every turn played, the same for the opponent's}. */
        double[] run(double[] read) {
            int fp = CONTEXT.length, sh = fp + FREE_PEOPLES.length;
            int[] site = {(int) read[fp], (int) read[sh]};
            double[][] stand = {Arrays.copyOfRange(read, fp + 1, fp + 1 + STAND), Arrays.copyOfRange(read, sh + 1, sh + 1 + STAND)};
            int mover = read[0] == 1 ? 0 : 1, turn = (int) read[1];
            int[] k = new int[2];
            k[mover] = ownTurn(turn);
            k[1 - mover] = ownTurn(turn + 1);
            double alive = 1, win = 0;
            double[] through = {1, 1};
            // What this player knows to be in hand for each fellowship's next turn: its own Free Peoples cards for its
            // own, its Shadow cards for the opponent's, and the Shadow cards each has in play. Not after that turn.
            double nan = Double.NaN;
            double[][] extra = {{read[fp + 12], read[fp + 13], nan, nan, read[fp + 16]},
                    {nan, nan, read[sh + 13], read[sh + 14], read[sh + 17]}};
            for (int step = 0; step < 18 && alive > 0; step++) {
                double h = hazard(site[mover], k[mover], stand[mover], extra[mover], mover == 0);
                extra[mover] = null;
                if (mover == 1)
                    win += alive * h;
                alive *= 1 - h;
                through[mover] *= 1 - h;
                if (site[mover] + 1 >= 9) {
                    if (mover == 0)
                        win += alive;
                    alive = 0;
                    break;
                }
                stand[mover] = carry(site[mover], k[mover], stand[mover]);
                site[mover]++;
                k[mover]++;
                mover = 1 - mover;
            }
            return new double[]{win + 0.5 * alive, through[0], through[1]};
        }
    }

    private CouncilJudge(JSONObject file) {
        race = file.containsKey("race") ? new Race(file.getJSONObject("race")) : null;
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
        JSONArray lawRows = file.getJSONArray("driverLaw");
        law = lawRows == null ? null : new double[][]{doubles(lawRows.getJSONArray(0)), doubles(lawRows.getJSONArray(1)),
                doubles(lawRows.getJSONArray(2))};
        fpCliffs = file.containsKey("freePeoplesCliffs") ? doubles(file.getJSONArray("freePeoplesCliffs")) : null;
        shadowCliffs = file.containsKey("shadowCliffs") ? doubles(file.getJSONArray("shadowCliffs")) : null;
        if (fpWeights.length != FREE_PEOPLES.length || shadowWeights.length != SHADOW.length
                || driver.length != BUCKETS || mean.length != FREE_PEOPLES.length + SHADOW.length
                || (law != null && (law[0].length != LAW_TERMS || law[1].length != LAW_TERMS || law[2].length != LAW_TERMS))
                || (fpCliffs != null && fpCliffs.length != CLIFFS) || (shadowCliffs != null && shadowCliffs.length != CLIFFS))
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
        if (race != null) {
            // the race: as "advocates", the chance each fellowship comes through, this player's and (against) the other's
            double[] r = race.run(read);
            return new Opinion(r[1], 1 - r[2], 1, 1, r[0]);
        }
        int fp = CONTEXT.length, sh = fp + FREE_PEOPLES.length;
        double a = fpBias, b = shadowBias;
        for (int i = 0; i < fpWeights.length; i++)
            a += fpWeights[i] * (read[fp + i] - mean[i]) / scale[i];
        for (int i = 0; i < shadowWeights.length; i++)
            b += shadowWeights[i] * (read[sh + i] - mean[fpWeights.length + i]) / scale[fpWeights.length + i];
        if (fpCliffs != null)
            a += dot(fpCliffs, cliffs(read[fp + 1], read[fp + 2], read[fp + 3]));
        if (shadowCliffs != null)
            b += dot(shadowCliffs, cliffs(read[sh + 1], read[sh + 2], read[sh + 3]));
        double[] d = law == null ? driver[bucket(read)] : driven(read);
        return new Opinion(a, b, d[0], d[1], 1 / (1 + Math.exp(-(d[0] * a + d[1] * b + d[2]))));
    }

    /** How many numbers {@link #cliffs} gives. */
    public static final int CLIFFS = 6;

    /**
     * A fellowship's dangers that do not grow evenly: a Ring-bearer near corruption or near death, and a fellowship
     * down to its last companions. From the Ring-bearer's vitality and resistance and the number of companions: how
     * far resistance is under 4, whether it is 2 or less, how far vitality is under 3, whether it is 1 or less, how
     * far the companions are under 3, whether there is one or none.
     */
    public static double[] cliffs(double rbVitality, double rbResistance, double companions) {
        return new double[]{Math.max(0, 4 - rbResistance), rbResistance <= 2 ? 1 : 0, Math.max(0, 3 - rbVitality),
                rbVitality <= 1 ? 1 : 0, Math.max(0, 3 - companions), companions <= 1 ? 1 : 0};
    }

    /** How many numbers {@link #lawTerms} gives. */
    public static final int LAW_TERMS = 6;

    /**
     * What the driver's law goes by: 1, this player's lead on the site path (no more than three either way), whether
     * it is this player's own turn, how far along the path the leader is (-1 at site 1, +1 at site 9), and the lead
     * and the distance again on this player's own turn alone (so each turn has its own slopes).
     */
    public static double[] lawTerms(double[] read) {
        double lead = Math.max(-3, Math.min(3, read[3] - read[4])), far = (Math.max(read[3], read[4]) - 5) / 4;
        return new double[]{1, lead, read[0], far, lead * read[0], far * read[0]};
    }

    private double[] driven(double[] read) {
        double[] t = lawTerms(read);
        return new double[]{dot(law[0], t), dot(law[1], t), dot(law[2], t)};
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++)
            sum += a[i] * b[i];
        return sum;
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

    /**
     * The council's opinion of recorded boards: {@code CouncilJudge <council file> < positions.tsv} prints, for each
     * line CouncilRecorder wrote, the game, the player, the phase, both advocates' scores and the chance of winning.
     */
    public static void main(String[] args) throws IOException {
        CouncilJudge judge = load(Path.of(args[0]));
        java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in));
        for (String line; (line = in.readLine()) != null; ) {
            String[] f = line.split("\t");
            if (f.length != 3 + CONTEXT.length + FREE_PEOPLES.length + SHADOW.length)
                continue;
            double[] read = new double[f.length - 3];
            for (int i = 0; i < read.length; i++)
                read[i] = Double.parseDouble(f[i + 3]);
            Opinion o = judge.opinion(read);
            System.out.printf(java.util.Locale.ROOT, "%s\t%s\t%s\t%.5f\t%.5f\t%.5f%n", f[0], f[1], f[2], o.freePeoples(), o.shadow(), o.value());
        }
    }

    public static List<String> names() {
        List<String> all = new ArrayList<>(List.of(CONTEXT));
        all.addAll(List.of(FREE_PEOPLES));
        all.addAll(List.of(SHADOW));
        return all;
    }
}
