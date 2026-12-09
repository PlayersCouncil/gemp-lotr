"""What a second move is worth, from asks answered by a toss (shape.MoveTrial), and a policy fitted from them.

    python3 scripts/move_trial.py --moves t1.moves.tsv [more] --outcomes t1.outcomes.jsonl [more] [--out bot-models/move.json]

Each line of a moves file is one "another move?" answered yes with a chance that did not depend on the board
(-Dshape.moves): game, player, the chance, what the wrapped bot would have said, what was answered, and the board
as the council reads it. Joined to who won (-Dbvb.outcomes), the asks answered yes and those answered no differ by
the toss alone: the difference in games won is what moving was worth there, given how the bots played on.

Prints that difference over all asks and split one number at a time; fits the chance of winning as two logistics
(staying; moving, as a shift on staying), reports on held-out games how a policy that moves where the fit finds it
worth more than a margin would have done (weighting the asks the toss answered its way), and with --out writes it
for trial[kind]?policy=<file>.
"""
import argparse
import collections
import json
import math
import sys

import numpy as np
from scipy.optimize import minimize

CONTEXT = ["myTurn", "turn", "twilight", "mySite", "oppSite", "myDeck", "oppDeck", "oppHand"]
FREE_PEOPLES = ["site", "rbVitality", "rbResistance", "companions", "strength", "vitality", "exhausted", "allies",
                "attached", "dead", "threats", "burdens", "fpHand", "companionsInHand",
                "oppMinionsInPlay", "oppMinionStrengthInPlay", "oppShadowSupport"]
SHADOW = ["oppSite", "oppRbVitality", "oppRbResistance", "oppCompanions", "oppStrength", "oppVitality",
          "oppExhausted", "oppAllies", "oppAttached", "oppDead", "oppThreats", "oppBurdens",
          "shadowHand", "minionsInHand", "minionStrengthInHand", "minionsInPlay", "minionStrengthInPlay", "shadowSupport"]
READ = CONTEXT + FREE_PEOPLES + SHADOW[1:]   # the second oppSite is the first again
INDEX = list(range(len(CONTEXT) + len(FREE_PEOPLES))) + [len(CONTEXT) + len(FREE_PEOPLES) + i for i in range(1, len(SHADOW))]

# what the policy reads: the board, the site as a kind as well as a number, and the wrapped bot's own answer
USED = ["turn", "twilight", "mySite", "oppSite", "myDeck", "oppDeck", "oppHand",
        "rbVitality", "rbResistance", "companions", "strength", "vitality", "exhausted", "allies", "attached", "dead",
        "burdens", "fpHand", "companionsInHand", "oppMinionsInPlay", "oppMinionStrengthInPlay", "oppShadowSupport",
        "oppCompanions", "oppStrength", "oppVitality", "oppDead", "oppBurdens",
        "shadowHand", "minionsInHand", "minionStrengthInHand", "shadowSupport"]
SITES = [2, 3, 4, 5, 6, 7, 8]


def load(moves, outcomes):
    winner = {}
    for path in outcomes:
        for line in open(path):
            o = json.loads(line)
            winner[o["game"]] = o["winner"]
    rows = []
    for path in moves:
        for line in open(path):
            f = line.rstrip("\n").split("\t")
            if f[0] not in winner:
                continue
            read = [float(v) for v in f[5:]]
            rows.append((f[0], float(f[2]), int(f[3]), int(f[4]), 1 if winner[f[0]] == f[1] else 0, [read[i] for i in INDEX]))
    return rows


def effect(y, a, p):
    """Games won after a yes less games won after a no, with its 95% half-width."""
    yes, no = y[a == 1], y[a == 0]
    if len(yes) < 30 or len(no) < 30:
        return None
    d = yes.mean() - no.mean()
    se = math.sqrt(yes.var() / len(yes) + no.var() / len(no))
    return d, 1.96 * se, len(yes), len(no), no.mean()


def design(X, inner):
    cols = [X[:, READ.index(n)] for n in USED]
    names = list(USED)
    site = X[:, READ.index("mySite")]
    for s in SITES:
        cols.append((site == s).astype(float))
        names.append(f"site={s}")
    cols.append(inner.astype(float))
    names.append("innerYes")
    return np.column_stack(cols), names


def fit(Z, a, y, l2):
    n, k = Z.shape

    def loss(w):
        s = w[0] + Z @ w[1:k + 1]
        m = s + a * (w[k + 1] + Z @ w[k + 2:])
        q = 1 / (1 + np.exp(-m))
        ll = -(y * np.log(q + 1e-12) + (1 - y) * np.log(1 - q + 1e-12)).mean()
        g = (q - y) / n
        grad = np.concatenate([[g.sum()], Z.T @ g, [(g * a).sum()], Z.T @ (g * a)])
        reg = l2 * (w[1:k + 1] ** 2).sum() + 4 * l2 * (w[k + 2:] ** 2).sum()
        grad[1:k + 1] += 2 * l2 * w[1:k + 1]
        grad[k + 2:] += 8 * l2 * w[k + 2:]
        return ll + reg, grad

    return minimize(loss, np.zeros(2 * k + 2), jac=True, method="L-BFGS-B").x


def chances(w, Z):
    k = Z.shape[1]
    s = w[0] + Z @ w[1:k + 1]
    m = s + w[k + 1] + Z @ w[k + 2:]
    return 1 / (1 + np.exp(-s)), 1 / (1 + np.exp(-m))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--moves", nargs="+", required=True)
    ap.add_argument("--outcomes", nargs="+", required=True)
    ap.add_argument("--out")
    ap.add_argument("--l2", type=float, default=0.002)
    ap.add_argument("--margin", type=float, default=0.0)
    args = ap.parse_args()
    rows = load(args.moves, args.outcomes)
    games = np.array([hash(r[0]) % 5 for r in rows])
    p = np.array([r[1] for r in rows])
    inner = np.array([r[2] for r in rows])
    a = np.array([r[3] for r in rows])
    y = np.array([r[4] for r in rows], dtype=float)
    X = np.array([r[5] for r in rows])
    d, hw, ny, nn, base = effect(y, a, p)
    print(f"{len(rows)} asks in {len({r[0] for r in rows})} games; answered yes {100 * a.mean():.1f}%; the wrapped bot would have {100 * inner.mean():.1f}%")
    print(f"games won after a no {100 * base:.1f}%; a yes is worth {100 * d:+.1f} +- {100 * hw:.1f} points")

    def split(label, values, cuts):
        print(f"  by {label}:")
        for name, mask in cuts:
            e = effect(y[mask], a[mask], p[mask])
            if e:
                print(f"    {name:<14} {100 * e[0]:+6.1f} +- {100 * e[1]:4.1f}   (yes {e[2]}, no {e[3]}; won after a no {100 * e[4]:.0f}%)")

    col = lambda n: X[:, READ.index(n)]
    site = col("mySite")
    split("the site it stands at (a yes moves it one on)", site, [(f"site {s}", site == s) for s in range(2, 9)])
    split("what the wrapped bot said", inner, [("no", inner == 0), ("yes", inner == 1)])
    m = col("oppMinionsInPlay")
    split("minions in play", m, [("none", m == 0), ("one", m == 1), ("two", m == 2), ("three or more", m >= 3)])
    c = col("companions")
    split("companions", c, [(str(int(v)) if v < 6 else "6 or more", (c == v) if v < 6 else (c >= 6)) for v in range(1, 7)])
    lead = site - col("oppSite")
    split("sites ahead of the opponent", lead, [("3+ behind", lead <= -3), ("1-2 behind", (lead < 0) & (lead > -3)), ("level", lead == 0),
                                              ("1-2 ahead", (lead > 0) & (lead < 3)), ("3+ ahead", lead >= 3)])
    ex = col("exhausted")
    split("exhausted companions", ex, [("none", ex == 0), ("one", ex == 1), ("two or more", ex >= 2)])
    t = col("twilight")
    split("twilight in the pool", t, [("0", t == 0), ("1-2", (t >= 1) & (t <= 2)), ("3-5", (t >= 3) & (t <= 5)), ("6+", t >= 6)])
    sh = col("oppHand")
    split("the opponent's hand", sh, [("under 6", sh < 6), ("6-7", (sh >= 6) & (sh < 8)), ("8 or more", sh >= 8)])

    D, names = design(X, inner)
    mean, scale = D.mean(0), D.std(0) + 1e-9
    Z = (D - mean) / scale
    # held out by game, five ways: what the fitted policy's answers were worth where the toss agreed with it
    value, taken, always_no, always_yes, ll = [], [], [], [], []
    upl = np.zeros(len(rows))
    for fold in range(5):
        tr, te = games != fold, games == fold
        w = fit(Z[tr], a[tr], y[tr], args.l2)
        s, mv = chances(w, Z[te])
        upl[te] = mv - s
    pi = (upl > args.margin).astype(int)
    weight = np.where(a == 1, 1 / p, 1 / (1 - p))
    agree = pi == a
    v = (y * weight * agree).sum() / (weight * agree).sum()
    v_no = y[a == 0].mean()
    v_yes = y[a == 1].mean()
    # its 95% half-width by game
    ids = np.array([r[0] for r in rows])
    order = np.argsort(ids)
    _, starts = np.unique(ids[order], return_index=True)
    num = np.add.reduceat((y * weight * agree)[order], starts)
    den = np.add.reduceat((weight * agree)[order], starts)
    boot = []
    rng = np.random.default_rng(1)
    for _ in range(300):
        k = rng.integers(0, len(num), len(num))
        boot.append(num[k].sum() / den[k].sum())
    print(f"\nheld out by game: the fitted policy says yes at {100 * pi.mean():.1f}% of asks; the asks answered its way were won {100 * v:.1f}% +- {196 * np.std(boot):.1f}"
          f" (after a no {100 * v_no:.1f}%, after a yes {100 * v_yes:.1f}%)")
    for lo, hi in ((-1, -0.1), (-0.1, -0.05), (-0.05, 0), (0, 0.05), (0.05, 1)):
        mask = (upl > lo) & (upl <= hi)
        e = effect(y[mask], a[mask], p[mask])
        if e:
            print(f"    where the fit says a yes is worth {100 * lo:+.0f} to {100 * hi:+.0f}: {100 * e[0]:+6.1f} +- {100 * e[1]:4.1f}  ({mask.sum()} asks)")
    w = fit(Z, a, y, args.l2)
    k = Z.shape[1]
    print("\nthe fit on all of it, per standard deviation:   staying     moving")
    for i in np.argsort(-np.abs(w[k + 2:])):
        print(f"    {names[i]:<26} {w[1 + i]:+8.3f} {w[k + 2 + i]:+10.3f}")
    s, mv = chances(w, Z)
    print(f"  it says yes at {100 * ((mv - s) > args.margin).mean():.1f}% of asks; by site: "
          + ", ".join(f"{s_}: {100 * ((mv - s) > args.margin)[site == s_].mean():.0f}%" for s_ in range(2, 9) if (site == s_).any()))
    if args.out:
        json.dump({"features": names, "mean": mean.tolist(), "scale": scale.tolist(),
                   "stay": {"bias": float(w[0]), "weights": w[1:k + 1].tolist()},
                   "move": {"bias": float(w[k + 1]), "weights": w[k + 2:].tolist()},
                   "asks": len(rows), "fitted": " ".join(sys.argv[1:])}, open(args.out, "w"), indent=1)
        print(f"wrote {args.out}")


if __name__ == "__main__":
    main()
