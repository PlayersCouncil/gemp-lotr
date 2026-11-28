package com.gempukku.lotro.images;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** The server's card pictures: read from the card image table the Angular app's build leaves in the web root. */
public class CardImagesTest {
    private static final String PICTURES = "https://cdn.test/wiki/original/";
    private static final String TABLE = """
            {"cdn": "https://cdn.test/wiki/", "size": "original/", "wiki": "https://wiki.test/wiki/",
             "back": "EN/00/LOTR-EN00S000.0_card.jpg",
             "cards": {
               "1_2": {"image": "EN/01/LOTR-EN01S002.0_card.jpg", "tengwar": "TW/01/LOTR-TW01S002.0_card.jpg"},
               "1_3": {"image": "EN/01/LOTR-EN01S003.1_card.jpg", "errata": true},
               "1_366": {"image": "https://elsewhere.test/promo.jpg"},
               "9_99": {"name": "Nameless Thing, Of the Deep"}
             },
             "local": {"gl_theOneRing": "/gemp-lotr/images/cards/gl_theOneRing.png"},
             "packs": {}}
            """;

    private Path _web;

    @Before
    public void setUp() throws IOException {
        _web = Files.createTempDirectory("card-images");
        Files.createDirectories(_web.resolve("ng"));
    }

    @After
    public void tearDown() throws IOException {
        try (Stream<Path> paths = Files.walk(_web)) {
            paths.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
        }
    }

    private void write(String table, long modified) throws IOException {
        Path file = _web.resolve(CardImages.TABLE);
        Files.writeString(file, table, StandardCharsets.UTF_8);
        Files.setLastModifiedTime(file, FileTime.fromMillis(modified));
    }

    @Test
    public void aCardsPictureIsTheTablesUnderTheCdnsStandardSizeFolder() throws IOException {
        write(TABLE, 1_000_000);
        CardImages images = new CardImages(_web.toFile());
        assertEquals(PICTURES + "EN/01/LOTR-EN01S002.0_card.jpg", images.imageUrl("1_2"));
        assertEquals(PICTURES + "EN/01/LOTR-EN01S003.1_card.jpg", images.imageUrl("1_3"));
        // a whole address, and a picture Gemp serves itself, as they are
        assertEquals("https://elsewhere.test/promo.jpg", images.imageUrl("1_366"));
        assertEquals("/gemp-lotr/images/cards/gl_theOneRing.png", images.imageUrl("gl_theOneRing"));
    }

    @Test
    public void theMarkersOfABlueprintIdAreNotPartOfTheCard() throws IOException {
        write(TABLE, 1_000_000);
        CardImages images = new CardImages(_web.toFile());
        assertEquals(PICTURES + "EN/01/LOTR-EN01S002.0_card.jpg", images.imageUrl("1_2*"));
        assertEquals(PICTURES + "EN/01/LOTR-EN01S002.0_card.jpg", images.imageUrl("1_2^"));
        assertEquals(PICTURES + "TW/01/LOTR-TW01S002.0_card.jpg", images.imageUrl("1_2T"));
        assertEquals(PICTURES + "TW/01/LOTR-TW01S002.0_card.jpg", images.imageUrl("1_2T*"));
        // a tengwar card with no tengwar picture shows the card's own
        assertEquals(PICTURES + "EN/01/LOTR-EN01S003.1_card.jpg", images.imageUrl("1_3T"));
    }

    @Test
    public void aCardWithoutAPictureHasNone() throws IOException {
        write(TABLE, 1_000_000);
        CardImages images = new CardImages(_web.toFile());
        assertNull(images.imageUrl("9_99"));     // in the table, without a picture
        assertNull(images.imageUrl("19_999"));   // not in the table: no address is made up from its number
        assertNull(images.imageUrl(null));
    }

    @Test
    public void noCardHasAPictureUntilTheAppIsBuilt() throws IOException {
        assertNull(new CardImages(_web.toFile()).imageUrl("1_2"));
        assertNull(new CardImages(null).imageUrl("1_2"));
        write("{ not json", 1_000_000);
        assertNull(new CardImages(_web.toFile()).imageUrl("1_2"));
    }

    @Test
    public void aNewBuildOfTheAppIsPickedUp() throws IOException {
        CardImages images = new CardImages(_web.toFile());
        assertNull(images.imageUrl("1_2"));
        write(TABLE, 1_000_000);
        assertEquals(PICTURES + "EN/01/LOTR-EN01S002.0_card.jpg", images.imageUrl("1_2"));
        write(TABLE.replace("LOTR-EN01S002.0", "LOTR-EN01S002.1"), 2_000_000);
        assertEquals(PICTURES + "EN/01/LOTR-EN01S002.1_card.jpg", images.imageUrl("1_2"));
    }

    @Test
    public void aCardsNameOnAServerPageShowsItsPictureWhenItHasOne() throws IOException {
        write(TABLE, 1_000_000);
        CardImages images = new CardImages(_web.toFile());
        assertEquals("<span class=\"tooltip\">The One Ring<span><img class=\"ttimage\" src=\""
                        + PICTURES + "EN/01/LOTR-EN01S002.0_card.jpg\" ></span></span>",
                CardTooltips.html("The One Ring", "1_2", images));
        assertEquals("<span class=\"tooltip\">Nameless Thing</span>", CardTooltips.html("Nameless Thing", "9_99", images));
    }
}
