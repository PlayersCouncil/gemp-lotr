# What a turn looked like when the fellowship died in it, against turns it lived through: python3 anatomy.py <replay glob>
import json,sys,glob,collections,statistics as st
T=collections.defaultdict(lambda: collections.defaultdict(list))
for f in glob.glob(sys.argv[1]):
    d=json.load(open(f)); steps=d['steps']; meta=d['meta']
    r=meta.get('reason') or ''; dead='dead' in r or 'corrupt' in r
    turns=collections.defaultdict(list)
    for s in steps:
        if s['turn']>=1: turns[s['turn']].append(s)
    last=max(turns) if turns else 0
    for t,ss in turns.items():
        fp=ss[0]['fp']; first=ss[0]; rb=first['players'][fp]['rb']
        died = dead and t==last
        kind=('died: '+('corrupted' if 'corrupt' in r else 'killed')) if died else 'lived'
        comps=[c for c in first['cards'] if c['o']==fp and c['z']=='FREE_CHARACTERS']
        rbc=[c for c in comps if c['id']==rb]
        tw=[s['tw'] for s in ss if s['phase']=='SHADOW']
        fplays=sum(1 for s in ss if s['phase']=='FELLOWSHIP' and s['p']==fp and s['kind']=='CARD_ACTION_CHOICE' and str(s.get('a')).startswith('Play'))
        splays=sum(1 for s in ss if s['phase']=='SHADOW' and s['p']!=fp and s['kind']=='CARD_ACTION_CHOICE' and str(s.get('a')).startswith('Play'))
        mins=max([sum(1 for c in s['cards'] if c['z']=='SHADOW_CHARACTERS') for s in ss]+[0])
        mstr=max([sum(c.get('str',0) for c in s['cards'] if c['z']=='SHADOW_CHARACTERS') for s in ss]+[0])
        moved=sum(1 for s in ss if s['q'].startswith('Do you want to make another move') and str(s.get('a'))=='Yes')
        site=first['players'][fp]['site']
        x=T[kind]
        x['site at start'].append(site); x['companions'].append(len(comps)); x['their strength'].append(sum(c.get('str',0) for c in comps))
        x['Ring-bearer vitality left'].append(rbc[0].get('vit',0) if rbc else 0); x['burdens at start'].append(first['players'][fp]['burdens'])
        x['Free Peoples cards played in Fellowship'].append(fplays)
        if tw: x['twilight when the Shadow phase opened'].append(tw[0])
        x['Shadow cards played'].append(splays); x['most minions on the table'].append(mins); x['their strength, at most'].append(mstr)
        x['moved twice'].append(moved); x['own hand at start'].append(len(first['players'][fp]['hand']))
        opp=[p for p in first['players'] if p!=fp][0]; x["Shadow player's hand at start"].append(len(first['players'][opp]['hand']))
kinds=sorted(T)
print(f"{'':44s}"+''.join(f"{k:>18s}" for k in kinds)); print(f"{'turns':44s}"+''.join(f"{len(T[k]['site at start']):18d}" for k in kinds))
for name in T[kinds[0]]:
    print(f"{name:44s}"+''.join(f"{st.mean(T[k][name]) if T[k][name] else float('nan'):18.2f}" for k in kinds))
