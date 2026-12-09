#!/usr/bin/env python3
"""The thresholds written on the cards, read from their definitions.

A card that says "spot 6 companions", "spot 5 burdens" or "while you have initiative" puts a step in the game: on
one side of the number nothing happens, on the other the card works.  A player has to know where the steps are
before deciding to play a sixth companion, take a third burden or empty the hand.  This script reads every card
definition (HJSON) and writes one row for each number of that kind it finds, with which side of the table the
number is counted on and whose card it is:

  gate     a requirement: the ability, trigger or modifier exists only past the number
  filter   a number inside a filter: the cards an effect may pick ("bearing 3 or more cards", "strength 7 or less")
  scale    an amount that grows with a count ("+1 for each burden"): no step, a slope
  compare  two computed amounts compared

relation says whom the number is about: "opponent" where a Shadow card counts something of the fellowship's (or a
Free Peoples card something of the Shadow's) -- a liability the other player can walk into or stay out of; "own"
where a card counts its own side's cards -- something to build towards; "shared" for the twilight pool, the site and
the like.

Nothing is written to the repository; the table goes to stdout or to --out.

  card_thresholds.py --out thresholds.tsv            every card
  card_thresholds.py --format pc_movie --summary     the steps a format's cards put in the game, counted
  card_thresholds.py --card 1_231                    one card's rows
"""
import argparse
import collections
import csv
import re
import sys
from pathlib import Path


def find_repo(start: Path) -> Path:
    for parent in [start] + list(start.parents):
        if (parent / "gemp-lotr" / "pom.xml").is_file():
            return parent
    raise SystemExit("Not inside the repository (no gemp-lotr/pom.xml above %s): pass --repo." % start)


# ----------------------------------------------------------------------------------------------------------------
# Whose cards a filter counts
# ----------------------------------------------------------------------------------------------------------------

FP_WORDS = {"companion", "ally", "follower", "ringbearer", "ringbound", "unbound", "hobbit", "elf", "dwarf", "ent",
            "dwarven", "elven", "gandalf", "gondor", "rohan", "shire", "free", "freeps", "freepeople", "freepeoples",
            "fp", "ranger", "knight", "valiant", "villager"}
SHADOW_WORDS = {"minion", "nazgul", "orc", "urukhai", "uruk", "troll", "balrog", "halftroll", "dunland", "isengard",
                "men", "moria", "raider", "sauron", "wraith", "ringwraith", "shadow", "lurker", "fierce", "tracker", "southron",
                "easterling", "corsair", "besieger", "wargrider"}
OWN_WORDS = {"your", "self", "you"}


def squash(text) -> str:
    return re.sub(r"[\s_\-]", "", str(text)).lower()


def filter_words(text: str) -> set:
    return {squash(w) for w in re.findall(r"[A-Za-z][A-Za-z _\-]*", str(text))}


def side_of_filter(text: str) -> str:
    """Which side's cards a filter can match: fp, shadow, own (the card's own side), mixed or any."""
    words = set()
    for w in filter_words(text):
        words.add(w)
        for part in re.split(r"(?<=.)(?=free|shadow)", w):
            words.add(part)
    fp, shadow = bool(words & FP_WORDS), bool(words & SHADOW_WORDS)
    if fp and shadow:
        return "mixed"
    if fp:
        return "fp"
    if shadow:
        return "shadow"
    if words & OWN_WORDS:
        return "own"
    return "any"


def spot_class(text: str) -> str:
    words = filter_words(text)
    if "companion" in words:
        return "companions"
    if "minion" in words:
        return "minions"
    side = side_of_filter(text)
    return {"fp": "fp-cards", "shadow": "shadow-cards"}.get(side, "cards")


def card_side(card: dict) -> str:
    side = squash(card.get("side", ""))
    if side.startswith("shadow"):
        return "shadow"
    if side.startswith("free"):
        return "fp"
    return "site" if squash(card.get("type", "")) == "site" else "none"


def relation(of_card: str, counted: str) -> str:
    if counted in ("table",):
        return "shared"
    if of_card in ("site", "none"):
        return "site" if of_card == "site" else "unclear"
    if counted == "own" or counted == of_card:
        return "own"
    if counted in ("fp", "shadow"):
        return "opponent"
    return "unclear"


# ----------------------------------------------------------------------------------------------------------------
# What is read as a threshold
# ----------------------------------------------------------------------------------------------------------------

def _int(value, default=1):
    try:
        return int(value)
    except (TypeError, ValueError):
        return value if value is not None else default


def _player_side(player, of_card: str) -> str:
    p = squash(player or "you")
    if p in ("you", "owner", "your"):
        return of_card if of_card in ("fp", "shadow") else "own"
    if p.startswith("free") or p in ("fp", "freeps"):
        return "fp"
    if p.startswith("shadow"):
        return "shadow"
    if p.startswith("opp"):
        return {"fp": "shadow", "shadow": "fp"}.get(of_card, "any")
    return "any"


def requirement_rows(node: dict, of_card: str):
    """(kind, quantity, cmp, n, counted side) for one requirement, or nothing if it is not a count."""
    t = squash(node.get("type", ""))
    f = node.get("filter", "")
    if t in ("canspot", "cantspot"):
        n = _int(node.get("count"), 1)
        yield "gate", "spot:" + squash(f), ">=" if t == "canspot" else "<", n, side_of_filter(f)
    elif t in ("canspotburdens", "cantspotburdens"):
        yield "gate", "burdens", ">=" if t.startswith("can") and not t.startswith("cant") else "<", _int(node.get("amount"), 1), "fp"
    elif t in ("canspotthreats", "cantspotthreats"):
        yield "gate", "threats", "<" if t.startswith("cant") else ">=", _int(node.get("amount"), 1), "fp"
    elif t == "canspottwilight":
        yield "gate", "twilight-pool", ">=", _int(node.get("amount"), 1), "table"
    elif t == "twilightpoollessthan":
        yield "gate", "twilight-pool", "<", _int(node.get("amount"), 1), "table"
    elif t == "canspotwounds":
        yield "gate", "wounds-on:" + squash(f), ">=", _int(node.get("amount"), 1), side_of_filter(f)
    elif t == "cardsinhandmorethan":
        yield "gate", "cards-in-hand", ">", _int(node.get("count"), 0), _player_side(node.get("player"), of_card)
    elif t == "haveinitiative":
        fp_has = squash(node.get("side", "")).startswith("free")
        # Initiative is the Free Peoples player's while that player holds 4 or more cards (CR 4.2 "initiative").
        yield "gate", "fp-hand(initiative:%s)" % ("fp" if fp_has else "shadow"), ">=" if fp_has else "<", 4, "fp"
    elif t == "hascardindeadpile":
        yield "gate", "dead-pile:" + squash(f or "any"), ">=", _int(node.get("count"), 1), "fp"
    elif t == "hascardindiscard":
        yield "gate", "discard:" + squash(f or "any"), ">=", _int(node.get("count"), 1), _player_side(node.get("player"), of_card)
    elif t == "hascardinhand":
        yield "gate", "in-hand:" + squash(f or "any"), ">=", _int(node.get("count"), 1), _player_side(node.get("player"), of_card)
    elif t == "hascardstacked":
        yield "gate", "stacked:" + squash(f) + ("@" + squash(node["on"]) if node.get("on") else ""), ">=", _int(node.get("count"), 1), side_of_filter(str(f) + "," + str(node.get("on", "")))
    elif t == "canspotculturetokens":
        yield "gate", "culture-tokens:" + squash(node.get("culture", "any")), ">=", _int(node.get("amount"), 1), side_of_filter(str(node.get("culture", "")) + "," + str(f))
    elif t in ("canspotfpcultures", "cantspotfpcultures"):
        yield "gate", "fp-cultures", "<" if t.startswith("cant") else ">=", _int(node.get("amount")), "fp"
    elif t == "canspotshadowcultures":
        yield "gate", "shadow-cultures", ">=", _int(node.get("amount")), "shadow"
    elif t == "canspotdifferentcultures":
        yield "gate", "different-cultures:" + squash(f or "any"), ">=", _int(node.get("count")), side_of_filter(f)
    elif t == "canspotsameculture":
        yield "gate", "same-culture:" + squash(f or "any"), ">=", _int(node.get("count")), side_of_filter(f)
    elif t == "controlssite":
        yield "gate", "sites-controlled", ">=", _int(node.get("count"), 1), _player_side(node.get("player"), of_card)
    elif t == "opponentdoesnotcontrolsite":
        yield "gate", "sites-controlled", "<", 1, {"fp": "shadow", "shadow": "fp"}.get(of_card, "any")
    elif t == "movecountminimum":
        yield "gate", "moves-this-turn", ">=", _int(node.get("amount")), "fp"
    elif t == "isahead":
        yield "gate", "fellowship-ahead", ">=", 1, "fp"
    elif t in ("threatlimit", "threatsremaining"):
        yield "gate", "threat-room" if t == "threatsremaining" else "threat-limit", ">=", _int(node.get("amount")), "fp"
    elif t == "location":
        # "siteNumber(4-6)", "regionNumber(1,2)": where on the path the card works.  Terrain and names are not counts.
        m = re.search(r"\b(siteNumber|regionNumber|region)\s*\(([^)]*)\)", str(f), re.I)
        if m:
            yield "gate", "at-" + m.group(1).lower().replace("number", ""), "in", re.sub(r"\s", "", m.group(2)), "table"
    elif t in ("isequal", "isnotequal", "isgreaterthan", "isgreaterthanorequal", "islessthan", "islessthanorequal"):
        cmp = {"isequal": "==", "isnotequal": "!=", "isgreaterthan": ">", "isgreaterthanorequal": ">=",
               "islessthan": "<", "islessthanorequal": "<="}[t]
        yield "compare", describe_value(node.get("firstNumber")), cmp, describe_value(node.get("secondNumber")), "any"


SCALES = {
    "foreachburden": ("burdens", "fp"), "burdencount": ("burdens", "fp"),
    "foreachthreat": ("threats", "fp"),
    "foreachtwilight": ("twilight-pool", "table"), "twilightcount": ("twilight-pool", "table"),
    "movecount": ("moves-this-turn", "fp"),
    "foreachfpculture": ("fp-cultures", "fp"), "foreachshadowculture": ("shadow-cultures", "shadow"),
    "foreachsiteyoucontrol": ("sites-controlled", "own"),
    "currentsitenumber": ("site-number", "table"), "nextsitenumber": ("site-number", "table"),
    "regionnumber": ("region", "table"), "turnnumber": ("turn", "table"),
    "fpculturecount": ("fp-cultures", "fp"), "sitecontrolcount": ("sites-controlled", "own"),
}
FILTER_SCALES = {
    "foreachyoucanspot": "spot:", "foreachwound": "wounds-on:", "foreachinhand": "in-hand:",
    "foreachindeadpile": "dead-pile:", "foreachindiscard": "discard:", "foreachstacked": "stacked:",
    "foreachculturetoken": "culture-tokens:", "foreachhasattached": "attached-to-it:",
    "foreachhinderedyoucanspot": "hindered:", "foreachculture": "cultures:", "foreachrace": "races:",
}


def describe_value(value) -> str:
    if isinstance(value, dict):
        t = squash(value.get("type", "?"))
        f = value.get("filter")
        return t + ("(" + squash(f) + ")" if f else "")
    return str(value)


def scale_rows(node: dict, of_card: str):
    t = squash(node.get("type", ""))
    detail = ",".join("%s=%s" % (k, describe_value(node[k])) for k in ("multiplier", "limit", "divider") if k in node)
    # "for each companion over 4" does nothing up to 4 and grows from 5: a step with a slope behind it.
    cmp, n = ("per-over", _int(node["over"], 0)) if "over" in node else ("per", "")
    if t in SCALES:
        quantity, counted = SCALES[t]
        if counted == "own":
            counted = of_card if of_card in ("fp", "shadow") else "own"
        yield "scale", quantity, cmp, n, counted, detail
    elif t in FILTER_SCALES:
        f = node.get("filter", node.get("culture", "any"))
        counted = side_of_filter(f)
        if t == "foreachindeadpile":
            counted = "fp"
        elif t in ("foreachinhand", "foreachindiscard"):
            counted = _player_side(node.get("hand", node.get("discard", node.get("player"))), of_card)
        yield "scale", FILTER_SCALES[t] + squash(f), cmp, n, counted, detail


FILTER_NUMBERS = re.compile(
    r"\b(hasAttachedCount|hasStackedCount|hasCultureTokenCount|minResistance|maxResistance|minStrength|maxStrength|"
    r"minVitality|maxVitality|minTwilight|maxTwilight|inSkirmishAgainst)\s*\(\s*(\d+)", re.I)
FILTER_QUANTITY = {
    "hasattachedcount": ("cards-attached", ">="), "hasstackedcount": ("cards-stacked", ">="),
    "hasculturetokencount": ("tokens-on-card", ">="),
    "minresistance": ("resistance", ">="), "maxresistance": ("resistance", "<="),
    "minstrength": ("strength", ">="), "maxstrength": ("strength", "<="),
    "minvitality": ("vitality", ">="), "maxvitality": ("vitality", "<="),
    "mintwilight": ("twilight-cost", ">="), "maxtwilight": ("twilight-cost", "<="),
    "inskirmishagainst": ("skirmishing-against", ">="),
}


def filter_rows(text: str):
    for m in FILTER_NUMBERS.finditer(text):
        quantity, cmp = FILTER_QUANTITY[m.group(1).lower()]
        yield "filter", quantity, cmp, int(m.group(2)), side_of_filter(text)


FLIP = {">=": "<", "<": ">=", ">": "<=", "<=": ">", "==": "!=", "!=": "==", "in": "not-in", "not-in": "in"}


def payoff_of(effect: dict) -> str:
    """What the ability, trigger or modifier does, as the types of its effects."""
    found = []

    def gather(node, depth):
        if depth > 4:
            return
        if isinstance(node, dict):
            t = node.get("type")
            if isinstance(t, str) and t not in found:
                found.append(t)
            for key in ("effect", "effects", "modifier", "true", "false"):
                if key in node:
                    gather(node[key], depth + 1)
        elif isinstance(node, list):
            for item in node:
                gather(item, depth)

    for key in ("effect", "modifier", "keyword"):
        if key in effect:
            gather(effect[key], 0)
    if "keyword" in effect and isinstance(effect["keyword"], str):
        found.append("keyword:" + effect["keyword"])
    return ",".join(found[:6])


def walk_effect(effect: dict, of_card: str):
    """Every threshold inside one entry of a card's `effects`: (kind, quantity, cmp, n, counted side, where, detail).
    A requirement under `not` is read with its comparison turned round."""
    seen = set()

    out = []

    def collect(node, path, negated):
        if isinstance(node, dict):
            t = squash(node.get("type", ""))
            flip = t == "not"
            if not flip:
                for found in list(requirement_rows(node, of_card)) + list(scale_rows(node, of_card)):
                    kind, quantity, cmp, n, counted = found[:5]
                    if negated and cmp in FLIP:
                        cmp = FLIP[cmp]
                    key = (kind, quantity, cmp, str(n))
                    if key not in seen:
                        seen.add(key)
                        out.append((kind, quantity, cmp, n, counted, "/".join(path) or "effect", found[5] if len(found) > 5 else ""))
            for key, child in node.items():
                if key != "type":
                    collect(child, path + [key], negated != flip)
        elif isinstance(node, list):
            for child in node:
                collect(child, path, negated)
        elif isinstance(node, str):
            for kind, quantity, cmp, n, counted in filter_rows(node):
                key = (kind, quantity, cmp, str(n))
                if key not in seen:
                    seen.add(key)
                    out.append((kind, quantity, cmp, n, counted, "/".join(path) or "effect", ""))

    collect(effect, [], False)
    return out


COLUMNS = ["id", "name", "set", "segment", "side", "culture", "cardtype", "twilight", "kind", "quantity", "cmp", "n",
           "detail", "counted", "relation", "class", "where", "effect", "phase", "payoff", "gametext"]


def rows_of(card_id: str, card: dict, g):
    of_card = card_side(card)
    effects = card.get("effects") or []
    if isinstance(effects, dict):
        effects = [effects]
    name = str(card.get("title", "?")) + (", " + str(card["subtitle"]) if card.get("subtitle") else "")
    base = {
        "id": card_id, "name": name, "set": g.split_id(card_id)[0], "segment": g.segment_of(card_id),
        "side": of_card, "culture": card.get("culture", ""), "cardtype": card.get("type", ""),
        "twilight": card.get("twilight", ""), "gametext": g.plain_text(str(card.get("gametext", "")))[:400],
    }
    for effect in effects:
        if not isinstance(effect, dict):
            continue
        payoff = payoff_of(effect)
        for kind, quantity, cmp, n, counted, where, detail in walk_effect(effect, of_card):
            row = dict(base)
            row.update(kind=kind, quantity=quantity, cmp=cmp, n=n, detail=detail, counted=counted, relation=relation(of_card, counted),
                       where=where, effect=effect.get("type", ""), phase=describe_phase(effect.get("phase", "")),
                       payoff=payoff)
            row["class"] = spot_class(quantity[5:]) if quantity.startswith("spot:") else quantity.split(":")[0].split("(")[0]
            yield row


def describe_phase(phase) -> str:
    return ",".join(str(p) for p in phase) if isinstance(phase, list) else str(phase)


# ----------------------------------------------------------------------------------------------------------------
# A format's cards
# ----------------------------------------------------------------------------------------------------------------

def format_pool(repo: Path, code: str, ids):
    """The blueprint ids a format plays with: its sets, an erratum in place of the card it corrects where the format
    names that errata set, and nothing from its banned list."""
    import hjson
    formats = hjson.loads((repo / "gemp-lotr" / "gemp-lotr-cards" / "src" / "main" / "resources" / "lotrFormats.hjson").read_text(encoding="utf-8"))
    chosen = [f for f in formats if f.get("code") == code]
    if not chosen:
        raise SystemExit("No format with code %s.  Codes: %s" % (code, ", ".join(sorted(str(f.get("code")) for f in formats))))
    fmt = chosen[0]
    sets = {int(s) for s in fmt.get("sets", [])}
    errata_sets = {int(s) for s in fmt.get("errataSets", []) or []}
    banned = {str(b) for b in fmt.get("banned", []) or []}
    ids = set(ids)
    pool = set()
    for card_id in ids:
        s, n = card_id.split("_")
        if int(s) not in sets or card_id in banned:
            continue
        erratum = "%d_%s" % (int(s) + 50, n)
        pool.add(erratum if int(s) + 50 in errata_sets and erratum in ids else card_id)
    return pool, fmt.get("name", code)


# ----------------------------------------------------------------------------------------------------------------

def summary(rows, title):
    print(title)
    print()

    def table(heading, chosen, limit=40):
        groups = collections.defaultdict(list)
        for r in chosen:
            groups[(r["class"], r["cmp"], str(r["n"]))].append(r)
        if not groups:
            return
        print(heading)
        ordered = sorted(groups.items(), key=lambda kv: (-len({r["id"] for r in kv[1]}), kv[0]))
        for (cls, cmp, n), members in ordered[:limit]:
            cards = sorted({r["id"]: r["name"] for r in members}.items())
            print("  %-26s %-3s %-4s %3d cards   %s%s" % (cls, cmp, n, len(cards), "; ".join(name for _, name in cards[:4]), " ..." if len(cards) > 4 else ""))
        if len(ordered) > limit:
            print("  ... and %d more" % (len(ordered) - limit))
        print()

    gates = [r for r in rows if r["kind"] in ("gate", "filter")]
    gates += [r for r in rows if r["cmp"] == "per-over"]
    steps = [r for r in gates if not (r["class"] in ("companions", "minions", "fp-cards", "shadow-cards", "cards") and str(r["n"]) == "1" and r["kind"] == "gate")]
    table("Shadow cards that count the fellowship (steps the Free Peoples player can walk into):",
          [r for r in steps if r["side"] == "shadow" and r["relation"] == "opponent"])
    table("Free Peoples cards that count the Shadow side (steps the Shadow player can walk into):",
          [r for r in steps if r["side"] == "fp" and r["relation"] == "opponent"])
    table("The twilight pool, the site and the like (either side's cards):",
          [r for r in steps if r["relation"] == "shared"], 25)
    table("Slopes: amounts that grow with a count of the other side's:",
          [r for r in rows if r["cmp"] == "per" and r["relation"] == "opponent"], 25)
    table("A card's own side, counted (2 or more; what a deck builds towards):",
          [r for r in steps if r["relation"] == "own" and r["kind"] == "gate"], 25)


MATRIX_CLASSES = ["companions", "burdens", "fp-hand", "cards-attached", "threats", "fp-cultures", "resistance",
                  "dead-pile", "wounds-on", "moves-this-turn", "twilight-pool"]


def matrix(per_format: dict):
    """The steps a fellowship can walk into (Shadow cards counting the fellowship, and either side's cards counting
    the twilight pool), one line a step, the number of cards behind it in each format."""
    codes = list(per_format)
    counts = collections.defaultdict(lambda: collections.defaultdict(set))
    for code, rows in per_format.items():
        for r in rows:
            if r["kind"] == "compare" or r["cmp"] == "per" or r["class"] not in MATRIX_CLASSES:
                continue
            if r["class"] == "twilight-pool":
                if r["side"] != "shadow":
                    continue
            elif not (r["side"] == "shadow" and r["relation"] == "opponent"):
                continue
            if r["class"] == "companions" and str(r["n"]) == "1" and r["kind"] == "gate":
                continue
            counts[(r["class"], r["cmp"], str(r["n"]))][code].add(r["id"])
    print("%-18s %-9s %-4s %s" % ("counted", "", "", " ".join("%14s" % c for c in codes)))

    def order(key):
        cls, cmp, n = key
        return MATRIX_CLASSES.index(cls), cmp, int(n) if n.lstrip("-").isdigit() else 99
    for key in sorted(counts, key=order):
        print("%-18s %-9s %-4s %s" % (key[0], key[1], key[2], " ".join("%14s" % (len(counts[key][c]) or ".") for c in codes)))


def load_reader(repo: Path):
    """The card test campaign's reader of card definitions (gempcards.py), from the repository's skills."""
    sys.path.insert(0, str(repo / ".claude" / "skills" / "card-test-campaign" / "scripts"))
    import gempcards
    return gempcards


def all_rows(repo: Path):
    """Every card's rows, for another script: (rows, the reader)."""
    g = load_reader(repo)
    index = g.card_index()
    rows = []
    for card_id in sorted(index, key=g.id_sort_key):
        rows.extend(rows_of(card_id, index[card_id].parsed(), g))
    return rows, g


def is_step(row) -> bool:
    """A number a player can stand on either side of: a gate or a filter with a count in it, or "for each over N".
    Not a plain "spot a companion", not a slope, not a comparison of two computed amounts."""
    if row["kind"] == "compare" or row["cmp"] == "per":
        return False
    return not (row["kind"] == "gate" and str(row["n"]) == "1" and row["class"] in ("companions", "minions", "fp-cards", "shadow-cards", "cards"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--repo", help="the repository root (default: found from this script's place, then from the working directory)")
    parser.add_argument("--out", help="write the table here as TSV (default: stdout, unless --summary)")
    parser.add_argument("--format", help="only the cards of this format (its code in lotrFormats.hjson)")
    parser.add_argument("--summary", action="store_true", help="print the steps counted by kind instead of the table")
    parser.add_argument("--matrix", metavar="CODES", help="format codes, comma-separated: count the steps a fellowship can walk into, format by format")
    parser.add_argument("--card", action="append", help="only this blueprint id (may be given more than once)")
    args = parser.parse_args()

    if args.repo:
        repo = Path(args.repo).resolve()
    else:
        try:
            repo = find_repo(Path(__file__).resolve().parent)
        except SystemExit:
            repo = find_repo(Path.cwd().resolve())
    g = load_reader(repo)
    index = g.card_index()
    ids = sorted(index, key=g.id_sort_key)
    if args.matrix:
        every = {}
        for card_id in ids:
            every[card_id] = list(rows_of(card_id, index[card_id].parsed(), g))
        per_format = {}
        for code in args.matrix.split(","):
            pool, _ = format_pool(repo, code.strip(), ids)
            per_format[code.strip()] = [r for card_id in ids if card_id in pool for r in every[card_id]]
        matrix(per_format)
        return
    title = "Every card definition"
    if args.format:
        pool, name = format_pool(repo, args.format, ids)
        ids = [i for i in ids if i in pool]
        title = "%s (%s): %d cards" % (name, args.format, len(ids))
    if args.card:
        ids = [i for i in ids if i in set(args.card)]

    rows, unread = [], []
    for card_id in ids:
        try:
            card = index[card_id].parsed()
        except Exception as e:  # a definition the hjson package cannot read is reported, not skipped silently
            unread.append((card_id, str(e).split("\n")[0][:100]))
            continue
        rows.extend(rows_of(card_id, card, g))

    if args.summary:
        summary(rows, title)
    if args.out or not args.summary:
        handle = open(args.out, "w", encoding="utf-8", newline="") if args.out else sys.stdout
        writer = csv.DictWriter(handle, fieldnames=COLUMNS, delimiter="\t", quoting=csv.QUOTE_NONE, escapechar="\\", extrasaction="ignore")
        writer.writeheader()
        for r in rows:
            writer.writerow({k: str(v).replace("\t", " ").replace("\n", " ") for k, v in r.items()})
        if args.out:
            handle.close()
    print("%d cards read, %d rows, %d cards with a row%s" % (
        len(ids) - len(unread), len(rows), len({r["id"] for r in rows}),
        "; %d definitions could not be read: %s" % (len(unread), ", ".join(i for i, _ in unread[:12])) if unread else ""), file=sys.stderr)


if __name__ == "__main__":
    main()
