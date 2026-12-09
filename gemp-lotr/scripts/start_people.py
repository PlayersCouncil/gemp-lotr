"""What people start with: the starting fellowships in GEMP's game summaries, and a table of them for shape.Starting.

    [START_OUT=bot-models/start-fotr.json] python3 -I scripts/start_people.py "Fellowship Block" <Replay_Summaries zips of 2024-25>

A summary's StartingFellowship lists the Ring-bearer, the Ring, and then every Free Peoples card the deck went on to
play, so the starting fellowship is read as the companions at its head that four twilight buys. Prints how many
companions people start with, how that compares with the most the deck could have started, and for each companion
how often the decks that could start it did. With START_OUT, writes those rates and how much of the four twilight
people spend, for start[kind]?by=<file>. The decks are other people's: read, never written anywhere.
"""
import sys, json, zipfile, collections, glob, os, re
from pathlib import Path
repo = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(repo / ".claude" / "skills" / "card-test-campaign" / "scripts"))
import gempcards as g
index = g.card_index()
info = {}
def card(bp):
    bp = re.sub(r'[*T]+$', '', bp)
    if bp not in info:
        c = index[bp].parsed() if bp in index else {}
        info[bp] = (str(c.get('type', '')).lower(), int(c.get('twilight', 0) or 0), int(c.get('strength', 0) or 0), int(c.get('vitality', 0) or 0), str(c.get('title', bp)), bool(c.get('unique')))
    return info[bp]
fmt = sys.argv[1]
sizes = collections.Counter(); best = collections.Counter(); same = collections.Counter(); n = 0
starts = collections.Counter(); offered = collections.Counter()
examples = []
for path in sys.argv[2:]:
    z = zipfile.ZipFile(path)
    for name in z.namelist():
        if not name.endswith('.json'): continue
        s = json.loads(z.read(name))
        if (s.get('GameReplayInfo') or {}).get('format_name') != fmt: continue
        for player, d in (s.get('Decks') or {}).items():
            sf = d.get('StartingFellowship') or []
            if len(sf) < 2: continue
            start, cost = [], 0
            for bp in sf[2:]:
                t, tw, st, vi, title, uq = card(bp)
                if t != 'companion' or cost + tw > 4 or (uq and title in [card(b)[4] for b in start]): break
                start.append(bp); cost += tw
            # what the deck could have started: companions costing 4 or less
            pool = {}
            for bp in d.get('DrawDeck') or []:
                t, tw, st, vi, title, uq = card(bp)
                if t == 'companion' and tw <= 4: pool[title] = min(pool.get(title, (9, 0, bp)), (tw, -st, bp))
            if not pool: continue
            # most companions within 4: cheapest first, the stronger of equals
            chosen, c = [], 0
            for title, (tw, st, bp) in sorted(pool.items(), key=lambda kv: kv[1]):
                if c + tw <= 4: chosen.append(title); c += tw
            n += 1
            sizes[len(start) + 1] += 1; best[len(chosen) + 1] += 1
            mine = sorted(card(b)[4] for b in start)
            same['size' if len(mine) == len(chosen) else 'fewer' if len(mine) < len(chosen) else 'more'] += 1
            same['set'] += mine == sorted(chosen)
            same['cost%d' % cost] += 1
            for b in start: starts[card(b)[4]] += 1
            for title in pool: offered[title] += 1
            if len(mine) < len(chosen) and len(examples) < 12: examples.append((mine, sorted(chosen), sorted((v[0], k) for k, v in pool.items())))
pc = lambda c: {k: round(100 * v / n, 1) for k, v in sorted(c.items(), key=lambda kv: str(kv[0]))}
print(fmt, n, 'starting fellowships')
print('companions people start with (Frodo counted):', pc(sizes))
print('the most the deck could start within 4:', pc(best))
print('people against most-companions:', pc(same))
print('started / decks that could, the commonest:')
for title, k in offered.most_common(28): print('   %-40s %5.1f%% of %d  (cost %s)' % (title, 100 * starts[title] / k, k, min(v[1] for b, v in info.items() if v[4] == title and v[0] == 'companion')))
for e in examples[:4]: print(e)
if os.environ.get('START_OUT'):
    total = sum(v for k, v in same.items() if k.startswith('cost'))
    json.dump({'format': fmt, 'fellowships': n, 'cost': [max(same.get('cost%d' % c, 0), 1) / total for c in range(5)],
               'rate': {t: round(starts[t] / k, 4) for t, k in offered.items() if k >= 30}, 'default': round(sum(starts.values()) / sum(offered.values()), 4)},
              open(os.environ['START_OUT'], 'w'), indent=1, ensure_ascii=False)
