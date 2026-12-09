import json,sys,collections,statistics as st
names="myTurn turn twilight mySite oppSite myDeck oppDeck oppHand site rbVitality rbResistance companions strength vitality exhausted allies attached dead threats burdens fpHand companionsInHand oppMinionsInPlay oppMinionStrengthInPlay oppShadowSupport".split()
ix={n:i for i,n in enumerate(names)}
rows=[]
for path in sys.argv[1:]:
    for l in open(path):
        try: d=json.loads(l)
        except: continue
        if 'another move' not in d['q']: continue
        a={x['txt']:x for x in d['answers']}
        if 'v' not in a.get('Yes',{}) or 'v' not in a.get('No',{}): continue
        r=d['read']
        rows.append(dict(cost=a['No']['v']-a['Yes']['v'], fpcost=a['No'].get('fp',0)-a['Yes'].get('fp',0), tw=r[ix['twilight']], mins=r[ix['oppMinionsInPlay']], mstr=r[ix['oppMinionStrengthInPlay']], comp=r[ix['companions']], site=r[ix['mySite']], exh=r[ix['exhausted']], vit=r[ix['vitality']], strength=r[ix['strength']], taken=d['answers'][d['taken']]['txt']))
print(len(rows),'checks; moved', sum(r['taken']=='Yes' for r in rows))
def tab(name,key,bins):
    print(name)
    for lo,hi,label in bins:
        g=[r for r in rows if lo<=key(r)<=hi]
        if len(g)<8: continue
        c=sorted(r['cost'] for r in g)
        print(f"   {label:14s} n={len(g):4d}  cost of moving: median {100*st.median(c):+5.1f}  mean {100*st.mean(c):+5.1f}  under 5 points: {100*sum(x<=0.05 for x in c)/len(c):3.0f}%  under 10: {100*sum(x<=0.10 for x in c)/len(c):3.0f}%")
tab('by site the fellowship is at (it started one earlier)',lambda r:r['site'],[(s,s,'at site %d'%s) for s in range(2,9)])
tab('by twilight in the pool',lambda r:r['tw'],[(0,0,'0'),(1,2,'1-2'),(3,5,'3-5'),(6,9,'6-9'),(10,99,'10+')])
tab('by minions still in play',lambda r:r['mins'],[(0,0,'none'),(1,1,'1'),(2,2,'2'),(3,99,'3+')])
tab('by companions',lambda r:r['comp'],[(1,2,'1-2'),(3,3,'3'),(4,4,'4'),(5,5,'5'),(6,99,'6+')])
tab('none in play and pool 0-2, by companions',lambda r:r['comp'] if r['mins']==0 and r['tw']<=2 else -1,[(1,3,'<=3'),(4,4,'4'),(5,99,'5+')])
