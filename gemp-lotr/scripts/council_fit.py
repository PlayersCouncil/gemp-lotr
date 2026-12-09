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
    rng = np.random.default_rng(1)
    held = set(rng.choice(len(ids), len(ids) // 5, replace=False).tolist())
    index = {g: i for i, g in enumerate(ids)}
    test = np.array([index[g] in held for g in games])
    print(f"{len(X)} boards from {len(ids)} games; {int(test.sum())} boards held out; base rate {y.mean():.3f}")

    ctx, briefs = X[:, :CONTEXT], X[:, CONTEXT:]
    mean, scale = briefs[~test].mean(0), briefs[~test].std(0)
    scale[scale == 0] = 1
    Z = (briefs - mean) / scale
    fp = LogisticRegression(C=1.0, max_iter=2000).fit(Z[~test, :FP], y[~test])
    sh = LogisticRegression(C=1.0, max_iter=2000).fit(Z[~test, FP:], y[~test])
    s_fp, s_sh = fp.decision_function(Z[:, :FP]), sh.decision_function(Z[:, FP:])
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

    print(f"held-out log loss: coin {loss(np.full(test.sum(), y[~test].mean()), y[test]):.4f}"
          f"  FP advocate alone {loss(1 / (1 + np.exp(-s_fp[test])), y[test]):.4f}"
          f"  Shadow advocate alone {loss(1 / (1 + np.exp(-s_sh[test])), y[test]):.4f}"
          f"  one driver {loss(value(test, np.tile(g, (BUCKETS, 1))), y[test]):.4f}"
          f"  the driver's table {loss(value(test, driver), y[test]):.4f}")
    if a.compare:
        old = json.load(open(a.compare))
        zo = (briefs - np.array(old["mean"])) / np.array(old["scale"])
        o_fp = zo[:, :FP] @ np.array(old["freePeoples"]) + old["freePeoplesBias"]
        o_sh = zo[:, FP:] @ np.array(old["shadow"]) + old["shadowBias"]
        od = np.array(old["driver"])[b[test]]
        po = 1 / (1 + np.exp(-(od[:, 0] * o_fp[test] + od[:, 1] * o_sh[test] + od[:, 2])))
        print(f"{a.compare} on the same held-out boards: log loss {loss(po, y[test]):.4f}, "
              f"accuracy {((po > .5) == (y[test] > .5)).mean():.3f}")
    pv = value(test, driver)
    print(f"held-out accuracy {((pv > .5) == (y[test] > .5)).mean():.3f}")

    names_fp = "site rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens fpHand companionsInHand oppMinionsInPlay oppMinionStrengthInPlay oppShadowSupport".split()
    names_sh = "oppSite oppRbVitality oppRbResistance oppCompanions oppStrength oppVitality oppExhausted oppAllies oppAttached oppDead oppThreats oppBurdens shadowHand minionsInHand minionStrengthInHand minionsInPlay minionStrengthInPlay shadowSupport".split()
    print("\nFree Peoples advocate (per standard deviation):")
    for n, w in sorted(zip(names_fp, fp.coef_[0]), key=lambda t: -abs(t[1])):
        print(f"  {n:26s} {w:+.3f}")
    print("Shadow advocate:")
    for n, w in sorted(zip(names_sh, sh.coef_[0]), key=lambda t: -abs(t[1])):
        print(f"  {n:26s} {w:+.3f}")
    print("\nThe driver: how much each advocate counts (FP, Shadow), by race and stage; my turn / the opponent's")
    races = ["3+ behind", "1-2 behind", "level", "1-2 ahead", "3+ ahead"]
    stages = ["sites 1-3", "sites 4-6", "sites 7-9"]
    for r in range(5):
        for s in range(3):
            mine, theirs = driver[(r * 3 + s) * 2 + 1], driver[(r * 3 + s) * 2]
            n = int(((b == (r * 3 + s) * 2) | (b == (r * 3 + s) * 2 + 1)).sum())
            print(f"  {races[r]:10s} {stages[s]:9s}  mine {mine[0]:.2f} {mine[1]:.2f} ({mine[2]:+.2f})   theirs {theirs[0]:.2f} {theirs[1]:.2f} ({theirs[2]:+.2f})   {n} boards")

    json.dump({"freePeoples": fp.coef_[0].tolist(), "freePeoplesBias": float(fp.intercept_[0]),
               "shadow": sh.coef_[0].tolist(), "shadowBias": float(sh.intercept_[0]),
               "mean": mean.tolist(), "scale": scale.tolist(), "driver": driver.tolist(),
               "boards": int((~test).sum()), "games": len(ids) - len(held)}, open(a.out, "w"), indent=1)
    print("\nwrote", a.out)


if __name__ == "__main__":
    main()
