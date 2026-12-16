#!/usr/bin/env python3
"""Write a council's notes on cards from its sittings.

  python3 scripts/council_notes.py <sittings files...> --out bot-models/bot-notes/council-notes.json

A sitting (BotVsBot -Dcouncil.sittings, CouncilSittings.java) is one decision a council bot thought over: every
answer it tried, the card each belongs to, and the chance of winning each came to. A note is the average, over all
the sittings an answer turns up in, of how much better or worse it came out than the alternative: for an action,
than passing; for a choice or a card to pick, than the average of what was offered. Notes.java reads the file and
NotesBot plays from it.

Keys, as Notes.java builds them: an action is card|verb|PHASE|mine (verb: the first word of the action's text;
mine: 1 on the player's own turn) with *|verb|PHASE|mine for any card; a choice is question|answer|PHASE|mine; a
card picked is question|card|PHASE|mine. Values are [times seen, average].
"""
import argparse, collections, json, re

CARD = re.compile(r"^(\d+_\d+)")


def card(bp):
    m = CARD.match(bp)
    return m.group(1) if m else bp


def verb(text):
    text = re.sub(r"<[^>]*>", "", text or "").strip().lower()
    return text.split(" ", 1)[0]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("sittings", nargs="+")
    ap.add_argument("--out", required=True)
    ap.add_argument("--lean", type=float, default=10, help="sightings the general note counts for beside a card's own")
    ap.add_argument("--least", type=int, default=3, help="notes seen fewer times than this are not written")
    ap.add_argument("--show", type=int, default=15, help="print this many of the best and worst actions")
    a = ap.parse_args()
    sums = {"act": collections.defaultdict(lambda: [0, 0.0]), "choice": collections.defaultdict(lambda: [0, 0.0]),
            "cards": collections.defaultdict(lambda: [0, 0.0])}
    sittings = 0
    for path in a.sittings:
        for line in open(path, encoding="utf-8"):
            try:
                s = json.loads(line)
            except ValueError:
                continue
            answers = [x for x in s["answers"] if "v" in x]
            if len(answers) < 2 or s["ph"] in ("None", "null"):
                continue
            sittings += 1
            when = f"{s['ph']}|{s['mine']}"
            if s["type"] == "CARD_ACTION_CHOICE":
                passing = [x["v"] for x in answers if x["k"] == "pass"]
                if not passing:
                    continue
                ctx = s.get("ctx")  # Notes.context: in a skirmish, how it stands and whether it is the Ring-bearer's
                for x in answers:
                    if x["k"] == "act" and x.get("bp"):
                        keys = [f"{card(x['bp'][0])}|{verb(x.get('txt'))}|{when}", f"*|{verb(x.get('txt'))}|{when}"]
                        if ctx:
                            keys += [k + "|" + ctx for k in keys]
                        for key in keys:
                            t = sums["act"][key]
                            t[0] += 1
                            t[1] += x["v"] - passing[0]
            elif s["type"] == "MULTIPLE_CHOICE":
                mean = sum(x["v"] for x in answers) / len(answers)
                for x in answers:
                    t = sums["choice"][f"{s['q']}|{x.get('txt')}|{when}"]
                    t[0] += 1
                    t[1] += x["v"] - mean
            elif s["type"] == "CARD_SELECTION":
                mean = sum(x["v"] for x in answers) / len(answers)
                for x in answers:
                    if len(x.get("bp") or []) == 1:
                        t = sums["cards"][f"{s['q']}|{card(x['bp'][0])}|{when}"]
                        t[0] += 1
                        t[1] += x["v"] - mean
    out = {"lean": a.lean, "sittings": sittings}
    for kind, table in sums.items():
        out[kind] = {k: [n, round(total / n, 5)] for k, (n, total) in sorted(table.items()) if n >= a.least}
    json.dump(out, open(a.out, "w", encoding="utf-8"), separators=(",", ":"), ensure_ascii=False)
    print(f"{sittings} sittings; notes on {len(out['act'])} actions, {len(out['choice'])} choices, {len(out['cards'])} cards picked")
    general = sorted(((k, v) for k, v in out["act"].items() if k.startswith("*|")), key=lambda t: -t[1][0])
    print("any card, by what is done and when (times seen, worth against passing):")
    for k, (n, mean) in general[:20]:
        print(f"  {k:34s} {n:7d}  {mean:+.3f}")
    own = sorted(((k, v) for k, v in out["act"].items() if not k.startswith("*|") and v[0] >= 20), key=lambda t: t[1][1])
    for title, rows in (("worst", own[:a.show]), ("best", own[-a.show:][::-1])):
        print(f"{title} actions seen 20 times or more:")
        for k, (n, mean) in rows:
            print(f"  {k:34s} {n:7d}  {mean:+.3f}")


if __name__ == "__main__":
    main()
