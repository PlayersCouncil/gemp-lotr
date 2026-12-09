#!/bin/sh
# Runs the jobs listed in /tmp/q/jobs one after another: name|snapshot dir|suite|a|b|games|seed
n=0
while true; do
  total=$(wc -l < /tmp/q/jobs 2>/dev/null || echo 0)
  if [ "$n" -lt "$total" ]; then
    n=$((n+1))
    line=$(sed -n "${n}p" /tmp/q/jobs)
    [ "$line" = "END" ] && exit 0
    name=$(echo "$line" | cut -d'|' -f1); snap=$(echo "$line" | cut -d'|' -f2); suite=$(echo "$line" | cut -d'|' -f3)
    a=$(echo "$line" | cut -d'|' -f4); b=$(echo "$line" | cut -d'|' -f5); games=$(echo "$line" | cut -d'|' -f6); seed=$(echo "$line" | cut -d'|' -f7)
    echo "$(date +%H:%M) start $name" >> /tmp/q/status
    cd /home/claude/gemp-lotr/gemp-lotr
    JAVA_OPTS="-Dbvb.outcomes=/tmp/q/$name.jsonl $EXTRA" /tmp/bvb.sh "$snap" --suite "$suite" --a "$a" --b "$b" --games "$games" --seed "$seed" --jobs 2 > /tmp/q/$name.log 2>&1
    echo "$(date +%H:%M) done $name" >> /tmp/q/status
  else
    sleep 15
  fi
done
