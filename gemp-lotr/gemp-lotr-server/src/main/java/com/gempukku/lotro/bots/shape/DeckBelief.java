package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.council.Belief;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.game.CardNotFoundException;
import com.gempukku.lotro.game.LotroCardBlueprint;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Supposes the opponent holds a deck people play: one of a folder of real decklists, each as likely as it is often
 * played and as it would have shown the cards this opponent has shown. The hidden cards are that deck's remainder.
 * <p>
 * {@link Belief.Seen} deals each hidden card by itself, from the cards shown or from the format's whole bag, so it
 * cannot know that a deck showing Moria Orcs holds more Moria and no Uruk-hai events, nor that Úlairë Enquëa is in
 * every second deck whatever else is. Measured on GEMP's decks (scripts/deck_belief.py): with four cards shown, a
 * decklist picked this way gives the next card shown about three times the chance Seen gives it.
 * <p>
 * A shown card counts for a decklist that holds it and, a tenth as much, for one that does not ({@link #EPS}): the
 * opponent's deck is seldom card for card one of the folder's, and one card out of place must not rule a list out.
 * Decks are files of GEMP's deck string under &lt;folder&gt;/&lt;format code&gt;/, as scripts/gemp_decks.py and
 * redbook_decks.py write them ("# played N times" on the first line is how often). Formats without decks, and
 * tables where nothing fits, fall back on the belief given.
 */
public final class DeckBelief implements Belief {
    static final double EPS = 0.1;

    private record Listed(Map<String, Integer> cards, int size, double weight) {
    }

    private final LotroCardBlueprintLibrary library;
    private final Map<String, List<Listed>> byFormat = new HashMap<>();
    private final Map<String, Map<String, Double>> bag = new HashMap<>();
    private final Belief otherwise;
    /** The running sum of the decklists' chances for a format and a set of shown cards: asked again for every copy of a decision. */
    private final Map<String, double[]> posteriors = new ConcurrentHashMap<>();

    /**
     * @param folder  &lt;folder&gt;/&lt;format code&gt;/&lt;deck&gt;.txt
     * @param without decks to leave out, by file name: a suite's test decks, so the bot does not hold the list of the
     *                very deck across the table
     */
    public DeckBelief(LotroCardBlueprintLibrary library, Path folder, Set<String> without, Belief otherwise) {
        this.library = library;
        this.otherwise = otherwise;
        try (Stream<Path> formats = Files.list(folder)) {
            for (Path dir : formats.filter(Files::isDirectory).toList()) {
                List<Listed> decks = new ArrayList<>();
                Map<String, Double> counts = new HashMap<>();
                double total = 0;
                try (Stream<Path> files = Files.list(dir)) {
                    for (Path file : files.filter(f -> f.toString().endsWith(".txt")).sorted().toList()) {
                        if (without.contains(file.getFileName().toString()))
                            continue;
                        Listed deck = read(file);
                        if (deck == null)
                            continue;
                        decks.add(deck);
                        for (var e : deck.cards().entrySet()) {
                            counts.merge(e.getKey(), deck.weight() * e.getValue(), Double::sum);
                            total += deck.weight() * e.getValue();
                        }
                    }
                }
                if (decks.isEmpty())
                    continue;
                double all = total;
                counts.replaceAll((card, n) -> n / all);
                byFormat.put(dir.getFileName().toString(), decks);
                bag.put(dir.getFileName().toString(), counts);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The file names of the decks a suite file names (lines of "format | deck | deck"). */
    public static Set<String> decksOf(Path suite) {
        Set<String> names = new HashSet<>();
        try {
            for (String line : Files.readAllLines(suite))
                for (String part : line.split("\\|"))
                    if (part.trim().endsWith(".txt"))
                        names.add(Path.of(part.trim()).getFileName().toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return names;
    }

    private static String base(String blueprintId) {
        return blueprintId.replaceAll("[*T]+$", "");
    }

    private Listed read(Path file) throws IOException {
        double weight = 1;
        StringBuilder text = new StringBuilder();
        for (String line : Files.readAllLines(file)) {
            if (line.startsWith("#")) {
                var m = java.util.regex.Pattern.compile("played (\\d+) times").matcher(line);
                if (m.find())
                    weight = Integer.parseInt(m.group(1));
            } else {
                text.append(line.trim());
            }
        }
        String[] parts = text.toString().split("\\|");
        if (parts.length < 4)
            return null;
        Map<String, Integer> cards = new HashMap<>();
        int size = 0;
        for (String id : parts[3].split(","))
            if (!id.isBlank() && known(base(id.trim()))) {
                cards.merge(base(id.trim()), 1, Integer::sum);
                size++;
            }
        return size < 40 ? null : new Listed(cards, size, weight);
    }

    private boolean known(String id) {
        try {
            return library.getLotroCardBlueprint(id) != null;
        } catch (CardNotFoundException e) {
            return false;
        }
    }

    @Override
    public void deal(DefaultLotroGame copy, String me, String opp, Random random) {
        String format = copy.getFormat().getCode();
        List<Listed> decks = byFormat.get(format);
        if (decks == null) {
            otherwise.deal(copy, me, opp, random);
            return;
        }
        GameState gs = copy.getGameState();
        List<PhysicalCard> hidden = new ArrayList<>(gs.getHand(opp));
        int handSize = hidden.size();
        hidden.addAll(gs.getDeck(opp));
        if (hidden.isEmpty())
            return;
        // what the opponent has shown of their draw deck: everything of theirs on the table or in an open pile
        TreeMap<String, Integer> shown = new TreeMap<>();
        List<PhysicalCard> open = new ArrayList<>();
        for (PhysicalCard c : gs.getInPlay())
            if (opp.equals(c.getOwner()))
                open.add(c);
        open.addAll(gs.getDiscard(opp));
        open.addAll(gs.getDeadPile(opp));
        open.addAll(gs.getRemoved(opp));
        open.addAll(gs.getStacked(opp));
        PhysicalCard ringBearer = gs.getRingBearer(opp);
        for (PhysicalCard c : open) {
            CardType type = c.getBlueprint().getCardType();
            if (c != ringBearer && type != CardType.SITE && type != CardType.THE_ONE_RING)
                shown.merge(base(c.getBlueprintId()), 1, Integer::sum);
        }
        Map<String, Double> usual = bag.get(format);
        double[] running = posteriors.computeIfAbsent(format + shown, k -> {
            if (posteriors.size() > 4000)
                posteriors.clear();
            double[] log = new double[decks.size()];
            double most = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < log.length; i++) {
                Listed d = decks.get(i);
                double l = Math.log(d.weight());
                for (var e : shown.entrySet())
                    l += e.getValue() * Math.log((1 - EPS) * d.cards().getOrDefault(e.getKey(), 0) / d.size()
                            + EPS * usual.getOrDefault(e.getKey(), 0.0) + 1e-9);
                log[i] = l;
                most = Math.max(most, l);
            }
            double sum = 0;
            for (int i = 0; i < log.length; i++) {
                sum += Math.exp(log[i] - most);
                log[i] = sum;
            }
            return log;
        });
        // the remainder of a decklist drawn by those chances; of a second and a third if the first runs short
        List<String> supposed = new ArrayList<>();
        Map<String, Integer> left = new HashMap<>(shown);
        for (int tries = 0; tries < 4 && supposed.size() < hidden.size(); tries++) {
            double at = random.nextDouble() * running[running.length - 1];
            int pick = Arrays.binarySearch(running, at);
            Listed deck = decks.get(Math.min(pick < 0 ? -pick - 1 : pick, running.length - 1));
            List<String> rest = new ArrayList<>();
            for (var e : new TreeMap<>(deck.cards()).entrySet()) {
                int seen = tries == 0 ? left.getOrDefault(e.getKey(), 0) : 0;
                for (int n = seen; n < e.getValue(); n++)
                    rest.add(e.getKey());
            }
            Collections.shuffle(rest, random);
            for (String id : rest)
                if (supposed.size() < hidden.size())
                    supposed.add(id);
        }
        if (supposed.size() < hidden.size()) {
            otherwise.deal(copy, me, opp, random);
            return;
        }
        List<PhysicalCard> cards = new ArrayList<>();
        try {
            for (String id : supposed)
                cards.add(gs.createPhysicalCard(opp, library, id));
        } catch (CardNotFoundException e) {
            throw new IllegalStateException(e);
        }
        gs.removeCardsFromZone(null, hidden);
        gs.shuffleCardsIntoDeck(cards, opp);
        for (int i = 0; i < handSize; i++)
            gs.playerDrawsCard(opp);
    }
}
