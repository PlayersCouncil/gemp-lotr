#!/usr/bin/env python3
"""Write Red Book's archived decks as GEMP deck files, for bot games on decks people built.

  python3 scripts/redbook_decks.py <redbook>/docker/data/seed-decks  decks/redbook
  python3 scripts/redbook_decks.py decks.jsonl.gz                    decks/redbook

Takes Red Book's seed files (seed-*.json), or one extract of them (a .jsonl.gz with id, gempFormat, ringBearer,
ring, sites, draw). Writes decks/redbook/<gemp format>/<source>-<id>.txt, one deck a file, in the form BotVsBot
reads: ringbearer|ring|sites|cards. Only whole decks whose format GEMP knows by name are written; whether a deck is
legal in that format today is for DeckSuite to say.
"""
import glob, gzip, json, os, re, sys


def decks(source):
    if os.path.isdir(source):
        for path in sorted(glob.glob(os.path.join(source, "seed-*.json"))):
            data = json.load(open(path, encoding="utf-8"))
            for d in data["decks"]:
                yield {"id": f"{data['source']}:{d['sourceId']}", "gempFormat": d.get("gempFormat"),
                       "ringBearer": d.get("ringBearer"), "ring": d.get("ring"), "sites": d.get("sites") or [],
                       "draw": {c["card"]: c["count"] for c in d.get("drawDeck", [])}, "title": d.get("title")}
    else:
        for line in gzip.open(source, "rt", encoding="utf-8"):
            yield json.loads(line)


def main():
    source, out = sys.argv[1], sys.argv[2]
    written = {}
    for d in decks(source):
        cards = [card for card, count in d["draw"].items() for _ in range(count)]
        if not (d.get("gempFormat") and d.get("ringBearer") and d.get("ring") and len(d["sites"]) >= 9 and len(cards) >= 40):
            continue
        folder = os.path.join(out, d["gempFormat"])
        os.makedirs(folder, exist_ok=True)
        name = re.sub(r"[^A-Za-z0-9_.-]+", "-", d["id"])
        with open(os.path.join(folder, name + ".txt"), "w", encoding="utf-8") as f:
            f.write(f"# {d.get('title') or ''}\n".replace("\r", " "))
            f.write(f"{d['ringBearer']}|{d['ring']}|{','.join(d['sites'])}|\n{','.join(cards)}\n")
        written[d["gempFormat"]] = written.get(d["gempFormat"], 0) + 1
    for fmt, n in sorted(written.items(), key=lambda t: -t[1]):
        print(f"{n:5d}  {fmt}")


if __name__ == "__main__":
    main()
