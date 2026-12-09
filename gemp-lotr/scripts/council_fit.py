#!/usr/bin/env python3
"""Fit the council (CouncilJudge) to finished games.

  python3 scripts/council_fit.py --positions pos.tsv [more.tsv ...] --outcomes out.jsonl [more.jsonl ...] --out bot-models/council.json

Positions come from BotVsBot -Dcouncil.positions (one board per line, as CouncilJudge.read gives it), outcomes from
-Dbvb.outcomes. Three fits, each a logistic regression on who won:
  1. the Free Peoples advocate, on its brief alone;
  2. the Shadow advocate, on its brief alone;
  3. the driver: per bucket of race, stage and turn, how much each advocate's score counts, shrunk towards the
     all-games answer where a bucket has few boards.
Games are split by id, so the reported numbers are on games the fit never saw.
"""
import argparse, json, sys
import numpy as np
from sklearn.linear_model import LogisticRegression

CONTEXT = 8
FP = 17
SHADOW = 18
BUCKETS = 30


def bucket(ctx):
    lead = (ctx[:, 3] - ctx[:, 4]).astype(int)
    race = np.select([lead <= -3, lead < 0, lead == 0, lead < 3], [0, 1, 2, 3], 4)
    far = np.maximum(ctx[:, 3], ctx[:, 4])
    stage = np.select([far <= 3, far <= 6], [0, 1], 2)
    return (race * 3 + stage) * 2 + ctx[:, 0].astype(int)


def loss(p, y):
    p = np.clip(p, 1e-6, 1 - 1e-6)
    return float(-(y * np.log(p) + (1 - y) * np.log(1 - p)).mean())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--positions", nargs="+", required=True)
    ap.add_argument("--outcomes", nargs="+", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--prior", type=float, default=300, help="boards' worth of the all-games driver in every bucket")
    ap.add_argument("--phase", nargs="+", help="only boards written in these phases (START: as a turn opens, "
                                               "which is where a council bot's copies are judged)")
    ap.add_argument("--compare", help="a council file to score on the same held-out boards")
    ap.add_argument("--no-cliffs", action="store_true", help="leave the advocates without CouncilJudge.cliffs")
    ap.add_argument("--table", action="store_true", help="write the driver's table alone, without its law")
    ap.add_argument("--hold-out", choices=["matchup", "game"], default="matchup",
                    help="hold out whole stretches of the suite (the same decks play many games), or games at random")
    a = ap.parse_args()

    winner = {}
    for path in a.outcomes:
        for line in open(path):
            o = json.loads(line)
            winner[o["game"]] = o["winner"]
    games, rows, labels = [], [], []
    for path in a.positions:
        for line in open(path):
            f = line.rstrip("\n").split("\t")
            if f[0] not in winner or len(f) != 3 + CONTEXT + FP + SHADOW or (a.phase and f[2] not in a.phase):
                continue
            games.append(f[0])
            rows.append([float(v) for v in f[3:]])
            labels.append(1.0 if winner[f[0]] == f[1] else 0.0)
    X, y = np.array(rows), np.array(labels)
    ids = sorted(set(games))
    if a.hold_out == "matchup":
        # a game's id ends -<matchup>-<game>; a suite pairs each deck with the next, so a stretch of matchups is a
        # set of decks, and holding stretches out tests on decks the fit has not seen
        def stretch(g):
            parts = g.split("-")
            return int(parts[-2]) // 12 if len(parts) >= 4 and parts[-2].isdigit() else None
        test = np.array([stretch(g) is not None and stretch(g) % 5 == 0 for g in games])
        held = {g for g, t in zip(games, test) if t}
    else:
        rng = np.random.default_rng(1)
        heldIdx = set(rng.choice(len(ids), len(ids) // 5, replace=False).tolist())
        index = {g: i for i, g in enumerate(ids)}
        test = np.array([index[g] in heldIdx for g in games])
        held = {g for g, t in zip(games, test) if t}
    print(f"{len(X)} boards from {len(ids)} games; {int(test.sum())} boards held out; base rate {y.mean():.3f}")

    ctx, briefs = X[:, :CONTEXT], X[:, CONTEXT:]
    mean, scale = briefs[~test].mean(0), briefs[~test].std(0)
    scale[scale == 0] = 1
    Z = (briefs - mean) / scale

    def cliffs(v, r, k):  # CouncilJudge.cliffs
        return np.stack([np.maximum(0, 4 - r), (r <= 2) * 1.0, np.maximum(0, 3 - v), (v <= 1) * 1.0,
                         np.maximum(0, 3 - k), (k <= 1) * 1.0], 1)

    C_fp, C_sh = cliffs(briefs[:, 1], briefs[:, 2], briefs[:, 3]), cliffs(briefs[:, FP + 1], briefs[:, FP + 2], briefs[:, FP + 3])
    if a.no_cliffs:
        C_fp, C_sh = C_fp[:, :0], C_sh[:, :0]
    cm_fp, cs_fp = C_fp[~test].mean(0), C_fp[~test].std(0)
    cm_sh, cs_sh = C_sh[~test].mean(0), C_sh[~test].std(0)
    cs_fp[cs_fp == 0] = 1
    cs_sh[cs_sh == 0] = 1
    F_fp, F_sh = np.hstack([Z[:, :FP], (C_fp - cm_fp) / cs_fp]), np.hstack([Z[:, FP:], (C_sh - cm_sh) / cs_sh])
    fp = LogisticRegression(C=1.0, max_iter=3000).fit(F_fp[~test], y[~test])
    sh = LogisticRegression(C=1.0, max_iter=3000).fit(F_sh[~test], y[~test])
    s_fp, s_sh = fp.decision_function(F_fp), sh.decision_function(F_sh)
    S = np.stack([s_fp, s_sh], 1)
    whole = LogisticRegression(C=1e6, max_iter=2000).fit(S[~test], y[~test])
    g = np.array([whole.coef_[0][0], whole.coef_[0][1], whole.intercept_[0]])

    b = bucket(ctx)
    driver = np.tile(g, (BUCKETS, 1))
    S1 = np.hstack([S, np.ones((len(S), 1))])
    for k in range(BUCKETS):
        m = (b == k) & ~test
        if m.sum() < 50 or len(set(y[m])) < 2:
            continue
        w = g.copy()
        for _ in range(50):  # Newton steps, with a pull towards the all-games driver worth a.prior boards
            p = 1 / (1 + np.exp(-S1[m] @ w))
            grad = S1[m].T @ (p - y[m]) + a.prior * 0.25 * (w - g)
            H = (S1[m] * (p * (1 - p))[:, None]).T @ S1[m] + a.prior * 0.25 * np.eye(3)
            step = np.linalg.solve(H, grad)
            w -= step
            if np.abs(step).max() < 1e-8:
                break
        driver[k] = w

    def value(mask, table):
        d = table[b[mask]]
        return 1 / (1 + np.exp(-(d[:, 0] * s_fp[mask] + d[:, 1] * s_sh[mask] + d[:, 2])))

    # The driver's law (CouncilJudge.lawTerms): each of its three numbers as base + lead + own turn + stretch of path
    lead, far = np.clip(ctx[:, 3] - ctx[:, 4], -3, 3), (np.maximum(ctx[:, 3], ctx[:, 4]) - 5) / 4
    T = np.stack([np.ones(len(ctx)), lead, ctx[:, 0], far, lead * ctx[:, 0], far * ctx[:, 0]], 1)
    K = T.shape[1]
    L = np.hstack([s_fp[:, None] * T, s_sh[:, None] * T, T[:, 1:]])
    lawFit = LogisticRegression(C=100.0, max_iter=5000).fit(L[~test], y[~test])
    law = np.array([lawFit.coef_[0][0:K], lawFit.coef_[0][K:2 * K],
                    np.concatenate([lawFit.intercept_, lawFit.coef_[0][2 * K:3 * K - 1]])])

    def lawValue(mask):
        d = T[mask] @ law.T
        return 1 / (1 + np.exp(-(d[:, 0] * s_fp[mask] + d[:, 1] * s_sh[mask] + d[:, 2])))

    print(f"held-out log loss: coin {loss(np.full(test.sum(), y[~test].mean()), y[test]):.4f}"
          f"  FP advocate alone {loss(1 / (1 + np.exp(-s_fp[test])), y[test]):.4f}"
          f"  Shadow advocate alone {loss(1 / (1 + np.exp(-s_sh[test])), y[test]):.4f}"
          f"  one driver {loss(value(test, np.tile(g, (BUCKETS, 1))), y[test]):.4f}"
          f"  the driver's table {loss(value(test, driver), y[test]):.4f}"
          f"  the driver's law {loss(lawValue(test), y[test]):.4f}")
    if a.compare:
        old = json.load(open(a.compare))
        zo = (briefs - np.array(old["mean"])) / np.array(old["scale"])
        o_fp = zo[:, :FP] @ np.array(old["freePeoples"]) + old["freePeoplesBias"]
        o_sh = zo[:, FP:] @ np.array(old["shadow"]) + old["shadowBias"]
        od = np.array(old["driver"])[b[test]]
        po = 1 / (1 + np.exp(-(od[:, 0] * o_fp[test] + od[:, 1] * o_sh[test] + od[:, 2])))
        print(f"{a.compare} on the same held-out boards: log loss {loss(po, y[test]):.4f}, "
              f"accuracy {((po > .5) == (y[test] > .5)).mean():.3f}")
    pv = value(test, driver) if a.table else lawValue(test)
    print(f"held-out accuracy {((pv > .5) == (y[test] > .5)).mean():.3f}")

    names_fp = "site rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens fpHand companionsInHand oppMinionsInPlay oppMinionStrengthInPlay oppShadowSupport".split()
    names_sh = "oppSite oppRbVitality oppRbResistance oppCompanions oppStrength oppVitality oppExhausted oppAllies oppAttached oppDead oppThreats oppBurdens shadowHand minionsInHand minionStrengthInHand minionsInPlay minionStrengthInPlay shadowSupport".split()
    print("\nFree Peoples advocate (per standard deviation):")
    cliff_names = "resistanceUnder4 resistance2orLess vitalityUnder3 vitality1orLess companionsUnder3 companions1orLess".split()
    if not a.no_cliffs:
        names_fp += ["rb/fellowship " + n for n in cliff_names]
        names_sh += ["opp " + n for n in cliff_names]
    for n, w in sorted(zip(names_fp, fp.coef_[0]), key=lambda t: -abs(t[1])):
        print(f"  {n:34s} {w:+.3f}")
    print("Shadow advocate:")
    for n, w in sorted(zip(names_sh, sh.coef_[0]), key=lambda t: -abs(t[1])):
        print(f"  {n:34s} {w:+.3f}")
    print("\nThe driver's law: how much each advocate counts, by whose turn it is; lead in sites (3 at most), far from -1 (site 1) to +1 (site 9)")
    for name, row in zip(["Free Peoples", "Shadow", "offset"], law):
        print(f"  {name:13s} opponent's turn {row[0]:+.3f} {row[1]:+.3f} x lead {row[3]:+.3f} x far"
              f"   |   my turn {row[0] + row[2]:+.3f} {row[1] + row[4]:+.3f} x lead {row[3] + row[5]:+.3f} x far")
    print("\nThe driver: how much each advocate counts (FP, Shadow), by race and stage; my turn / the opponent's")
    races = ["3+ behind", "1-2 behind", "level", "1-2 ahead", "3+ ahead"]
    stages = ["sites 1-3", "sites 4-6", "sites 7-9"]
    for r in range(5):
        for s in range(3):
            mine, theirs = driver[(r * 3 + s) * 2 + 1], driver[(r * 3 + s) * 2]
            n = int(((b == (r * 3 + s) * 2) | (b == (r * 3 + s) * 2 + 1)).sum())
            print(f"  {races[r]:10s} {stages[s]:9s}  mine {mine[0]:.2f} {mine[1]:.2f} ({mine[2]:+.2f})   theirs {theirs[0]:.2f} {theirs[1]:.2f} ({theirs[2]:+.2f})   {n} boards")

    # the cliffs go into the file per unit, not per standard deviation: CouncilJudge adds them as they are
    out = {"freePeoples": fp.coef_[0][:FP].tolist(),
           "freePeoplesBias": float(fp.intercept_[0] - (fp.coef_[0][FP:] * cm_fp / cs_fp).sum()),
           "shadow": sh.coef_[0][:SHADOW].tolist(),
           "shadowBias": float(sh.intercept_[0] - (sh.coef_[0][SHADOW:] * cm_sh / cs_sh).sum()),
           "mean": mean.tolist(), "scale": scale.tolist(), "driver": driver.tolist(),
           "boards": int((~test).sum()), "games": len(ids) - len(held)}
    if not a.no_cliffs:
        out["freePeoplesCliffs"] = (fp.coef_[0][FP:] / cs_fp).tolist()
        out["shadowCliffs"] = (sh.coef_[0][SHADOW:] / cs_sh).tolist()
    if not a.table:
        out["driverLaw"] = law.tolist()
    json.dump(out, open(a.out, "w"), indent=1)
    print("\nwrote", a.out)


if __name__ == "__main__":
    main()
