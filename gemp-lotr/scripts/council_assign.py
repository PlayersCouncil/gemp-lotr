#!/usr/bin/env python3
"""Fit how the Free Peoples player's assignments are told apart, from a council's sittings.

  python3 scripts/council_assign.py <sittings files...> --into bot-models/bot-notes/council-notes.json [--out <file>]

A council that thinks over "assign minions" tries a handful of assignments (AssignmentIdeas.of) and plays each out;
its sitting (CouncilSittings) records, for each, the fights as the strengths stood ("fights"), what
AssignmentIdeas.features counts of them ("f"), and the chance of winning it came to ("v"). This fits one weight a
feature so that, within a sitting, the weighted features follow v: a ridge regression of v on f, both taken from
their sitting's mean, so that only the differences between assignments on the same board are learned. The weights
go into a notes file as "assign" (by feature name), where NotesBot finds them and picks, among the same ideas, the
one they like best: no play-outs.

It prints, on games held out of the fit, what the weights' pick is worth in the council's own values beside the
wrapped bot's answer (index "own"): the pick knows nothing of the noise in those values, so its average gain is an
honest estimate of what the council thinks it gains, where the best-of-those-tried is not.
"""
import argparse, collections, hashlib, json

import numpy as np

FEATURES = ["wins", "losses", "overwhelmed", "rbFights", "rbLosses", "rbOverwhelmed", "deaths", "rbDeath", "winMargin",
            "lossDeficit", "closeLosses", "closeWins", "absorbed", "unassigned", "kills", "woundsTaken", "allyFights",
            "unassignedStrength"]


def features(fights):
    """AssignmentIdeas.features, from AssignmentIdeas.fights."""
    f = [0.0] * len(FEATURES)
    for s, v, m, k, rb, ally, top, damage, frail, own_damage in fights[:-1]:
        won = s > m
        overwhelmed = not won and m >= 2 * s
        dies = overwhelmed or (not won and v <= 1 + damage)
        if won:
            f[0] += 1
            f[8] += min(s - m, 6)
            if s - m <= 2:
                f[11] += 1
            if k == 1 and frail <= 1 + own_damage:
                f[14] += 1
        else:
            f[2 if overwhelmed else 1] += 1
            f[9] += min(m - s, 8)
            if m - s <= 2:
                f[10] += 1
            f[12] += k - 1
            if not overwhelmed:
                f[15] += min(v, 1 + damage)
        if rb:
            f[3] += 1
            if not won:
                f[4] += 1
            if overwhelmed:
                f[5] += 1
            if dies:
                f[7] += 1
        elif dies:
            f[6] += 1
        f[16] += ally
    f[13] = len(fights[-1])
    f[17] = sum(fights[-1])
    return f


def load(paths):
    sittings, mismatched = [], 0
    for path in paths:
        for line in open(path, encoding="utf-8"):
            if '"ASSIGN_MINIONS"' not in line:
                continue
            try:
                s = json.loads(line)
            except ValueError:
                continue
            if not s.get("mine"):  # the Free Peoples player assigns on its own turn
                continue
            tried = [(i, a) for i, a in enumerate(s["answers"]) if "v" in a and "f" in a and "fights" in a]
            if len(tried) < 2 or s.get("own", -1) < 0 or "v" not in s["answers"][s["own"]] or "f" not in s["answers"][s["own"]]:
                continue
            for _, a in tried:
                if any(abs(x - y) > 1e-9 for x, y in zip(features(a["fights"]), a["f"])):
                    mismatched += 1
            sittings.append((s["g"], s["own"], [i for i, _ in tried], np.array([a["f"] for _, a in tried], float),
                             np.array([a["v"] for _, a in tried], float)))
    if mismatched:
        raise SystemExit(f"{mismatched} answers whose recorded features are not what this script works out from their "
                         "fights: AssignmentIdeas.features and features() here have parted")
    return sittings


def held_out(game, fold, folds):
    return int(hashlib.md5(game.encode()).hexdigest(), 16) % folds == fold


def fit(sittings, ridge):
    X = np.concatenate([f - f.mean(axis=0) for _, _, _, f, _ in sittings])
    y = np.concatenate([v - v.mean() for _, _, _, _, v in sittings])
    return np.linalg.solve(X.T @ X + ridge * len(sittings) * np.eye(X.shape[1]), X.T @ y)


def judge(sittings, w):
    """The pick's value less the wrapped bot's own, the best tried less own, and how often the pick is not own."""
    gain, best, moved = [], [], 0
    for _, own, index, f, v in sittings:
        scores = f @ w
        o = index.index(own)
        pick = o if scores.max() <= scores[o] + 1e-9 else int(scores.argmax())
        gain.append(v[pick] - v[o])
        best.append(v.max() - v[o])
        moved += pick != o
    gain = np.array(gain)
    return gain.mean(), 2 * gain.std() / max(1, len(gain)) ** 0.5, float(np.mean(best)), moved / max(1, len(gain))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("sittings", nargs="+")
    ap.add_argument("--into", help="a notes file to add the weights to")
    ap.add_argument("--out", help="where to write it (default: over --into)")
    ap.add_argument("--ridge", type=float, default=0.01)
    ap.add_argument("--folds", type=int, default=5)
    a = ap.parse_args()
    sittings = load(a.sittings)
    answers = sum(len(v) for *_, v in sittings)
    print(f"{len(sittings)} Free Peoples assignments thought over, {answers / max(1, len(sittings)):.1f} tried in each")
    gains = []
    for fold in range(a.folds):
        train = [s for s in sittings if not held_out(s[0], fold, a.folds)]
        test = [s for s in sittings if held_out(s[0], fold, a.folds)]
        if train and test:
            gains.append(judge(test, fit(train, a.ridge)) + (len(test),))
    n = sum(g[4] for g in gains)
    if n:
        mean = sum(g[0] * g[4] for g in gains) / n
        spread = (sum((g[1] * g[4]) ** 2 for g in gains) ** 0.5) / n
        print(f"held out: the weights' pick is worth {100 * mean:+.2f} +- {100 * spread:.2f} points beside the wrapped "
              f"bot's own (the best of those tried: {100 * sum(g[2] * g[4] for g in gains) / n:+.2f}, which flatters "
              f"itself); it is another assignment {100 * sum(g[3] * g[4] for g in gains) / n:.0f}% of the time")
    w = fit(sittings, a.ridge)
    for name, weight in sorted(zip(FEATURES, w), key=lambda nw: -abs(nw[1])):
        print(f"  {name:20s} {100 * weight:+7.2f}")
    if a.into:
        notes = json.load(open(a.into, encoding="utf-8"))
        notes["assign"] = {name: round(float(weight), 5) for name, weight in zip(FEATURES, w)}
        with open(a.out or a.into, "w", encoding="utf-8") as out:
            json.dump(notes, out, separators=(",", ":"))
        print(f"wrote {a.out or a.into}")


if __name__ == "__main__":
    main()
