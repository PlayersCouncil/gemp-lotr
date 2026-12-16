package com.gempukku.lotro.bots;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The set of models from outside the repository that Goblin and Uruk are profiled on, for the tests that seat them
 * on it. It does not come with the repository, so on a machine without it those tests are skipped
 * (org.junit.Assume) and the ones that seat the same bots on the shipped models still run.
 */
public final class ExternalModels {
    private ExternalModels() {
    }

    /**
     * The set's folder, or null: looked for from the module's folder, where a test is started, in the places a
     * checkout keeps it (gemp-lotr/bot-models-exp, and external-bot-models beside the repository's gemp-lotr).
     */
    public static Path spM12() {
        for (String folder : new String[]{"../bot-models-exp", "bot-models-exp", "../../external-bot-models", "../external-bot-models"}) {
            Path set = Path.of(folder, BotProfile.SP_M12);
            if (Files.isRegularFile(set.resolve("features.txt")))
                return set;
        }
        return null;
    }
}
