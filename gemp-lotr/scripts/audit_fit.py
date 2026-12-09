"""What each class of action is worth to a bot, from games in which each was forced or forbidden by a toss (shape.Audit).

    python3 scripts/audit_fit.py --audit a1.audit.tsv --outcomes a1.outcomes.jsonl --classes bot-models/audit-classes-fotr.txt [--tally run.out]

-Dshape.audit writes, for each player of each game, one digit a class (0 left to the bot, 1 forced, 2 forbidden), and
a line each time the bot's answer was changed. The tosses are independent of each other, of the decks and of the
board, so a least-squares fit of who won on both players' tosses gives each class's two effects in points of games
won: what forcing it is worth over leaving it to the bot, and what forbidding it costs.

Read with the bot's own habit (--tally: a run of tally[kind], prompts offering the class and times taken):
  forced helps, the bot seldom takes it   a hole: something worth doing that it does not do
  forbidden costs nothing, it often does  a habit worth nothing (or a class whose cards do nothing in these decks)
  forced hurts                            it is right to be choosy there; the choosing is what a judge has to learn
"changed" is how many times a game the toss changed the bot's answer: the dose behind the effect.
"""
import argparse
import collections
import json
import re

import numpy as np


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--audit", nargs="+", required=True)
    ap.add_argument("--outcomes", nargs="+", required=True)
    ap.add_argument("--classes", required=True)
    ap.add_argument("--tally")
    args = ap.parse_args()
    classes = [" ".join(l.split()) for l in open(args.classes) if l.strip() and not l.startswith("#")]
    K = len(classes)
    winner = {}
    for path in args.outcomes:
        for line in open(path):
            o = json.loads(line)
            winner[o["game"]] = o["winner"]
    arms = collections.defaultdict(dict)
    changed = collections.Counter()
    for path in args.audit:
        for line in open(path):
            f = line.rstrip("\n").split("\t")
            if len(f) == 3 and len(f[2]) == K:
                arms[f[0]][f[1]] = np.array([int(c) for c in f[2]])
            elif len(f) == 4:
                changed[f[0], f[1], int(f[2]), int(f[3])] += 1
    rows, y = [], []
    dose = np.zeros((K, 3))
    count = np.zeros((K, 3))
    for game, players in arms.items():
        if game not in winner or len(players) != 2:
            continue
        (p1, a1), (p2, a2) = sorted(players.items())
        rows.append(np.concatenate([(a1 == 1).astype(float) - (a2 == 1), (a1 == 2).astype(float) - (a2 == 2)]))
        y.append(1.0 if winner[game] == p1 else 0.0)
        for p, a in ((p1, a1), (p2, a2)):
            for k in range(K):
                count[k, a[k]] += 1
                dose[k, a[k]] += changed[game, p, k, a[k]]
    X = np.column_stack([np.ones(len(rows)), np.array(rows)])
    y = np.array(y)
    beta, *_ = np.linalg.lstsq(X, y, rcond=None)
    resid = y - X @ beta
    cov = np.linalg.inv(X.T @ X) * (resid @ resid) / (len(y) - X.shape[1])
    se = np.sqrt(np.diag(cov))
    habit = {}
    if args.tally:
        for line in open(args.tally):
            m = re.match(r"\s+(\S+ \S+ \S+)\s+(\d+)\s+(\d+)\s*$", line)
            if m:
                habit[m.group(1)] = (int(m.group(2)), int(m.group(3)))
    print(f"{len(y)} games, {K} classes; the first-named player won {100 * y.mean():.1f}%")
    print(f"{'class':<30} {'bot takes':>10} {'forced':>14} {'changed':>8} {'forbidden':>14} {'changed':>8}")
    order = sorted(range(K), key=lambda k: -(beta[1 + k]))
    for k in order:
        h = habit.get(classes[k])
        took = f"{100 * h[1] / h[0]:.0f}% of {h[0]}" if h else ""
        f, fs, b, bs = 100 * beta[1 + k], 196 * se[1 + k], 100 * beta[1 + K + k], 196 * se[1 + K + k]
        mark = lambda v, s: "*" if abs(v) > s else " "
        print(f"{classes[k]:<30} {took:>10} {f:+7.1f} +-{fs:4.1f}{mark(f, fs)} {dose[k, 1] / max(count[k, 1], 1):8.2f} {b:+7.1f} +-{bs:4.1f}{mark(b, bs)} {dose[k, 2] / max(count[k, 2], 1):8.2f}")


if __name__ == "__main__":
    main()
