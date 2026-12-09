#!/bin/sh
# /tmp/cn/fast.sh <name> <a> <b> [games=6] [suite]: a quick match on the test decks, result appended to /tmp/cn/fast.out
cd /home/claude/gemp-lotr/gemp-lotr
JAVA_OPTS="-Dbvb.outcomes=/tmp/q/$1.jsonl -Dbvb.gameLog=/dev/null -Dcouncil.positions=/dev/null $FASTOPTS" nice -n 5 /tmp/bvb.sh ${SNAP:-/tmp/snap28} --suite ${5:-decks/gemp/suite-test.txt} --a "$2" --b "$3" --games ${4:-6} --seed 3 --jobs 2 > /tmp/q/$1.log 2>&1
echo "$(date +%H:%M) $1: $(grep -o 'A ([^)]*) won [0-9]*, B ([^)]*) won [0-9]*: A [0-9.]*% +- [0-9.]*' /tmp/q/$1.log | sed 's/.*: A/A/') | first player won $(grep -o 'player going first won [0-9]* of [0-9]*' /tmp/q/$1.log | sed 's/player going first won //')" >> /tmp/cn/fast.out
