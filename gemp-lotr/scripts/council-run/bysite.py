# Deaths per turn by the site the turn began at: python3 bysite.py <name>...  (reads /tmp/q/<name>.jsonl and .positions) or tsv:jsonl pairs
import json,sys,collections,numpy as np
N=collections.Counter(); D=collections.Counter()
for name in sys.argv[1:]:
    tsv,js=(name.split(':') if ':' in name else (f'/tmp/q/{name}.jsonl.positions',f'/tmp/q/{name}.jsonl'))
    out={}
    for l in open(js):
        o=json.loads(l)
        if o.get('winner'): out[o['game']]=o
    rows=collections.defaultdict(dict)
    for l in open(tsv):
        f=l.rstrip('\n').split('\t')
        if f[2]!='START' or f[0] not in out or f[3]!='1': continue
        rows[f[0]][int(f[4])]=(f[1],int(f[6]))
    for g,rs in rows.items():
        o=out[g]; last=max(rs)
        for t,(p,site) in rs.items():
            N[site]+=1
            if t==last and o.get('route') in('kill','corrupt') and o['winner']!=p: D[site]+=1
print('site the turn began at: turns, share the fellowship died in')
for s in range(1,9): print(f"  {s}: {N[s]:6d}  {100*D[s]/max(1,N[s]):5.1f}%")
print(f"  all: {sum(N.values())}  {100*sum(D.values())/sum(N.values()):.1f}%")
