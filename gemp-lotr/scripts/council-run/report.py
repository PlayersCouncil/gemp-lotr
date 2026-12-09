#!/usr/bin/env python3
"""A job's result in a few lines: /tmp/q/report.py <name> ..."""
import json, sys, re, collections, os
for name in sys.argv[1:]:
    log = open(f'/tmp/q/{name}.log', errors='replace').read()
    m = re.search(r'(\d+) games in (\d+)s, (\d+) finished; ([\d.]+) CPU', log)
    w = re.search(r'A \((.*?)\) won (\d+), B \((.*?)\) won (\d+): A ([\d.]+)% \+- ([\d.]+)', log)
    f = re.search(r'player going first won (\d+) of (\d+); median length (\d+) turns', log)
    if not (m and w):
        print(name, 'not finished:', len(re.findall(r' vs ', log)), 'matchups in'); continue
    def short(s): return re.sub(r'council@[^?]*\?belief=file:[^&)]*&?', 'council ', s).strip() or 'council'
    print(f"{name}: A [{short(w.group(1))}] {w.group(5)}% +- {w.group(6)} vs B [{short(w.group(3))}]  ({m.group(3)} games, {m.group(4)} CPU-s)")
    if f: print(f"   first player won {100*int(f.group(1))/int(f.group(2)):.1f}%; median {f.group(3)} turns")
    for l in re.findall(r'council, run=.*', log): print('   ' + l[:160])
    gp = f'/tmp/q/{name}.jsonl.games'
    if os.path.exists(gp):
        S = collections.defaultdict(lambda: collections.Counter())
        for line in open(gp):
            g = json.loads(line)
            for side in 'AB':
                p = g['players'][side]; s = S[side]
                s['n'] += 1; s['won'] += g.get('winner') == side; s['site'] += p['site']; s['dead'] += p['deadCompanions']
                s['asked'] += p['moveAsked']; s['yes'] += p['moveYes']
                fa, fp = p['passes'].get('fellowship', [0, 0]); s['fa'] += fa; s['fpass'] += fp
                s['cards'] += sum(p['played'].values()); s['turns'] += g['turns']; s['unspent'] += p.get('unspentTwilight') or 0; s['left'] += p.get('minionsAtShadowEnd') or 0; s['minions'] += p.get('minions',0); s['sturns'] += p.get('shadowTurns',0)
                s['route ' + str(g.get('route')) + (' won' if g.get('winner') == side else ' lost')] += 1
                own = (g['turns'] + 1) // 2 if g.get('first') == side else g['turns'] // 2
                s['own'] += own; s['died'] += g.get('winner') != side and g.get('route') in ('kill', 'corrupt')
        for side in 'AB':
            s = S[side]; n = max(1, s['n'])
            h = s['died'] / max(1, s['own']); se = (h * (1 - h) / max(1, s['own'])) ** .5
            print(f"   {side}: fellowship died in {100*h:.1f}% +- {200*se:.1f} of its {s['own']} turns")
            routes = ', '.join(f"{k[6:]} {v}" for k, v in sorted(s.items()) if k.startswith('route '))
            print(f"   {side}: site reached {s['site']/n:.2f}, companions lost {s['dead']/n:.2f}, cards played {s['cards']/n:.1f} a game, "
                  f"Fellowship prompts acted on {100*(s['fa']-s['fpass'])/max(1,s['fa']):.0f}%, moved again {100*s['yes']/max(1,s['asked']):.0f}% of {s['asked']} asks; "
                  f"as Shadow: {s['minions']/max(1,s['sturns']):.2f} minions a Shadow turn, twilight left unspent {s['unspent']/n:.1f}, minions alive at its end {s['left']/n:.2f}; {routes}")
