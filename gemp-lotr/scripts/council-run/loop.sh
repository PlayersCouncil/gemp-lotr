#!/bin/sh
# Rounds of self-training: /tmp/loop/loop.sh <first> <last>
# Round k: notes n<k> are fitted from every honest sitting so far (the day's, and gen1..gen<k-1>), measured as a bot of
# their own against the shipped bot and against the round before, and then a council with them inside plays the games
# (gen<k>, through the job queue) that the next round's notes are fitted from.
cd /home/claude/gemp-lotr/gemp-lotr
B='belief=file:/tmp/cn/usual.json'
SNAP=${SNAP:-/tmp/snap28}
fast() { # name a b games seed
  JAVA_OPTS="-Dbvb.outcomes=/tmp/loop/$1.jsonl -Dbvb.gameLog=/dev/null -Dcouncil.positions=/dev/null" nice -n 5 /tmp/bvb.sh $SNAP --suite decks/gemp/suite-test.txt --a "$2" --b "$3" --games $4 --seed $5 --jobs 2 > /tmp/loop/$1.log 2>&1
  echo "$(date +%H:%M) $1: $(grep -o 'A ([^)]*) won [0-9]*, B ([^)]*) won [0-9]*: A [0-9.]*% +- [0-9.]*' /tmp/loop/$1.log | sed 's/.*: A/A/')" >> /tmp/loop/log
}
k=$1
while [ "$k" -le "$2" ]; do
  prev=$((k-1))
  JUDGE=$(cat /tmp/loop/judge)
  # wait for the games of the round before
  until grep -q "done gen$prev\$" /tmp/q/status; do sleep 20; done
  sit=""; [ -f /tmp/loop/use_honest ] && sit="/tmp/cn/honest.sittings"; i=1
  while [ "$i" -le "$prev" ]; do sit="$sit /tmp/q/gen$i.jsonl.sittings"; i=$((i+1)); done
  python3 scripts/council_notes.py $sit --out /tmp/loop/n$k.json --show 0 > /tmp/loop/fit$k.log 2>&1
  echo "$(date +%H:%M) n$k: $(head -1 /tmp/loop/fit$k.log)" >> /tmp/loop/log
  pn=/tmp/loop/n$prev.json; [ "$prev" = 1 ] && pn=/tmp/cn/n1.json
  fast n$k-v-fotr "notes@/tmp/loop/n$k.json" fotr 6 3
  fast n$k-v-n$prev "notes@/tmp/loop/n$k.json" "notes@$pn" 6 3
  # the next round's games: a slice of the training decks, a different one each round
  start=$(( (k * 196) % 784 + 1 ))
  sed -n "${start},$((start+195))p" decks/gemp/suite-train.txt > /tmp/loop/suite$k.txt
  G="council@$JUDGE?$B&marginal=all&sound=1&answers=8&worlds=2&inner=notes@/tmp/loop/n$k.json&policy=notes@/tmp/loop/n$k.json"
  # next in the queue, after whatever is running: the runner has taken as many lines as it has written "start"
  python3 - "gen$k|$SNAP|/tmp/loop/suite$k.txt|$G|$G|2|off" <<'PY'
import sys
taken = sum(1 for l in open('/tmp/q/status') if ' start ' in l)
L = [l for l in open('/tmp/q/jobs').read().split('\n') if l]
L.insert(min(len(L), taken + 1), sys.argv[1])  # one of the waiting tests goes between two rounds
open('/tmp/q/jobs', 'w').write('\n'.join(L) + '\n')
PY
  k=$((k+1))
done
echo "$(date +%H:%M) loop finished" >> /tmp/loop/log
