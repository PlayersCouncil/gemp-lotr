#!/usr/bin/env python3
"""Write the decks people played on GEMP as deck files, from the published game summaries.

  python3 -I scripts/gemp_decks.py <folder of unzipped Replay_Summaries> decks/gemp [--min-games 2]

https://files.lotrtcgpc.net/replays/ publishes a zip of summaries a month (GEMP-LOTR-Replay_Summaries_<month>.zip):
one JSON per game with both decklists, the format, who went first and how it ended. This writes every distinct deck
as decks/gemp/<format code>/<hash>.txt in the form BotVsBot reads (ringbearer|ring|sites|cards), under the format
the game was played in, and decks/gemp/games.csv with how each deck's games ended. Card ids are GEMP's own, errata
included, so PC formats work as they are. DeckSuite then keeps the decks that are legal today and makes the suites.

The decks are other players': decks/gemp is not for committing.
"""
import collections, csv, glob, hashlib, json, os, re, sys


def formats(hjson):
    """Format names to codes, read off lotrFormats.hjson."""
    text = open(hjson, encoding="utf-8").read()
    return {name.strip(): code.strip() for name, code in re.findall(r"^\s*name:\s*(.+?)\s*$\s*code:\s*(\S+)", text, re.M)}


def ending(info, summary):
    words = ((info.get("win_reason") or "") + " " + (info.get("lose_reason") or "")).lower()
    if summary.get("Conceded") or "conced" in words:
        return "conceded"
    if "site 9" in words or "surviving" in words:
        return "site9"
    if "corrupt" in words:
        return "corrupt"
    if "dead" in words or "killed" in words:
        return "kill"
    return "other"


def main():
    source, out = sys.argv[1], sys.argv[2]
    least = int(sys.argv[sys.argv.index("--min-games") + 1]) if "--min-games" in sys.argv else 2
    here = os.path.dirname(os.path.abspath(__file__))
    codes = formats(os.path.join(here, "..", "gemp-lotr-cards", "src", "main", "resources", "lotrFormats.hjson"))
    decks, record, unknown = {}, collections.defaultdict(collections.Counter), collections.Counter()
    for path in glob.glob(os.path.join(source, "**", "*.json"), recursive=True):
        try:
            summary = json.load(open(path, encoding="utf-8"))
        except (ValueError, OSError):
            continue
        info = summary.get("GameReplayInfo") or {}
        code = codes.get(info.get("format_name") or "")
        if not summary.get("GameStarted") or summary.get("Canceled"):
            continue
        if code is None:
            unknown[info.get("format_name")] += 1
            continue
        how = ending(info, summary)
        for player, deck in (summary.get("Decks") or {}).items():
            sites, cards = deck.get("AdventureDeck") or [], deck.get("DrawDeck") or []
            if not (deck.get("RingBearer") and deck.get("Ring") and len(sites) >= 9 and len(cards) >= 40):
                continue
            line = f"{deck['RingBearer']}|{deck['Ring']}|{','.join(sites)}|\n{','.join(sorted(cards))}\n"
            key = (code, hashlib.sha1(line.encode()).hexdigest()[:12])
            decks[key] = line
            record[key]["games"] += 1
            record[key]["won" if player == info.get("winner") else "lost"] += 1
            record[key][("won by " if player == info.get("winner") else "lost by ") + how] += 1
    written = collections.Counter()
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "games.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        columns = ["games", "won", "lost"] + [a + b for a in ("won by ", "lost by ") for b in ("site9", "kill", "corrupt", "conceded", "other")]
        w.writerow(["format", "deck"] + columns)
        for (code, name), line in sorted(decks.items()):
            if record[(code, name)]["games"] < least:
                continue
            os.makedirs(os.path.join(out, code), exist_ok=True)
            with open(os.path.join(out, code, name + ".txt"), "w", encoding="utf-8") as d:
                d.write(f"# played {record[(code, name)]['games']} times on GEMP\n" + line)
            w.writerow([code, name] + [record[(code, name)][c] for c in columns])
            written[code] += 1
    for code, n in written.most_common():
        print(f"{code:24s} {n} decks")
    if unknown:
        print("formats this build does not know by name:", dict(unknown.most_common(8)))


if __name__ == "__main__":
    main()
