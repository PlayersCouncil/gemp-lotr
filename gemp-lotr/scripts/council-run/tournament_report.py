import re, collections
rows=[]
for f in ['fotr_block','movie','towers_standard','pc_movie','expanded']:
    for pair in ['goblin-v-snaga','uruk-v-snaga','uruk-v-goblin']:
        name=f't-{f}-{pair}'
        try: log=open(f'/tmp/q/{name}.log').read()
        except FileNotFoundError: continue
        m=re.search(r'won (\d+), B \(.*?\) won (\d+): A ([0-9.]+)% \+- ([0-9.]+)', log)
        if not m: continue
        stuck=len(re.findall(r'engine stuck', log)); err=len(re.findall(r'ERROR', log))
        c=re.search(r'the longest ([0-9.]+) ms, (\d+) over four seconds', log)
        rows.append((f,pair,int(m.group(1)),int(m.group(2)),m.group(3),m.group(4),err,stuck,c.group(1) if c else '-',c.group(2) if c else '-'))
for r in rows: print(f"{r[0]:16s} {r[1]:16s} {r[4]:>5s}% +- {r[5]:>4s}  ({r[2]}-{r[3]})  errors {r[6]} (stuck {r[7]})  longest {r[8]} ms, over 4s: {r[9]}")
