#!/bin/sh
# bot-vs-bot from a snapshot of the jars: /tmp/bvb.sh <snapshot dir> args...   (<snapshot dir>/opts: more java options)
snap=$1; shift
cd /home/claude/gemp-lotr/gemp-lotr
[ -f "$snap/opts" ] && JAVA_OPTS="$JAVA_OPTS $(cat $snap/opts)"
out=$(echo "$JAVA_OPTS" | sed -n 's/.*-Dbvb.outcomes=\([^ ]*\).*/\1/p')
case "$JAVA_OPTS" in *bvb.gameLog*) ;; *) [ -n "$out" ] && JAVA_OPTS="$JAVA_OPTS -Dbvb.gameLog=$out.games" ;; esac
case "$JAVA_OPTS" in *council.positions*) ;; *) [ -n "$out" ] && JAVA_OPTS="$JAVA_OPTS -Dcouncil.positions=$out.positions -Dcouncil.rate=0 -Dcouncil.cards=true" ;; esac
exec java $JAVA_OPTS -Dgemp.resources=gemp-lotr-cards/src/main/resources -cp "$snap/server.jar:$(cat $snap/cp.txt)" com.gempukku.lotro.bots.simulation.BotVsBot "$@"
