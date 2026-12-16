package com.gempukku.lotro.bots;

import java.util.List;

/**
 * A bot people can sit down against: its name, and the dials that make it easier or harder to beat. The dials are
 * set here, in code, a bot at a time; nothing about how a bot plays is read from the environment.
 *
 * <ul>
 * <li>{@code heeds}: it does not take an action the game marks as doing nothing (shape.Heed): the bot as it was
 *     put the Ring on again and again for a burden each time. It stands outside the notes, which do not read the
 *     mark, and a council does not try a marked action.</li>
 * <li>{@code notes}: it answers from the council's notes on cards (bot-models/bot-notes/council-notes.json, NotesBot) where
 *     they have a view. They have none on a second move: that is the council's regroup check, or without a
 *     council the models' own answer.</li>
 * <li>{@code assigns}: as the Free Peoples player it picks who fights whom by the weights in those notes
 *     (AssignmentIdeas.byWeights). Means nothing without {@code notes}.</li>
 * <li>{@code mulligans}: it keeps or sends back its opening hand as people do, by the side it opens on
 *     (shape.Mulligan).</li>
 * <li>{@code sites}: null, or shape.SiteUse's options: it takes the action of the site it stands at, once a turn,
 *     whatever it would otherwise do. {@link #URUK} has {@code sites=1}: the first site's action, which in
 *     Fellowship block plays the companion the deck was built to fetch there (Ketura, 2026-12-10: a must).</li>
 * <li>{@code council}: null, or CouncilBot.Options as BotVsBot writes them after a kind's "?" ("" for all of its
 *     defaults): it tries its answers on copies of the game before it gives one (bot-models/bot-notes/council-race.json).
 *     {@code skip} names the phases it does not think in and {@code run} how it answers "another move?", so
 *     {@link #GOBLIN}'s options are a council that does nothing but check, in the regroup phase and on the board
 *     as it stands, whether a second move is free.</li>
 * </ul>
 *
 * Not dials here, though the wrappers exist (bots/shape), because measured they do not make these bots better:
 * bidding to go second (Seat: worth two or three points against the shipped bot and nothing against an equal;
 * among people the first player wins) and the starting fellowship by size (Starting), which cost the notes bot
 * what it knows of its cards.
 *
 * A name that is not one of these (the starter bots, and ~bot, which plays whatever deck it is given) plays as
 * {@link #SNAGA} under its own name. {@link #label} is how a bot is offered to a player.
 */
public record BotProfile(String name, String label, boolean heeds, boolean notes, boolean assigns, boolean mulligans,
                         String sites, String council) {
    private static final String EVERY_PHASE = "PUT_RING_BEARER.PLAY_STARTING_FELLOWSHIP.FELLOWSHIP.SHADOW.MANEUVER."
            + "ARCHERY.ASSIGNMENT.SKIRMISH.REGROUP.BETWEEN_TURNS";

    /** The bot as it has always been, but for not taking actions the game says do nothing. */
    public static final BotProfile SNAGA = new BotProfile("~Snaga-bot", "Snaga - Pathetic", true, false, false, false, null, null);

    /**
     * The notes and the assignment weights, people's mulligan, and a second move where the regroup check finds it
     * costs nothing.
     */
    public static final BotProfile GOBLIN = new BotProfile("~Goblin-bot", "Goblin - Easy", true, true, true, true, null,
            "skip=" + EVERY_PHASE + "&run=price");

    /**
     * Everything: the notes, the weights, the mulligan, the first site's action, and a council over every decision
     * of both its sides.
     */
    public static final BotProfile URUK = new BotProfile("~Uruk-bot", "Uruk - Medium", true, true, true, true, "sites=1", "");

    public static final List<BotProfile> ALL = List.of(SNAGA, GOBLIN, URUK);

    /** The profile a bot of this name plays by. */
    public static BotProfile of(String name) {
        for (BotProfile profile : ALL)
            if (profile.name.equals(name))
                return profile;
        return new BotProfile(name, name, SNAGA.heeds, SNAGA.notes, SNAGA.assigns, SNAGA.mulligans, SNAGA.sites, SNAGA.council);
    }

    /**
     * This profile with some dials set otherwise, for trying a bot out in the harness before it is written here:
     * {@code heeds}, {@code notes}, {@code assigns} and {@code mulligans} take 1 or 0; {@code sites} takes a site
     * number or "none"; {@code council} takes "none" or "all" (every decision, the defaults). A name that is not
     * a dial is refused.
     */
    public BotProfile with(java.util.Map<String, String> dials) {
        boolean heeds = this.heeds, notes = this.notes, assigns = this.assigns, mulligans = this.mulligans;
        String sites = this.sites, council = this.council;
        for (java.util.Map.Entry<String, String> dial : dials.entrySet()) {
            String value = dial.getValue();
            switch (dial.getKey()) {
                case "heeds" -> heeds = value.equals("1");
                case "notes" -> notes = value.equals("1");
                case "assigns" -> assigns = value.equals("1");
                case "mulligans" -> mulligans = value.equals("1");
                case "sites" -> sites = value.equals("none") ? null : "sites=" + value;
                case "council" -> council = value.equals("none") ? null : value.equals("all") ? "" : this.council;
                default -> throw new IllegalArgumentException("Not a dial of a bot's profile: " + dial.getKey());
            }
        }
        return new BotProfile(name, label, heeds, notes, assigns, mulligans, sites, council);
    }

    /** Whether this is the name of one of {@link #ALL}: a bot that plays whatever deck it is given. */
    public static boolean isNamed(String name) {
        return ALL.stream().anyMatch(profile -> profile.name.equals(name));
    }
}
