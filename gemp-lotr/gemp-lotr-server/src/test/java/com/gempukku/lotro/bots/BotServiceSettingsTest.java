package com.gempukku.lotro.bots;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** How BotService reads what docker/.env says of the bots. */
public class BotServiceSettingsTest {
    @Test
    public void aSettingNobodySetIsNull() {
        // gemp-lotr.properties gives each an empty default: outside Docker the bots are the plain ones
        assertNull(BotService.setting(BotService.COUNCIL_PROPERTY));
        assertNull(BotService.setting(BotService.NOTES_PROPERTY));
        assertNull(BotService.setting(BotService.MODELS_PROPERTY));
        assertNull(BotService.setting(BotService.COUNCIL_PROPERTY + ".options"));
    }

    @Test
    public void aSystemPropertyStandsInForTheEnvironment() {
        System.setProperty(BotService.NOTES_PROPERTY, " bot-models/council-notes.json ");
        try {
            assertEquals("bot-models/council-notes.json", BotService.setting(BotService.NOTES_PROPERTY));
            System.setProperty(BotService.NOTES_PROPERTY, "  ");
            assertNull(BotService.setting(BotService.NOTES_PROPERTY));
        } finally {
            System.clearProperty(BotService.NOTES_PROPERTY);
        }
    }

    @Test
    public void theCouncilsOptionsAreNamesAndValues() {
        assertEquals(Map.of(), BotService.councilOptions(null));
        assertEquals(Map.of("millis", "1000", "side", "fp"), BotService.councilOptions("millis=1000&side=fp"));
        assertEquals(Map.of("millis", "1000", "veto", "1:0.3/3:0.15/*:0"),
                BotService.councilOptions(" millis=1000 veto=1:0.3/3:0.15/*:0 "));
    }

    @Test
    public void anOptionThatIsNotOneStopsTheServerAndSaysWhichVariable() {
        IllegalStateException misspelt = assertThrows(IllegalStateException.class,
                () -> BotService.councilOptions("milis=1000"));
        assertTrue(misspelt.getMessage(), misspelt.getMessage().contains("BOT_COUNCIL_OPTIONS"));
        assertTrue(misspelt.getMessage(), misspelt.getMessage().contains("millis"));
        assertThrows(IllegalStateException.class, () -> BotService.councilOptions("side"));
    }
}
