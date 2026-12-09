#!/usr/bin/env python3
"""Which of the cards' thresholds are in the decks people play, and in which decks.

card_thresholds.py lists the steps card text puts in the game ("spot 6 companions", "spot 5 burdens").  A step is
only in a game if its card is in the opponent's deck, and the cards differ: one is splashed into nearly every deck,
another is only ever played beside its own culture.  This script reads decklists and says, for each Shadow card
with a step the fellowship can walk into:

  share   of decks that hold it at all
  home    the same among decks where the card's culture is one of the deck's main Shadow cultures
  away    the same among decks where it is not: how far the card is splashed
  copies  how many a deck that holds it runs

and, with --given, the share among decks running each Shadow culture: what seeing that culture across the table
does to the chance the card is there.

A deck's main Shadow cultures are those with at least a fifth of its Shadow cards (and four cards).

Decks come from GEMP's published game summaries (https://files.lotrtcgpc.net/replays/, one JSON a game with both
decklists; a deck counts once for every game it was played in, so the shares are of the decks met at a table) and
from Red Book's seed files (each deck once).  Both are other people's decks: read here, never written anywhere.

  threshold_decks.py --summaries Replay_Summaries_2025-02.zip [more zips or folders] --format fotr_block
  threshold_decks.py --redbook <redbook>/docker/data/seed-decks --format movie --given
  threshold_decks.py --summaries *.zip --out step-cards.tsv           every format, as a table
"""
import argparse
import collections
import csv
import glob
import json
import os
import re
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import card_thresholds as ct  # noqa: E402


def clean_id(card: str, mapping: dict) -> str:
    """A decklist's card id as the definitions know it: no foil or tengwar mark, a promo as the card it copies."""
    card = re.sub(r"[*T]+$", "", str(card).strip())
    return mapping.get(card, card)


def blueprint_mapping(repo: Path) -> dict:
    mapping = {}
    path = repo / "gemp-lotr" / "gemp-lotr-cards" / "src" / "main" / "resources" / "blueprintMapping.txt"
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            parts = line.split(",")
            if len(parts) >= 2:
                mapping[parts[0].strip()] = parts[1].strip()
    return mapping


def format_codes(repo: Path) -> dict:
    text = (repo / "gemp-lotr" / "gemp-lotr-cards" / "src" / "main" / "resources" / "lotrFormats.hjson").read_text(encoding="utf-8")
    return {name.strip(): code.strip() for name, code in re.findall(r"^\s*name:\s*(.+?)\s*$\s*code:\s*(\S+)", text, re.M)}


def summary_decks(paths, codes, mapping):
    """(format code, {card: copies}) for every deck of every started game in the summaries (zips or folders)."""
    def games():
        for path in paths:
            if os.path.isdir(path):
                for name in glob.glob(os.path.join(path, "**", "*.json"), recursive=True):
                    with open(name, "rb") as f:
                        yield f.read()
            else:
                with zipfile.ZipFile(path) as z:
                    for name in z.namelist():
                        if name.endswith(".json"):
                            yield z.read(name)
    for raw in games():
        try:
            summary = json.loads(raw)
        except ValueError:
            continue
        info = summary.get("GameReplayInfo") or {}
        code = codes.get(info.get("format_name") or "")
        if code is None or not summary.get("GameStarted") or summary.get("Canceled"):
            continue
        for deck in (summary.get("Decks") or {}).values():
            cards = deck.get("DrawDeck") or []
            if len(cards) >= 40:
                yield code, collections.Counter(clean_id(c, mapping) for c in cards)


def redbook_decks(folder, mapping):
    for path in sorted(glob.glob(os.path.join(folder, "seed-*.json"))):
        data = json.load(open(path, encoding="utf-8"))
        for d in data["decks"]:
            cards = collections.Counter()
            for c in d.get("drawDeck") or []:
                cards[clean_id(c["card"], mapping)] += int(c.get("count", 1))
            if d.get("gempFormat") and sum(cards.values()) >= 40:
                yield d["gempFormat"], cards


def main_cultures(deck: dict, shadow_culture: dict) -> frozenset:
    by_culture = collections.Counter()
    for card, copies in deck.items():
        culture = shadow_culture.get(card)
        if culture:
            by_culture[culture] += copies
    total = sum(by_culture.values())
    return frozenset(c for c, n in by_culture.items() if n >= 4 and n * 5 >= total)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--repo")
    parser.add_argument("--summaries", nargs="*", default=[], help="GEMP Replay_Summaries zips, or folders of their JSON")
    parser.add_argument("--redbook", help="Red Book's seed-decks folder")
    parser.add_argument("--format", action="append", help="only this format code (may be given more than once)")
    parser.add_argument("--min-share", type=float, default=0.01, help="leave out cards in fewer decks than this share (default 0.01)")
    parser.add_argument("--given", action="store_true", help="also print each card's share among decks running each Shadow culture")
    parser.add_argument("--out", help="write every card of every format here as TSV")
    args = parser.parse_args()
    if not args.summaries and not args.redbook:
        parser.error("give --summaries, --redbook or both")

    repo = Path(args.repo).resolve() if args.repo else ct.find_repo(Path(__file__).resolve().parent)
    rows, g = ct.all_rows(repo)
    index = g.card_index()
    mapping = blueprint_mapping(repo)

    shadow_culture, name = {}, {}
    for card_id, card in index.items():
        if ct.squash(card.field("side", "")).startswith("shadow"):
            shadow_culture[card_id] = ct.squash(card.field("culture", "") or "none")
        name[card_id] = g.full_name(card)
    steps = collections.defaultdict(list)  # card -> its steps, as text
    for r in rows:
        if r["side"] == "shadow" and r["relation"] == "opponent" and ct.is_step(r):
            label = "%s %s %s" % (r["class"], r["cmp"], r["n"])
            if label not in steps[r["id"]]:
                steps[r["id"]].append(label)

    sources = []
    if args.summaries:
        sources.append(("gemp", summary_decks(args.summaries, format_codes(repo), mapping)))
    if args.redbook:
        sources.append(("redbook", redbook_decks(args.redbook, mapping)))

    out_rows = []
    for source, decks in sources:
        by_format = collections.defaultdict(collections.Counter)  # format -> {deck as a sorted tuple: times met}
        for code, deck in decks:
            if args.format and code not in args.format:
                continue
            by_format[code][tuple(sorted(deck.items()))] += 1
        for code in sorted(by_format, key=lambda c: -sum(by_format[c].values())):
            met = by_format[code]
            total = sum(met.values())
            holds = collections.Counter()      # card -> weight of decks holding it
            copies = collections.Counter()     # card -> copies summed over those
            home, home_all = collections.Counter(), collections.Counter()
            given, given_all = collections.defaultdict(collections.Counter), collections.Counter()
            for deck_items, weight in met.items():
                deck = dict(deck_items)
                mains = main_cultures(deck, shadow_culture)
                for culture in mains:
                    given_all[culture] += weight
                for card in steps:
                    own = shadow_culture.get(card)
                    if own in mains:
                        home_all[card] += weight
                    if card in deck:
                        holds[card] += weight
                        copies[card] += weight * deck[card]
                        if own in mains:
                            home[card] += weight
                        for culture in mains:
                            given[card][culture] += weight
            cultures = [c for c, n in given_all.most_common() if n >= total * 0.02]
            listed = []
            for card, weight in holds.most_common():
                away_all = total - home_all[card]
                row = {
                    "source": source, "format": code, "decks_met": total, "decks_distinct": len(met), "id": card,
                    "name": name.get(card, "?"), "culture": shadow_culture.get(card, ""), "steps": "; ".join(steps[card]),
                    "share": weight / total, "copies": copies[card] / weight,
                    "home": home[card] / home_all[card] if home_all[card] else None,
                    "away": (weight - home[card]) / away_all if away_all else None,
                    "given": {c: given[card][c] / given_all[c] for c in cultures},
                }
                out_rows.append(row)
                if row["share"] >= args.min_share:
                    listed.append(row)
            if not args.out or args.format:
                pct = lambda v: "   - " if v is None else "%4.0f%%" % (100 * v)
                print("\n%s, %s: %d decks met, %d distinct; main Shadow cultures: %s" % (
                    source, code, total, len(met), ", ".join("%s %.0f%%" % (c, 100 * given_all[c] / total) for c in cultures)))
                print("  %-44s %-10s %6s %6s %6s %6s  %s" % ("card", "culture", "share", "home", "away", "copies", "steps"))
                for row in listed:
                    print("  %-44s %-10s %s  %s  %s %6.1f  %s" % (
                        (row["name"] + " " + row["id"])[:44], row["culture"][:10], pct(row["share"]), pct(row["home"]), pct(row["away"]),
                        row["copies"], row["steps"][:70]))
                    if args.given:
                        print("  %-44s %s" % ("", "  ".join("%s %s" % (c, pct(v).strip()) for c, v in row["given"].items())))
    if args.out:
        with open(args.out, "w", encoding="utf-8", newline="") as f:
            w = csv.writer(f, delimiter="\t")
            w.writerow(["source", "format", "decks_met", "decks_distinct", "id", "name", "culture", "steps", "share", "copies", "home", "away", "given"])
            for r in out_rows:
                w.writerow([r["source"], r["format"], r["decks_met"], r["decks_distinct"], r["id"], r["name"], r["culture"], r["steps"],
                            "%.4f" % r["share"], "%.2f" % r["copies"], "" if r["home"] is None else "%.4f" % r["home"],
                            "" if r["away"] is None else "%.4f" % r["away"], " ".join("%s=%.3f" % kv for kv in r["given"].items())])
        print("%d rows written to %s" % (len(out_rows), args.out), file=sys.stderr)


if __name__ == "__main__":
    main()
