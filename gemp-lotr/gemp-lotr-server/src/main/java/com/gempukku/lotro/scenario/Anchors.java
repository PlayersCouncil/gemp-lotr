package com.gempukku.lotro.scenario;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * An anchor is how a scenario refers to something on the game screen without knowing where it is drawn:
 * "card:aragorn", "zone:self.hand", "ui:twilightPool".  The client turns an anchor into an element; the server only
 * needs to know that it is well-formed and, for cards, which card is meant.
 *
 *     card:<alias>                                   one card, wherever it currently is
 *     card:<alias>:<part>                            part of that card: something printed on it (strength, vitality,
 *                                                    text, cost ...; see CardFaces), or "wounds" for the wound
 *                                                    tokens lying on it
 *     zone:<self|opp>.<hand|characters|support>      a player's row of cards
 *     zone:minions                                   the row of minions
 *     pile:<self|opp>.<deck|discard|deadPile|adventureDeck|removed|hand>   a pile counter
 *     ui:<name>                                      a fixed part of the screen (see UI below); ui:dialog is whichever
 *                                                    window is open, ui:cardInfo the card information window
 *     ui:site:<n>                                    one site on the adventure path
 *     ui:button:<pass|done|reset>                    a decision button
 *     ui:menu:<submit|briefing|startAgain|changeCards>   a control of the scenario's menu: a puzzle's Submit (while
 *                                                    its slots are filled), Briefing (a scenario with an opening),
 *                                                    Start again, a puzzle's Change cards (in play)
 *     ui:skirmish:<selfStrength|oppStrength>         a total in the skirmish box: the person's side, the other side
 *     ui:skirmish:<selfDamage|oppDamage>             the damage bonus beside it (shown while there is one)
 *                                                    (fpStrength and shadowStrength, as once written, are read as
 *                                                    selfStrength and oppStrength for a Free Peoples player)
 *     ui:skirmish:<freeps|shadow>                    the cards on that side of the skirmish being fought, whichever they are
 *     ui:assignment:<alias>                          the assignment group of a Free Peoples character
 *     ui:stats:<archery|move>                        a figure in the stats box
 *
 * "self" and "opp" are from the point of view of the person playing the scenario.
 */
public final class Anchors {
    private Anchors() { }

    private static final Set<String> UI = Set.of("twilightpool", "phase", "initiative", "ruleof4", "clock", "advpath",
            "alertbox", "skirmish", "stats", "chat", "gamelog", "settings", "dialog", "cardinfo");
    private static final Set<String> ROWS = Set.of("hand", "characters", "support");
    /** Parts of a card that are things lying on it, not things printed on it. */
    private static final Set<String> TOKENS = Set.of("wounds");
    private static final Set<String> PILES = Set.of("deck", "discard", "deadpile", "adventuredeck", "removed", "hand");
    /** The controls of the scenario's menu an anchor can name (ui:menu:<name>), as they are written. */
    public static final List<String> MENU = List.of("submit", "briefing", "startAgain", "changeCards");

    public static void check(ScenarioDefinition def, String anchor, String context) throws ScenarioFormatException {
        String[] parts = anchor.trim().split(":");
        String kind = parts[0].toLowerCase(Locale.ROOT);
        switch (kind) {
            case "card" -> {
                if (parts.length != 2 && parts.length != 3)
                    throw bad(anchor, context);
                ScenarioParser.card(def, parts[1], context);
                if (parts.length == 3 && !TOKENS.contains(parts[2].trim().toLowerCase(Locale.ROOT)) && !CardFaces.known(parts[2].trim()))
                    throw new ScenarioFormatException(context + ": '" + parts[2] + "' is not a part of a card.  The parts are wounds, "
                            + String.join(", ", CardFaces.names()));
            }
            case "zone" -> {
                expectParts(parts, 2, anchor, context);
                if (!parts[1].equalsIgnoreCase("minions"))
                    checkOwned(parts[1], ROWS, anchor, context);
            }
            case "pile" -> {
                expectParts(parts, 2, anchor, context);
                checkOwned(parts[1], PILES, anchor, context);
            }
            case "ui" -> {
                if (parts.length < 2)
                    throw bad(anchor, context);
                String name = parts[1].toLowerCase(Locale.ROOT);
                switch (name) {
                    case "site" -> {
                        expectParts(parts, 3, anchor, context);
                        if (!parts[2].matches("[1-9]"))
                            throw bad(anchor, context);
                    }
                    case "button" -> {
                        expectParts(parts, 3, anchor, context);
                        if (!List.of("pass", "done", "reset").contains(parts[2].toLowerCase(Locale.ROOT)))
                            throw bad(anchor, context);
                    }
                    case "menu" -> {
                        expectParts(parts, 3, anchor, context);
                        if (menuControl(anchor) == null)
                            throw new ScenarioFormatException(context + ": '" + anchor + "' is not a control of the scenario's menu.  "
                                    + "They are ui:menu:" + String.join(", ui:menu:", MENU));
                    }
                    case "assignment" -> {
                        expectParts(parts, 3, anchor, context);
                        ScenarioParser.card(def, parts[2], context);
                    }
                    case "skirmish" -> {
                        if (parts.length == 3 && !List.of("selfstrength", "oppstrength", "selfdamage", "oppdamage", "fpstrength", "shadowstrength", "freeps", "shadow").contains(parts[2].toLowerCase(Locale.ROOT)))
                            throw bad(anchor, context);
                        if (parts.length > 3)
                            throw bad(anchor, context);
                    }
                    case "stats" -> {
                        if (parts.length == 3 && !List.of("archery", "move").contains(parts[2].toLowerCase(Locale.ROOT)))
                            throw bad(anchor, context);
                        if (parts.length > 3)
                            throw bad(anchor, context);
                    }
                    default -> {
                        expectParts(parts, 2, anchor, context);
                        if (!UI.contains(name))
                            throw bad(anchor, context);
                    }
                }
            }
            default -> throw bad(anchor, context);
        }
    }

    /**
     * @return The alias of the card an anchor refers to, or null if it does not refer to a card.
     */
    public static String cardAlias(String anchor) {
        String[] parts = anchor.trim().split(":");
        if (parts[0].equalsIgnoreCase("card") && (parts.length == 2 || parts.length == 3))
            return parts[1].trim();
        if (parts[0].equalsIgnoreCase("ui") && parts.length == 3 && parts[1].equalsIgnoreCase("assignment"))
            return parts[2].trim();
        return null;
    }

    /**
     * @return The control of the scenario's menu an anchor names (one of MENU, as written there), or null if it names
     * none.
     */
    public static String menuControl(String anchor) {
        String[] parts = anchor.trim().split(":");
        if (parts.length != 3 || !parts[0].trim().equalsIgnoreCase("ui") || !parts[1].trim().equalsIgnoreCase("menu"))
            return null;
        for (String control : MENU)
            if (control.equalsIgnoreCase(parts[2].trim()))
                return control;
        return null;
    }

    /**
     * @return The part of a card an anchor refers to, if it is something printed on the card ("strength"); null if
     * the anchor is not about part of a card, or is about what lies on it ("wounds").
     */
    public static String printedPart(String anchor) {
        String[] parts = anchor.trim().split(":");
        if (parts[0].equalsIgnoreCase("card") && parts.length == 3 && !TOKENS.contains(parts[2].trim().toLowerCase(Locale.ROOT)))
            return parts[2].trim();
        return null;
    }

    private static void checkOwned(String text, Set<String> names, String anchor, String context) throws ScenarioFormatException {
        String[] parts = text.split("\\.");
        if (parts.length != 2
                || !(parts[0].equalsIgnoreCase("self") || parts[0].equalsIgnoreCase("opp"))
                || !names.contains(parts[1].toLowerCase(Locale.ROOT)))
            throw bad(anchor, context);
    }

    private static void expectParts(String[] parts, int count, String anchor, String context) throws ScenarioFormatException {
        if (parts.length != count)
            throw bad(anchor, context);
    }

    private static ScenarioFormatException bad(String anchor, String context) {
        return new ScenarioFormatException(context + ": '" + anchor + "' is not an anchor.  Anchors look like card:<alias>, "
                + "zone:self.hand, zone:minions, pile:opp.deck, ui:twilightPool, ui:site:3, ui:button:pass, ui:menu:submit, "
                + "ui:assignment:<alias>");
    }
}
