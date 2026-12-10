import subprocess, re
def stats(name):
    out=subprocess.run(['python3','/tmp/q/report.py',name],capture_output=True,text=True).stdout
    r={}
    for side in 'AB':
        d=re.search(rf'{side}: fellowship died in ([0-9.]+)%', out)
        l=re.search(rf'   {side}: site reached ([0-9.]+).*?moved again (\d+)% of.*', out)
        line=l.group(0) if l else ''
        g=lambda k: int((re.search(rf'{k} (\d+)', line) or [0,0])[1])
        r[side]=dict(died=d.group(1) if d else '-', site=l.group(1) if l else '-', again=l.group(2) if l else '-',
                     cw=g('corrupt won'), kw=g('kill won'), sw=g('site9 won'), cl=g('corrupt lost'), kl=g('kill lost'), sl=g('site9 lost'))
    m=re.search(r'median (\d+) turns', out); r['turns']=m.group(1) if m else '-'
    return r
for f in ['fotr_block','movie','towers_standard','pc_movie','expanded']:
    gs=stats(f't-{f}-goblin-v-snaga'); us=stats(f't-{f}-uruk-v-snaga'); ug=stats(f't-{f}-uruk-v-goblin')
    def line(label, s, turns):
        w=s['cw']+s['kw']+s['sw']; l=s['cl']+s['kl']+s['sl']
        return (f"  {label:22s} fellowship lost {s['died']:>5s}% of turns; moved again {s['again']:>2s}%; wins: site9 {100*s['sw']/max(w,1):3.0f}% kill {100*s['kw']/max(w,1):3.0f}% corrupt {100*s['cw']/max(w,1):3.0f}%;"
                f" losses: killed {100*s['kl']/max(l,1):3.0f}% corrupted {100*s['cl']/max(l,1):3.0f}% raced {100*s['sl']/max(l,1):3.0f}%  (median {turns} turns)")
    print(f)
    print(line('Snaga (v Goblin)', gs['B'], gs['turns'])); print(line('Goblin (v Snaga)', gs['A'], gs['turns']))
    print(line('Goblin (v Uruk)', ug['B'], ug['turns'])); print(line('Uruk (v Goblin)', ug['A'], ug['turns'])); print(line('Uruk (v Snaga)', us['A'], us['turns']))
