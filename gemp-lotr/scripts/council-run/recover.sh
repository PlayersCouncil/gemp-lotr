#!/bin/sh
# After the environment restarts: /tmp/q/recover.sh <next loop round>   (the job that was running is run again)
pgrep -f "q/run.sh" > /dev/null && { echo "queue runner is alive"; exit 0; }
n=$(ls /tmp/q/status.old* 2>/dev/null | wc -l); n=$((n+1))
cp /tmp/q/status /tmp/q/status.old$n; cp /tmp/q/jobs /tmp/q/jobs.old$n
done=$(grep -c " done " /tmp/q/status)
tail -n +$((done+1)) /tmp/q/jobs.old$n > /tmp/q/jobs
grep " done gen" /tmp/q/status.old$n > /tmp/q/status
# the runner counts lines from the top of the file: the kept "done" lines are history only, so put as many blanks first
python3 - <<'PY'
L=[l for l in open('/tmp/q/jobs').read().split('\n') if l]
h=[l for l in open('/tmp/q/status').read().split('\n') if l]
open('/tmp/q/status','w').write(''.join(x+'\n' for x in h))
PY
cd /tmp/q && (nohup /tmp/q/run.sh > /tmp/q/run.out 2>&1 &)
[ -n "$1" ] && (nohup /tmp/loop/loop.sh $1 30 > /tmp/loop/driver.out 2>&1 &)
sleep 2; echo "restarted; pending: $(cut -d'|' -f1 /tmp/q/jobs | tr '\n' ' ')"
