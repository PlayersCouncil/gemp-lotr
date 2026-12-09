# What the race judge makes of one change to a board: python3 probe.py <race judge> <positions.tsv>
import json,sys,numpy as np
sys.path.insert(0,'/home/claude/gemp-lotr/gemp-lotr/scripts')
import council_race as cr
d=json.load(open(sys.argv[1]))['race']
def value(r):
    mine=r[0]==1
    f=d['fellowshipNow' if mine else 'fellowshipNext']; o=d['opponentNext' if mine else 'opponentNow']
    return cr.race(int(r[3]),int(r[4]),mine,f['bias']+cr.fellowship(r)@np.array(f['weights']),o['bias']+cr.opponent(r)@np.array(o['weights']),d['siteSlope'],d['opponentSiteSlope'],d['drift'])
N=cr.CONTEXT+cr.FP+cr.SH+"rbWounds wounds oppRbWounds oppWounds".split()
ix={n:i for i,n in enumerate(N)}
def ch(r,**kw):
    r=r.copy()
    for k,v in kw.items(): r[ix[k]]+=v
    return r
changes=[("a wound on my Ring-bearer",dict(rbVitality=-1,vitality=-1,rbWounds=1)),
 ("a wound on another companion",dict(vitality=-1,wounds=1)),
 ("a burden",dict(burdens=1,rbResistance=-1)),
 ("a companion lost (strength 6, vitality 3)",dict(companions=-1,strength=-6,vitality=-3,dead=1)),
 ("a possession lost",dict(attached=-1)),
 ("one site further on (same board)",dict(mySite=1,site=1)),
 ("the opponent one site further on",dict(oppSite=1)),
 ("a wound on their Ring-bearer",dict(oppRbVitality=-1,oppVitality=-1,oppRbWounds=1)),
 ("a burden on them",dict(oppBurdens=1,oppRbResistance=-1)),
 ("a minion more in my hand",dict(minionsInHand=1,shadowHand=1,minionStrengthInHand=8)),
 ("a Shadow condition more of mine in play",dict(shadowSupport=1)),
 ("a card more in the opponent's hand",dict(oppHand=1))]
rows=[]
for l in open(sys.argv[2]):
    f=l.rstrip('\n').split('\t')
    if f[2]=='START' and len(f)>=50: rows.append(np.array(f[3:50],dtype=float))
rows=rows[::max(1,len(rows)//4000)]
base=np.array([value(r) for r in rows])
print(f"{len(rows)} boards as a turn opens; the judge's chance of winning, on average {100*base.mean():.1f}%")
for name,kw in changes:
    for turn,label in ((1,'my turn opening'),(0,"the opponent's")):
        sel=[i for i,r in enumerate(rows) if r[0]==turn and (r[ix['rbVitality']]>1 or 'rbVitality' not in kw) and (r[ix['companions']]>1 or 'companions' not in kw)]
        dv=np.array([value(ch(rows[i],**kw))-base[i] for i in sel])
        print(f"   {name:42s} {label:16s} {100*dv.mean():+6.2f} points" if turn else f"   {name:42s} {label:16s} {100*dv.mean():+6.2f} points", end='\n')
