package com.gempukku.lotro.bots;

import java.util.List;

/**
 * A bot people can sit down against: its name, and the dials that make it easier or harder to beat. The dials are
 * set here, in code, a bot at a time; nothing about how a bot plays is read from the environment.
 *
 * <ul>
 * <li>{@code models}: the model weights it plays on. Null is the ones that come with the game
 *     ({@link BotFiles#SHIPPED_MODELS}), which the bot has always played on and {@link #SNAGA} still does. A name
 *     is a set that does not come with the game, a folder of that name among {@link BotFiles#EXTERNAL_MODELS}.
 *     Where that set is not on the machine the bot plays by {@code without} instead, on the shipped weights; so a
 *     server without the set still seats every bot. The profiles here name one set between them
 *     ({@link #externalSet}): the bot code keeps some of a set's state by process, so a server plays one.</li>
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
 *     the options of Goblin on the shipped weights are a council that does nothing but check, in the regroup phase and on the board
 *     as it stands, whether a second move is free.</li>
 * </ul>
 *
 * Not dials here, though the wrappers exist (bots/shape), because measured they do not make these bots better:
 * bidding to go second (Seat: worth two or three points against the shipped bot and nothing against an equal;
 * among people the first player wins) and the starting fellowship by size (Starting), which cost the notes bot
 * what it knows of its cards.
 *
 * A name that is not one of these (the starter bots, and ~bot, which plays whatever deck it is given) plays as
 * {@link #SNAGA} under its own name, on the shipped weights. {@link #label} is how a bot is offered to a player.
 */
public record BotProfile(String name, String label, String models, boolean heeds, boolean notes, boolean assigns,
                         boolean mulligans, String sites, String council, BotProfile without) {
    private static final String EVERY_PHASE = "PUT_RING_BEARER.PLAY_STARTING_FELLOWSHIP.FELLOWSHIP.SHADOW.MANEUVER."
            + "ARCHERY.ASSIGNMENT.SKIRMISH.REGROUP.BETWEEN_TURNS";

    /** The set of models, not shipped with the game, that {@link #GOBLIN} and {@link #URUK} play on. */
    public static final String SP_M12 = "sp-m12";

    /** The bot as it has always been, on the weights it has always had, but for not taking actions the game says do nothing. */
    public static final BotProfile SNAGA = new BotProfile("~Snaga-bot", "Snaga - Pathetic", null, true, false, false, false,
            null, null, null);

    /**
     * Goblin where sp-m12 is not to be had: on the shipped weights, with the notes and the assignment weights that
     * were taken from that bot's games, people's mulligan, and a second move where the regroup check finds it costs
     * nothing. It beats Snaga about seven games in ten.
     */
    private static final BotProfile GOBLIN_ON_SHIPPED = new BotProfile("~Goblin-bot", "Goblin - Easy", null, true, true, true,
            true, null, "skip=" + EVERY_PHASE + "&run=price", null);

    /**
     * The sp-m12 models and nothing more (Ketura, 2026-12-16). Against Snaga it won 87 to 93 games in a hundred
     * (COUNCIL-NOTES.md, "On another set of models"). The notes are not for it: they were taken from the shipped
     * bot's games, and laid over sp-m12's own answers they cost it about 25 points.
     */
    public static final BotProfile GOBLIN = new BotProfile("~Goblin-bot", "Goblin - Easy", SP_M12, true, false, false, false,
            null, null, GOBLIN_ON_SHIPPED);

    /**
     * Uruk where sp-m12 is not to be had: on the shipped weights with everything, the notes, the weights, the
     * mulligan, the first site's action, and a council over every decision of both its sides.
     */
    private static final BotProfile URUK_ON_SHIPPED = new BotProfile("~Uruk-bot", "Uruk - Medium", null, true, true, true, true,
            "sites=1", "", null);

    /**
     * The sp-m12 models with a council over every decision of both its sides, the first site's action and people's
     * mulligan, and no notes (Ketura, 2026-12-16). It won 62 to 66 games in a hundred against Goblin and two in
     * three against Uruk on the shipped weights.
     */
    public static final BotProfile URUK = new BotProfile("~Uruk-bot", "Uruk - Medium", SP_M12, true, false, false, true,
            "sites=1", "", URUK_ON_SHIPPED);

    public static final List<BotProfile> ALL = List.of(SNAGA, GOBLIN, URUK);

    /** The profile a bot of this name plays by. */
    public static BotProfile of(String name) {
        for (BotProfile profile : ALL)
            if (profile.name.equals(name))
                return profile;
        return new BotProfile(name, name, SNAGA.models, SNAGA.heeds, SNAGA.notes, SNAGA.assigns, SNAGA.mulligans, SNAGA.sites,
                SNAGA.council, null);
    }

    /**
     * The profile the bot plays by on a machine that has its set of models ({@code setThere}) or has not: this one,
     * or without the set {@link #without}, or for a profile that names no other, this one on the shipped weights.
     */
    public BotProfile on(boolean setThere) {
        if (models == null || setThere)
            return this;
        return without != null ? without : new BotProfile(name, label, null, heeds, notes, assigns, mulligans, sites, council, null);
    }

    /** The one set of models the profiles name, or null if none names any. Two different ones are refused. */
    public static String externalSet() {
        String set = null;
        for (BotProfile profile : ALL)
            if (profile.models != null) {
                if (set != null && !set.equals(profile.models))
                    throw new IllegalStateException("Bots are profiled on two sets of models, " + set + " and "
                            + profile.models + ": a server plays one besides the shipped");
                set = profile.models;
            }
        return set;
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
        return new BotProfile(name, label, models, heeds, notes, assigns, mulligans, sites, council, without);
    }

    /** Whether this is the name of one of {@link #ALL}: a bot that plays whatever deck it is given. */
    public static boolean isNamed(String name) {
        return ALL.stream().anyMatch(profile -> profile.name.equals(name));
    }
}
