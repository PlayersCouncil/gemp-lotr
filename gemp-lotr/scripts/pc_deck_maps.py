#!/usr/bin/env python3
"""Give people's PC-format decks the Map today's rules ask for, so that DeckSuite can make a suite of them.

    python3 scripts/pc_deck_maps.py decks/gemp/pc_movie decks/gemp-pc/pc_movie
    BOT_MAIN=com.gempukku.lotro.bots.simulation.DeckSuite ./bot-vs-bot.sh decks/gemp-pc --train 150 --test 60

The PC formats now want a Map in every deck (Path of the Fellowship 102_74, Road to the Towers 102_75, Journey of
the King 102_76: each holds the adventure deck to one site path), and the decks in GEMP's summaries of 2024-25
were built before that. A deck whose nine sites are all of one path gets that path's Map as a fifth field; any
other deck is left out. The old card ids in those decks are a separate matter: BotVsBot.loadDeck applies the
format's errata as the hall does when a deck is brought to a table. Of 453 Movie Block (PC) decks, 423 are of one
path and 421 are legal with both.

The decks are other people's: the output folder is not for committing.
"""
import collections
import glob
import os
import re
import sys
from pathlib import Path

MAPS = {"fellowship": "102_74", "towers": "102_75", "king": "102_76"}


def main():
    source, target = sys.argv[1], sys.argv[2]
    repo = Path(__file__).resolve().parents[2]
    sys.path.insert(0, str(repo / ".claude" / "skills" / "card-test-campaign" / "scripts"))
    import gempcards
    index = gempcards.card_index()
    os.makedirs(target, exist_ok=True)
    seen = collections.Counter()
    for path in sorted(glob.glob(os.path.join(source, "*.txt"))):
        lines = open(path, encoding="utf-8").read().splitlines()
        notes = [l for l in lines if l.startswith("#")]
        parts = "".join(l for l in lines if not l.startswith("#")).replace(" ", "").split("|")
        if len(parts) != 4:
            seen["not four fields"] += 1
            continue
        blocks = set()
        for site in parts[2].split(","):
            site = re.sub(r"[*T]+$", "", site)
            blocks.add(str((index[site].parsed() if site in index else {}).get("block", "?")).lower())
        key = ",".join(sorted(blocks))
        seen[key] += 1
        if key in MAPS:
            with open(os.path.join(target, os.path.basename(path)), "w", encoding="utf-8") as out:
                out.write("\n".join(notes + ["|".join(parts + [MAPS[key]])]) + "\n")
    print("site paths:", dict(seen))


if __name__ == "__main__":
    main()
