# Fellowship lost per turn by the site the turn began at, for bot A and bot B apart: python3 bysite2.py <name>...
import json,sys,collections
for name in sys.argv[1:]:
    N={'A':collections.Counter(),'B':collections.Counter()}; D={'A':collections.Counter(),'B':collections.Counter()}
    out={}
    for l in open(f'/tmp/q/{name}.jsonl'):
        o=json.loads(l)
        if o.get('winner'): out[o['game']]=o
    rows=collections.defaultdict(dict)
    for l in open(f'/tmp/q/{name}.jsonl.positions'):
        f=l.rstrip('\n').split('\t')
        if f[2]!='START' or f[0] not in out or f[3]!='1': continue
        rows[f[0]][int(f[4])]=(f[1],int(f[6]))
    for g,rs in rows.items():
        o=out[g]; last=max(rs); even=int(g.rsplit('-',1)[1])%2==0
        for t,(p,site) in rs.items():
            bot='A' if (p=='~1')==even else 'B'
            N[bot][site]+=1
            if t==last and o.get('route') in('kill','corrupt') and o['winner']!=p: D[bot][site]+=1
    print(name)
    for b in 'AB':
        print('  ',b,' '.join(f"{s}:{100*D[b][s]/max(1,N[b][s]):.1f}%({N[b][s]})" for s in range(1,9)), f"all {100*sum(D[b].values())/max(1,sum(N[b].values())):.1f}%")
