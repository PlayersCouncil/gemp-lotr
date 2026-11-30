package com.gempukku.lotro.game;

import com.gempukku.lotro.framework.LoadedLibraries;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * {@link SortAndFilterCards} and the deck builder's Item Class list, by the filter strings the client builds.
 *
 * The list holds the possession classes, "Classless", and "Support Area".  The last is a keyword and not a class:
 * the client sends it as an item class all the same ({@code itemClass:SUPPORT_AREA}), and it lists the cards that
 * have the keyword.
 */
public class SortAndFilterCardsItemClassTest extends LoadedLibraries {
	private static final String ElvenBow = "1_41";              // a possession; Ranged Weapon
	private static final String ElvenCloak = "1_42";            // a possession; Cloak
	private static final String MirrorOfGaladriel = "1_55";     // a possession with no class; Support Area
	private static final String Aragorn = "1_89";               // a companion

	private static final List<String> Pool = List.of(ElvenBow, ElvenCloak, MirrorOfGaladriel, Aragorn);

	// The ids the filter lets through, in alphabetical order of id
	private static List<String> Listed(String filter) {
		var items = Pool.stream().map(BasicCardItem::new).toList();
		return new SortAndFilterCards().process(filter, items, _cardLibrary, _formatLibrary).stream()
				.map(BasicCardItem::getBlueprintId).sorted().toList();
	}

	@Test
	public void ItemClass_ListsThePossessionsOfThatClass() {
		assertEquals(List.of(ElvenBow), Listed("cardType:POSSESSION itemClass:RANGED_WEAPON"));
		assertEquals(List.of(ElvenCloak), Listed("cardType:POSSESSION itemClass:CLOAK"));
		assertEquals(List.of(MirrorOfGaladriel), Listed("cardType:POSSESSION itemClass:CLASSLESS"));
	}

	@Test
	public void SupportArea_ListsThePossessionsWithThatKeyword() {
		assertEquals(List.of(MirrorOfGaladriel), Listed("cardType:POSSESSION itemClass:SUPPORT_AREA"));

		assertEquals(List.of(MirrorOfGaladriel),
				Listed("cardType:POSSESSION culture:ELVEN itemClass:SUPPORT_AREA"));

		// With a class beside it, either lists a card
		assertEquals(List.of(ElvenCloak, MirrorOfGaladriel),
				Listed("cardType:POSSESSION itemClass:SUPPORT_AREA,CLOAK"));

		// The filter the deck builder sent when the error was reported, with the race Elf: no possession has a
		// race, so it lists nothing, and is answered
		assertEquals(List.of(), Listed("cardType:POSSESSION race:ELF itemClass:SUPPORT_AREA"));
	}
}
