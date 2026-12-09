"""People's repertoire beside a bot's: how often each class of action is taken, a turn.

    python3 scripts/repertoire_compare.py people-repertoire.tsv <a tally[kind] run's .out> --games N --turns T --people-turns P

The first file is scripts/replay_repertoire.py's (times a game, both players); the second a BotVsBot run of
tally[kind] against tally[kind] (shape.ActionTally: prompts offering, times taken), with its games and the turns a
game of it lasts. Classes are a phase, play or use, and the kind of card. Sorted by how much less the bot does it.
People's counts hold triggered uses a player is asked about as well as chosen ones, as the bot's do.
"""
import argparse
import collections
import re


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("people")
    ap.add_argument("tally")
    ap.add_argument("--games", type=float, required=True)
    ap.add_argument("--turns", type=float, required=True, help="turns in a game of the bot's")
    ap.add_argument("--people-turns", type=float, required=True)
    args = ap.parse_args()
    people = collections.Counter()
    for line in open(args.people):
        f = line.rstrip("\n").split("\t")
        if line.startswith("#") or len(f) != 4:
            continue
        phase = f[0].replace("FIERCE_", "")
        verb = "play" if f[1].startswith("play") else "use"
        people[phase, verb, f[2]] += float(f[3])
        if f[1] != "play" and f[1] != "use":
            people[phase, f[1], f[2]] += float(f[3])
    bot, offered = collections.Counter(), collections.Counter()
    for line in open(args.tally):
        m = re.match(r"\s+(\S+) (\S+) (\S+)\s+(\d+)\s+(\d+)\s*$", line)
        if m:
            bot[m.group(1), m.group(2), m.group(3)] += int(m.group(5)) / args.games
            offered[m.group(1), m.group(2), m.group(3)] += int(m.group(4)) / args.games
    rows = []
    for key in set(people) | set(bot):
        if key[1].startswith("play-from") or key[2] in ("?", "SITE") and key[1] == "play":
            continue
        p, b = people[key] / args.people_turns, bot[key] / args.turns
        if max(people[key], bot[key]) < 0.15:
            continue
        rows.append((b - p, key, p, b, offered[key] / args.turns))
    print(f"{'class':<30} {'people':>8} {'bot':>8} {'bot is offered':>15}    times a turn (a game: people x{args.people_turns:.1f}, bot x{args.turns:.1f})")
    for d, key, p, b, o in sorted(rows):
        print(f"{' '.join(key):<30} {p:8.2f} {b:8.2f} {o:15.2f}")
    print("played from elsewhere than the hand, people, a game: " + ", ".join(
        f"{' '.join(k)} {v:.2f}" for k, v in sorted(people.items(), key=lambda kv: -kv[1]) if k[1].startswith("play-from") and v >= 0.1))


if __name__ == "__main__":
    main()
