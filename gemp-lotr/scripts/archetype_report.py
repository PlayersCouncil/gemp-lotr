#!/usr/bin/env python3
"""How the archetype decks (scripts/archetype_decks.py) fared in a BotVsBot run, beside people's record with them.

  python3 scripts/archetype_report.py <outcomes.jsonl> <suite file> [--archetypes decks/gemp/archetypes.csv]
                                      [--fixed-decks] [--decks]

<outcomes.jsonl> is what BotVsBot writes with -Dbvb.outcomes=<file> (Recording.outcome): one JSON line per finished
game, {"game": "bvb-<random hex>-<matchup>-<game>", "winner": "~1" | "~2", "route": "site9" | "kill" | "corrupt" |
null, "how", "conf"}. <suite file> must be the suite that run played: the matchup number in the game id is the line's
place among the suite's non-blank, non-# lines, from 0, exactly as BotVsBot.loadSuite counts them.

Which deck won: BotVsBot names the engine's players by deck, "~1" for the suite line's first deck and "~2" for its
second, whichever bot holds it, so the winner field names the winning deck directly. "route" is how the game ended:
"kill" and "corrupt" are the Shadow side's wins (the loser's Ring-bearer died / was corrupted), "site9" the winner's
fellowship surviving to the end; null is any other ending (concession, a rule that ends the game otherwise).

Which bot held a deck is not in the file. BotVsBot gives bot A deck 1 on even games and deck 2 on odd ones, or deck 1
always with -Dbvb.fixedDecks; pass --fixed-decks if the run had it. The per-bot lines assume one or the other and say
which.

Not in the file at all: games that did not finish (an error, the decision limit, abandoned after 15 minutes) are
never written, so the game counts here are finished games only and a deck's real number of games may be higher; the
run's own log (BotVsBot's per-matchup lines and summary) has the unfinished count.
"""
import argparse
import collections
import csv
import json
import os
import re
import sys

ROUTES = ['site9', 'kill', 'corrupt', 'other']
ARCHETYPES = ['corruption', 'beatdown', 'swarm', 'archery']


def load_suite(path):
    """The matchups as BotVsBot.loadSuite reads them: (format, deck1, deck2), in order."""
    out = []
    with open(path) as fh:
        for line in fh:
            if not line.strip() or line.strip().startswith('#'):
                continue
            parts = line.split('|')
            if len(parts) != 3:
                sys.exit(f'not a "format | deck1 | deck2" line: {line.rstrip()}')
            out.append(tuple(p.strip() for p in parts))
    return out


def load_archetypes(path):
    """deck path -> archetypes.csv row"""
    with open(path, newline='') as fh:
        return {r['path']: r for r in csv.DictReader(fh)}


GAME_ID = re.compile(r'^bvb-[0-9a-f]+-(\d+)-(\d+)$')


def pct(n, d):
    return f'{n / d:6.1%}' if d else '     -'


def routes_line(c, total):
    return '  '.join(f'{r} {c[r]:3d} ({pct(c[r], total).strip()})' for r in ROUTES)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('outcomes')
    ap.add_argument('suite')
    ap.add_argument('--archetypes', default='decks/gemp/archetypes.csv')
    ap.add_argument('--fixed-decks', action='store_true', help='the run had -Dbvb.fixedDecks (bot A always deck 1)')
    ap.add_argument('--decks', action='store_true', help='also a line per archetype deck')
    args = ap.parse_args()

    suite = load_suite(args.suite)
    arch = load_archetypes(args.archetypes)

    # per archetype deck: results from the deck's side
    games = collections.Counter()
    wins = collections.Counter()
    won_by = collections.defaultdict(collections.Counter)
    lost_by = collections.defaultdict(collections.Counter)
    by_bot = collections.defaultdict(lambda: [0, 0])  # (archetype, bot) -> [games, wins]
    skipped = collections.Counter()
    seen = set()

    with open(args.outcomes) as fh:
        for n, line in enumerate(fh, 1):
            if not line.strip():
                continue
            o = json.loads(line)
            m = GAME_ID.match(str(o.get('game')))
            if not m:
                skipped['game id not bvb-<hex>-<matchup>-<game>'] += 1
                continue
            mi, g = int(m.group(1)), int(m.group(2))
            if mi >= len(suite):
                sys.exit(f'line {n}: matchup {mi} but the suite has {len(suite)} lines: wrong suite for this file?')
            if (mi, g) in seen:
                skipped['same matchup and game twice (two runs in one file?)'] += 1
                continue
            seen.add((mi, g))
            fmt, d1, d2 = suite[mi]
            winner = o.get('winner')
            if winner not in ('~1', '~2'):
                skipped[f'winner {winner!r} names neither deck'] += 1
                continue
            route = o.get('route') or 'other'
            a_seat = 1 if args.fixed_decks or g % 2 == 0 else 2
            for seat, deck in ((1, d1), (2, d2)):
                if deck not in arch:
                    continue
                won = winner == f'~{seat}'
                games[deck] += 1
                wins[deck] += won
                (won_by if won else lost_by)[deck][route] += 1
                bot = 'A' if seat == a_seat else 'B'
                key = (arch[deck]['archetype'], bot)
                by_bot[key][0] += 1
                by_bot[key][1] += won

    for why, k in skipped.items():
        print(f'skipped {k} line(s): {why}', file=sys.stderr)
    in_suite = {d for _, d1, d2 in suite for d in (d1, d2)} & set(arch)
    if not in_suite:
        sys.exit('none of the suite\'s decks is in ' + args.archetypes)

    seating = 'bot A held deck 1 in every game (--fixed-decks)' if args.fixed_decks else \
        'bot A held deck 1 on even games, deck 2 on odd ones (BotVsBot\'s default; pass --fixed-decks if the run had ' \
        '-Dbvb.fixedDecks)'
    print(f'{args.outcomes} on {args.suite}: {len(seen)} finished games; {len(in_suite)} archetype decks in the suite')
    print(f'seating: {seating}')
    print('wins and losses are from the archetype deck\'s side: "won kill/corrupt" are its Shadow wins, "won site9" '
          'its own fellowship getting home; "lost kill/corrupt" its Ring-bearer killed/corrupted.\n')

    for a in ARCHETYPES:
        decks = sorted(d for d in in_suite if arch[d]['archetype'] == a)
        if not decks:
            continue
        g = sum(games[d] for d in decks)
        w = sum(wins[d] for d in decks)
        wb = sum((won_by[d] for d in decks), collections.Counter())
        lb = sum((lost_by[d] for d in decks), collections.Counter())
        print(f'== {a}: {len(decks)} decks')
        print(f'  bots    games {g:5d}  won {w:4d} {pct(w, g)}')
        print(f'    won by   {routes_line(wb, w)}')
        print(f'    lost by  {routes_line(lb, g - w)}')
        sh = wb['kill'] + wb['corrupt']
        print(f'    Shadow wins {sh}, corrupt share {pct(wb["corrupt"], sh).strip()}')
        for bot in 'AB':
            bg, bw = by_bot.get((a, bot), [0, 0])
            print(f'    archetype deck held by bot {bot}: games {bg:4d} won {bw:4d} {pct(bw, bg)}')
        pg = sum(int(arch[d]['games']) for d in decks)
        pw = sum(int(arch[d]['won']) for d in decks)
        pr = {r: sum(int(arch[d][f'won by {r}']) for d in decks) for r in ROUTES + ['conceded']}
        pl = {r: sum(int(arch[d][f'lost by {r}']) for d in decks) for r in ROUTES + ['conceded']}
        print(f'  people  games {pg:5d}  won {pw:4d} {pct(pw, pg)}   (all opponents, on GEMP)')
        print('    won by   ' + '  '.join(f'{r} {pr[r]:3d}' for r in ['site9', 'kill', 'corrupt', 'conceded', 'other']))
        print('    lost by  ' + '  '.join(f'{r} {pl[r]:3d}' for r in ['site9', 'kill', 'corrupt', 'conceded', 'other']))
        psh = pr['kill'] + pr['corrupt']
        print(f'    Shadow wins {psh}, corrupt share {pct(pr["corrupt"], psh).strip()}')
        if args.decks:
            for d in decks:
                r = arch[d]
                print(f'    {r["format"]:<16} {r["deck"]}  bots {wins[d]:3d}/{games[d]:<3d} '
                      f'won by s9/kill/corr {won_by[d]["site9"]}/{won_by[d]["kill"]}/{won_by[d]["corrupt"]}  '
                      f'lost by {lost_by[d]["site9"]}/{lost_by[d]["kill"]}/{lost_by[d]["corrupt"]}   '
                      f'people {r["won"]}/{r["games"]} won by s9/kill/corr/conc '
                      f'{r["won by site9"]}/{r["won by kill"]}/{r["won by corrupt"]}/{r["won by conceded"]}')
        print()


if __name__ == '__main__':
    main()
