"""When people mulligan: the opening hands in GEMP's full replays, by who goes first and what the hand holds.

    python3 -I scripts/replay_mulligans.py <GEMP-LOTR-Replays_<month>.zip> "Fellowship Block" [--repo <repository>]

Each player's own replay shows the eight cards dealt to them (PCIP into HAND) and then "<player> mulligans" or
"<player> decides not to mulligan". The player going first opens as the Free Peoples player, the other as the Shadow
player. Prints the share of hands sent back, by seat and by how many of the eight are Free Peoples cards, and by
companions and minions in hand. The replays are untrusted: read as text, never executed.
"""
import collections, json, os, re, sys, zipfile
from pathlib import Path

def main():
    path, fmt = sys.argv[1], sys.argv[2]
    repo = sys.argv[sys.argv.index('--repo') + 1] if '--repo' in sys.argv else Path(__file__).resolve().parents[2]
    import site
    sys.path.append(site.getusersitepackages())
    sys.path.insert(0, str(Path(repo) / ".claude" / "skills" / "card-test-campaign" / "scripts"))
    import gempcards as g
    index = g.card_index()
    cache = {}
    def card(bp):
        bp = re.sub(r'[*T]+$', '', bp)
        if bp not in cache:
            c = index[bp].parsed() if bp in index else {}
            cache[bp] = (str(c.get('side', '')).lower(), str(c.get('type', '')).lower())
        return cache[bp]
    z = zipfile.ZipFile(path)
    replays = {n.rsplit('_', 1)[1][:-4]: n for n in z.namelist() if n.startswith('replays/')}
    by = collections.defaultdict(lambda: [0, 0])
    hands = 0
    for name in z.namelist():
        if not (name.startswith('summaries/' + fmt + '/') and name.endswith('.json')):
            continue
        s = json.loads(z.read(name))
        players = [s['Players']['1'], s['Players']['2']]
        winner = s.get('Winner')
        for rid, owner in ((s.get('WinnerReplayID'), winner), (s.get('LoserReplayID'), [p for p in players if p != winner][0] if winner in players else None)):
            if rid not in replays or owner is None:
                continue
            text = z.read(replays[rid]).decode('utf-8', 'replace')
            m = re.search(r'message="' + re.escape(owner) + r' (mulligans|decides not to mulligan)"', text)
            if not m:
                continue
            hand = re.findall(r'blueprintId="([^"]*)" cardId="\d+" participantId="' + re.escape(owner) + r'" type="PCIP" zone="HAND"', text[:m.start()])
            if len(hand) != 8:
                continue
            yes = m.group(1) == 'mulligans'
            seat = 'first (opens as Free Peoples)' if s.get('WentFirst') == owner else 'second (opens as Shadow)'
            kinds = [card(b) for b in hand]
            fp = sum(1 for side, _ in kinds if side.startswith('free'))
            comp = sum(1 for _, t in kinds if t == 'companion')
            minions = sum(1 for _, t in kinds if t == 'minion')
            hands += 1
            for key in (('all', ''), (seat, ''), (seat, 'Free Peoples cards %d' % fp), (seat, 'companions %d' % min(comp, 3)), (seat, 'minions %d' % min(minions, 4))):
                by[key][0] += 1
                by[key][1] += yes
    print(f'{fmt}: {hands} opening hands')
    for (seat, what), (n, y) in sorted(by.items()):
        if n >= 20:
            print(f'  {seat:<32} {what:<24} sent back {100 * y / n:5.1f}%  of {n}')

if __name__ == '__main__':
    main()
