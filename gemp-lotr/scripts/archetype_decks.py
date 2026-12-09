#!/usr/bin/env python3
"""Sorts decks people played by how their Shadow side means to win, and picks clear examples of each way for bot tests.

The four ways (archetypes) a Shadow side kills a fellowship:
  corruption  adds burdens until the Ring-bearer is corrupted
  archery     wounds the fellowship with archery fire
  swarm       many cheap minions, to tie the fellowship up and overwhelm the Ring-bearer
  beatdown    few, big minions that win skirmishes and wound slowly
Anything that fits none of them cleanly, or more than one, is "other".

Every measurement is read off the card definitions (gemp-lotr-cards/.../cards/**/*.hjson, with alternate ids
resolved through blueprintMapping.txt), counting copies in the draw deck:
  shadow       Shadow cards
  minions      Shadow minions; mcost / mstr = their median twilight cost / strength
  small        minions of cost 3 or less and strength 8 or less; small% = small / minions
  archery      minions with the Archer keyword, plus Shadow cards that add to the Shadow archery total
               (modifyArcheryTotal on side shadow by a non-negative amount) or give a minion Archer
  burden       Shadow cards whose effects add burdens (addBurdens), corrupt the Ring-bearer outright
               (corruptRingBearer) or lower resistance other than only unbound companions' (modifyResistance);
               burden% = burden / shadow
  top          the Shadow culture with the most cards, and its share of the Shadow cards

Rules (a deck must clear exactly one; "other" otherwise; decks under 20 Shadow cards are not judged):
  corruption  burden >= 8 and burden% >= 0.25, archery < 4
  archery     archery >= 8, burden < 5
  swarm       minions >= 18 and small% >= 0.55, burden < 5, archery < 4
  beatdown    minions >= 10, mstr >= 9 and small% <= 0.25, burden < 5, archery < 4

Picked decks (archetypes.csv, suite-arch-*.txt) are labelled decks that are in suite-train.txt or suite-test.txt
(so legal today), were played at least --min-games times, are not from a limited (sealed/draft) format, and are
clear examples: corruption burden >= 10 and burden% >= 0.30; archery >= 10; swarm small% >= 0.60; beatdown
mstr >= 9.5 or small% <= 0.10. suite-test decks come first, then the most played; at most --per-format of one
format, and a deck whose Shadow side is 85% the same as one already picked is skipped. Each picked deck meets
--opponents decks of its format drawn (seeded) from suite-test decks that are in no archetype list.

People's record with each deck comes from <decks>/games.csv. "won by corrupt" / "won by kill" are the deck's Shadow
wins; corrupt% = won by corrupt / (won by corrupt + won by kill) is the check on the corruption label.

  python3 scripts/archetype_decks.py                      # classify decks/gemp, write archetypes.csv and suites
  python3 scripts/archetype_decks.py --dump features.csv  # also every deck's measurements and label
  python3 scripts/archetype_decks.py --summary            # label counts by format and route mix, nothing written
"""
import argparse
import collections
import csv
import glob
import os
import random
import re
import sys

import hjson

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CARDS = os.path.join(ROOT, 'gemp-lotr-cards', 'src', 'main', 'resources', 'cards')
MAPPING = os.path.join(ROOT, 'gemp-lotr-cards', 'src', 'main', 'resources', 'blueprintMapping.txt')

# Thresholds, chosen from the data (see the module docstring and --summary's tables)
CORRUPTION_BURDEN = 8           # at least this many burden cards ...
CORRUPTION_SHARE = 0.25         # ... making at least this share of the Shadow cards
ARCHERY_MIN = 8                 # archery sources for an archery deck
SMALL_COST = 3                  # a "small" minion costs this or less ...
SMALL_STRENGTH = 8              # ... and has this strength or less (Moria goblins, not Sauron Orcs at 3/9)
SWARM_MINIONS = 18              # a swarm deck has at least this many minions ...
SWARM_SMALL = 0.55              # ... at least this share of them small
BEATDOWN_MINIONS = 10           # a beatdown deck has at least this many minions ...
BEATDOWN_MSTR = 9               # ... of median strength at least this ...
BEATDOWN_SMALL = 0.25           # ... and at most this share of them small
# A deck that clears one archetype must stay under these for the others, or it is "other"
MINOR_BURDEN = 5
MINOR_ARCHERY = 4
MIN_SHADOW = 20                 # decks with fewer Shadow cards are not judged
# A picked deck must also be a clear example, past its archetype's line by these margins
CLEAR = {
    'corruption': lambda m: m['burden'] >= 10 and m['burden%'] >= 0.30,
    'archery': lambda m: m['archery'] >= 10,
    'swarm': lambda m: m['small%'] >= 0.60,
    'beatdown': lambda m: m['mstr'] >= 9.5 or m['small%'] <= 0.10,
}
SAME_DECK = 0.85                # Shadow sides this alike (shared copies / all copies) count as one deck

ARCHETYPES = ['corruption', 'beatdown', 'swarm', 'archery']


def norm(s):
    return str(s or '').strip().lower()


def load_cards(path=CARDS):
    cards = {}
    for f in glob.glob(os.path.join(path, '**', '*.hjson'), recursive=True):
        with open(f, encoding='utf-8') as fh:
            data = hjson.load(fh)
        for k, v in data.items():
            if isinstance(v, dict):
                cards[k] = v
    return cards


def load_mapping(path=MAPPING):
    """Alternate ids (promos, reprints) to the card each is a copy of."""
    mapping = {}
    with open(path, encoding='utf-8') as fh:
        for line in fh:
            if line.strip() and not line.startswith('#'):
                parts = line.strip().split(',')
                mapping[parts[0]] = parts[1]
    return mapping


def resolve(cid, mapping):
    seen = set()
    while cid in mapping and cid not in seen:
        seen.add(cid)
        cid = mapping[cid]
    return cid


def walk(x):
    if isinstance(x, dict):
        yield x
        for v in x.values():
            yield from walk(v)
    elif isinstance(x, list):
        for v in x:
            yield from walk(v)


def negative(amount):
    """True if an amount is plainly negative (a number below 0, or a multiplier/value below 0 inside it)."""
    if isinstance(amount, (int, float)):
        return amount < 0
    if isinstance(amount, dict):
        for d in walk(amount):
            for k in ('multiplier', 'true', 'false', 'amount'):
                v = d.get(k)
                if isinstance(v, (int, float)) and v < 0:
                    return True
    return False


def keywords(card):
    k = card.get('keywords', card.get('keyword'))
    if k is None:
        return []
    if isinstance(k, str):
        k = [k]
    return [norm(x) for x in k]


def card_facts(card):
    """What a Shadow card contributes: (is_minion, cost, strength, archer_minion, archery_adder, burden)."""
    effects = card.get('effects')
    typ = norm(card.get('type'))
    is_minion = typ == 'minion'
    archer = is_minion and any(k == 'archer' or k.startswith('archer') for k in keywords(card))
    adder = False
    burden = False
    for d in walk(effects):
        t = norm(d.get('type'))
        if t == 'modifyarcherytotal' and norm(d.get('side')) == 'shadow' and not negative(d.get('amount')):
            adder = True
        elif t == 'addkeyword' and norm(d.get('keyword')).startswith('archer'):
            adder = True
        elif t in ('addburdens', 'corruptringbearer'):
            burden = True
        elif t == 'modifyresistance':
            target = norm(d.get('filter')) + norm(d.get('select'))
            if 'unbound' not in target and negative(d.get('amount')):
                burden = True
    if archer:
        adder = False  # counted once, as an archer
    return {
        'minion': is_minion,
        'cost': card.get('twilight') if isinstance(card.get('twilight'), (int, float)) else None,
        'strength': card.get('strength') if isinstance(card.get('strength'), (int, float)) else None,
        'archer': archer,
        'adder': adder,
        'burden': burden,
        'culture': norm(card.get('culture')),
    }


def read_deck(path, mapping=None):
    with open(path, encoding='utf-8') as fh:
        text = ''.join(l.strip() for l in fh if not l.lstrip().startswith('#'))
    parts = text.split('|')
    ids = [c for c in parts[3].split(',') if c] if len(parts) > 3 else []
    out = [m.group(1) for m in (re.match(r'(\d+_\d+)', c) for c in ids) if m]
    return [resolve(c, mapping) for c in out] if mapping else out


def median(xs):
    xs = sorted(xs)
    n = len(xs)
    return 0.0 if n == 0 else float(xs[n // 2]) if n % 2 else (xs[n // 2 - 1] + xs[n // 2]) / 2


def measure(ids, facts):
    shadow = minions = archers = adders = burden = small = 0
    costs, strengths = [], []
    cultures = collections.Counter()
    unknown = 0
    for cid in ids:
        f = facts.get(cid)
        if f is None:
            unknown += 1
            continue
        if f is False:  # not a Shadow card
            continue
        shadow += 1
        cultures[f['culture']] += 1
        if f['minion']:
            minions += 1
            if f['cost'] is not None:
                costs.append(f['cost'])
            if f['strength'] is not None:
                strengths.append(f['strength'])
            if f['cost'] is not None and f['cost'] <= SMALL_COST and (f['strength'] or 0) <= SMALL_STRENGTH:
                small += 1
        archers += f['archer']
        adders += f['adder']
        burden += f['burden']
    top, topn = cultures.most_common(1)[0] if cultures else ('', 0)
    return {
        'cards': len(ids), 'unknown': unknown, 'shadow': shadow, 'minions': minions,
        'mcost': median(costs), 'mstr': median(strengths),
        'small': small, 'small%': round(small / minions, 2) if minions else 0.0,
        'archers': archers, 'archery_adders': adders, 'archery': archers + adders,
        'burden': burden, 'burden%': round(burden / shadow, 2) if shadow else 0.0,
        'top': top, 'top%': round(topn / shadow, 2) if shadow else 0.0,
        'cultures': ' '.join(f'{c}:{n}' for c, n in cultures.most_common()),
        '_shadow_ids': collections.Counter(c for c in ids if facts.get(c)),
    }


def fits(m):
    """The archetypes a deck's measurements clear."""
    out = []
    if m['shadow'] < MIN_SHADOW:
        return out
    if m['burden'] >= CORRUPTION_BURDEN and m['burden%'] >= CORRUPTION_SHARE and m['archery'] < MINOR_ARCHERY:
        out.append('corruption')
    if m['archery'] >= ARCHERY_MIN and m['burden'] < MINOR_BURDEN:
        out.append('archery')
    if (m['minions'] >= SWARM_MINIONS and m['small%'] >= SWARM_SMALL
            and m['burden'] < MINOR_BURDEN and m['archery'] < MINOR_ARCHERY):
        out.append('swarm')
    if (m['minions'] >= BEATDOWN_MINIONS and m['mstr'] >= BEATDOWN_MSTR and m['small%'] <= BEATDOWN_SMALL
            and m['burden'] < MINOR_BURDEN and m['archery'] < MINOR_ARCHERY):
        out.append('beatdown')
    return out


def label(m):
    f = fits(m)
    return f[0] if len(f) == 1 else 'other'


ROUTES = ['won by site9', 'won by kill', 'won by corrupt', 'won by conceded', 'won by other',
          'lost by site9', 'lost by kill', 'lost by corrupt', 'lost by conceded', 'lost by other']


def load_games(folder):
    games = {}
    path = os.path.join(folder, 'games.csv')
    if os.path.exists(path):
        with open(path, newline='') as fh:
            for r in csv.DictReader(fh):
                games[(r['format'], r['deck'])] = {k: int(v) for k, v in r.items() if k not in ('format', 'deck')}
    return games


def load_suite_decks(path):
    decks = set()
    if os.path.exists(path):
        with open(path) as fh:
            for line in fh:
                if line.strip() and not line.strip().startswith('#'):
                    parts = [p.strip() for p in line.split('|')]
                    decks.update(parts[1:3])
    return decks


def deck_path(folder, fmt, deck):
    return os.path.join(folder, fmt, deck + '.txt')


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('folder', nargs='?', default='decks/gemp')
    ap.add_argument('--min-games', type=int, default=5, help='fewest games people played a picked deck (5)')
    ap.add_argument('--most', type=int, default=20, help='most decks picked per archetype (20)')
    ap.add_argument('--per-format', type=int, default=4, help='most decks of one format per archetype (4)')
    ap.add_argument('--opponents', type=int, default=3)
    ap.add_argument('--seed', type=int, default=1)
    ap.add_argument('--dump', help='write every deck\'s measurements and label to this CSV')
    ap.add_argument('--summary', action='store_true', help='print counts only; write no files')
    args = ap.parse_args()
    folder = args.folder
    os.chdir(ROOT)

    cards = load_cards()
    mapping = load_mapping()
    facts = {cid: (card_facts(c) if norm(c.get('side')) == 'shadow' else False) for cid, c in cards.items()}
    games = load_games(folder)
    test = load_suite_decks(os.path.join(folder, 'suite-test.txt'))
    train = load_suite_decks(os.path.join(folder, 'suite-train.txt'))

    rows = []
    for path in sorted(glob.glob(os.path.join(folder, '*', '*.txt'))):
        fmt = os.path.basename(os.path.dirname(path))
        deck = os.path.basename(path)[:-4]
        m = measure(read_deck(path, mapping), facts)
        g = games.get((fmt, deck), {})
        rel = os.path.join(folder, fmt, deck + '.txt')
        rows.append({'format': fmt, 'deck': deck, 'path': rel,
                     'suite': 'test' if rel in test else 'train' if rel in train else '',
                     'label': label(m), 'fits': '+'.join(fits(m)), **m,
                     'games': g.get('games', 0), 'won': g.get('won', 0), 'lost': g.get('lost', 0),
                     **{r: g.get(r, 0) for r in ROUTES}})

    unknown = sum(r['unknown'] for r in rows)
    print(f'{len(rows)} decks read from {folder}; {unknown} card ids not found in the card definitions',
          file=sys.stderr)

    if args.dump:
        with open(args.dump, 'w', newline='') as fh:
            w = csv.DictWriter(fh, fieldnames=[k for k in rows[0] if not k.startswith('_')], extrasaction='ignore')
            w.writeheader()
            w.writerows(rows)

    summary(rows)
    if args.summary:
        return

    picked = pick(rows, args)
    write_csv(os.path.join(folder, 'archetypes.csv'), picked)
    write_suites(folder, rows, picked, args)


def route_mix(rs):
    k = sum(r['won by kill'] for r in rs)
    c = sum(r['won by corrupt'] for r in rs)
    s = sum(r['won by site9'] for r in rs)
    return k, c, s


def summary(rows):
    print('\nlabels over all decks (all formats, any number of games):')
    by = collections.Counter(r['label'] for r in rows)
    multi = sum(1 for r in rows if '+' in r['fits'])
    print('  ' + ', '.join(f'{a}: {by[a]}' for a in ARCHETYPES + ['other']) + f'  (of the others, {multi} fit two)')
    print('\npeople\'s Shadow wins (won by kill / won by corrupt; won by site9 beside them), by label:')
    for a in ARCHETYPES + ['other']:
        rs = [r for r in rows if r['label'] == a]
        k, c, s = route_mix(rs)
        print(f'  {a:<11} decks {len(rs):5d}  games {sum(r["games"] for r in rs):6d}  kill {k:5d}  corrupt {c:5d}'
              f'  corrupt% {c / (k + c) if k + c else 0:5.1%}   site9 {s:5d}')
    print('\nlabelled decks by format (all / in a suite / in suite-test):')
    fmts = sorted({r['format'] for r in rows})
    print(f'  {"format":<18}' + ''.join(f'{a:>17}' for a in ARCHETYPES))
    for f in fmts:
        cells = []
        for a in ARCHETYPES:
            rs = [r for r in rows if r['format'] == f and r['label'] == a]
            cells.append(f'{len(rs)}/{sum(1 for r in rs if r["suite"])}/{sum(1 for r in rs if r["suite"] == "test")}')
        if any(c != '0/0/0' for c in cells):
            print(f'  {f:<18}' + ''.join(f'{c:>17}' for c in cells))


def clarity(r):
    """How far past its archetype's line a deck is: larger is a clearer example."""
    a = r['label']
    if a == 'corruption':
        return r['burden%'] / CORRUPTION_SHARE + r['burden'] / CORRUPTION_BURDEN
    if a == 'archery':
        return r['archery'] / ARCHERY_MIN
    if a == 'swarm':
        return r['small'] / (SWARM_MINIONS * SWARM_SMALL)
    if a == 'beatdown':
        return r['mstr'] / BEATDOWN_MSTR + (1 - r['small%'])
    return 0


def alike(x, y):
    shared = sum((x & y).values())
    return shared / max(1, sum((x | y).values()))


def opponent_pool(rows, picked):
    used = {r['path'] for r in picked}
    pool = collections.defaultdict(list)
    for r in rows:
        if r['suite'] == 'test' and r['path'] not in used:
            pool[r['format']].append(r['path'])
    for f in pool:
        pool[f].sort()
    return pool


def pick(rows, args):
    """Picks, leaving out formats that would have too few unpicked suite-test decks to play against."""
    skip = set()
    while True:
        picked = pick_once(rows, args, skip)
        pool = opponent_pool(rows, picked)
        short = {r['format'] for r in picked if len(pool.get(r['format'], [])) < args.opponents}
        if not short:
            if skip:
                print(f'left out for want of {args.opponents} suite-test opponents: {", ".join(sorted(skip))}',
                      file=sys.stderr)
            return picked
        skip |= short


def pick_once(rows, args, skip):
    picked = []
    for a in ARCHETYPES:
        cands = [r for r in rows if r['label'] == a and r['suite'] and r['games'] >= args.min_games
                 and not r['format'].startswith('limited_') and r['format'] not in skip and CLEAR[a](r)]
        # suite-test first, then most played, then clearest
        cands.sort(key=lambda r: (r['suite'] != 'test', -r['games'], -clarity(r), r['deck']))
        per = collections.Counter()
        chosen = []
        for r in cands:
            if len(chosen) >= args.most:
                break
            if per[r['format']] >= args.per_format:
                continue
            if any(alike(r['_shadow_ids'], c['_shadow_ids']) >= SAME_DECK for c in chosen):
                continue
            per[r['format']] += 1
            chosen.append(r)
        for r in chosen:
            picked.append(dict(r, archetype=a))
    return picked


CSV_COLS = (['archetype', 'format', 'deck', 'suite', 'games', 'won', 'lost'] + ROUTES +
            ['shadow', 'minions', 'mcost', 'mstr', 'small', 'small%', 'archers', 'archery_adders', 'archery',
             'burden', 'burden%', 'top', 'top%', 'cultures', 'path'])


def write_csv(path, picked):
    with open(path, 'w', newline='') as fh:
        w = csv.DictWriter(fh, fieldnames=CSV_COLS, extrasaction='ignore')
        w.writeheader()
        w.writerows(picked)
    print(f'\nwrote {path}: {len(picked)} decks')
    for a in ARCHETYPES:
        rs = [r for r in picked if r['archetype'] == a]
        k, c, s = route_mix(rs)
        fm = collections.Counter(r['format'] for r in rs)
        print(f'  {a:<11} {len(rs):2d} decks ({sum(r["suite"] == "test" for r in rs)} test, '
              f'{sum(r["suite"] == "train" for r in rs)} train), {sum(r["games"] for r in rs)} games by people; '
              f'Shadow wins kill {k} corrupt {c} (corrupt% {c / (k + c) if k + c else 0:.0%}), site9 {s}; '
              + ', '.join(f'{f} {n}' for f, n in sorted(fm.items())))


def write_suites(folder, rows, picked, args):
    pool = opponent_pool(rows, picked)
    for a in ARCHETYPES:
        rng = random.Random(f'{args.seed}:{a}')
        lines = []
        for r in (r for r in picked if r['archetype'] == a):
            opp = pool.get(r['format'], [])
            if len(opp) < args.opponents:
                print(f'  {a}: {r["path"]} has only {len(opp)} opponents in {r["format"]}', file=sys.stderr)
            for o in rng.sample(opp, min(args.opponents, len(opp))):
                lines.append(f'{r["format"]} | {r["path"]} | {o}')
        for line in lines:
            for p in line.split(' | ')[1:]:
                if not os.path.isfile(p):
                    sys.exit(f'missing deck file {p}')
        path = os.path.join(folder, f'suite-arch-{a}.txt')
        with open(path, 'w') as fh:
            fh.write('\n'.join(lines) + '\n')
        print(f'wrote {path}: {len(lines)} matchups')


if __name__ == '__main__':
    main()
