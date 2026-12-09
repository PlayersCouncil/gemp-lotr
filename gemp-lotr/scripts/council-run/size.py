# Companions as a fellowship's own turns open: python3 size.py <positions.tsv>...
import sys,collections
for path in sys.argv[1:]:
    S=collections.defaultdict(list)
    for l in open(path):
        f=l.split('\t',16)
        if f[2]!='START' or f[3]!='1': continue
        own=(int(f[4])+1)//2; S[min(own,6)].append(float(f[14]))
    print(path.split('/')[-1], '  '.join(f"turn {t}: {sum(v)/len(v):.2f}" for t,v in sorted(S.items())), f"({sum(len(v) for v in S.values())} turns)")
