// The pictures Gemp names itself, and what it knows about the card pictures that lotrtcg-card-data does not say.
// scripts/extract-card-data.mjs builds the card image table (src/generated/card-images.json) from lotrtcg-card-data,
// the card definitions, blueprintMapping.txt and this file; see scripts/card-data/card-images.mjs for the order.
//
// A card's picture is never named here: it comes from lotrtcg-card-data (so from the wiki), or, for a promo that has
// no wiki card of its own, from the third value of its line in blueprintMapping.txt.

export const GEMP_IMAGES = {
  // The back every card shares, as the wiki names it. Drawn for a face-down card, so never for a missing picture.
  cardBack: 'LOTR-EN00S000.0',

  // Decipher's own sets. A later revision of one of their standard pictures is an errata'd printing, drawn with the
  // errata marker; and the PC's errata of their cards are blueprints of their own (set + 50), so a card's own ID
  // shows it with Decipher's and Gemp's revisions only.
  decipherSets: [[0, 19]],

  // Sets with no cards in lotrtcg-card-data whose pictures the CDN's tree keeps under the name its rule gives a card
  // (LOTR-EN<set>S<number>.0): Race to Mount Doom.
  conventionalSets: [[90, 94]],

  // Sets that are not cards with pictures of their own: the client draws every "Future Prize" (set 404) the same.
  unlistedSets: [[404, 404]],

  // Pictures of cards served by Gemp itself (under the web root), by blueprint ID.
  local: {
    // Pre-PC Gemp-LotR promo
    gl_theOneRing: '/gemp-lotr/images/cards/gl_theOneRing.png',
  },

  // The picture of every product in a collection (packs, starters, selections, tickets), by the product's name.
  // Served by Gemp itself unless it is a full address.
  packs: {
    '(S)FotR - Starter': '/gemp-lotr/images/boosters/fotr_starter_selection.png',
    '(S)MoM - Starter': '/gemp-lotr/images/boosters/mom_starter_selection.png',
    '(S)RotEL - Starter': '/gemp-lotr/images/boosters/rotel_starter_selection.png',

    '(S)TTT - Starter': '/gemp-lotr/images/boosters/ttt_starter_selection.png',
    '(S)BoHD - Starter': '/gemp-lotr/images/boosters/bohd_starter_selection.png',
    '(S)EoF - Starter': '/gemp-lotr/images/boosters/eof_starter_selection.png',

    '(S)RotK - Starter': '/gemp-lotr/images/boosters/rotk_starter_selection.png',
    '(S)SoG - Starter': '/gemp-lotr/images/boosters/sog_starter_selection.png',
    '(S)MD - Starter': '/gemp-lotr/images/boosters/md_starter_selection.png',

    '(S)SH - Starter': '/gemp-lotr/images/boosters/sh_starter_selection.png',
    '(S)BR - Starter': '/gemp-lotr/images/boosters/br_starter_selection.png',
    '(S)BL - Starter': '/gemp-lotr/images/boosters/bl_starter_selection.png',

    '(S)HU - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)RoS - Starter': '/gemp-lotr/images/boosters/starter_selection.png',

    '(S)FotR - Tengwar': '/gemp-lotr/images/boosters/fotr_tengwar_selection.png',
    '(S)TTT - Tengwar': '/gemp-lotr/images/boosters/ttt_tengwar_selection.png',
    '(S)RotK - Tengwar': '/gemp-lotr/images/boosters/rotk_tengwar_selection.png',
    '(S)SH - Tengwar': '/gemp-lotr/images/boosters/sh_tengwar_selection.png',
    '(S)Tengwar': '/gemp-lotr/images/boosters/tengwar_selection.png',
    'Random Tengwar': '/gemp-lotr/images/boosters/random_tengwar.png',

    '(S)All Decipher Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)Movie Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)TS Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',

    'FotR - League Starter': '/gemp-lotr/images/boosters/fotr_league_starter.png',
    'Random FotR Foil Common': '/gemp-lotr/images/boosters/random_foil.png',
    'Random FotR Foil Uncommon': '/gemp-lotr/images/boosters/random_foil.png',

    'FotR - Gandalf Starter': '/gemp-lotr/images/boosters/fotr_gandalf_starter.png',
    'FotR - Aragorn Starter': '/gemp-lotr/images/boosters/fotr_aragorn_starter.png',
    'FotR - Booster': '/gemp-lotr/images/boosters/fotr_booster.png',

    'MoM - Gandalf Starter': '/gemp-lotr/images/boosters/mom_gandalf_starter.png',
    'MoM - Gimli Starter': '/gemp-lotr/images/boosters/mom_gimli_starter.png',
    'MoM - Booster': '/gemp-lotr/images/boosters/mom_booster.png',

    'RotEL - Boromir Starter': '/gemp-lotr/images/boosters/rotel_boromir_starter.png',
    'RotEL - Legolas Starter': '/gemp-lotr/images/boosters/rotel_legolas_starter.png',
    'RotEL - Booster': '/gemp-lotr/images/boosters/rotel_booster.png',

    'TTT - Aragorn Starter': '/gemp-lotr/images/boosters/ttt_aragorn_starter.png',
    'TTT - Theoden Starter': '/gemp-lotr/images/boosters/ttt_theoden_starter.png',
    'TTT - Booster': '/gemp-lotr/images/boosters/ttt_booster.png',

    'BoHD - Eowyn Starter': '/gemp-lotr/images/boosters/bohd_eowyn_starter.png',
    'BoHD - Legolas Starter': '/gemp-lotr/images/boosters/bohd_legolas_starter.png',
    'BoHD - Booster': '/gemp-lotr/images/boosters/bohd_booster.png',

    'EoF - Faramir Starter': '/gemp-lotr/images/boosters/eof_faramir_starter.png',
    'EoF - Witch-king Starter': '/gemp-lotr/images/boosters/eof_witch_king_starter.png',
    'EoF - Booster': '/gemp-lotr/images/boosters/eof_booster.png',

    'RotK - Aragorn Starter': '/gemp-lotr/images/boosters/rotk_aragorn_starter.png',
    'RotK - Eomer Starter': '/gemp-lotr/images/boosters/rotk_eomer_starter.png',
    'RotK - Booster': '/gemp-lotr/images/boosters/rotk_booster.png',

    'SoG - Merry Starter': '/gemp-lotr/images/boosters/sog_merry_starter.png',
    'SoG - Pippin Starter': '/gemp-lotr/images/boosters/sog_pippin_starter.png',
    'SoG - Booster': '/gemp-lotr/images/boosters/sog_booster.png',

    'MD - Frodo Starter': '/gemp-lotr/images/boosters/md_frodo_starter.png',
    'MD - Sam Starter': '/gemp-lotr/images/boosters/md_sam_starter.png',
    'MD - Booster': '/gemp-lotr/images/boosters/md_booster.png',

    'SH - Aragorn Starter': '/gemp-lotr/images/boosters/sh_aragorn_starter.png',
    'SH - Eowyn Starter': '/gemp-lotr/images/boosters/sh_eowyn_starter.png',
    'SH - Gandalf Starter': '/gemp-lotr/images/boosters/sh_gandalf_starter.png',
    'SH - Legolas Starter': '/gemp-lotr/images/boosters/sh_legolas_starter.png',
    'SH - Booster': '/gemp-lotr/images/boosters/sh_booster.png',

    'BR - Mouth Starter': '/gemp-lotr/images/boosters/br_mouth_starter.png',
    'BR - Saruman Starter': '/gemp-lotr/images/boosters/br_saruman_starter.png',
    'BR - Booster': '/gemp-lotr/images/boosters/br_booster.png',

    'BL - Arwen Starter': '/gemp-lotr/images/boosters/bl_arwen_starter.png',
    'BL - Boromir Starter': '/gemp-lotr/images/boosters/bl_boromir_starter.png',
    'BL - Booster': '/gemp-lotr/images/boosters/bl_booster.png',

    'HU - Aragorn Starter': '/gemp-lotr/images/boosters/hu_aragorn_starter.png',
    'HU - Mauhur Starter': '/gemp-lotr/images/boosters/hu_mauhur_starter.png',
    'HU - Booster': '/gemp-lotr/images/boosters/hu_booster.png',

    'RoS - Uruk Rampage Starter': '/gemp-lotr/images/boosters/ros_uruk_rampage_starter.png',
    'RoS - Evil Man Starter': '/gemp-lotr/images/boosters/ros_evil_man_starter.png',
    'RoS - Booster': '/gemp-lotr/images/boosters/ros_booster.png',

    'TaD - Faramir Starter': '/gemp-lotr/images/boosters/eof_faramir_starter.png',
    'TaD - Witch-king Starter': '/gemp-lotr/images/boosters/eof_witch_king_starter.png',
    'TaD - Booster': '/gemp-lotr/images/boosters/tad_booster.png',

    'REF - Booster': '/gemp-lotr/images/boosters/ref_booster.png',

    'Special-01': '/gemp-lotr/images/boosters/special-01.png',
    'Special-02': '/gemp-lotr/images/boosters/special-02.png',
    'Special-03': '/gemp-lotr/images/boosters/special-03.png',
    'Special-04': '/gemp-lotr/images/boosters/special-04.png',
    'Special-05': '/gemp-lotr/images/boosters/special-05.png',
    'Special-06': '/gemp-lotr/images/boosters/special-06.png',
    'Special-07': '/gemp-lotr/images/boosters/special-07.png',
    'Special-08': '/gemp-lotr/images/boosters/special-08.png',
    'Special-09': '/gemp-lotr/images/boosters/special-09.png',

    '(S)Special-1-3': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Special-4-6': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Special-7-9': '/gemp-lotr/images/boosters/starter_selection.png',

    TSSealedS1D1: '/gemp-lotr/images/boosters/TSS1D1.png',
    TSSealedS1D2: '/gemp-lotr/images/boosters/TSS1D2.png',
    TSSealedS1D3: '/gemp-lotr/images/boosters/TSS1D3.png',
    TSSealedS2D1: '/gemp-lotr/images/boosters/TSS2D1.png',
    TSSealedS2D2: '/gemp-lotr/images/boosters/TSS2D2.png',
    TSSealedS2D3: '/gemp-lotr/images/boosters/TSS2D3.png',
    TSSealedS3D1: '/gemp-lotr/images/boosters/TSS3D1.png',
    TSSealedS3D2: '/gemp-lotr/images/boosters/TSS3D2.png',
    TSSealedS3D3: '/gemp-lotr/images/boosters/TSS3D3.png',

    '(S)TSSealed-S1': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)TSSealed-S2': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)TSSealed-S3': '/gemp-lotr/images/boosters/starter_selection.png',

    KSSealedS1D1: '/gemp-lotr/images/boosters/KSS1D1.png',
    KSSealedS1D2: '/gemp-lotr/images/boosters/KSS1D2.png',
    KSSealedS1D3: '/gemp-lotr/images/boosters/KSS1D3.png',
    KSSealedS2D1: '/gemp-lotr/images/boosters/KSS2D1.png',
    KSSealedS2D2: '/gemp-lotr/images/boosters/KSS2D2.png',
    KSSealedS2D3: '/gemp-lotr/images/boosters/KSS2D3.png',
    KSSealedS3D1: '/gemp-lotr/images/boosters/KSS3D1.png',
    KSSealedS3D2: '/gemp-lotr/images/boosters/KSS3D2.png',
    KSSealedS3D3: '/gemp-lotr/images/boosters/KSS3D3.png',

    '(S)KSSealed-S1': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)KSSealed-S2': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)KSSealed-S3': '/gemp-lotr/images/boosters/starter_selection.png',

    '(S)KS Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',

    Expanded: '/gemp-lotr/images/boosters/expanded.png',
    Wraith: '/gemp-lotr/images/boosters/wraith.png',
    AgesEnd: '/gemp-lotr/images/boosters/ages_end.png',

    '(S)FotR Block Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)TTT Block Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)RotK Block Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)SoG/MD Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)WotR Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)HU Block Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)Expanded Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',
    '(S)BR/HU/RoS Choice - Booster': '/gemp-lotr/images/boosters/booster_selection.png',

    '(S)Movie Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Reflections Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Hobbits Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Expanded Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Evil Characters Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)FotR Block Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)TTT Block Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)RotK Block Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)TS Special Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Movie Special Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)WotR Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)HU Block Choice - Starter': '/gemp-lotr/images/boosters/starter_selection.png',

    '(S)PC Promo Art Selection': '/gemp-lotr/images/boosters/pc_promo_selection.png',
    '(S)Masterwork Selection': '/gemp-lotr/images/boosters/masterwork_selection.png',

    '(S)SotP - Starter': '/gemp-lotr/images/boosters/starter_selection.png',

    'SotP - Tales & Weather Starter': '/gemp-lotr/images/boosters/V1-starter-tales_weather.png',
    'SotP - Aragorn Signet & Twilight Starter': '/gemp-lotr/images/boosters/V1-starter-aragorn_twilight.png',
    "SotP - Gandalf's Allies & Tentacles Starter": '/gemp-lotr/images/boosters/V1-starter-gandalf_tentacles.png',
    'SotP - Frodo Signet & Sauron Starter': '/gemp-lotr/images/boosters/V1-starter-frodo_sauron.png',

    '(R)SotP - Rare': '/gemp-lotr/images/boosters/V1-random-rare.png',
    '(R)SotP - Uncommon': '/gemp-lotr/images/boosters/V1-random-uncommon.png',
    '(R)SotP - Common': '/gemp-lotr/images/boosters/V1-random-common.png',

    '(S)SARU - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'SARU - Rohan & Dunland Starter': '/gemp-lotr/images/boosters/saru-rohan-dunland.png',
    'SARU - Dwarf & Evil Men Starter': '/gemp-lotr/images/boosters/saru-dwarf-men.png',
    'SARU - Gondor & Isengard Orc Starter': '/gemp-lotr/images/boosters/saru-gondor-isenorc.png',
    'SARU - Pipeweed & Isengard Uruk Starter': '/gemp-lotr/images/boosters/saru-pipeweed-isenuruks.png',
    'SARU - Smeagol & Urukhai Starter': '/gemp-lotr/images/boosters/saru-smeagol-uruks.png',

    'Event Chase Booster': '/gemp-lotr/images/boosters/event_award_booster.png',
    'Placement Random Chase Card Selector': '/gemp-lotr/images/boosters/event_high_placement.png',
    'Countdown to the King Collection': '/gemp-lotr/images/boosters/countdown_collection.png',
    'The Nine Riders Collection': '/gemp-lotr/images/boosters/nine_riders_collection.png',
    '(S)Alt Image Promo Selection': '/gemp-lotr/images/boosters/promo_selection.png',

    'Random Common Foil': '/gemp-lotr/images/boosters/random_foil.png',
    'Random Uncommon Foil': '/gemp-lotr/images/boosters/random_foil.png',
    'Random Rare Foil': '/gemp-lotr/images/boosters/random_foil.png',
    'Random Ultra Rare Foil': '/gemp-lotr/images/boosters/random_foil.png',

    '(S)SHELBI - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'SHELBI - Aragorn Starter': '/gemp-lotr/images/boosters/shelbi-aragorn.jpg',
    'SHELBI - Gandalf Starter': '/gemp-lotr/images/boosters/shelbi-gandalf.jpg',
    'SHELBI - Gimli Starter': '/gemp-lotr/images/boosters/shelbi-gimli.jpg',
    'SHELBI - Treebeard Starter': '/gemp-lotr/images/boosters/shelbi-treebeard.jpg',

    '2024 World Championship Invitation': 'https://cdn.lotrtcgpc.net/wiki/other/2024-wc-invite.jpg',

    'Allies - Lothlorien Starter': '/gemp-lotr/images/boosters/gala_2025/allies_lothlorien.jpg',
    'Allies - Rivendell Starter': '/gemp-lotr/images/boosters/gala_2025/allies_rivendell.jpg',
    'Allies - Thrarin Starter': '/gemp-lotr/images/boosters/gala_2025/allies_thrarin.jpg',
    'Allies - Villagers Starter': '/gemp-lotr/images/boosters/gala_2025/allies_villagers.jpg',
    "Big Baddies - Gorbag's Command Starter": '/gemp-lotr/images/boosters/gala_2025/big-baddies_gorbag.jpg',
    "Big Baddies - Gothmog's Conquering Starter": '/gemp-lotr/images/boosters/gala_2025/big-baddies_gothmog.jpg',
    "Big Baddies - Sauron's Corruption Starter": '/gemp-lotr/images/boosters/gala_2025/big-baddies_sauron.jpg',
    "Big Baddies - Shelob's Web Starter": '/gemp-lotr/images/boosters/gala_2025/big-baddies_shelob.jpg',
    "Little Baddies - Bill Ferny's Ponies Starter": '/gemp-lotr/images/boosters/gala_2025/little-baddies_ferny.jpg',
    "Little Baddies - Gollum's Threat Starter": '/gemp-lotr/images/boosters/gala_2025/little-baddies_gollum.jpg',
    "Little Baddies - Grima's Assignment Starter": '/gemp-lotr/images/boosters/gala_2025/little-baddies_grima.jpg',
    "Little Baddies - Ted Sandyman's Control Starter":
      '/gemp-lotr/images/boosters/gala_2025/little-baddies_sandyman.jpg',
    'The Nine - Aragorn Starter': '/gemp-lotr/images/boosters/gala_2025/nine_aragorn.jpg',
    'The Nine - Boromir Starter': '/gemp-lotr/images/boosters/gala_2025/nine_boromir.jpg',
    'The Nine - Frodo Starter': '/gemp-lotr/images/boosters/gala_2025/nine_frodo.jpg',
    'The Nine - Gandalf Starter': '/gemp-lotr/images/boosters/gala_2025/nine_gandalf.jpg',
    'The Nine - Gimli Starter': '/gemp-lotr/images/boosters/gala_2025/nine_gimli.jpg',
    'The Nine - Legolas Starter': '/gemp-lotr/images/boosters/gala_2025/nine_legolas.jpg',
    'The Nine - Merry Starter': '/gemp-lotr/images/boosters/gala_2025/nine_merry.jpg',
    'The Nine - Pippin Starter': '/gemp-lotr/images/boosters/gala_2025/nine_pippin.jpg',
    'The Nine - Sam Starter': '/gemp-lotr/images/boosters/gala_2025/nine_same.jpg',
    'The Nine - Attea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_attea.jpg',
    'The Nine - Cantea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_cantea.jpg',
    'The Nine - Enquea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_enquea.jpg',
    'The Nine - Lemenya Starter': '/gemp-lotr/images/boosters/gala_2025/nine_lemenya.jpg',
    'The Nine - Nelya Starter': '/gemp-lotr/images/boosters/gala_2025/nine_nelya.jpg',
    'The Nine - Nertea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_nertea.jpg',
    'The Nine - Otsea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_otsea.jpg',
    'The Nine - Toldea Starter': '/gemp-lotr/images/boosters/gala_2025/nine_toldea.jpg',
    'The Nine - Witch-King Starter': '/gemp-lotr/images/boosters/gala_2025/nine_twk.jpg',

    '(R)Movie Random - Booster': '/gemp-lotr/images/boosters/gala_2025/random-movie-booster.jpg',
    '(R)Expanded Random - Booster': '/gemp-lotr/images/boosters/gala_2025/random-expanded-booster.jpg',
    '(S)Ringbearer Choice': '/gemp-lotr/images/boosters/gala_2025/ring-bearer-selection.jpg',
    '(S)Ages End Choice': '/gemp-lotr/images/boosters/gala_2025/ages-end-selection.jpg',

    '(S)Allies - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Big Baddies - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)The Nine - Free Peoples Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)The Nine - Shadow Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(S)Little Baddies - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(R)FotR Block - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(R)TTT Block - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(R)RotK Block - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    '(R)WotR Block - Starter': '/gemp-lotr/images/boosters/starter_selection.png',

    '(S)Site Control - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Site Control - Elves/Besiegers Starter':
      '/gemp-lotr/images/boosters/gala_2026/Battle_for_Site_Control-Elves+Besiegers.PNG',
    'Site Control - Ents/Uruks Starter': '/gemp-lotr/images/boosters/gala_2026/Battle_for_Site_Control-Ents+Uruks.PNG',
    'Site Control - Gondor/Raider Starter':
      '/gemp-lotr/images/boosters/gala_2026/Battle_for_Site_Control-Gondor+Raider.PNG',
    'Site Control - Rohan/Dunland Starter':
      '/gemp-lotr/images/boosters/gala_2026/Battle_for_Site_Control-Rohan+Dunland.PNG',

    '(S)Romance - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Romance - Arwen+Aragorn Starter': '/gemp-lotr/images/boosters/gala_2026/Romance_Sealed-Arwen-Aragorn.PNG',
    'Romance - Faramir+Eowyn Starter': '/gemp-lotr/images/boosters/gala_2026/Romance_Sealed-Eowyn-Faramir.PNG',
    'Romance - Galadriel+Celeborn Starter':
      '/gemp-lotr/images/boosters/gala_2026/Romance_Sealed-Galadriel-Celeborn.PNG',
    'Romance - Sam+Rosie Tom+Goldberry Starter': '/gemp-lotr/images/boosters/gala_2026/Romance_Sealed-Rosie-Sam.PNG',

    '(S)Bromance - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Bromance - Aragorn+Boromir Starter': '/gemp-lotr/images/boosters/gala_2026/Bromance_Sealed-Aragorn-Boromir.PNG',
    'Bromance - Frodo+Sam Starter': '/gemp-lotr/images/boosters/gala_2026/Bromance_Sealed-Frodo-Sam.PNG',
    'Bromance - Legolas+Gimli Starter': '/gemp-lotr/images/boosters/gala_2026/Bromance_Sealed-Gimli-Legolas.PNG',
    'Bromance - Merry+Pippin Starter': '/gemp-lotr/images/boosters/gala_2026/Bromance_Sealed-Merry-Pippin.PNG',

    '(S)Forbidden Love - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Forbidden Love - Eowyn+Aragorn Starter':
      '/gemp-lotr/images/boosters/gala_2026/Forbidden_Love_Sealed-Eowyn-Aragorn.PNG',
    'Forbidden Love - Gimli+Galadriel Starter':
      '/gemp-lotr/images/boosters/gala_2026/Forbidden_Love_Sealed-Gimli-Galadriel.PNG',
    'Forbidden Love - Grima+Eowyn Starter':
      '/gemp-lotr/images/boosters/gala_2026/Forbidden_Love_Sealed-Grima-Eowyn.PNG',
    'Forbidden Love - Saruman+Pipeweed Starter':
      '/gemp-lotr/images/boosters/gala_2026/Forbidden_Love_Sealed-Saruman-Pipeweed.PNG',

    '(S)True Love - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'True Love - Sam+Oliphant Starter': '/gemp-lotr/images/boosters/gala_2026/True_Love_Sealed-Sam-Oliphant.PNG',
    'True Love - Shagrat+Shiny Things Starter':
      '/gemp-lotr/images/boosters/gala_2026/True_Love_Sealed-Shagrat-Mithril.PNG',
    'True Love - Smeagol+Forbidden Pool Fish Starter':
      '/gemp-lotr/images/boosters/gala_2026/True_Love_Sealed-Smeagol-Forbidden_Pool_Fish.PNG',
    'True Love - Warg+Gimli Starter': '/gemp-lotr/images/boosters/gala_2026/True_Love_Sealed-Warg-Gimli.PNG',

    '(S)Lineage - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Lineage - House of Eorl Starter': '/gemp-lotr/images/boosters/gala_2026/Lineage_Sealed-House_of_Eorl.PNG',
    'Lineage - House of Hurin Starter': '/gemp-lotr/images/boosters/gala_2026/Lineage_Sealed-House_of_Hurin.PNG',
    'Lineage - House of Telcontar Starter':
      '/gemp-lotr/images/boosters/gala_2026/Lineage_Sealed-House_of_Telcontar.PNG',
    'Lineage - Line of the Half-Elves Starter':
      '/gemp-lotr/images/boosters/gala_2026/Lineage_Sealed-Line_of_the_Half-Elves.PNG',

    '(S)Shelobs Lair - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Shelobs Lair - Cirith Ungol Orcs/Mountains Starter':
      '/gemp-lotr/images/boosters/gala_2026/Shelobs_Lair_Sealed-Cirith_Ungol_Orcs-Mountain_Dwarves.PNG',
    'Shelobs Lair - CU Uruks/Last Alliance Starter':
      '/gemp-lotr/images/boosters/gala_2026/Shelobs_Lair_Sealed-Cirith_Ungol_Uruks-Last_Alliance.PNG',
    'Shelobs Lair - Shelob/Smeagol Starter':
      '/gemp-lotr/images/boosters/gala_2026/Shelobs_Lair_Sealed-Shelob-Gollum.PNG',

    '(S)Knighted - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Knighted - Sir Billy+Peter Starter':
      '/gemp-lotr/images/boosters/gala_2026/Knighted_Sealed-Dain_Ironfoot-Castamir.PNG',
    'Knighted - Sir Ian M+Peter+Christopher Starter':
      '/gemp-lotr/images/boosters/gala_2026/Knighted_Sealed-Gandalf-Albert_Dreary-Saruman.PNG',
    'Knighted - Sir Ian M+Ian H+Christopher Starter':
      '/gemp-lotr/images/boosters/gala_2026/Knighted_Sealed-Gandalf-Bilbo-Saruman.PNG',
    'Knighted - Sir Peter+Christopher Starter':
      '/gemp-lotr/images/boosters/gala_2026/Knighted_Sealed-Rohirrim_Warrior-Castamir-Saruman.PNG',

    '(S)Move Limit - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Move Limit - Gandalf Starter': '/gemp-lotr/images/boosters/gala_2026/Move_Limit_Sealed-Gandalf-Dunland.PNG',
    'Move Limit - Gondor Starter': '/gemp-lotr/images/boosters/gala_2026/Move_Limit_Sealed-Gondor-Evil_Men.PNG',
    'Move Limit - Rohan Starter': '/gemp-lotr/images/boosters/gala_2026/Move_Limit_Sealed-Rohan-Sauron.PNG',
    'Move Limit - Smeagol Starter': '/gemp-lotr/images/boosters/gala_2026/Move_Limit_Sealed-Smeagol-Gollum.PNG',

    '(S)Alphabet DEGR - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Alphabet DEGR - DDD Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_DEGR_Sealed-DDD.PNG',
    'Alphabet DEGR - EEE Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_DEGR_Sealed-EEE.PNG',
    'Alphabet DEGR - GGG Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_DEGR_Sealed-GGG.PNG',
    'Alphabet DEGR - RRR Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_DEGR_Sealed-RRR.PNG',

    '(S)Alphabet AHST - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Alphabet AHST - AAA Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_AHST_Sealed-AAA.PNG',
    'Alphabet AHST - HHH Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_AHST_Sealed-HHH.PNG',
    'Alphabet AHST - SSS Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_AHST_Sealed-SSS.PNG',
    'Alphabet AHST - TTT Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_AHST_Sealed-TTT.PNG',

    '(S)Alphabet BFLW - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'Alphabet BFLW - BBB Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_BFLW_Sealed-BBB.PNG',
    'Alphabet BFLW - FFF Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_BFLW_Sealed-FFF.PNG',
    'Alphabet BFLW - LLL Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_BFLW_Sealed-LLL.PNG',
    'Alphabet BFLW - WWW Starter': '/gemp-lotr/images/boosters/gala_2026/Alphabet_BFLW_Sealed-WWW.PNG',

    '(S)The Great Eye - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    'The Great Eye - Dwarves+Gondor/Nazgul Starter':
      '/gemp-lotr/images/boosters/gala_2026/The_Great_Eye_Sealed-Dwarves+Gondor-Nazgul.PNG',
    'The Great Eye - Elves+Hobbits/Sauron Starter':
      '/gemp-lotr/images/boosters/gala_2026/The_Great_Eye_Sealed-Elves+Hobbits-Sauron.PNG',
    'The Great Eye - Gandalf+Theoden/Sauron Starter':
      '/gemp-lotr/images/boosters/gala_2026/The_Great_Eye_Sealed-Gandalf+Theoden-Sauron.PNG',
    'The Great Eye - Gondor/Isengard Starter':
      '/gemp-lotr/images/boosters/gala_2026/The_Great_Eye_Sealed-Gondor-Isengard.PNG',

    'Fellowship Site Pack': '/gemp-lotr/images/boosters/gala_2025/fellowship-site-pack.jpg',
    'Towers Site Pack': '/gemp-lotr/images/boosters/gala_2025/towers-site-pack.jpg',
    'King Site Pack': '/gemp-lotr/images/boosters/gala_2025/king-site-pack.jpg',
    'WOTR Site Pack': '/gemp-lotr/images/boosters/gala_2025/wotr-site-pack.jpg',
    'Hunters Site Pack': '/gemp-lotr/images/boosters/gala_2025/hunters-site-pack.jpg',

    '(S)DTM - Starter': '/gemp-lotr/images/boosters/starter_selection.png',
    DTMSealedD1: '/gemp-lotr/images/boosters/DTM_D1.png',
    DTMSealedD2: '/gemp-lotr/images/boosters/DTM_D2.png',
    DTMSealedD3: '/gemp-lotr/images/boosters/DTM_D3.png',
    DTMSealedD4: '/gemp-lotr/images/boosters/DTM_D4.png',
  },
};
