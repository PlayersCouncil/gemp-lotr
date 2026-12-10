package com.gempukku.lotro.bots;

import java.util.List;

/**
 * A bot people can sit down against: its name, and the dials that make it easier or harder to beat. The dials are
 * set here, in code, a bot at a time; nothing about how a bot plays is read from the environment.
 *
 * <ul>
 * <li>{@code notes}: it answers from the council's notes on cards (bot-models/council-notes.json, NotesBot) where
 *     they have a view, and does not move twice in a turn of its own accord.</li>
 * <li>{@code assigns}: as the Free Peoples player it picks who fights whom by the weights in those notes
 *     (AssignmentIdeas.byWeights). Means nothing without {@code notes}.</li>
 * <li>{@code council}: null, or CouncilBot.Options as BotVsBot writes them after a kind's "?" ("" for all of its
 *     defaults): it tries its answers on copies of the game before it gives one (bot-models/council-race.json).
 *     {@code skip} names the phases it does not think in and {@code run} how it answers "another move?", so
 *     {@link #GOBLIN}'s options are a council that does nothing but check, in the regroup phase and on the board
 *     as it stands, whether a second move is free.</li>
 * </ul>
 *
 * A name that is not one of these (the starter bots, and ~bot, which plays whatever deck it is given) plays as
 * {@link #SNAGA} under its own name.
 */
public record BotProfile(String name, boolean notes, boolean assigns, String council) {
    private static final String EVERY_PHASE = "PUT_RING_BEARER.PLAY_STARTING_FELLOWSHIP.FELLOWSHIP.SHADOW.MANEUVER."
            + "ARCHERY.ASSIGNMENT.SKIRMISH.REGROUP.BETWEEN_TURNS";

    /** The bot as it has always been. */
    public static final BotProfile SNAGA = new BotProfile("~Snaga-bot", false, false, null);

    /** The notes and the assignment weights, and a second move where the regroup check finds it costs nothing. */
    public static final BotProfile GOBLIN = new BotProfile("~Goblin-bot", true, true, "skip=" + EVERY_PHASE + "&run=price");

    /** Everything: the notes, the weights, and a council over every decision of both its sides. */
    public static final BotProfile URUK = new BotProfile("~Uruk-bot", true, true, "");

    public static final List<BotProfile> ALL = List.of(SNAGA, GOBLIN, URUK);

    /** The profile a bot of this name plays by. */
    public static BotProfile of(String name) {
        for (BotProfile profile : ALL)
            if (profile.name.equals(name))
                return profile;
        return new BotProfile(name, SNAGA.notes, SNAGA.assigns, SNAGA.council);
    }

    /** Whether this is the name of one of {@link #ALL}: a bot that plays whatever deck it is given. */
    public static boolean isNamed(String name) {
        return ALL.stream().anyMatch(profile -> profile.name.equals(name));
    }
}
