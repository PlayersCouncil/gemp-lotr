#!/usr/bin/env python3
"""How well can the cards an opponent has shown predict the cards still hidden?

Three beliefs about an opponent's deck, each asked the same questions on decks it has not seen:

  bag       every hidden card is like the format's cards as a whole (the marginal)
  seen      what the council's Belief.Seen does: each hidden card is another copy of a shown card, with weight
            SHOWN for each shown card, or a card from the format's bag, with weight USUAL
  decks     real decklists, each weighed by how often it is played and by the chance it would have shown exactly
            these cards (drawn without replacement); the hidden cards are that deck's remainder

Decks are GEMP's game summaries: the library is every deck of the earlier months, the questions are asked of the
decks of the last month, with k of their cards shown at random.  Two scores:

  next card   the mean log-probability each belief gives the next hidden card to be shown (higher is better)
  step cards  for the format's commonest threshold cards (from threshold_decks.py's table): the Brier score of
              "a copy is still among the hidden cards"
"""
import argparse, collections, glob, json, math, os, random, re, sys, zipfile
import numpy as np

EPS = float(os.environ.get('EPS', '0.1'))
SHOWN, USUAL = 2.0, 12.0  # Belief.Seen's council.belief.shown and council.belief.usual


def clean(card):
    return re.sub(r"[*T]+$", "", card)


def read(zips, code_of):
    """month -> format -> list of decks (Counter)"""
    out = collections.defaultdict(lambda: collections.defaultdict(list))
    for z in zips:
        month = re.search(r"(\d{4}-\d{2})", os.path.basename(z)).group(1)
        with zipfile.ZipFile(z) as zf:
            for n in zf.namelist():
                if not n.endswith(".json"):
                    continue
                try:
                    s = json.loads(zf.read(n))
                except ValueError:
                    continue
                info = s.get("GameReplayInfo") or {}
                code = code_of.get(info.get("format_name") or "")
                if code is None or not s.get("GameStarted") or s.get("Canceled"):
                    continue
                for d in (s.get("Decks") or {}).values():
                    cards = d.get("DrawDeck") or []
                    if len(cards) >= 40:
                        out[month][code].append(collections.Counter(clean(c) for c in cards))
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--zips", nargs="+", required=True)
    ap.add_argument("--formats", required=True, help="lotrFormats.hjson")
    ap.add_argument("--sides", required=True, help="tsv: card id, side (fp/shadow)")
    ap.add_argument("--steps", required=True, help="threshold_decks.py's table")
    ap.add_argument("--format", default="fotr_block")
    ap.add_argument("--cases", type=int, default=1500)
    ap.add_argument("--novel", action="store_true", help="leave out of the library every deck identical to the one asked about")
    a = ap.parse_args()
    text = open(a.formats, encoding="utf-8").read()
    code_of = {n.strip(): c.strip() for n, c in re.findall(r"^\s*name:\s*(.+?)\s*$\s*code:\s*(\S+)", text, re.M)}
    side = dict(line.rstrip("\n").split("\t") for line in open(a.sides, encoding="utf-8"))
    data = read(sorted(a.zips), code_of)
    months = sorted(data)
    train = [d for m in months[:-1] for d in data[m][a.format]]
    test = data[months[-1]][a.format]
    lib = collections.Counter(tuple(sorted(d.items())) for d in train)
    cards = sorted({c for d in lib for c, _ in d} | {c for d in test for c in d})
    col = {c: i for i, c in enumerate(cards)}
    M = np.zeros((len(lib), len(cards)), dtype=np.int16)
    W = np.zeros(len(lib))
    keys = list(lib)
    for i, d in enumerate(keys):
        W[i] = lib[d]
        for c, n in d:
            M[i, col[c]] = n
    N = M.sum(1)
    bag = (M * W[:, None]).sum(0)
    is_shadow = np.array([side.get(c) == "shadow" for c in cards])
    is_fp = np.array([side.get(c) == "fp" for c in cards])
    bag_sh, bag_fp = bag * is_shadow, bag * is_fp
    bag_p = 0.5 * bag_sh / bag_sh.sum() + 0.5 * bag_fp / bag_fp.sum()  # a hidden card: half Shadow, half Free Peoples

    # the format's commonest step cards
    steps = []
    for line in open(a.steps, encoding="utf-8"):
        f = line.rstrip("\n").split("\t")
        if f[0] == "gemp" and f[1] == a.format and f[4] in col and float(f[8]) >= 0.05:
            steps.append(f[4])
    steps = steps[:16]
    lg = np.array([math.lgamma(i + 1) for i in range(2000)])

    def logcomb(n, k):
        n = np.asarray(n)
        out = np.full(n.shape, -np.inf)
        ok = n >= k
        out[ok] = lg[n[ok]] - lg[k] - lg[n[ok] - k]
        return out

    rng = random.Random(7)
    ks = [0, 2, 4, 8, 12, 20]
    score = {m: {k: [0.0, 0] for k in ks} for m in ("bag", "seen", "decks")}
    brier = {m: {k: [0.0, 0] for k in ks} for m in ("bag", "seen", "decks")}
    known = 0
    sample = rng.sample(test, min(a.cases, len(test)))
    for deck in sample:
        key = tuple(sorted(deck.items()))
        if key in lib:
            known += 1
        order = [c for c, n in deck.items() for _ in range(n)]
        rng.shuffle(order)
        size = len(order)
        for k in ks:
            shown = collections.Counter(order[:k])
            nxt = order[k]
            hidden = size - k
            # decks: posterior over the library
            ll = np.log(W).copy()
            if a.novel and key in lib:
                ll[keys.index(key)] = -np.inf
            # a shown card came from this deck, or (EPS of the time) from anywhere: the opponent's deck is seldom
            # card for card one of the library's, and one card out of place must not rule a decklist out
            for c, s in shown.items():
                ll += s * np.log((1 - EPS) * M[:, col[c]] / N + EPS * bag_p[col[c]] + 1e-12)
            ll -= ll.max()
            w = np.exp(ll)
            w /= w.sum()
            s_vec = np.zeros(len(cards), dtype=np.int16)
            for c, s in shown.items():
                s_vec[col[c]] = s
            rest = np.clip(M - s_vec, 0, None)
            p_decks = (w[:, None] * rest / np.maximum(rest.sum(1), 1)[:, None]).sum(0)
            p_decks = (1 - EPS) * p_decks + EPS * bag_p  # a little of the bag, for a deck nothing like the library's
            in_rest_decks = (1 - EPS) * (w[:, None] * (rest > 0)).sum(0) + EPS * (1 - (1 - bag_p) ** hidden)
            # seen: Belief.Seen's draw for one hidden card
            sh_shown = sum(n for c, n in shown.items() if side.get(c) == "shadow")
            fp_shown = sum(n for c, n in shown.items() if side.get(c) == "fp")
            p_seen = np.zeros(len(cards))
            for is_side, n_shown, bag_side in ((is_shadow, sh_shown, bag_sh), (is_fp, fp_shown, bag_fp)):
                w_shown = SHOWN * n_shown
                total = w_shown + USUAL
                p_seen += 0.5 * (USUAL / total) * bag_side / bag_side.sum()
                if n_shown:
                    for c, n in shown.items():
                        if is_side[col[c]]:
                            p_seen[col[c]] += 0.5 * (w_shown / total) * n / n_shown
            for name, p in (("bag", bag_p), ("seen", p_seen), ("decks", p_decks)):
                score[name][k][0] += math.log(max(p[col[nxt]], 1e-9))
                score[name][k][1] += 1
            for x in steps:
                truth = 1.0 if deck.get(x, 0) - shown.get(x, 0) > 0 else 0.0
                j = col[x]
                guess = {"bag": 1 - (1 - bag_p[j]) ** hidden, "seen": 1 - (1 - p_seen[j]) ** hidden, "decks": in_rest_decks[j]}
                for name, g in guess.items():
                    brier[name][k][0] += (g - truth) ** 2
                    brier[name][k][1] += 1
    print(f"{a.format}: library {len(lib)} distinct decks ({int(W.sum())} met) of {months[0]}..{months[-2]}; asked of {len(sample)} decks of {months[-1]}"
          f" ({known} of them also in the library{', left out of it when asked' if a.novel else ''}); {len(steps)} step cards")
    print("  cards shown        " + "".join(f"{k:>9d}" for k in ks))
    for name in ("bag", "seen", "decks"):
        print(f"  next card, {name:6s} " + "".join(f"{score[name][k][0] / score[name][k][1]:9.2f}" for k in ks))
    for name in ("bag", "seen", "decks"):
        print(f"  step cards, {name:5s} " + "".join(f"{brier[name][k][0] / brier[name][k][1]:9.3f}" for k in ks))


if __name__ == "__main__":
    main()
