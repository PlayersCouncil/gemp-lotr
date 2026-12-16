package com.gempukku.lotro.bots;

import java.nio.file.Path;

/**
 * Where the bots' files are, from the folder the server or a tool is started in (the repository's gemp-lotr
 * folder; /etc/gemp-lotr in the container). Three kinds of file, each in a place of its own:
 * <ul>
 * <li>{@link #SHIPPED_MODELS}, bot-models/snaga: the model weights that come with the game, which the bot has
 *     always played on and Snaga still does.</li>
 * <li>{@link #notes}, bot-models/bot-notes: what the bots built on those models read besides: the notes on cards,
 *     the council's judge, the cards a deck usually holds.</li>
 * <li>{@link #EXTERNAL_MODELS}, bot-models-exp: sets of models that are not in the repository (too large, or
 *     somebody's experiment), a folder each. In docker the external-bot-models folder beside the repository is
 *     mounted there. BOT_MODELS names one of them to play.</li>
 * </ul>
 */
public final class BotFiles {
    private BotFiles() {
    }

    public static final Path SHIPPED_MODELS = Path.of("bot-models", "snaga");

    public static final Path EXTERNAL_MODELS = Path.of("bot-models-exp");

    /**
     * A file of the notes folder; -Dbot.files names another folder to read them from (a test is not started where
     * a server is).
     */
    public static Path notes(String name) {
        return Path.of(System.getProperty("bot.files", Path.of("bot-models", "bot-notes").toString()), name);
    }
}
