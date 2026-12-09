"""Where people's fellowships were lost, and what they answered to "another move?", from GEMP's full replays.

    python3 -I scripts/replay_moves.py parse <GEMP-LOTR-Replays_<month>.zip> <out.jsonl> [--format "Fellowship Block"]... [--seconds 150] [--jobs 4]
    python3 -I scripts/replay_moves.py table <out.jsonl>...

https://files.lotrtcgpc.net/replays/ publishes every GEMP game of 2020-03 to 2022-11 as it was shown to each player
(replays/<player>_<id>.xml) with a summary (summaries/<format>/*.json). Nothing is played back: whose turn it is (TC),
where each player stands (PP) and how the game ended (the summary, and the "lost due to" messages) are public events in
either player's file, and that is all this reads. `parse` can be stopped and run again: games already in <out.jsonl>
are skipped, and it stops by itself after --seconds. The files are untrusted: only read as text, never executed.

A game's line: format, first, winner, reasons (the winner's and the loser's), conceded, and its turns in order as
[player (0 or 1), the site the turn opened at, the moves made, its companions as the turn opened, and (if it came
to the Regroup phase after one move, where it is asked "another move?") its companions and the minions in play there].

`table` is scripts/site_hazard.py's table for people, with first moves told from second: of the fellowships that moved
to a site, the share lost there. A game that ended some other way than a fellowship lost or through site 9 (a
concession, a clock) says nothing about its last move, and that move is left out; the second table counts a
concession on the conceder's own turn as that fellowship lost, which is the most the concessions can hide.
"""
import collections
import json
import re
import sys
import time
import zipfile

EVENT = re.compile(r'<ge (?:participantId="([^"]*)" type="TC"|index="(\d+)" participantId="([^"]*)" type="PP"|message="([^"]*?) lost due to: ([^"]*)" type="M"'
                   r'|phase="(Regroup)" type="GPC"|blueprintId="[^"]*" cardId="(\d+)" participantId="([^"]*)" type="PCIP" zone="(FREE_CHARACTERS|SHADOW_CHARACTERS)"'
                   r'|otherCardIds="([^"]*)"(?: participantId="[^"]*")? type="RCFP")/?>')
LOST = ('The Ring-Bearer is dead', 'The Ring-Bearer is corrupted')
THROUGH = 'Surviving to Regroup phase on site 9'


def read_game(z, replays, name):
    s = json.loads(z.read(name))
    players = [s['Players']['1'], s['Players']['2']]
    winner = s.get('Winner')
    path = replays.get(s.get('WinnerReplayID')) or replays.get(s.get('LoserReplayID'))
    if path is None or winner not in players:
        return None
    text = z.read(path).decode('utf-8', 'replace')
    site = {p: 0 for p in players}
    turns, lost, mover = [], [], None
    free, minions = {}, set()   # the companions in play and whose they are; the minions in play
    for tc, index, pp, loser, reason, regroup, card, owner, zone, gone in EVENT.findall(text):
        if tc:
            mover = tc
            if mover in site:
                turns.append([players.index(mover), site[mover], 0, sum(1 for o in free.values() if o == mover), []])
        elif pp:
            if pp in site:
                if turns and pp == mover and int(index) > site[pp]:
                    turns[-1][2] += int(index) - site[pp]
                site[pp] = int(index)
        elif regroup:
            # the board a fellowship that has moved once is asked "another move?" on: its companions, the minions
            if turns and mover in site and turns[-1][2] == 1 and not turns[-1][4]:
                turns[-1][4] = [sum(1 for o in free.values() if o == mover), len(minions)]
        elif card:
            if zone == 'FREE_CHARACTERS':
                free[card] = owner
            else:
                minions.add(card)
        elif gone:
            for c in gone.split(','):
                free.pop(c, None)
                minions.discard(c)
        elif loser in players:
            lost.append([players.index(loser), reason, len(turns)])
    reasons = s.get('WinReasons') or {}
    w = players.index(winner)
    return {'game': name.rsplit('/', 1)[1][:-5], 'format': s.get('Format'), 'first': players.index(s['WentFirst']) if s.get('WentFirst') in players else None,
            'winner': w, 'reasons': [reasons.get(str(w + 1)), reasons.get(str(2 - w))], 'conceded': bool(s.get('Conceded')),
            'turns': turns, 'lost': lost, 'sites': [site[players[0]], site[players[1]]]}


def work(args):
    path, names, seconds = args
    z = zipfile.ZipFile(path)
    replays = {n.rsplit('_', 1)[1][:-4]: n for n in z.namelist() if n.startswith('replays/')}
    out, t0 = [], time.time()
    for name in names:
        if time.time() - t0 > seconds:
            break
        try:
            g = read_game(z, replays, name)
        except Exception as e:  # a file that cannot be read is named and left out
            g = {'game': name.rsplit('/', 1)[1][:-5], 'error': repr(e)[:200]}
        out.append(json.dumps(g if g else {'game': name.rsplit('/', 1)[1][:-5], 'error': 'no replay'}))
    return out


def parse(argv):
    import multiprocessing
    path, out = argv[0], argv[1]
    formats, seconds, jobs = [], 150.0, 4
    i = 2
    while i < len(argv):
        if argv[i] == '--format': formats.append(argv[i + 1])
        elif argv[i] == '--seconds': seconds = float(argv[i + 1])
        elif argv[i] == '--jobs': jobs = int(argv[i + 1])
        i += 2
    done = set()
    try:
        done = {json.loads(l)['game'] for l in open(out)}
    except FileNotFoundError:
        pass
    z = zipfile.ZipFile(path)
    names = [n for n in z.namelist() if n.startswith('summaries/') and n.endswith('.json')
             and (not formats or n.split('/')[1] in formats) and n.rsplit('/', 1)[1][:-5] not in done]
    with multiprocessing.Pool(jobs) as pool, open(out, 'a') as f:
        n = 0
        for lines in pool.imap_unordered(work, [(path, names[k::jobs], seconds) for k in range(jobs)]):
            for line in lines:
                f.write(line + '\n')
            n += len(lines)
    print(f'{n} games read, {len(names) - n} to go, {len(done)} already there')


def moves_of(g, concessions):
    """Each move of the game as (player, site moved to, 1 or 2, lost there: True, False, or None where the game's end hides it)."""
    turns = g['turns']
    w = g['winner']
    loser_reason = g['reasons'][1] or ''
    winner_reason = g['reasons'][0] or ''
    for t, (p, at, n, *_) in enumerate(turns):
        last_turn = t == len(turns) - 1
        for k in range(1, n + 1):
            fate = False
            if last_turn and k == n:
                if p != w and loser_reason in LOST:
                    fate = True
                elif p == w and winner_reason == THROUGH:
                    fate = False
                elif p != w and concessions and loser_reason == 'Concession':
                    fate = True
                else:
                    fate = None
            yield p, at + k, min(k, 2), fate


def table(paths):
    games = [g for p in paths for g in map(json.loads, open(p)) if 'error' not in g and g.get('turns')]
    by_format = collections.defaultdict(list)
    for g in games:
        by_format[g['format']].append(g)
    for fmt, gs in sorted(by_format.items(), key=lambda kv: -len(kv[1])):
        ends = collections.Counter((g['reasons'][1] or '?') for g in gs)
        through = sum(1 for g in gs if g['reasons'][0] == THROUGH)
        print(f'\n{fmt}: {len(gs)} games; won through site 9 {100 * through / len(gs):.0f}%; the loser\'s end: '
              + ', '.join(f'{k} {100 * v / len(gs):.0f}%' for k, v in ends.most_common(5)))
        first = [g for g in gs if g['first'] is not None]
        if first:
            print(f'  the player going first won {100 * sum(g["first"] == g["winner"] for g in first) / len(first):.1f}%;'
                  f' turns {sum(len(g["turns"]) for g in gs) / len(gs):.1f}')
        for concessions in (False, True):
            at = collections.Counter()
            lost = collections.Counter()
            for g in gs:
                for p, site, k, fate in moves_of(g, concessions):
                    if fate is None or not 2 <= site <= 9:
                        continue
                    at[k, site] += 1
                    lost[k, site] += fate
            print('  lost at site (% of the moves to it)' + (', a concession on the conceder\'s turn counted as lost' if concessions else '')
                  + ':   ' + ''.join(f'{s:>7}' for s in range(2, 10)) + '      all')
            for k, label in ((1, 'a first move'), (2, 'a second move')):
                n, l = sum(v for (kk, _), v in at.items() if kk == k), sum(v for (kk, _), v in lost.items() if kk == k)
                print(f'    {label:<14}' + ' ' * 44 + ''.join(f'{100 * lost[k, s] / at[k, s]:7.1f}' if at[k, s] else '      -' for s in range(2, 10))
                      + (f'  {100 * l / n:6.1f}%  of {n}' if n else ''))
                print('    ' + ' ' * 14 + f'{"moves":>44}' + ''.join(f'{at[k, s]:7d}' for s in range(2, 10)))
        # how often a fellowship that could move again did, by the site it stood at after its first move
        asked = collections.Counter()
        yes = collections.Counter()
        for g in gs:
            for t, (p, at_, n, *_) in enumerate(g['turns']):
                if n == 0 or at_ + 1 >= 9:
                    continue
                if t == len(g['turns']) - 1 and n == 1:
                    continue  # the game ended in this turn: it may never have been asked
                asked[at_ + 1] += 1
                yes[at_ + 1] += n >= 2
        size = collections.defaultdict(collections.Counter)
        seen = collections.Counter()
        by = {'companions': (collections.Counter(), collections.Counter(), collections.Counter()), 'minions': (collections.Counter(), collections.Counter(), collections.Counter())}
        for g in gs:
            own = collections.Counter()
            for t, turn in enumerate(g['turns']):
                if len(turn) < 5 or turn[2] == 0:
                    continue
                own[turn[0]] += 1
                size[min(own[turn[0]], 8)][min(turn[3], 7)] += 1
                if turn[4] and turn[1] + 1 < 9:
                    again = turn[2] >= 2
                    died = again and t == len(g['turns']) - 1 and turn[0] != g['winner'] and (g['reasons'][1] or '') in LOST
                    for key, v in (('companions', min(turn[4][0], 7)), ('minions', min(turn[4][1], 4))):
                        by[key][0][v] += 1
                        by[key][1][v] += again
                        by[key][2][v] += died
        if size:
            print('  companions as a turn opens (% of fellowships), by the fellowship\'s own turn:')
            for k in sorted(size):
                tot = sum(size[k].values())
                print(f'    turn {k}{"+" if k == 8 else " "}  ' + ''.join(f'{c}: {100 * size[k][c] / tot:4.0f}%  ' for c in range(1, 8)) + f' mean {sum(c * v for c, v in size[k].items()) / tot:.2f}  of {tot}')
            for key in ('companions', 'minions'):
                a, y_, dd = by[key]
                print(f'  asked "another move?" (sites 2-8), by {key} then:  ' + '  '.join(f'{v}: yes {100 * y_[v] / a[v]:.0f}%, lost {100 * dd[v] / max(y_[v], 1):.0f}% of {y_[v]}' for v in sorted(a) if a[v] >= 30))
        n, y = sum(asked.values()), sum(yes.values())
        if n:
            print('  moved again, of the turns it could (%), by the site of the first move: '
                  + ''.join(f'{100 * yes[s] / asked[s]:7.1f}' if asked[s] else '      -' for s in range(2, 9)) + f'    all {100 * y / n:.1f}% of {n}')


if __name__ == '__main__':
    if len(sys.argv) > 2 and sys.argv[1] == 'parse':
        parse(sys.argv[2:])
    elif len(sys.argv) > 2 and sys.argv[1] == 'table':
        table(sys.argv[2:])
    else:
        sys.exit(__doc__)
