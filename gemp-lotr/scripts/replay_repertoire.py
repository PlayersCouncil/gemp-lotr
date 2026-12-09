"""What people do, counted the way shape.ActionTally counts a bot: in each phase, cards played and cards used, by kind of card.

    python3 -I scripts/replay_repertoire.py <GEMP-LOTR-Replays_<month>.zip> "Fellowship Block" [--games N] [--jobs 4] > people-repertoire.tsv

Reads the public messages of one player's replay of each game (nothing is played back): "X plays [card] from hand",
"[card] is used", "[card] optional triggered effect is used", under the phase last announced. A card's kind comes from
the repository's card definitions. Prints, per game (both players together): phase, verb, kind, times; then the cards
most used. Required triggers are left out, as a bot is never asked about them. The replays are untrusted: read as text.
"""
import collections, json, multiprocessing, os, re, sys, zipfile
from pathlib import Path

MESSAGE = re.compile(r'<ge (?:phase="([^"]*)" type="GPC"|message="([^"]*)" type="M")/>')
HINT = re.compile(r"&lt;div class='cardHint' value='([^']*)'&gt;([^&]*)&lt;/div&gt;")

def work(args):
    path, names, repo = args
    import site
    sys.path.append(site.getusersitepackages())   # hjson, under -I
    sys.path.insert(0, str(Path(repo) / ".claude" / "skills" / "card-test-campaign" / "scripts"))
    import gempcards as g
    index = g.card_index()
    kinds = {}
    def kind(bp):
        bp = re.sub(r'[*T]+$', '', bp)
        if bp not in kinds:
            kinds[bp] = str((index[bp].parsed() if bp in index else {}).get('type', '?')).upper().replace(' ', '_')
        return kinds[bp]
    z = zipfile.ZipFile(path)
    replays = {n.rsplit('_', 1)[1][:-4]: n for n in z.namelist() if n.startswith('replays/')}
    count, cards, games = collections.Counter(), collections.Counter(), 0
    for name in names:
        s = json.loads(z.read(name))
        p = replays.get(s.get('WinnerReplayID')) or replays.get(s.get('LoserReplayID'))
        if not p:
            continue
        games += 1
        phase = None
        for ph, m in MESSAGE.findall(z.read(p).decode('utf-8', 'replace')):
            if ph:
                phase = ph.upper().replace(' ', '_')
                continue
            if phase is None or phase.startswith('PLAY_STARTING') or phase == 'PUT_RING-BEARER':
                continue
            hints = HINT.findall(m)
            if not hints:
                continue
            rest = HINT.sub('[card]', m)
            if ' plays [card]' in rest:
                src = 'play' if ('from hand' in rest or rest.endswith('plays [card]')) else 'play-from-' + rest.split(' from ')[1].split(' ')[0]
            elif rest.startswith('[card] is used') or rest.startswith('[card] optional triggered effect is used'):
                src = 'use'
            else:
                continue
            k = kind(hints[0][0])
            count[phase, src, k] += 1
            if src != 'play':
                cards[phase, src, k, hints[0][1].lstrip('·') + ' (' + hints[0][0] + ')'] += 1
    return games, count, cards

if __name__ == '__main__':
    path, fmt = sys.argv[1], sys.argv[2]
    limit = int(sys.argv[sys.argv.index('--games') + 1]) if '--games' in sys.argv else None
    jobs = int(sys.argv[sys.argv.index('--jobs') + 1]) if '--jobs' in sys.argv else 4
    repo = Path(__file__).resolve().parents[2] if '--repo' not in sys.argv else sys.argv[sys.argv.index('--repo') + 1]
    names = [n for n in zipfile.ZipFile(path).namelist() if n.startswith('summaries/' + fmt + '/') and n.endswith('.json')][:limit]
    games, count, cards = 0, collections.Counter(), collections.Counter()
    with multiprocessing.Pool(jobs) as pool:
        for g, c, d in pool.imap_unordered(work, [(path, names[k::jobs], str(repo)) for k in range(jobs)]):
            games += g; count += c; cards += d
    print(f'# {fmt}: {games} games; times a game, both players together')
    for (phase, verb, k), v in sorted(count.items()):
        print(f'{phase}\t{verb}\t{k}\t{v / games:.3f}')
    print('# the cards most used or played from elsewhere than the hand')
    for (phase, verb, k, title), v in cards.most_common(70):
        print(f'#\t{phase}\t{verb}\t{k}\t{title}\t{v / games:.3f}')
