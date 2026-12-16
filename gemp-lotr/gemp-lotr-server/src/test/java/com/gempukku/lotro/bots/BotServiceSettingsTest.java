package com.gempukku.lotro.bots;

import com.gempukku.lotro.bots.council.CouncilBot;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** What BotService reads from docker/.env (where its files are), and what it does not (how a bot plays: BotProfile). */
public class BotServiceSettingsTest {
    @Test
    public void aSettingNobodySetIsNull() {
        // gemp-lotr.properties gives each an empty default
        assertNull(BotService.setting(BotService.MODELS_PROPERTY));
        assertNull(BotService.setting(BotService.TRANSCRIPT_PROPERTY));
    }

    @Test
    public void aSystemPropertyStandsInForTheEnvironment() {
        System.setProperty(BotService.TRANSCRIPT_PROPERTY, " /logs/council.txt ");
        try {
            assertEquals("/logs/council.txt", BotService.setting(BotService.TRANSCRIPT_PROPERTY));
            System.setProperty(BotService.TRANSCRIPT_PROPERTY, "  ");
            assertNull(BotService.setting(BotService.TRANSCRIPT_PROPERTY));
        } finally {
            System.clearProperty(BotService.TRANSCRIPT_PROPERTY);
        }
    }

    @Test
    public void aCouncilsOptionsAreNamesAndValues() {
        assertEquals(Map.of(), BotService.councilOptions(null));
        assertEquals(Map.of(), BotService.councilOptions(""));
        assertEquals(Map.of("millis", "1000", "side", "fp"), BotService.councilOptions("millis=1000&side=fp"));
        assertEquals(Map.of("millis", "1000", "veto", "1:0.3/3:0.15/*:0"),
                BotService.councilOptions(" millis=1000 veto=1:0.3/3:0.15/*:0 "));
    }

    @Test
    public void anOptionThatIsNotOneIsRefused() {
        IllegalStateException misspelt = assertThrows(IllegalStateException.class,
                () -> BotService.councilOptions("milis=1000"));
        assertTrue(misspelt.getMessage(), misspelt.getMessage().contains("millis"));
        assertThrows(IllegalStateException.class, () -> BotService.councilOptions("side"));
    }

    @Test
    public void everyProfilesOptionsAreOptionsAndItsNameABotsName() {
        for (BotProfile released : BotProfile.ALL)
            for (BotProfile profile : java.util.List.of(released, released.on(false))) {
                assertTrue(profile.name(), profile.name().startsWith("~"));
                assertTrue(profile.name(), BotService.playsAnyDeck(profile.name()));
                if (profile.council() != null)
                    assertNotNull(CouncilBot.Options.DEFAULT.with(BotService.councilOptions(profile.council())));
            }
        assertTrue(BotService.playsAnyDeck(BotService.GENERAL_BOT_NAME));
        assertFalse(BotService.playsAnyDeck("Alice"));
    }

    @Test
    public void theThreeBotsAreSetApartByTheirModelsAndDials() {
        // Snaga: the shipped models, and nothing but heeding the mark
        assertNull(BotProfile.SNAGA.models());
        assertTrue(BotProfile.SNAGA.heeds());
        assertFalse(BotProfile.SNAGA.notes() || BotProfile.SNAGA.mulligans());
        assertNull(BotProfile.SNAGA.council());
        assertSame(BotProfile.SNAGA, BotProfile.SNAGA.on(false));
        // the starter bots and ~bot play as Snaga, under their own names
        assertEquals(new BotProfile("~AragornBot", "~AragornBot", null, true, false, false, false, null, null, null),
                BotProfile.of("~AragornBot"));
        assertEquals(java.util.List.of("Snaga - Pathetic", "Goblin - Easy", "Uruk - Medium"),
                BotProfile.ALL.stream().map(BotProfile::label).toList());

        // Goblin: the sp-m12 models and nothing more
        assertEquals("sp-m12", BotProfile.GOBLIN.models());
        assertTrue(BotProfile.GOBLIN.heeds());
        assertFalse(BotProfile.GOBLIN.notes() || BotProfile.GOBLIN.assigns() || BotProfile.GOBLIN.mulligans());
        assertNull(BotProfile.GOBLIN.council());
        assertNull(BotProfile.GOBLIN.sites());

        // Uruk: the sp-m12 models, a council everywhere, the first site's action and the mulligan, and no notes
        assertEquals("sp-m12", BotProfile.URUK.models());
        assertTrue(BotProfile.URUK.heeds() && BotProfile.URUK.mulligans());
        assertFalse(BotProfile.URUK.notes() || BotProfile.URUK.assigns());
        CouncilBot.Options uruk = CouncilBot.Options.DEFAULT.with(BotService.councilOptions(BotProfile.URUK.council()));
        assertEquals("", uruk.skip());
        assertEquals("", uruk.side());
        assertEquals(BotProfile.URUK, BotProfile.of("~Uruk-bot"));
        assertEquals(Map.of("sites", "1"), BotService.pairs(BotProfile.URUK.sites()));
        assertNull(BotProfile.SNAGA.sites());

        // a server plays one set besides the shipped
        assertEquals("sp-m12", BotProfile.externalSet());
    }

    /** Where the sp-m12 models are not to be had, Goblin and Uruk play as they did on the shipped ones. */
    @Test
    public void withoutTheirModelsGoblinAndUrukPlayOnTheShippedOnes() {
        assertSame(BotProfile.GOBLIN, BotProfile.GOBLIN.on(true));
        assertSame(BotProfile.URUK, BotProfile.URUK.on(true));

        BotProfile goblin = BotProfile.GOBLIN.on(false);
        assertNull(goblin.models());
        assertEquals(BotProfile.GOBLIN.name(), goblin.name());
        assertEquals(BotProfile.GOBLIN.label(), goblin.label());
        // the notes, and a council that thinks in no phase and only checks a second move
        assertTrue(goblin.heeds() && goblin.notes() && goblin.assigns() && goblin.mulligans());
        CouncilBot.Options check = CouncilBot.Options.DEFAULT.with(BotService.councilOptions(goblin.council()));
        assertEquals("price", check.run());
        for (com.gempukku.lotro.common.Phase phase : com.gempukku.lotro.common.Phase.values())
            assertTrue(phase.name(), java.util.Arrays.asList(check.skip().split("[,.]")).contains(phase.name()));
        assertNull(goblin.sites());

        BotProfile uruk = BotProfile.URUK.on(false);
        assertNull(uruk.models());
        assertEquals(BotProfile.URUK.name(), uruk.name());
        // the notes, and a council everywhere
        assertTrue(uruk.heeds() && uruk.notes() && uruk.assigns() && uruk.mulligans());
        assertEquals("", CouncilBot.Options.DEFAULT.with(BotService.councilOptions(uruk.council())).skip());
        assertEquals(Map.of("sites", "1"), BotService.pairs(uruk.sites()));

        // a profile tried in the harness that names a set and no other profile plays its own dials on the shipped models
        BotProfile tried = BotProfile.SNAGA.with(java.util.Map.of("mulligans", "1"));
        assertSame(tried, tried.on(false));
        BotProfile named = new BotProfile("~x", "x", "sp-m12", true, false, false, true, null, null, null);
        assertEquals(new BotProfile("~x", "x", null, true, false, false, true, null, null, null), named.on(false));
    }

    /** The harness tries a profile out with some dials set otherwise; a name that is not a dial is refused. */
    @Test
    public void aProfileWithDialsSetOtherwise() {
        BotProfile tried = BotProfile.URUK.with(java.util.Map.of("notes", "0", "assigns", "0", "sites", "none"));
        assertFalse(tried.notes());
        assertFalse(tried.assigns());
        assertTrue(tried.mulligans());
        assertNull(tried.sites());
        assertEquals(BotProfile.URUK.council(), tried.council());
        assertEquals(BotProfile.URUK.name(), tried.name());
        assertNull(BotProfile.URUK.with(java.util.Map.of("council", "none")).council());
        assertEquals("", BotProfile.SNAGA.with(java.util.Map.of("council", "all")).council());
        assertEquals("sites=1", BotProfile.SNAGA.with(java.util.Map.of("sites", "1")).sites());
        assertEquals(BotProfile.GOBLIN, BotProfile.GOBLIN.with(java.util.Map.of()));
        assertThrows(IllegalArgumentException.class, () -> BotProfile.URUK.with(java.util.Map.of("note", "0")));
    }
}
