import json,collections,sys,statistics as st
cards=json.load(open('/tmp/bids/cards.json'))
def typ(bp):
    c=cards.get(bp.rstrip('*').rstrip('T')) or {}; return (c.get('type') or '').lower()
C=collections.defaultdict(collections.Counter)
for line in open(sys.argv[1]):
    try: s=json.loads(line)
    except: continue
    if s['ph']!='FELLOWSHIP' or s['type']!='CARD_ACTION_CHOICE' or not s['mine']: continue
    g=s.get('g') or ''; odd=g.rsplit('-',1)[-1]=='1'
    side='A' if (s['p']=='~1')!=odd else 'B'
    ans=s['answers']
    perm=[i for i,x in enumerate(ans) if x['k']=='act' and (x.get('txt') or '').startswith('Play') and x.get('bp') and typ(x['bp'][0]) in ('companion','ally','possession','artifact','condition','follower')]
    comp=[i for i in perm if typ(ans[i]['bp'][0])=='companion']
    ps=[i for i,x in enumerate(ans) if x['k']=='pass']
    for name,which in (('companion',comp),('any permanent',perm)):
        if not which: continue
        c=C[(side,name)]; c['offered']+=1; c['shipped bot wanted one']+= s['own'] in which; c['played']+= s['taken'] in which; c['passed']+= s['taken'] in ps
for k in sorted(C):
    c=C[k]; n=c['offered']; print(k, n, {x:f"{100*v/n:.0f}%" for x,v in c.items() if x!='offered'})
