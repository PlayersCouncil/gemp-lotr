#!/usr/bin/env python3
"""Fit the race judge: a win chance computed from each fellowship's danger turn by turn, not fitted to who won.

  python3 scripts/race_fit.py --positions pos.tsv [...] --outcomes out.jsonl [...] --base bot-models/council.json --out bot-models/race.json

A game of LotR is two fellowships taking turns down one path. On its own turn a fellowship moves a site and either is
lost there (the Ring-bearer killed or corrupted) or is not; the first to come through site 9 wins, and a fellowship
that is lost hands the game to the other. So the chance of winning is arithmetic over two lists of dangers, and the
only things to learn from games are local:

  hazard     the chance a fellowship is lost in one turn, from the site it moves to and how it stands as the turn
             opens (companions, strength, vitality, the Ring-bearer's vitality and resistance, burdens, threats ...)
  attrition  how it stands a turn later if it comes through

A fellowship runs on two clocks. The site it moves to sets the danger (the twilight the move gives the Shadow
player); the turns it has had set how far it is built (the cards it has drawn and played). In games where nobody
moves twice the two clocks tick together and cannot be told apart, so the games to fit on should have second moves
in them (BotVsBot's dare[...] bots). Each of hazard and attrition has a term for the site and a term for the turn.
Turns in which the fellowship moved twice are left out of the attrition (two dangers in one turn); the turns after
them, where the fellowship is a site ahead of its turns, are what separates the clocks.

A second move is its own danger and has to be told from the first. A fellowship that is asked "move again?" has come
through the turn's first site; if it says yes and is lost, it was lost at the second. The boards as turns open do
not show that (a lost fellowship has no next board), so the game logs must be given (--gamelogs, BotVsBot's
-Dbvb.gameLog, in the order of --positions): they name the turns each player moved again on. Without them every
fellowship lost on a second move is counted as lost on a first, and in games with many second moves that is most
of the lost ones: the hazard then comes out more than twice too high (found 2026-12-09; the first race.json was
fitted that way). With them, the hazard is the first move's, a turn with a second move counts as one the fellowship
came through, and the second move's own hazard is fitted beside it as a shift ("secondShift").

Both are fitted on turns (a dozen a game), not on games. The hazard's signs are fixed by the rules where the rules
fix them (a companion more is never a greater danger, a burden more never a smaller one) and only the sizes are
fitted. The race is then played forward on those numbers: each fellowship's standing is carried on by the attrition,
each turn's hazard read off it, and the chances multiplied out.

Positions are BotVsBot's -Dcouncil.positions (the START lines: both players' boards as each turn opens), outcomes
-Dbvb.outcomes. --base is a council file the race is added to, so the result is still a council file.
"""
import argparse, collections, json, sys
import numpy as np
from scipy.optimize import minimize

CONTEXT = "myTurn turn twilight mySite oppSite myDeck oppDeck oppHand".split()
FP = "site rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens fpHand companionsInHand oppMinionsInPlay oppMinionStrengthInPlay oppShadowSupport".split()
SHADOW = "oppSite oppRbVitality oppRbResistance oppCompanions oppStrength oppVitality oppExhausted oppAllies oppAttached oppDead oppThreats oppBurdens shadowHand minionsInHand minionStrengthInHand minionsInPlay minionStrengthInPlay shadowSupport".split()
# what anyone at the table can read of a fellowship, in the order both briefs give it (after the site)
STAND = "rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens".split()
# the rules' signs for the hazard: -1 the more of it the safer, +1 the more the greater the danger, 0 free
SIGN = {"rbVitality": -1, "rbResistance": -1, "companions": -1, "strength": -1, "vitality": -1, "exhausted": +1,
        "allies": -1, "attached": -1, "dead": 0, "threats": +1, "burdens": +1}
# What is in hand as a turn opens, for that turn's hazard only: the mover's Free Peoples cards (the defence) and the
# other player's Shadow cards and Shadow cards in play (the attack). A player knows their own; of the opponent's only
# the Shadow cards in play show, and the rest is taken as average. Signs as above.
EXTRA = "fpHand companionsInHand minionsInHand minionStrengthInHand shadowSupport".split()
EXTRA_SIGN = [-1, -1, +1, +1, +1]
# how low or high a standing can be carried by the attrition
LOW = {"rbVitality": 1, "rbResistance": 1}


def load_again(positions, gamelogs):
    """(game, player) -> the turns that player moved again on, from the game logs beside the position files. A game's
    id in the positions ends -<matchup>-<game>, which the log has as numbers."""
    again = {}
    for pos, log in zip(positions, gamelogs or []):
        ids = {}
        for line in open(pos):
            game = line.split("\t", 1)[0]
            parts = game.rsplit("-", 2)
            if len(parts) == 3:
                ids[(parts[1], parts[2])] = game
        for line in open(log):
            g = json.loads(line)
            game = ids.get((str(g.get("matchup")), str(g.get("game"))))
            if game is None or "players" not in g:
                continue
            a_deck1 = g["game"] % 2 == 0
            for side, player in (("A", "~1" if a_deck1 else "~2"), ("B", "~2" if a_deck1 else "~1")):
                again[(game, player)] = set(g["players"].get(side, {}).get("movedAgainOn", []))
    return again


def load(positions, outcomes):
    won = {}
    for path in outcomes:
        for line in open(path):
            o = json.loads(line)
            won[o["game"]] = (o["winner"], o.get("route"))
    games = collections.defaultdict(lambda: collections.defaultdict(dict))  # game -> turn -> player -> read
    for path in positions:
        for line in open(path):
            f = line.rstrip("\n").split("\t")
            if len(f) != 3 + len(CONTEXT) + len(FP) + len(SHADOW) or f[2] != "START" or f[0] not in won:
                continue
            read = np.array([float(v) for v in f[3:]])
            games[f[0]][int(read[1])][f[1]] = read
    return games, won


def turns(games, won):
    """One record a turn: the game, the turn, the mover, the mover's own reading and the other player's, whether the
    mover's fellowship was lost in the turn, whether the mover won in it, and the mover's reading as its next turn but
    one opens (the other player's turn comes between), if there is one."""
    out = []
    for g, by_turn in games.items():
        winner, route = won[g]
        order = sorted(by_turn)
        for i, t in enumerate(order):
            reads = by_turn[t]
            mover = [p for p, r in reads.items() if r[0] == 1]
            if len(mover) != 1 or len(reads) != 2:
                continue
            mover = mover[0]
            other = [p for p in reads if p != mover][0]
            last = i == len(order) - 1
            lost = last and winner == other and route in ("kill", "corrupt")
            through9 = last and winner == mover and route == "site9"
            # how the mover's fellowship stands when the next turn opens, read by either player
            after = None
            if not last and order[i + 1] in by_turn and mover in by_turn[order[i + 1]]:
                after = by_turn[order[i + 1]][mover]
            moved = None if after is None else int(stand_of_own(after)[0] - stand_of_own(reads[mover])[0])
            out.append((g, t, mover, reads[mover], reads[other], lost, through9, after, last, moved))
    return out


def stand_of_own(read):
    """[site] + STAND from a player's reading of their own fellowship."""
    base = len(CONTEXT)
    return np.concatenate([[read[base]], read[base + 1: base + 1 + len(STAND)]])


def stand_of_opp(read):
    base = len(CONTEXT) + len(FP)
    return np.concatenate([[read[base]], read[base + 1: base + 1 + len(STAND)]])


def own_turn(turn):
    """Which of its own turns a player is on at game turn `turn`: the first player's are 1, 3, 5 ..., the second's 2, 4 ..."""
    return (int(turn) + 1) // 2


def extras_of(own, other):
    """EXTRA for a turn, from the mover's reading and the other player's."""
    fp, sh = len(CONTEXT), len(CONTEXT) + len(FP)
    return np.array([own[fp + 12], own[fp + 13], other[sh + 13], other[sh + 14], other[sh + 17]])


def is_a(game, player):
    """Whether `player` is BotVsBot's bot A in `game`: A holds deck 1 ("~1") in a matchup's even games, deck 2 in its odd ones."""
    try:
        return (player == "~1") == (int(game.rsplit("-", 1)[1]) % 2 == 0)
    except (ValueError, IndexError):
        return False


def fit_hazard(X, site, k, y, E, l2=1.0, free=False, own=None):
    """Logistic: an intercept for each site moved to (2..9), a slope in the turns had, STAND and EXTRA with signs held;
    with `own` (1 for the turns of the bot the judge is for, 0 for its opponents'), a shift for that bot's fellowship."""
    mean, scale = X.mean(0), X.std(0)
    scale[scale == 0] = 1
    Z = (X - mean) / scale
    emean, escale = E.mean(0), E.std(0)
    escale[escale == 0] = 1
    S = np.zeros((len(site), 8))
    S[np.arange(len(site)), np.clip(site.astype(int) + 1, 2, 9) - 2] = 1
    A = np.hstack([S, Z, (np.minimum(k, 9) - 4)[:, None] / 2.0, (E - emean) / escale])
    bound = lambda sign: (None, None) if free or sign == 0 else (None, 0) if sign < 0 else (0, None)
    bounds = [(None, None)] * 8 + [bound(SIGN[n]) for n in STAND] + [(None, None)] + [bound(g) for g in EXTRA_SIGN]
    if own is not None:
        A = np.hstack([A, own[:, None]])
        bounds.append((None, None))

    def nll(w):
        z = A @ w
        p = 1 / (1 + np.exp(-z))
        eps = 1e-9
        loss = -(y * np.log(p + eps) + (1 - y) * np.log(1 - p + eps)).sum() + 0.5 * l2 * (w[8:] ** 2).sum() + 0.05 * (w[:8] ** 2).sum()
        grad = A.T @ (p - y) + np.concatenate([0.1 * w[:8], l2 * w[8:]])
        return loss, grad

    w0 = np.zeros(A.shape[1])
    w0[:8] = np.log(max(y.mean(), 1e-3) / (1 - y.mean()))
    res = minimize(nll, w0, jac=True, bounds=bounds, method="L-BFGS-B", options={"maxiter": 2000})
    n, m = len(STAND), len(EXTRA)
    return {"siteBias": res.x[:8].tolist(), "weights": res.x[8:8 + n].tolist(), "turnSlope": float(res.x[8 + n]),
            "mean": mean.tolist(), "scale": scale.tolist(),
            "extraWeights": res.x[9 + n:9 + n + m].tolist(), "extraMean": emean.tolist(), "extraScale": escale.tolist(),
            "ownShift": float(res.x[9 + n + m]) if own is not None else 0.0}


def hazard(model, site, k, stand, extra=None, own=False):
    """The chance a fellowship standing as `stand` (STAND order) is lost in its `k`th turn, which opens at `site`.
    `extra` (EXTRA order) is what is known to be in hand for that turn; NaN where it is not known."""
    z = model["siteBias"][int(min(max(site + 1, 2), 9)) - 2] + model["turnSlope"] * (min(k, 9) - 4) / 2.0
    z += float(np.dot(model["weights"], (np.asarray(stand) - model["mean"]) / model["scale"]))
    if own:
        z += model.get("ownShift", 0.0)
    if extra is not None:
        e = (np.asarray(extra, float) - model["extraMean"]) / model["extraScale"]
        z += float(np.dot(model["extraWeights"], np.where(np.isnan(e), 0.0, e)))
    return 1 / (1 + np.exp(-z))


def fit_attrition(X, site, k, Y, ridge=5.0):
    """How a fellowship stands when its next turn but one opens, from how it stood: each number of STAND by itself,
    as an offset for the site moved to (what the Shadow did to it there), an offset for the turn it was (what it drew
    and played) and a share of how far it stood from the average. No number is carried on from another: with them
    free to, a burden more today came out as a companion more tomorrow, which is the games' habits and not the game.
    So a fellowship that stands better in one number today stands no worse in any tomorrow."""
    S = np.zeros((len(site), 8))
    S[np.arange(len(site)), np.clip(site.astype(int) + 1, 2, 9) - 2] = 1
    K = np.zeros((len(k), 8))
    K[np.arange(len(k)), np.clip(k.astype(int), 1, 8) - 1] = 1
    mean = X.mean(0)
    site_off, turn_off, keep = [], [], []
    for i in range(X.shape[1]):
        A = np.hstack([S, K, (X[:, i] - mean[i])[:, None]])
        w = np.linalg.solve(A.T @ A + ridge * np.eye(A.shape[1]), A.T @ Y[:, i])
        rho = float(min(max(w[16], 0.0), 1.0))
        if rho != w[16]:  # the share was out of range: the offsets again with it held
            B = np.hstack([S, K])
            w2 = np.linalg.solve(B.T @ B + ridge * np.eye(16), B.T @ (Y[:, i] - rho * (X[:, i] - mean[i])))
            w = np.concatenate([w2, [rho]])
        site_off.append(w[:8]); turn_off.append(w[8:16]); keep.append(rho)
    matrix = np.diag(keep)
    return {"siteOffset": np.array(site_off).T.tolist(), "turnOffset": np.array(turn_off).T.tolist(), "matrix": matrix.tolist(),
            "mean": mean.tolist(), "low": [LOW.get(n, 0) for n in STAND], "high": (X.max(0) + 1).tolist()}


def carry(att, site, k, stand):
    s = int(min(max(site + 1, 2), 9)) - 2
    t = int(min(max(k, 1), 8)) - 1
    nxt = np.asarray(att["siteOffset"][s]) + np.asarray(att["turnOffset"][t]) + np.asarray(att["matrix"]) @ (np.asarray(stand) - att["mean"])
    return np.minimum(np.maximum(nxt, att["low"]), att["high"])


def known_extras(read):
    """What the player reading knows of EXTRA for each fellowship's next turn: [for their own, for the opponent's].
    Their own Free Peoples cards stay in hand until their next turn, their Shadow cards until the opponent's; of the
    opponent's hand nothing is known, only the Shadow cards the opponent has in play."""
    fp, sh = len(CONTEXT), len(CONTEXT) + len(FP)
    nan = float("nan")
    return [np.array([read[fp + 12], read[fp + 13], nan, nan, read[fp + 16]]),
            np.array([nan, nan, read[sh + 13], read[sh + 14], read[sh + 17]])]


def race(model, my_turn, turn, my_site, my_stand, opp_site, opp_stand, detail=False, extras=None):
    """The chance the player reading wins: both fellowships carried turn by turn to site 9. `turn` is the game's
    turn number as the board is read; the mover is on its own_turn(turn)th turn, the other on its next. `extras`
    (known_extras) counts for each fellowship's first turn here and not after."""
    hz, att = model["hazard"], model["attrition"]
    site = [my_site, opp_site]
    stand = [np.asarray(my_stand, float), np.asarray(opp_stand, float)]
    mover = 0 if my_turn else 1
    k = [0, 0]
    k[mover], k[1 - mover] = own_turn(turn), own_turn(turn + 1)
    alive, win = 1.0, 0.0  # the chance the game is still on; the chance I have won
    through = [1.0, 1.0]
    extras = list(extras) if extras is not None else [None, None]
    for _ in range(18):
        h = hazard(hz, site[mover], k[mover], stand[mover], extras[mover], own=mover == 0)
        extras[mover] = None
        if mover == 1:
            win += alive * h  # the opponent's fellowship is lost: I win
        alive *= 1 - h
        through[mover] *= 1 - h
        if site[mover] + 1 >= 9:
            if mover == 0:
                win += alive  # I come through site 9
            alive = 0.0
            break
        stand[mover] = carry(att, site[mover], k[mover], stand[mover])
        site[mover] += 1
        k[mover] += 1
        mover = 1 - mover
    win += 0.5 * alive
    return (win, through[0], through[1]) if detail else win


def auc(p, y):
    order = np.argsort(p)
    ranks = np.empty(len(p))
    ranks[order] = np.arange(1, len(p) + 1)
    n1, n0 = y.sum(), len(y) - y.sum()
    return float((ranks[y == 1].sum() - n1 * (n1 + 1) / 2) / (n1 * n0))


def logloss(p, y):
    p = np.clip(p, 1e-6, 1 - 1e-6)
    return float(-(y * np.log(p) + (1 - y) * np.log(1 - p)).mean())


def council_value(old, read):
    fp, sh = len(CONTEXT), len(CONTEXT) + len(FP)
    z = (read[fp:] - np.array(old["mean"])) / np.array(old["scale"])
    a = z[:len(FP)] @ np.array(old["freePeoples"]) + old["freePeoplesBias"]
    b = z[len(FP):] @ np.array(old["shadow"]) + old["shadowBias"]
    lead = int(read[3] - read[4])
    r = 0 if lead <= -3 else 1 if lead < 0 else 2 if lead == 0 else 3 if lead < 3 else 4
    far = int(max(read[3], read[4]))
    st = 0 if far <= 3 else 1 if far <= 6 else 2
    d = old["driver"][(r * 3 + st) * 2 + int(read[0])]
    return 1 / (1 + np.exp(-(d[0] * a + d[1] * b + d[2])))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--positions", nargs="+", required=True)
    ap.add_argument("--outcomes", nargs="+", required=True)
    ap.add_argument("--base", required=True, help="a council file: the race is added to it")
    ap.add_argument("--out", required=True)
    ap.add_argument("--free-signs", action="store_true", help="fit the hazard without holding its signs (to see what the games alone say)")
    ap.add_argument("--gamelogs", nargs="*", help="the runs' game logs, in the order of --positions: which turns were second moves")
    ap.add_argument("--own", nargs="*", default=None, metavar="POSITIONS",
                    help="position files of games in which BotVsBot's bot A is the bot this judge is for: the hazard gets a shift "
                         "for that bot's own fellowship (the other positions' fellowships are all taken as opponents')")
    a = ap.parse_args()
    games, won = load(a.positions, a.outcomes)
    recs = turns(games, won)
    ids = sorted(games)
    rng = np.random.default_rng(1)
    held = set(rng.choice(len(ids), len(ids) // 5, replace=False).tolist())
    index = {g: i for i, g in enumerate(ids)}
    test = np.array([index[r[0]] in held for r in recs])
    X = np.array([stand_of_own(r[3])[1:] for r in recs])
    site = np.array([stand_of_own(r[3])[0] for r in recs])
    kk = np.array([own_turn(r[3][1]) for r in recs])
    y = np.array([1.0 if r[5] else 0.0 for r in recs])
    twice = np.array([r[9] is not None and r[9] >= 2 for r in recs])
    again = load_again(a.positions, a.gamelogs)
    if again:
        # exact: the turns the mover said yes to "move again?" on, lost in them or not
        twice = np.array([r[1] in again.get((r[0], r[2]), ()) for r in recs])
        lost2 = twice & (y == 1)
        print(f"second moves: {int(twice.sum())}, the fellowship lost in {int(lost2.sum())} ({lost2.sum() / max(twice.sum(), 1):.3f});"
              f" first moves: {len(recs)}, lost in {int((y == 1).sum() - lost2.sum())} ({((y == 1).sum() - lost2.sum()) / len(recs):.3f})")
    else:
        print("no game logs: a fellowship lost on a second move is counted as lost on a first (see the top of this file)")
    y2 = y.copy()           # lost on the second move, for the turns with one
    y = np.where(twice, 0.0, y)  # the first move of a turn with a second was come through
    apart = (site != kk) & ~twice
    once = ~twice
    print(f"{len(recs)} turns of {len(ids)} games; a fellowship lost in {int(y.sum())} of them ({y.mean():.3f} a turn); {int(test.sum())} turns held out;"
          f" moved twice in {int(twice.sum())}; {int(apart.sum())} other turns opened with the fellowship off its turn's site")
    if a.free_signs:
        for n in SIGN:
            SIGN[n] = 0
    fit, ask = (~test, test) if again else (~test & once, test & once)
    E = np.array([extras_of(r[3], r[4]) for r in recs])
    own = None
    if a.own is not None:
        own_games = set()
        for path in a.own:
            for line in open(path):
                own_games.add(line.split("\t", 1)[0])
        own = np.array([1.0 if r[0] in own_games and is_a(r[0], r[2]) else 0.0 for r in recs])
        print(f"{int(own.sum())} of the turns are the judge's own bot's")
    hz = fit_hazard(X[fit], site[fit], kk[fit], y[fit], E[fit], free=a.free_signs, own=None if own is None else own[fit])
    o = np.zeros(len(recs)) if own is None else own
    p0 = np.array([hazard(hz, s, k, x, own=w) for s, k, x, w in zip(site[ask], kk[ask], X[ask], o[ask])])
    p = np.array([hazard(hz, s, k, x, e, own=w) for s, k, x, e, w in zip(site[ask], kk[ask], X[ask], E[ask], o[ask])])
    if own is not None:
        print(f"the judge's own fellowship: {hz['ownShift']:+.3f} on the hazard's log-odds")
    print(f"hazard without what is in hand, held out: log loss {logloss(p0, y[ask]):.4f}")
    print(f"hazard, held out: log loss {logloss(p, y[ask]):.4f} (base rate {logloss(np.full(ask.sum(), y[fit].mean()), y[ask]):.4f}), AUC {auc(p, y[ask]):.3f};"
          f" a turn later in the game {hz['turnSlope'] / 2:+.3f}")
    print("  moving to site:   " + "  ".join(f"{s}: {1 / (1 + np.exp(-b)):.3f}" for s, b in zip(range(2, 10), hz["siteBias"])) + "   (an average fellowship)")
    print("  per unit of:      " + "  ".join(f"{n} {w / sc:+.3f}" for n, w, sc in zip(STAND, hz["weights"], hz["scale"])))
    print("  in hand, per unit: " + "  ".join(f"{n} {w / sc:+.3f}" for n, w, sc in zip(EXTRA, hz["extraWeights"], hz["extraScale"])))
    if again and twice.sum() > 50:
        # the second move: the same hazard read a site further on (same turn, same standing as the turn opened), and
        # one shift for everything a second move changes (no reconcile, the minions still in play, a hand refilled)
        base = np.array([np.log(h / (1 - h)) for h in (hazard(hz, s + 1, k, x, own=w) for s, k, x, w in zip(site[twice], kk[twice], X[twice], o[twice]))])
        t2 = y2[twice]
        shift = 0.0
        for _ in range(50):
            p2 = 1 / (1 + np.exp(-(base + shift)))
            shift += (t2 - p2).sum() / max((p2 * (1 - p2)).sum(), 1e-9)
        hz["secondShift"] = float(shift)
        print(f"  a second move: {shift:+.3f} on the log-odds of the site it goes to (lost in {t2.mean():.3f} of {len(t2)})")

    keep = np.array([r[7] is not None and not r[5] for r in recs])
    Y = np.array([stand_of_own(r[7])[1:] if r[7] is not None else np.zeros(len(STAND)) for r in recs])
    keep &= once
    att = fit_attrition(X[keep & ~test], site[keep & ~test], kk[keep & ~test], Y[keep & ~test])
    pred = np.array([carry(att, s, k, x) for s, k, x in zip(site[keep & test], kk[keep & test], X[keep & test])])
    err = np.abs(pred - Y[keep & test]).mean(0)
    stay = np.abs(X[keep & test] - Y[keep & test]).mean(0)
    print("attrition, held out, mean error (and of supposing nothing changes): " + "  ".join(f"{n} {e:.2f} ({s:.2f})" for n, e, s in zip(STAND, err, stay)))
    model = {"stand": STAND, "extra": EXTRA, "hazard": hz, "attrition": att}

    # the race as a judge of who wins, on every held-out turn's opening board, for both players
    pr, pc, yy = [], [], []
    old = json.load(open(a.base))
    for r, t in zip(recs, test):
        if not t:
            continue
        g, _, mover, own, other = r[:5]
        for read, me in ((own, mover), (other, None)):
            mine, theirs = stand_of_own(read), stand_of_opp(read)
            pr.append(race(model, read[0] == 1, read[1], mine[0], mine[1:], theirs[0], theirs[1:], extras=known_extras(read)))
            pc.append(council_value(old, read))
            yy.append(1.0 if (won[g][0] == mover) == (me is not None) else 0.0)
    pr, pc, yy = np.array(pr), np.array(pc), np.array(yy)
    print(f"who wins, held-out opening boards ({len(yy)}): race log loss {logloss(pr, yy):.4f} AUC {auc(pr, yy):.3f};"
          f"  {a.base} log loss {logloss(pc, yy):.4f} AUC {auc(pc, yy):.3f}")

    # what one thing more or less is worth to each judge, on the same boards: the median change in the chance of winning
    names = ["a site on", "a companion less", "a burden more", "a wound on the Ring-bearer", "the opponent a site on", "the opponent a companion less",
             "a Free Peoples card less in hand", "a minion less in hand"]
    deltas = {n: ([], []) for n in names}
    fp0, sh0 = len(CONTEXT), len(CONTEXT) + len(FP)
    sample = [r for r, t in zip(recs, test) if t][:1500]
    for r in sample:
        read = r[3]
        if read[fp0] >= 8 or read[fp0 + 3] < 2 or read[sh0] >= 8 or read[sh0 + 3] < 2:
            continue
        def both(changed):
            mine, theirs = stand_of_own(changed), stand_of_opp(changed)
            return race(model, changed[0] == 1, changed[1], mine[0], mine[1:], theirs[0], theirs[1:], extras=known_extras(changed)), council_value(old, changed)
        base_r, base_c = both(read)
        def change(edit):
            c = read.copy()
            edit(c)
            return c
        def site_on(c): c[fp0] += 1; c[3] += 1
        def comp_less(c):
            per = c[fp0 + 4] / max(c[fp0 + 3], 1), c[fp0 + 5] / max(c[fp0 + 3], 1)
            c[fp0 + 3] -= 1; c[fp0 + 4] -= per[0]; c[fp0 + 5] -= per[1]; c[fp0 + 9] += 1
        def burden(c): c[fp0 + 11] += 1; c[fp0 + 2] = max(0, c[fp0 + 2] - 1)
        def rb_wound(c): c[fp0 + 1] = max(1, c[fp0 + 1] - 1); c[fp0 + 5] -= 1
        def opp_site(c): c[sh0] += 1; c[4] += 1
        def opp_comp(c):
            per = c[sh0 + 4] / max(c[sh0 + 3], 1), c[sh0 + 5] / max(c[sh0 + 3], 1)
            c[sh0 + 3] -= 1; c[sh0 + 4] -= per[0]; c[sh0 + 5] -= per[1]; c[sh0 + 9] += 1
        def fp_card(c): c[fp0 + 12] = max(0, c[fp0 + 12] - 1)
        def minion(c):
            per = c[sh0 + 14] / max(c[sh0 + 13], 1)
            c[sh0 + 13] = max(0, c[sh0 + 13] - 1); c[sh0 + 14] = max(0, c[sh0 + 14] - per); c[sh0 + 12] = max(0, c[sh0 + 12] - 1)
        for n, e in zip(names, (site_on, comp_less, burden, rb_wound, opp_site, opp_comp, fp_card, minion)):
            vr, vc = both(change(e))
            deltas[n][0].append(vr - base_r)
            deltas[n][1].append(vc - base_c)
    print("what a change to the board is worth (median change in the chance of winning; share of boards where it moves the right way):")
    right = {"a site on": 1, "a companion less": -1, "a burden more": -1, "a wound on the Ring-bearer": -1, "the opponent a site on": -1, "the opponent a companion less": 1,
             "a Free Peoples card less in hand": -1, "a minion less in hand": -1}
    for n in names:
        dr, dc = np.array(deltas[n][0]), np.array(deltas[n][1])
        print(f"  {n:30s} race {np.median(dr):+.3f} ({(np.sign(dr) == right[n]).mean():4.0%})   council {np.median(dc):+.3f} ({(np.sign(dc) == right[n]).mean():4.0%})")

    out = dict(old)
    out["race"] = model
    out["raceTurns"] = int((~test).sum())
    json.dump(out, open(a.out, "w"), indent=1)
    print("wrote", a.out)


if __name__ == "__main__":
    main()
