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

    /**
     * Read after the briefs, in order: harm done in this game. The wounds on this player's Ring-bearer and on the
     * other companions (for the Free Peoples advocate), and the same of the opponent's (for the Shadow advocate).
     * A brief's "vitality" is what is left, which differs from deck to deck before a wound is taken (a fellowship of
     * hobbits has more of it than one of dwarves, and the decks that win are not the ones with most); a wound is
     * harm whatever the deck. A file without weights for these ("freePeoplesHarm", "shadowHarm") does not read them.
     */
    public static final String[] HARM = {"rbWounds", "wounds", "oppRbWounds", "oppWounds"};

    private static final int FELLOWSHIP = 12, SHADOW_IN_PLAY = 3;

    /** Everything the council reads for {@code me}: {@link #CONTEXT}, then {@link #FREE_PEOPLES}, then {@link #SHADOW}. */
    public static double[] read(LotroGame game, String me) {
        GameState gs = game.getGameState();
        String opp = opponent(gs, me);
        double[] out = new double[CONTEXT.length + FREE_PEOPLES.length + SHADOW.length + HARM.length];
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
        int harm = sh + SHADOW.length;
        wounds(gs, me, out, harm);
        if (opp != null)
            wounds(gs, opp, out, harm + 2);
        return out;
    }

    /**
     * The places a card can be for the council to know it by name, as {@code me} sees the table: this player's own
     * Free Peoples cards in play (F), the Free Peoples cards in this player's hand (HF) and the Shadow cards in it
     * (HS), this player's Shadow cards in play (S), and the opponent's Free Peoples cards (f) and Shadow cards (s)
     * in play.
     */
    public static final String[] PLACES = {"F", "HF", "HS", "S", "f", "s"};

    /** Where {@code card} is among {@link #PLACES} for {@code me}, or -1 if it is nowhere the council reads. */
    private static int place(PhysicalCard card, String me, boolean inHand) {
        Side side = card.getBlueprint().getSide();
        if (side == null)
            return -1; // sites, the Ring
        boolean mine = me.equals(card.getOwner()), free = side == Side.FREE_PEOPLE;
        if (inHand)
            return free ? 1 : 2;
        return mine ? (free ? 0 : 3) : (free ? 4 : 5);
    }

    /** A card's name for the council: its blueprint, a foil or tengwar printing as the plain one. */
    static String cardName(PhysicalCard card) {
        String id = card.getBlueprintId();
        int end = id.length();
        while (end > 0 && (id.charAt(end - 1) == '*' || id.charAt(end - 1) == 'T'))
            end--;
        return id.substring(0, end);
    }

    /** The cards {@code me} can see, by place: "F:1_13,1_89|HF:1_30|..." ({@link #PLACES}; a place with none is left out). */
    public static String cards(LotroGame game, String me) {
        GameState gs = game.getGameState();
        List<List<String>> by = new ArrayList<>();
        for (int i = 0; i < PLACES.length; i++)
            by.add(new ArrayList<>());
        for (PhysicalCard card : gs.getInPlay()) {
            int at = place(card, me, false);
            if (at >= 0)
                by.get(at).add(cardName(card));
        }
        for (PhysicalCard card : gs.getHand(me)) {
            int at = place(card, me, true);
            if (at >= 0)
                by.get(at).add(cardName(card));
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < PLACES.length; i++)
            if (!by.get(i).isEmpty())
                out.append(out.length() == 0 ? "" : "|").append(PLACES[i]).append(':').append(String.join(",", by.get(i)));
        return out.toString();
    }

    /** The wounds on a player's Ring-bearer, and on that player's other companions: two numbers from {@code at}. */
    private static void wounds(GameState gs, String player, double[] out, int at) {
        PhysicalCard rb = gs.getRingBearer(player);
        for (PhysicalCard card : gs.getInPlay())
            if (player.equals(card.getOwner()) && card.getBlueprint().getCardType() == CardType.COMPANION)
                out[card == rb ? at : at + 1] += gs.getWounds(card);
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
    /** What each advocate makes of its two numbers of {@link #HARM}, each wound counting this much; or null. */
    private final double[] fpHarm, shadowHarm;

    /** The race judge, where the file is one ({@link Race}); the advocates and the driver above are then not used. */
    private final Race race;

    private CouncilJudge(JSONObject file) {
        race = file.containsKey("race") ? new Race(file.getJSONObject("race")) : null;
        if (race != null) {
            fpWeights = shadowWeights = mean = scale = fpCliffs = shadowCliffs = fpHarm = shadowHarm = null;
            fpBias = shadowBias = 0;
            driver = law = null;
            return;
        }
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
        fpHarm = file.containsKey("freePeoplesHarm") ? doubles(file.getJSONArray("freePeoplesHarm")) : null;
        shadowHarm = file.containsKey("shadowHarm") ? doubles(file.getJSONArray("shadowHarm")) : null;
        if ((fpHarm != null && fpHarm.length != 2) || (shadowHarm != null && shadowHarm.length != 2))
            throw new IllegalArgumentException("council file does not fit this build's briefs");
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
        if (race != null)
            return race.opinion(read);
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
        int harm = sh + SHADOW.length;
        if (fpHarm != null && read.length >= harm + HARM.length)
            a += fpHarm[0] * read[harm] + fpHarm[1] * read[harm + 1];
        if (shadowHarm != null && read.length >= harm + HARM.length)
            b += shadowHarm[0] * read[harm + 2] + shadowHarm[1] * read[harm + 3];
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

    /**
     * A judge that is not fitted to who won. Four small models say what happens to a fellowship at one site, each
     * from a board as a turn opens: whether this player's fellowship dies in the turn now opening, if it is this
     * player's ("fellowshipNow"), or in this player's next, if it is the opponent's ("fellowshipNext"); and the same
     * of the opponent's fellowship ("opponentNow", "opponentNext"). Each is a weight for every number it reads
     * (per one of the thing, with a bias): the Free Peoples brief, the twilight, the opponent's hand and this
     * player's wounds and {@link #cliffs} for a player's own fellowship; the Shadow brief, the twilight and the
     * opponent's wounds and cliffs for the opponent's. Death at a site happens a dozen times a game and follows
     * from the board, where who won happens once and follows from the decks (scripts/council_race.py fits them).
     *
     * <p>Who wins is then arithmetic: turn about, each fellowship moves on ("pace" and "opponentPace" sites a turn)
     * and lives or does not, each site after the first a little worse ("siteSlope", "opponentSiteSlope", "drift"),
     * and the first to site 9 alive wins. So a site of progress is worth what the race makes it worth, and a
     * wound is worth what it does to the chance of living through the sites that are left.
     */
    static final class Race {
        private final double[] fellowshipNow, fellowshipNext, opponentNow, opponentNext;
        private final double siteSlope, opponentSiteSlope;
        private final int pace, opponentPace;
        /**
         * What the models make of cards by name, where the file has it ("cards"): for a place and a blueprint
         * ("F:1_89"), what one of that card there adds to each model's log-odds, in the order fellowshipNow,
         * fellowshipNext, opponentNow, opponentNext. Null: the judge reads numbers only.
         */
        final java.util.Map<String, double[]> cards;
        private static final int FELLOWSHIP_READS = FREE_PEOPLES.length + 4 + CLIFFS, OPPONENT_READS = SHADOW.length + 3 + CLIFFS;

        Race(JSONObject file) {
            fellowshipNow = model(file.getJSONObject("fellowshipNow"), FELLOWSHIP_READS);
            fellowshipNext = model(file.getJSONObject("fellowshipNext"), FELLOWSHIP_READS);
            opponentNow = model(file.getJSONObject("opponentNow"), OPPONENT_READS);
            opponentNext = model(file.getJSONObject("opponentNext"), OPPONENT_READS);
            double drift = file.getDoubleValue("drift");
            siteSlope = file.getDoubleValue("siteSlope") + drift;
            opponentSiteSlope = file.getDoubleValue("opponentSiteSlope") + drift;
            pace = Math.max(1, file.getIntValue("pace"));
            opponentPace = Math.max(1, file.getIntValue("opponentPace"));
            JSONObject named = file.getJSONObject("cards");
            if (named == null) {
                cards = null;
            } else {
                cards = new java.util.HashMap<>();
                for (String key : named.keySet())
                    cards.put(key, doubles(named.getJSONArray(key)));
            }
        }

        /** Adds what the models make of {@code card} at {@code place} (an index into {@link #PLACES}; -1: nothing) to {@code known}. */
        void know(PhysicalCard card, int place, double[] known) {
            if (place < 0)
                return;
            double[] w = cards.get(PLACES[place] + ":" + cardName(card));
            if (w != null)
                for (int i = 0; i < 4; i++)
                    known[i] += w[i];
        }

        /** A model as its weights with the bias after them. */
        private static double[] model(JSONObject m, int reads) {
            double[] w = doubles(m.getJSONArray("weights"));
            if (w.length != reads)
                throw new IllegalArgumentException("council file does not fit this build's briefs");
            double[] out = Arrays.copyOf(w, reads + 1);
            out[reads] = m.getDoubleValue("bias");
            return out;
        }

        Opinion opinion(double[] read) {
            return opinion(read, null);
        }

        /** {@code known}: what the cards by name add to each model ({@link #know}), or null. */
        Opinion opinion(double[] read, double[] known) {
            int fp = CONTEXT.length, sh = fp + FREE_PEOPLES.length, harm = sh + SHADOW.length;
            if (read.length < harm + HARM.length)
                throw new IllegalArgumentException("the race judge reads the wounds (CouncilJudge.HARM)");
            boolean myTurn = read[0] == 1;
            double[] mine = myTurn ? fellowshipNow : fellowshipNext, theirs = myTurn ? opponentNext : opponentNow;
            int i = 0;
            double lm = mine[FELLOWSHIP_READS], lo = theirs[OPPONENT_READS];
            for (int k = 0; k < FREE_PEOPLES.length; k++)
                lm += mine[i++] * read[fp + k];
            lm += mine[i++] * read[2] + mine[i++] * read[7] + mine[i++] * read[harm] + mine[i++] * read[harm + 1];
            for (double c : cliffs(read[fp + 1], read[fp + 2], read[fp + 3]))
                lm += mine[i++] * c;
            i = 0;
            for (int k = 0; k < SHADOW.length; k++)
                lo += theirs[i++] * read[sh + k];
            lo += theirs[i++] * read[2] + theirs[i++] * read[harm + 2] + theirs[i++] * read[harm + 3];
            for (double c : cliffs(read[sh + 1], read[sh + 2], read[sh + 3]))
                lo += theirs[i++] * c;
            if (known != null) {
                lm += known[myTurn ? 0 : 1];
                lo += known[myTurn ? 3 : 2];
            }
            return new Opinion(-lm, lo, 1, 1, run((int) read[3], (int) read[4], myTurn, lm, lo));
        }

        /**
         * The chance this player wins from sites {@code a} (its own) and {@code b}, where {@code lm} and {@code lo}
         * are the log-odds of this player's fellowship and of the opponent's dying at the next site each comes to.
         */
        double run(int a, int b, boolean myTurn, double lm, double lo) {
            double alive = 1, win = 0;
            int km = 0, ko = 0;
            for (int turn = 0; turn < 40; turn++, myTurn = !myTurn) {
                if (myTurn) {
                    for (int move = 0; move < pace; move++) {
                        alive *= 1 - 1 / (1 + Math.exp(-(lm + siteSlope * km++)));
                        if (++a >= 9)
                            return win + alive;
                    }
                } else {
                    for (int move = 0; move < opponentPace; move++) {
                        double dies = 1 / (1 + Math.exp(-(lo + opponentSiteSlope * ko++)));
                        win += alive * dies;
                        alive *= 1 - dies;
                        if (++b >= 9)
                            return win;
                    }
                }
            }
            return win;
        }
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
        return opinion(game, me).value();
    }

    /** The council's opinion of a game as {@code me} sees it: the board's numbers, and for a race judge that knows cards, the cards. */
    public Opinion opinion(LotroGame game, String me) {
        double[] read = read(game, me);
        if (race == null || race.cards == null)
            return opinion(read);
        double[] known = new double[4];
        GameState gs = game.getGameState();
        for (PhysicalCard card : gs.getInPlay())
            race.know(card, place(card, me, false), known);
        for (PhysicalCard card : gs.getHand(me))
            race.know(card, place(card, me, true), known);
        return race.opinion(read, known);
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
            int briefs = 3 + CONTEXT.length + FREE_PEOPLES.length + SHADOW.length;
            if (f.length != briefs && f.length != briefs + HARM.length && f.length != briefs + HARM.length + 1)
                continue; // (boards written before HARM was read have fewer; with -Dcouncil.cards one more, the cards)
            double[] read = new double[Math.min(f.length, briefs + HARM.length) - 3];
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
        all.addAll(List.of(HARM));
        return all;
    }
}
