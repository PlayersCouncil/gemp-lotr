# A site played as a turn's first move against the same played as its second: python3 second.py <replay glob>
import json,sys,glob,collections,statistics as st
T=collections.defaultdict(lambda: collections.defaultdict(list))
for f in glob.glob(sys.argv[1]):
    d=json.load(open(f)); steps=d['steps']; m=d['meta']; r=m.get('reason') or ''
    dead='dead' in r or 'corrupt' in r
    last_turn=max((s['turn'] for s in steps),default=0)
    # split each turn into moves: a new move starts at each SHADOW phase after a FELLOWSHIP or REGROUP phase
    turns=collections.defaultdict(list)
    for s in steps:
        if s['turn']>=1: turns[s['turn']].append(s)
    for t,ss in turns.items():
        fp=ss[0]['fp']; moves=[]; cur=None; prev=None
        for s in ss:
            if s['phase']=='SHADOW' and prev in ('FELLOWSHIP','REGROUP',None):
                cur=[]; moves.append(cur)
            if cur is not None: cur.append(s)
            prev=s['phase']
        for i,mv in enumerate(moves):
            if not mv: continue
            first=mv[0]; rb=first['players'][fp]['rb']
            comps=[c for c in first['cards'] if c['o']==fp and c['z']=='FREE_CHARACTERS']
            rbc=[c for c in comps if c['id']==rb]
            kind='first move' if i==0 else 'second move'
            x=T[kind]
            lastmove=(t==last_turn and i==len(moves)-1)
            x['fellowship lost here (%)'].append(100.0 if (dead and lastmove and m.get('winner') is not None) else 0.0)
            x['site moved to'].append(first['players'][fp]['site'])
            x['twilight as the Shadow phase opens'].append(first['tw'])
            x['minions already on the table'].append(sum(1 for c in first['cards'] if c['z']=='SHADOW_CHARACTERS'))
            x['most minions on the table'].append(max(sum(1 for c in s['cards'] if c['z']=='SHADOW_CHARACTERS') for s in mv))
            x['their strength at most'].append(max(sum(c.get('str',0) for c in s['cards'] if c['z']=='SHADOW_CHARACTERS') for s in mv))
            x['companions'].append(len(comps)); x['their strength'].append(sum(c.get('str',0) for c in comps))
            x['their vitality left'].append(sum(c.get('vit',0) for c in comps))
            x['companions at 1 vitality'].append(sum(1 for c in comps if c.get('vit',9)<=1))
            x['Ring-bearer vitality left'].append(rbc[0].get('vit',0) if rbc else 0)
            x['Free Peoples hand'].append(len(first['players'][fp]['hand']))
            opp=[p for p in first['players'] if p!=fp][0]; x['Shadow hand'].append(len(first['players'][opp]['hand']))
kinds=sorted(T)
print(f"{'':40s}"+''.join(f"{k:>14s}" for k in kinds)); print(f"{'moves':40s}"+''.join(f"{len(T[k]['site moved to']):14d}" for k in kinds))
for name in T[kinds[0]]:
    print(f"{name:40s}"+''.join(f"{st.mean(T[k][name]):14.2f}" for k in kinds))
