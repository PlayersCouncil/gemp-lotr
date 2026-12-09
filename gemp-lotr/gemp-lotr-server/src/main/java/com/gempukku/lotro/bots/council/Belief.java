package com.gempukku.lotro.bots.council;

import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.game.CardNotFoundException;
import com.gempukku.lotro.game.LotroCardBlueprint;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

import java.util.*;

/**
 * What a player supposes of the cards they cannot see. Before the council plays a copy of the game out, the
 * opponent's hand and draw deck in that copy are replaced with a guess; this is who makes the guess.
 */
public interface Belief {
    /** Replaces {@code opp}'s hand and draw deck in {@code copy} (same sizes) with what {@code me} supposes they are. */
    void deal(DefaultLotroGame copy, String me, String opp, Random random);

    /**
     * Knows the opponent's decklist, though not their hand: the hand goes back into the deck and is dealt again.
     * More than a person at a table knows. A yardstick for what {@link Seen} gives up, not a bot to field.
     */
    Belief KNOWS_DECK = (copy, me, opp, random) -> {
        GameState gs = copy.getGameState();
        List<PhysicalCard> hand = new ArrayList<>(gs.getHand(opp));
        gs.removeCardsFromZone(null, hand);
        gs.shuffleCardsIntoDeck(hand, opp);
        for (int i = 0; i < hand.size(); i++)
            gs.playerDrawsCard(opp);
    };

    /**
     * Supposes what a person would: that the cards still hidden are like the ones this opponent has shown so far in
     * this game, and, while little has been shown, like the cards decks of this format usually hold. Each hidden card
     * is drawn afresh: half Free Peoples, half Shadow, as decks are built; from the shown cards of that side or from
     * the usual ones, the shown ones weighing more the more of them there are; never more than four of a card.
     */
    final class Seen implements Belief {
        private final LotroCardBlueprintLibrary library;
        /** Cards decks of a format usually hold, by format code and then by side; a format without any uses "". */
        private final Map<String, Map<Side, List<String>>> usual;
        /** council.belief.shown: how many usual cards one shown card weighs. council.belief.usual: usual cards' worth of prior. */
        static final double SHOWN = Double.parseDouble(System.getProperty("council.belief.shown", "2")),
                USUAL = Double.parseDouble(System.getProperty("council.belief.usual", "12"));

        /** @param decks draw-deck card lists that stand for what is usually played, by format code */
        public Seen(LotroCardBlueprintLibrary library, Map<String, List<List<String>>> decks) {
            this.library = library;
            Map<String, Map<Side, List<String>>> usual = new HashMap<>();
            Map<Side, List<String>> all = new EnumMap<>(Side.class);
            decks.forEach((format, lists) -> {
                Map<Side, List<String>> bySide = usual.computeIfAbsent(format, k -> new EnumMap<>(Side.class));
                for (List<String> deck : lists)
                    for (String id : deck) {
                        Side side = side(id);
                        if (side != null) {
                            bySide.computeIfAbsent(side, k -> new ArrayList<>()).add(id);
                            all.computeIfAbsent(side, k -> new ArrayList<>()).add(id);
                        }
                    }
            });
            usual.put("", all);
            this.usual = usual;
        }

        /** From a file of {format: {card: copies}}, as DeckSuite writes it (usual-cards.json). */
        public static Seen fromFile(LotroCardBlueprintLibrary library, java.nio.file.Path file) {
            Map<String, List<List<String>>> decks = new HashMap<>();
            try {
                com.alibaba.fastjson2.JSONObject all = com.alibaba.fastjson2.JSON.parseObject(java.nio.file.Files.readString(file));
                for (String format : all.keySet()) {
                    List<String> cards = new ArrayList<>();
                    com.alibaba.fastjson2.JSONObject counts = all.getJSONObject(format);
                    for (String card : counts.keySet())
                        cards.addAll(Collections.nCopies(counts.getIntValue(card), card));
                    decks.put(format, List.of(cards));
                }
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            return new Seen(library, decks);
        }

        private Side side(String blueprintId) {
            try {
                LotroCardBlueprint b = library.getLotroCardBlueprint(blueprintId);
                return b.getCardType() == CardType.SITE || b.getCardType() == CardType.THE_ONE_RING ? null : b.getSide();
            } catch (CardNotFoundException e) {
                return null;
            }
        }

        @Override
        public void deal(DefaultLotroGame copy, String me, String opp, Random random) {
            GameState gs = copy.getGameState();
            List<PhysicalCard> hidden = new ArrayList<>(gs.getHand(opp));
            int handSize = hidden.size();
            hidden.addAll(gs.getDeck(opp));
            if (hidden.isEmpty())
                return;
            // what the opponent has shown: everything of theirs on the table or in an open pile
            Map<Side, List<String>> shown = new EnumMap<>(Side.class);
            Map<String, Integer> copies = new HashMap<>();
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
                copies.merge(c.getBlueprintId(), 1, Integer::sum);
                Side side = c == ringBearer ? null : side(c.getBlueprintId());
                if (side != null)
                    shown.computeIfAbsent(side, k -> new ArrayList<>()).add(c.getBlueprintId());
            }
            Map<Side, List<String>> usualHere = usual.getOrDefault(copy.getFormat().getCode(), usual.get(""));
            List<PhysicalCard> supposed = new ArrayList<>();
            for (int i = 0; i < hidden.size(); i++) {
                Side side = random.nextBoolean() ? Side.FREE_PEOPLE : Side.SHADOW;
                List<String> mine = shown.getOrDefault(side, List.of());
                List<String> theirs = usualHere.getOrDefault(side, usual.get("").getOrDefault(side, List.of()));
                String id = null;
                for (int attempt = 0; attempt < 6 && id == null; attempt++) {
                    double shownWeight = SHOWN * mine.size(), usualWeight = theirs.isEmpty() ? 0 : USUAL;
                    if (shownWeight + usualWeight == 0)
                        break;
                    String pick = random.nextDouble() * (shownWeight + usualWeight) < shownWeight
                            ? mine.get(random.nextInt(mine.size())) : theirs.get(random.nextInt(theirs.size()));
                    if (copies.getOrDefault(pick, 0) < 4)
                        id = pick;
                }
                if (id == null)
                    id = hidden.get(i).getBlueprintId(); // nothing to suppose from: left as it is
                copies.merge(id, 1, Integer::sum);
                try {
                    supposed.add(gs.createPhysicalCard(opp, library, id));
                } catch (CardNotFoundException e) {
                    throw new IllegalStateException(e);
                }
            }
            gs.removeCardsFromZone(null, hidden);
            gs.shuffleCardsIntoDeck(supposed, opp);
            for (int i = 0; i < handSize; i++)
                gs.playerDrawsCard(opp);
        }
    }
}
