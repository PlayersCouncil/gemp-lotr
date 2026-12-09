# Where the copies are too hopeful: python3 drift.py <sittings>
# Between two sittings of one player in one turn, the answer taken at the first was worth v; the wrapped bot's answer at
# the second is what the first one's copies supposed would be given next. If the copies were right about everything in
# between (the opponent's play, the cards), the second would average the first.
import json,sys,collections,statistics as st
last={}; D=collections.defaultdict(list)
for path in sys.argv[1:]:
    for line in open(path):
        try: s=json.loads(line)
        except: continue
        ans=s['answers']
        if not isinstance(s.get('taken'),int) or not isinstance(s.get('own'),int): continue
        k=(path,s.get('g'),s['p'])
        tv=ans[s['taken']].get('v'); ov=ans[s['own']].get('v')
        if k in last and last[k][0]==s['t'] and ov is not None:
            t,ph,mine,typ,v,q=last[k]
            if v is not None: D[(mine,ph,typ)].append(ov-v); D[(mine,ph,'*')].append(ov-v); D[(mine,'*','*')].append(ov-v)
        last[k]=(s['t'],s['ph'],s['mine'],s['type'],tv,s.get('q'))
print("own turn / phase / kind of decision the first sitting was: n, mean change by the next sitting (points), +-2se")
for k,v in sorted(D.items(),key=lambda kv:(kv[0][0],kv[0][1],kv[0][2])):
    if len(v)>=150: print(f"  {'mine  ' if k[0] else 'theirs'} {k[1]:11s} {k[2]:20s} n={len(v):6d}  {100*st.mean(v):+6.2f} +- {200*st.pstdev(v)/len(v)**.5:4.2f}")
