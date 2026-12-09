#!/usr/bin/env python3
"""The chance a fellowship is lost at each site, from how games ended.

A finished game says where each fellowship stood at the end and why the loser lost. A fellowship whose Ring-bearer
was killed or corrupted at site s was lost at s; every fellowship that got as far as s was exposed there. So the
share lost at each site (of those that reached it) can be counted from results alone and multiplied out into the
chance of coming through site 9: a yardstick for a Free Peoples side against a Shadow side that does not need a
winner. For bot games it reads BotVsBot's -Dbvb.gameLog.

  site_hazard.py run.games.jsonl [more ...]

People's games cannot be read this way from GEMP's summaries yet: GameRecorder writes the winner's site into
loser_site as well (GameRecorder.java, "loser_site = ...getPlayerPosition(winner)"), so where the loser stood is
not in them.
"""
import json, sys


def table(ends, title):
    """ends: (final site, lost?) for each fellowship"""
    through, cells = 1.0, []
    for s in range(2, 10):
        reached = sum(1 for site, lost in ends if site >= s)
        lost = sum(1 for site, lost in ends if site == s and lost)
        h = lost / reached if reached else float("nan")
        through *= 1 - h if reached else 1
        cells.append(f"{100 * h:5.1f}")
    print(f"{title:58s} " + " ".join(cells) + f"   through site 9: {100 * through:5.1f}%   ({len(ends)} fellowships)")


def main():
    print(f"{'lost at site (% of the fellowships that reached it)':58s} " + " ".join(f"{s:5d}" for s in range(2, 10)))
    for path in sys.argv[1:]:
        sides, names = {"A": [], "B": []}, {}
        for line in open(path):
            g = json.loads(line)
            if g.get("winner") not in ("A", "B") or g.get("error"):
                continue
            names = {"A": g.get("botA", "A"), "B": g.get("botB", "B")}
            for side in "AB":
                lost = g["winner"] != side and g.get("route") in ("kill", "corrupt")
                sides[side].append((int(g["players"][side]["site"]), lost))
        if names.get("A") == names.get("B"):
            table(sides["A"] + sides["B"], names["A"][:56])
        else:
            other = {"A": "B", "B": "A"}
            for side in "AB":
                table(sides[side], f"{names[side][:26]} against {names[other[side]][:22]}'s Shadow")


if __name__ == "__main__":
    main()
