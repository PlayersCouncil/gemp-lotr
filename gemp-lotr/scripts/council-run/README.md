# The scripts of the council's runs, as they were

Kept as a record of how the numbers in COUNCIL-NOTES.md were made, not as tools: they are full of paths in /tmp on
the machine they ran on (jar snapshots in /tmp/snapN, judges and notes in /tmp/cn and /tmp/loop, the job queue in
/tmp/q).

- `bvb.sh`: BotVsBot from a snapshot of the jars, so a build never changes a job that is running.
- `run.sh`, `recover.sh`, `report.py`: a queue of matches run one after another, and a match's result in a few lines.
- `loop.sh`: the self-training loop (COUNCIL-NOTES.md, "The loop").
- `fast.sh`: a quick match between two bots that do not search.
- `bysite.py`, `size.py`: fellowships lost per turn by site, and companions as each turn opens, from recorded boards.
- `probe.py`: what a race judge makes of one change to a board.
- `second.py`, `anatomy.py`: recorded games read for what a second move, or a lost turn, looked like.
- `drift.py`, `moves.py`, `comp.py`: a council's sittings read for where its copies were too hopeful, what the
  regroup check priced a second move at, and how often it played an offered companion.
