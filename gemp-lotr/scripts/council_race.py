#!/usr/bin/env python3
"""Fit the council's race judge: what happens to a fellowship at one site, and the arithmetic of the rest.

  python3 scripts/council_race.py --positions boards.tsv --outcomes outcomes.jsonl --out bot-models/council-race.json

A judge fitted to who won (council_fit.py) has one answer a game to learn from, and the decks that win are not
the boards that are good: it came out wanting a Ring-bearer with less resistance and gave a site of progress no
value at all. This one is fitted to something that happens a dozen times a game and follows from the board in front
of it: does the fellowship whose turn it is live through that turn? Four small models, each read off a board as a
turn opens (CouncilRecorder's START lines, both players' readings of it):

  fellowshipNow   my turn is opening: do I die in it          (my fellowship, what I can see against it)
  opponentNow     the opponent's turn is opening: do they     (their fellowship, what I hold against it)
  fellowshipNext  the opponent's turn is opening: do I die in my turn after it
  opponentNext    my turn is opening: do they die in theirs after it

Who wins is then arithmetic (CouncilJudge.Race): turn about, each fellowship moves a site and lives or does not,
the first to the last site wins, each later site a little worse than the one before ("siteSlope", from the models,
and "drift", chosen here by how well the whole predicts who won on games held out). Nothing in it is fitted to who
won except that one number. A site of progress has the value the race gives it, so "another move?" is a
question the judge can answer: one site nearer, against whatever the extra site did to the fellowship.

Weights are per unit (a wound, a burden, a card), with the signs the rules give held where the rules give one
(SIGNS: + is "more of it, likelier to die"); where Ketura has said the sign is not fixed (companions: the rule of
9, a twilight each on the move, Savagery at six) the games decide.
"""
import argparse, collections, json
import numpy as np
from scipy.optimize import minimize

CONTEXT = "myTurn turn twilight mySite oppSite myDeck oppDeck oppHand".split()
FP = ("site rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens "
      "fpHand companionsInHand oppMinionsInPlay oppMinionStrengthInPlay oppShadowSupport").split()
SH = ("oppSite oppRbVitality oppRbResistance oppCompanions oppStrength oppVitality oppExhausted oppAllies oppAttached "
      "oppDead oppThreats oppBurdens shadowHand minionsInHand minionStrengthInHand minionsInPlay minionStrengthInPlay "
      "shadowSupport").split()
CLIFFS = "resistanceUnder4 resistance2orLess vitalityUnder3 vitality1orLess companionsUnder3 companions1orLess".split()
# what each model reads, in CouncilJudge.Race's order
FELLOWSHIP = FP + ["twilight", "oppHand", "rbWounds", "wounds"] + CLIFFS
OPPONENT = SH + ["twilight", "oppRbWounds", "oppWounds"] + ["opp" + c[0].upper() + c[1:] for c in CLIFFS]
# + likelier to die with more of it, - less likely, None: the games decide
SIGNS = dict(site=None, rbVitality=-1, rbResistance=-1, companions=None, strength=-1, vitality=-1, exhausted=1, allies=-1,
             attached=-1, dead=None, threats=1, burdens=1, fpHand=None, companionsInHand=None, oppMinionsInPlay=1,
             oppMinionStrengthInPlay=1, oppShadowSupport=1, twilight=1, oppHand=1, rbWounds=1, wounds=1,
             oppSite=None, oppRbVitality=-1, oppRbResistance=-1, oppCompanions=None, oppStrength=-1, oppVitality=-1,
             oppExhausted=1, oppAllies=-1, oppAttached=-1, oppDead=None, oppThreats=1, oppBurdens=1, shadowHand=1,
             minionsInHand=1, minionStrengthInHand=1, minionsInPlay=1, minionStrengthInPlay=1, shadowSupport=1,
             oppRbWounds=1, oppWounds=1)
for c in CLIFFS:
    SIGNS[c] = 1
    SIGNS["opp" + c[0].upper() + c[1:]] = 1


def cliffs(v, r, k):  # CouncilJudge.cliffs
    return [max(0, 4 - r), 1.0 * (r <= 2), max(0, 3 - v), 1.0 * (v <= 1), max(0, 3 - k), 1.0 * (k <= 1)]


def fellowship(r):
    b = r[8:25]
    return np.concatenate([b, [r[2], r[7]], r[43:45], cliffs(b[1], b[2], b[3])])


def opponent(r):
    b = r[25:43]
    return np.concatenate([b, [r[2]], r[45:47], cliffs(b[1], b[2], b[3])])


def sig(z):
    return 1 / (1 + np.exp(-z))


def loss(p, y):
    p = np.clip(p, 1e-6, 1 - 1e-6)
    return float(-(y * np.log(p) + (1 - y) * np.log(1 - p)).mean())


def fit(X, y, names, C=0.3, pins=None):
    """Logistic regression on standardised numbers with each weight held to its sign; back as (bias, per-unit weights)."""
    mu, sd = X.mean(0), X.std(0)
    sd[sd == 0] = 1
    Z = (X - mu) / sd
    k = Z.shape[1]
    bounds = []
    for i, n in enumerate(names):
        s = SIGNS.get(n)
        if pins and n in pins:
            bounds.append((pins[n] * sd[i], pins[n] * sd[i]))
        else:
            bounds.append((None, None) if s is None else (0, None) if s > 0 else (None, 0))
    bounds.append((None, None))

    def f(w):
        p = sig(Z @ w[:k] + w[k])
        value = -(y * np.log(np.clip(p, 1e-9, 1)) + (1 - y) * np.log(np.clip(1 - p, 1e-9, 1))).sum() + (w[:k] ** 2).sum() / (2 * C)
        return value, np.append(Z.T @ (p - y) + w[:k] / C, (p - y).sum())

    w0 = np.zeros(k + 1)
    for i, b in enumerate(bounds[:k]):
        if b[0] is not None and b[0] == b[1]:
            w0[i] = b[0]
    w = minimize(f, w0, jac=True, method="L-BFGS-B", bounds=bounds).x
    per_unit = w[:k] / sd
    return float(w[k] - per_unit @ mu), per_unit


def race(a, b, my_turn, lm, lo, sm, so, drift, pace=1, opp_pace=1):  # CouncilJudge.Race.run
    alive, win, km, ko = 1.0, 0.0, 0, 0
    for _ in range(40):
        if my_turn:
            for _ in range(pace):
                alive *= 1 - sig(lm + (sm + drift) * km)
                a += 1
                km += 1
                if a >= 9:
                    return win + alive
        else:
            for _ in range(opp_pace):
                h = sig(lo + (so + drift) * ko)
                win += alive * h
                alive *= 1 - h
                b += 1
                ko += 1
                if b >= 9:
                    return win
        my_turn = not my_turn
    return win


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--positions", nargs="+", required=True)
    ap.add_argument("--outcomes", nargs="+", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--drift", type=float, help="how much worse each later site is, beyond the models' own; default: the best on held-out games")
    ap.add_argument("--pin", nargs="*", default=[], metavar="NAME=WEIGHT", help="weights held at a value per unit, in every model that reads the number")
    ap.add_argument("--free", action="store_true", help="no signs held: whatever the games give")
    a = ap.parse_args()
    if a.free:
        for k in SIGNS:
            SIGNS[k] = None
    pins = {k: float(v) for k, v in (x.split("=") for x in a.pin)}

    out = {}
    for path in a.outcomes:
        for line in open(path):
            o = json.loads(line)
            if o.get("winner"):
                out[o["game"]] = o
    rows = collections.defaultdict(dict)
    width = 3 + len(CONTEXT) + len(FP) + len(SH) + 4
    for path in a.positions:
        for line in open(path):
            f = line.rstrip("\n").split("\t")
            if len(f) != width or f[2] != "START" or f[0] not in out:
                continue
            r = np.array(f[3:], dtype=float)
            rows[f[0]][(int(r[1]), f[1])] = r
    games = sorted(rows)
    rng = np.random.default_rng(1)
    held = {games[i] for i in rng.choice(len(games), len(games) // 5, replace=False).tolist()}

    data = {k: ([], [], []) for k in ("fellowshipNow", "opponentNow", "fellowshipNext", "opponentNext")}
    boards = []
    for g, rs in rows.items():
        o = out[g]
        last = max(t for t, _ in rs)
        dead = o.get("route") in ("kill", "corrupt")
        for (t, p), r in rs.items():
            mine = r[0] == 1
            lost = o["winner"] != p
            if mine:
                data["fellowshipNow"][0].append(fellowship(r)); data["fellowshipNow"][1].append(t == last and dead and lost); data["fellowshipNow"][2].append(g)
                if t + 1 <= last:
                    data["opponentNext"][0].append(opponent(r)); data["opponentNext"][1].append(t + 1 == last and dead and not lost); data["opponentNext"][2].append(g)
            else:
                data["opponentNow"][0].append(opponent(r)); data["opponentNow"][1].append(t == last and dead and not lost); data["opponentNow"][2].append(g)
                if t + 1 <= last:
                    data["fellowshipNext"][0].append(fellowship(r)); data["fellowshipNext"][1].append(t + 1 == last and dead and lost); data["fellowshipNext"][2].append(g)
            boards.append((g, r, 0.0 if lost else 1.0))
    print(f"{len(boards)} boards as a turn opens, from {len(games)} games; {len(held)} games held out")

    models = {}
    for k, (X, y, g) in data.items():
        X, y = np.array(X), np.array(y, dtype=float)
        test = np.array([x in held for x in g])
        names = FELLOWSHIP if k.startswith("fellowship") else OPPONENT
        bias, w = fit(X[~test], y[~test], names, pins=pins)
        p = sig(X[test] @ w + bias)
        print(f"\n{k}: {len(y)} turns, the fellowship died in {100 * y.mean():.1f}%; held-out log loss {loss(p, y[test]):.4f}"
              f" (knowing only how often: {loss(np.full(int(test.sum()), y[~test].mean()), y[test]):.4f})")
        sd = X[~test].std(0)
        for n, x, s in sorted(zip(names, w, sd), key=lambda t: -abs(t[1] * t[2])):
            if abs(x * s) >= 0.03:
                print(f"    {n:28s} {x:+.3f} each")
        models[k] = (bias, w)

    sm = float(models["fellowshipNow"][1][FELLOWSHIP.index("site")])
    so = float(models["opponentNow"][1][OPPONENT.index("oppSite")])

    def value(r, drift):
        mine = r[0] == 1
        fb, fw = models["fellowshipNow" if mine else "fellowshipNext"]
        ob, ow = models["opponentNext" if mine else "opponentNow"]
        return race(int(r[3]), int(r[4]), mine, fb + fellowship(r) @ fw, ob + opponent(r) @ ow, sm, so, drift)

    test_boards = [(r, y) for g, r, y in boards if g in held]
    Y = np.array([y for _, y in test_boards])
    print(f"\nwho won, on the held-out games' boards (a coin: {loss(np.full(len(Y), 0.5), Y):.4f})")
    best = None
    for drift in ([a.drift] if a.drift is not None else [-0.1, 0.0, 0.1, 0.2, 0.3, 0.4]):
        l = loss(np.array([value(r, drift) for r, _ in test_boards]), Y)
        print(f"    drift {drift:+.1f}: log loss {l:.4f}")
        if best is None or l < best[1]:
            best = (drift, l)
    drift = best[0]

    def model(k):
        return {"bias": models[k][0], "weights": [float(x) for x in models[k][1]]}

    json.dump({"race": {"fellowshipNow": model("fellowshipNow"), "fellowshipNext": model("fellowshipNext"),
                        "opponentNow": model("opponentNow"), "opponentNext": model("opponentNext"),
                        "siteSlope": sm, "opponentSiteSlope": so, "drift": drift, "pace": 1, "opponentPace": 1,
                        "fellowshipReads": FELLOWSHIP, "opponentReads": OPPONENT},
               "boards": len(boards), "games": len(games)}, open(a.out, "w"), indent=1)
    print(f"\nwrote {a.out} (drift {drift:+.1f})")


if __name__ == "__main__":
    main()
