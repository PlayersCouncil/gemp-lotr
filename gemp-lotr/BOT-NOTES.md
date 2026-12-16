# Bot notes

Working notes on generalising the GEMP bot beyond the FotR starters. Everything here
runs headless from this directory; no Docker, no database.

## The bots to use (2026-11-09)

| bot | how | against sp-m3 | CPU-s a side | a game against sp-m3 |
|---|---|---|---|---|
| **sp-m4**, the cheap bot that plays like people (2026-11-12) | `general@bot-models-exp/sp-m4`: sp-m3 with its skirmish and Shadow trees taught by the strong bot; July agreement 76.4%, as sp-m3 | **53.0 +- 1.1** | ~1.0 | 1.92 |
| sp-m4b, the cheapest | `general@bot-models-exp/sp-m4b`: sp-m4's trees alone | 52.0 +- 1.4 | 0.2 | 1.10 |
| sp-m3, the yardstick (the cheap bot until 2026-11-12) | `general@bot-models-exp/sp-m3` | -- | 0.87 | 1.73 |
| **the strong bot** | `search@bot-models-exp/sp-m3-j6mL-q8e` with the options below (`-Dsearch.k=2`): the trees at the root and in the play-outs, a small network (judge6m, d 192 x 3) only as judge | **54.6 +- 1.4** | 1.16 | 2.03 |
| the same with the larger judge5b | `search@bot-models-exp/sp-m3-j5-q8e` (or `-j5L-q8e`, the same play read leaner) | 54.7 +- 1.4 | 2.1 | 2.99 |
| **the strong bot (2026-11-14): picks and choices searched too** | as the next row with `,select,arbitrary,choice` added to `-Dsearch.contexts` | **65.0 +- 1.4** | ~4.0 | 4.87 |
| assignments searched (2026-11-13) | as below with `-Dsearch.gate=1.01 -Dsearch.rollouts=2 -Dsearch.root=bot-models-exp/sp-m4b -Dsearch.policy=bot-models-exp/sp-m4b -Dsearch.maxPerGame=300 -Dsearch.contexts=skirmish,shadow,maneuver,archery,assignment,regroup,assign` | **61.0 +- 1.4** | ~2.4 | 3.30 |
| every card action searched, no assignments | the same with `-Dsearch.gate=1.01 -Dsearch.rollouts=2` | 57.0 +- 1.4 | 1.60 | 2.47 |
| ... and three candidates | with `-Dsearch.gate=1.01 -Dsearch.k=3` | 57.1 +- 1.4 | 4.0 | 4.84 |
| sp-m3-trees, the cheapest | `general@bot-models-exp/sp-m3-trees` | 49.8 +- 1.4 | 0.16 | 1.08 |

A side's cost is the game's CPU less the opponent's half of its own mirror game (sp-m3 against itself: 1.73 a game).
**The strong bot is about two and a half times sp-m3 a side (four times with three candidates), not "under twice"** -- that compared whole games with sp-m3 on the
other side. And sp-m3's trees alone are level with it against bots at a fifth of the cost: the network buys
agreement with people (76.4% in July), not wins (2026-11-09, "A sharper yardstick" below).

```bash
JAVA_OPTS="-Dsearch.stage1=1 -Dsearch.spread=0.05 -Dsearch.k=2 -Dsearch.rollouts=4 -Dsearch.lambda=0.05 \
  -Dsearch.contexts=skirmish,shadow,maneuver,archery,assignment,regroup -Dsearch.maxPerGame=150 \
  -Dsearch.policy=bot-models-exp/sp-m3-trees -Dsearch.root=bot-models-exp/sp-m3-trees -Dbvb.stuckSeconds=1800" \
  ./bot-vs-bot.sh --suite decks/real/suite-test.txt --a search@bot-models-exp/sp-m3-j6mL-q8e --b general@bot-models-exp/sp-m3 \
  --games 4 --seed 1
```

sp-m3: sel10-n2's trees with the skirmish slot refit on 2020-22 (sel10-n3), sp-m1's network (people's 2020-22 games),
move-threshold 0.35; July agreement 76.4%. sp-m3-j5-q8e: sp-m3 with judge5b and the networks' encoder layers in 8-bit
(`nn/quantize_onnx.py`); sp-m3-trees: sp-m3's trees alone, for the play-outs. sp-m2-t25 (threshold 0.25) moves again as
often as people and loses 1.5 points to the bots: the one to try against people. Every dial and idea since is in the
dated sections below; the ties are as informative as the gains.

## Running it

```bash
./bot-vs-bot.sh aragorn gandalf --games 200                       # one matchup
./bot-vs-bot.sh --suite starters:test --a general@bot-models-exp/general --b fotr
./bot-vs-bot.sh --list-starters                                   # ~90 starters, by site block
./bot-train.sh --bot general --suite starters:train --out bot-models-exp/x
```

Both scripts rebuild `gemp-lotr-server` when a `.java` file under server, logic or
common is newer than the jar. **Do not edit Java sources while a training run is
going**: the next script call rebuilds the jar under the running JVM, which loads
classes lazily.

Bots (`--a`, `--b`): `fotr` (the shipped bot on `bot-models/snaga/`), `general` (the same
bot with its extensions on, see `FotrStarterBot.extended`), `random`, and
`fotr@<dir>` / `general@<dir>` for either on another model directory. A and B swap
decks every game, so a strong deck cannot pass for a strong bot.

`--seed N` deals both games of a pair the same cards and reports the interval by pair (2026-11-09; the default is a
random seed, printed, and `--seed off` deals every game afresh). Use one seed for every run of a comparison, and
`scripts/paired.py` to match two logs.

`--suite rr:<format>:<deck list file>` plays every pair of the decks in the file.

Suites: `starters` pairs every starter with the next one of the same site block,
under that block's format (`fotr_block`, `ttt_block`, `king_block`, `expanded`).
`starters:train` / `starters:test` are alternate halves of each block. **Train on
`train`, score on `test`** -- the point is decks the bot has never seen. Three SotP
starters name cards the library lacks and are skipped.

## The metric

Head-to-head win rate of the new bot against the current one over `starters:test`,
20 games per matchup (~1,000 games, about 35s), reported with its 95% interval
(+-3 points at 1,000 games). Read it per format too. Against `random` every bot so
far wins 92-96%, which is too close to the ceiling to separate them.

"guessed N answers per game" counts decisions a bot answered at random because no
model or rule covered them, plus answers the engine rejected. Fewer is not the same
as stronger -- see below.

## What was measured (2026-10-17)

| Bot A | Bot B | Held-out decks |
|---|---|---|
| shipped `fotr` | `random` | 93.9% +- 1.5 |
| retrained on `starters:train`, 4 gens x 4000 | shipped | **65.5% +- 2.9** (62-68% every format) |
| same, on FotR starters only | shipped | 11.5% +- 2.0 |
| `general` (extensions + 3 more gens) | shipped | **70.1% +- 2.8** |
| `general` | same models, extensions off | 50.4% +- 3.1 |
| `general`, trees (`--model trees`, same protocol) | `general`, logistic | 46.2% +- 3.1 |
| `general`, trees | shipped | 68.1% +- 2.9 |
| *after the bug fixes below, same protocol (`--init diverse`, 3 gens x 4000):* | | |
| v1 retrained (`bot-models-exp/v1`) | shipped | 69.6% +- 2.9 |
| feature set 2 (`bot-models-exp/v2`) | shipped | 65.6% +- 2.9 |
| feature set 2 | v1 retrained | **49.7% +- 3.1** (48-52% every format) |
| feature set 2, trees | v1 retrained | 47.0% +- 3.1 |
| **feature set 2, final** (race block, vitality fixed; `bot-models-exp/v2`) | v1 retrained | **49.4% +- 3.1** |
| feature set 2, final | shipped | 65.3% +- 3.0 |

- **Diverse decks generalise; more of the same deck does not.** The FotR-only
  retrain ties the shipped bot on its own matchup (51.7%) and collapses elsewhere
  (62% against random). Retraining on varied starters lost nothing on FotR (51.0%)
  and won everywhere else.
- **The extensions halved random answers (4.2 -> 2.0 a game) and won nothing.**
  Neither did three more generations. That points at the model, not the coverage:

## Generalised without losing capability? (the answer for prod)

| Models | Held-out decks vs shipped | FotR starters vs shipped |
|---|---|---|
| diverse retrain, set 1, before the bug fixes (`bot-models-exp/diverse`) | 65.5% +- 2.9 | 51.0% +- 4.9 |
| set 1 retrained after the fixes (`bot-models-exp/v1`) | 69.6% +- 2.9 | **38.3% +- 4.8** |
| **set 2** (`bot-models-exp/v2`) | 65.3% +- 3.0 | **52.8% +- 4.9** |

Feature set 2 is the one that plays any deck without giving up the decks the shipped bot
was trained on: two-thirds of games against it on unseen starters in every format, level
on its own matchup. Set 1, trained further, gained a little elsewhere and lost FotR.
Recipe: `bot-train.sh --bot general --features 2 --init <set-1 models> --suite
starters:train --generations 3 --games 4000`, from a set-1 diverse retrain.

## The linear-model ceiling

Every card-action model scores each option as `sigmoid(w.state + v.card + b)`, and the
state vector is the same for every option of a decision. So `w.state` shifts every
option equally and never changes which one wins: "play X" beats "pass" exactly when
`v.card > 0`, whatever the twilight, wounds or board. The logistic bot is a fixed
card ranking. `TreeModel` (gradient-boosted trees behind the same `SoftClassifier`
interface, `BotTrain --model trees`) can split on state and card together.

**Trees did not help (46.2% +- 3.1 against logistic, same protocol).** The likely reason
is the label, not the model: every decision in a won game is labelled good, so a model
free to use the state mostly learns which *states* win, and the option's own effect is
lost in that noise. The logistic model is forced to put everything in the card term.
Either way, better decisions need a signal about the decision, not about the game.

## Lookahead

### Replays are exact (`BotReplay`)

A game seeded with `GameState.setRandomSeed` and fed the same answers plays out the same
way: **1,030 of 1,030 games replayed identically, all 224,933 decisions** -- type, text
and every parameter, card ids included -- and ended the same way; a different seed
changed 1,021 (the rest end in pregame, corrupted by the bid). Three engine changes:

- All randomness goes through `GameState.getRandom()`: deck shuffle, `GameUtils.getRandomCards`
  (now takes the `Random`), random discard, the seating tie-break. Unseeded, it is as
  random as the `ThreadLocalRandom` it replaced.
- `PhysicalCardImpl` hashes by the id it was *created* with. Card ids change mid-game
  (`assignNewCardId` hides a card's history) and cards are map keys, so the live id
  cannot be the hash; identity hashes made every `HashSet` of cards iterate differently
  each run (first seen: "Choose site to play" listing the same sites in a new order).
- `DefaultActionsEnvironment`'s pending effect results and gathered triggers are
  insertion-ordered: trigger order was the last thing that differed.

Use well-mixed seeds (`SplittableRandom`): `java.util.Random`'s first draws from adjacent
seeds are correlated, and seed + 1 left 5 of 412 shuffles unchanged. The full server
suite passes (6,698 of 6,699; the one failure, `PatchNotesLibraryTest` on a 2026-09-30
note's "Sealed" tag, fails the same on upstream master).

### The teacher (`BotTeach`)

Branches a share of card-action decisions in self-play: each option is taken in
`--rollouts` replays of the game, reseeded and with both decks reshuffled at the branch
(so the deck order is not known; the opponent's hand still is), played out by the bot on
both sides, every option on the same set of reshuffles. Best option(s) are labelled
good, ones that won `--margin` less bad, the rest skipped; the main game continues with
the bot's own choice. Labels go to `<out>/teacher-steps.jsonl`; the card-action models of
`--base` are then refit on them alone. About 5 rollouts a second per core: a rollout is a
replay plus a playout, a few hundred engine decisions, and samples put the time in the
engine (modifier lookups, filters), not the bot. Cutting rollouts off after a few turns
and scoring the position with a value model is the obvious speed-up.

**Does lookahead find better moves?** `--play` pits a bot that branches *every*
card-action decision (8 rollouts per option) against plain v2 on `starters:test`:
**search won 74 of 102, 72.5% +- 8.7** -- the first change in this whole effort to beat
its baseline by more than noise, from card actions alone. That is the ceiling the student
is reaching for. (Its 5,504 labels, in `bot-models-exp/search-play/`, came from the
*test* decks; do not train on them and then score on `starters:test`.)

**The student did not learn it.** Refitting v2's card-action models on 1,242 taught
decisions (3,283 labels, 300 games) lost to v2, 39.1% +- 3.0; L2 (lambda 1, 10) changed
nothing, and refitting only the three models with 500+ labels came back to 47.9%. The
labels are not one-sided (pass judged better 45% of the times it was tried, playing 61%);
a few hundred to 3,000 labels per model replacing fits on ~300k self-play rows is the
likely problem. Worth retrying with far more labels, or mixed with the self-play data.

### Cost against strength

A comparison needs ~1,000 games for +-3 points, so cost per game matters as much as
strength. `BotTeach --play` and `bot-vs-bot.sh` both report CPU-seconds a game.

- Plain v2 models: **0.18 CPU-seconds a game**.
- Value model for cut-off rollouts: `BotProbe --save-value <dir>` fits P(win | state) on
  set 2 with trees: held-out AUC **0.785** against 0.733 for logistic on the same
  features -- a value model has a direct label, which is where trees pay. `--depth N`
  stops each rollout N turns after the branch and scores it with `<base>/value.model`.
  Every rollout still replays the game to the branch, so depth saves only the playout:
  depth 1 ran ~2.4x the rollouts a second of full playouts.

Search player against plain v2 on `starters:test`, 102 games each (+-9 points):

| Search | Won | CPU-seconds a game |
|---|---|---|
| none (plain v2 models) | 50% | 0.18 |
| 2 rollouts, depth 1 | 67.3% | **18.2** |
| 4 rollouts, depth 1 | 67.3% | 54.2 |
| 8 rollouts, depth 1 | 67.6% | 47.4 |
| 8 rollouts, played out | 72.5% | ~145 (estimated) |

At this sample size more rollouts buy nothing, and depth 1 with 2 rollouts is the cheap
end of the search bots -- still ~100x the plain bot.

### Judging cut-off positions: the value model (2026-10-18)

The value model behind the depth-1 numbers above was fit on games of the **test decks
themselves** (`BotProbe --save-value` used to fit on its own suite). `--train-suite` now
fits on one suite and scores on another. Search player vs plain v2, `starters:test`,
2 rollouts, depth 1, 204 games each (+-6.5):

| Value model (fit on) | Opponent's hand | Won |
|---|---|---|
| set 2, trees (test decks -- leaky) | seen | 68.6% |
| set 2, trees (train decks) | seen | 60.8% |
| set 2, trees (train decks) | redealt | 60.3% |
| **set 2, logistic (train decks)** | redealt | **66.7%** |
| set 3, logistic (train decks) | redealt | 55.4% |
| set 3, trees (train decks) | redealt | 57.4% |

- Trees looked better split by game (AUC 0.785 vs 0.733) because they learn each deck's
  win rate. On decks never seen, logistic generalises better, and in search it is worth
  ~6 points. **Fit the value model on decks other than the ones being evaluated**, or it
  carries their old results into the new evaluation.
- Rollouts used to keep the opponent's real hand. It is now shuffled back into their
  unseen cards and redealt at the branch (`--peek` for the old way). Cost: nothing
  measurable. It stays on: a search that knows the tricks coming plays a game nobody can.
- **Set 3** (`KnowledgeFeatures`, appended to set 2): what is left in my deck, what the
  opponent has shown by culture and type, a summary of their unseen cards, and hand clog
  (wrong side for the turn, unaffordable, unique characters already in play or dead).
  Split by game it lifts the AUC 0.85 -> 0.91, almost all of it deck identity; deck-
  disjoint it averages no better than set 2 over four runs (0.756 vs 0.762), and in the
  search it loses ~10 points. Kept in the code, not used. The information is real but a
  value model fit on ~45 starters learns the decks from it rather than the game; it may
  pay with a much larger deck pool.

### Strength against cost, after copies and the engine fix (2026-10-18)

Search player vs plain v2 on `starters:test`, all with `--clone`, the logistic set-2 value
model fit on `starters:train`, the opponent's hand redealt. CPU-seconds a game include the
plain bot's side.

| Search | Games | Won | CPU-s a game |
|---|---|---|---|
| none (plain v2) | -- | 50% | 0.07 |
| 2 rollouts, depth 1 | 204 | 62.7% +- 6.6 | 1.0 |
| **2 rollouts, depth 1, up to 10 options** | 816 | **63.6% +- 3.3** | **1.0** |
| 4 rollouts, depth 1 | 204 | 63.2% +- 6.6 | 3.5 |
| 4 rollouts, depth 2 | 204 | 59.8% +- 6.7 | 4.0 |
| 4 rollouts, played out | 204 | 58.8% +- 6.8 | 9.9 |
| 8 rollouts, depth 1, up to 10 options | 816 | 66.7% +- 3.2 | 5.6 |

The same search cost 18.2 CPU-seconds a game this morning (replays, stats refresh). Depth
beyond one turn and full playouts do not help: the playouts are by the v2 policy, and a
longer one adds its mistakes faster than it adds information. More rollouts buy ~3 points
per 5x. `--max-candidates 10` (all options, in practice) costs nothing extra.

### How Ring-bearers die, and searching assignments (2026-10-18)

`BotDeaths` plays games with the log recorded and reports how Ring-bearers die. Plain v2
against the 29 Shadows-site starters, with four Expanded decks: 434 of 464 games ended
with a dead Ring-bearer, all but one in a skirmish -- 192 with no companion left in play,
133 with one. Fellowships were not starved (3-4 companions in play at most Shadow phases);
they were worn down, and 80 of 173 "move again" choices were made with one or two left.

The search player only branched card actions. `--assign` adds skirmish assignments (the
assignment model's best few legal candidates, plus assigning nothing for the Free
Peoples); `--choices` adds multiple-choice decisions (move again, optional costs) and small
number choices (the burden bid, a uniform 0-4 in the models). Against plain v2 on
`starters:test`, 816 games each:

| Search | Won | CPU-s a game |
|---|---|---|
| card actions | 63.6% +- 3.3 | 1.0 |
| + choices | 66.2% +- 3.2 | 1.3 |
| + assignments | 71.9% +- 3.1 | 1.5 |
| + both | **73.4% +- 3.0** | 1.7 |

Games against plain v2 still end 92% by a killed Ring-bearer; between two such searchers
on four Expanded decks, 14% now end at site 9 (against under 5% before).

### Refitting the value model on search games (no)

`BotTeach --record-values <file>` writes the deciding player's set-2 state at every
card-action decision of the main games, labelled with whether that player won;
`BotProbe --fit <file> --save-value <dir>` fits a value model on it. One round: 1,060
search-vs-search games on `starters:train` (assignments and choices searched, 6.0 CPU-s a
game), 205,123 positions, logistic fit. Search with it against plain v2 on
`starters:test`: **52.3% +- 3.4**, against 73.4% with the value model fit on plain v2
games. Not a bug: on positions from search-vs-search games the old model's AUC is only
0.574 (0.75 on v2 games) and the new one 0.643, with half the spread (sd 0.12 vs 0.22).
Games between two searchers are closer and noisier per position, so the fit comes out
timid, and the positions it judges -- one turn of v2 playout past the branch -- look like v2
games, which the old model knows. A value model for longer plans needs a different
target or model, not just stronger games.

### Distilling the search into a cheap bot (not yet)

The search runs left 130,008 labels. Trained on the 126,725 from `starters:test` and
King-8 decks, scored on `starters:train` (decks it never saw labels for): logistic
**53.0% +- 3.0** against v2 (52.6% leaving out the King block, which King-8 overlaps);
trees 49.3%. A sliver of the search's +17-22 points, at the plain bot's cost (0.25
CPU-seconds a game). Most labels came from 2-rollout searches, which are noisy, and a
best/worst label per option throws away how much better.
 (4 rollouts costing more than 8 is
per-game variance; the decks and game lengths differ run to run.)

### Rollouts from a copy of the game (`BotTeach --clone`)

A replay rollout spends most of its time getting back to the branch. `GameCopier` copies
the live game at the decision instead -- game, feedback with its pending decision,
state, modifiers, actions, stack, the engine's Random -- and `BotGame.resume` plays on
from the copy; the `Branching` bots then see the branch as their first question and
reseed and reshuffle exactly as at the end of a replay. Shared, not copied: everything
reachable from the card library, the formats, the decks and the engine's static fields
(~140,500 objects, walked once at start-up, by identity, because a game's actions point
straight into blueprints). HashMaps and HashSets are rebuilt with the original's table
size so they iterate the same way; lambdas and records go through their constructors;
any other JDK class is refused rather than guessed at. No engine change.

`BotCloneCheck` (1,612 games on `starters:test` and `starters:train`, a random decision
each): a copy continued with the recorded answers asks every recorded question and ends
the same, 1,612 of 1,612; the original, replayed on after a copy of it was played out by
random bots on a reseeded engine, 1,612 of 1,612; a rollout from a copy against the
replay rollout on the same world, step for step and result, 3,224 of 3,224 (800 of them
cut off at depth 1, value-model scores equal). Per rollout, thread CPU: copy **~170 us**,
replay to the branch **~10.8 ms** (decision ~105 on average).

Search player, 2 rollouts, depth 1, 48 games on `starters:test`, two runs each (different
games, so per rollout is the fair figure): replay 43.5 and 22.3 ms of CPU a rollout
(14.5 and 4.1 CPU-seconds a game), copies 5.2 and 6.3 ms (1.1 and 2.7 CPU-seconds a
game); won 72.9% / 64.6% replaying, 66.7% / 68.8% copying, all +-13. What is left is the
playout.

Fragile: it reads JDK fields through `sun.misc.Unsafe` (fine on 21, warns from 23). A new
JDK collection type in game state fails loudly with its path (`CLONE_TRACE=1`); add it to
`GameCopier.RAW_JDK` if it holds no hashes. Run `BotCloneCheck` after engine changes.

## Real games: GEMP's replay summaries (2026-10-18)

https://files.lotrtcgpc.net/replays/ publishes every GEMP game since 2020: monthly
"Replay_Summaries" zips (15-20 MB, one JSON per game: both decklists, format, bids, who went
first, win and loss reasons, sites reached) and full replays (hundreds of MB a month). Six
months of summaries (Sep 2024 - Feb 2025, ~44,000 games) are in `~/dev/gemp-replays/`
(outside the repo). `~/dev/gemp-replays/tools/extract.py <out> <summary dirs>` writes:

- `decks/real/<format>/<id>.txt` -- every distinct deck (4,638 Movie Block, 1,784 Expanded, ...),
  gitignored: they are other players' decks;
- `decks/real/<format>.csv` -- each deck's human record (games, wins, how its losses ended);
- `decks/real/games.csv` -- every game between two library decks.

`decks/real/suite-train.txt` / `suite-test.txt` pair decks with 3+ human games, split by deck
id, 800 matchups each (Movie Block and Expanded). 19 decks name cards the library lacks and
are dropped (DeckCheck).

**How real games end** (Feb 2025; ~45% are conceded, these are the rest):

| Format | Ring-bearer killed | Survived to site 9 | Corrupted |
|---|---|---|---|
| Movie Block | 44% | 37% | 18% |
| Expanded | 50% | 27% | 23% |
| bots, Expanded field, search (before the guard) | 85% | 11% | 3% |

("Other player won" in GEMP's records is the loser's side of a site-9 win.) Humans bid low:
Movie Block 0 67%, 1 24%, 2 8%.

**What real decks exposed:** between the 16 most-played Movie Block decks, 72% of plain-bot
games ended with a Ring-bearer corrupted, most on turn 1 -- by its own player. The uniform 0-4
burden bid corrupted Galadriel, Bearer of Wisdom (resistance 3) before the game started, and
the models paid burden costs (an Elf deck's retrieval, The One Ring's +1 strength while a
Huorn fought) until the Ring-bearer corrupted. Fixed by a human-like bid and `Guarded` (see the
commit): corruption 72% -> 41% -> 13% of games (humans 9.5%); guarded beats unguarded v2 66.7%
+- 2.3 on held-out real decks and ties on the starters. Bot kind `safe@<dir>`; BotTeach's
rollout policy is guarded unless `BOT_UNGUARDED` is set.

### Training on real decks

The ~45 starters were the whole training pool; the summaries have thousands of decks.
Round 1, Movie Block and Expanded (`suite-train.txt`, 800 matchups):

- **Policy** (`bot-train.sh --features 2 --init v2 --suite decks/real/suite-train.txt
  --generations 3 --games 4000`, 5 minutes) -> `v2-real`. Guarded, against guarded v2:
  **68.3% +- 1.6** on held-out real decks, and **54.7% +- 3.1 on `starters:test`** -- better
  than v2 on the decks v2 was trained for. Variety was the missing ingredient.
- **Value model** fit on real-deck games of the train half (guarded v2 playing): held-out
  AUC 0.814 (logistic, set 2) on the test half. Search with it against plain v2 on held-out
  real decks: **77.8% +- 2.9**, against 71.2% +- 3.2 with the starter-fit value model.

Round 2, every format with enough decks (`suite-all-train.txt`: Fellowship, Towers, King,
Movie, Expanded; PC Movie dropped -- its errata mapping fails on these decks): `v3-real` from
`v2-real`, 4 generations x 8,000 games. It **ties** `v2-real` (48.5% +- 2.5 held-out real,
48.6% +- 3.1 starters): the variety was the gain, more of it and more generations add nothing
to a linear per-option model. A value model fit on the all-format games ties the round-1 one
in search (69.7% vs 67.4% +- 3.3). Card ids in the summaries carry
cosmetic suffixes (`*` foil, `T` tengwar); they are stripped from the deck files.

**Realism, guarded `v2-real` on the 16 most-played Movie Block decks** (4,800 games):
median 7 turns (4 before), corruption 10% of games, kills 89%, site 9 under 1%. Human decided
Movie Block games: kills 44%, site 9 37%, corruption 18%; 34% end at site 9 and ~70% at site 6
or later, where bot games end around site 5. The gap left is the Free Peoples side:
fellowships are worn down and never reach site 9.

**A lever for that, not built:** the full replays (`GEMP-LOTR-Replays_<month>.zip`, ~12,000
games and 3 GB a month, to 2022-11) are each player's event stream: every decision put to
them (`type="D"`, with its parameters), every card placement, message and stats update. The
answers can be read off what follows. Imitating human decisions needs a state tracker that
rebuilds the board from those events for the feature extractors -- days of work, but it is
the only source of good Free Peoples play there is. (Tried the other way round, by replaying the
games in the engine instead of tracking them: see "Re-creating human games" below.)

Also tried on held-out real decks (`v2-real` searching, against plain `v2-real`, 1,584
games each, +- 2.3): value model with trees fit on real decks 65.1% vs logistic 69.1% --
logistic still wins; searching single-card picks from a list (`--card-picks`) 69.3% vs 69.1%
at +30% CPU -- no gain, opt-in.

**The value models have the race backwards.** Probed on recorded positions, both say the
further your own fellowship has got, the less likely you win: `value-real` 59% at site 2,
42% at site 8 (`value-s2-logistic` 65% -> 19%), and the further the opponent, the more likely.
In bot games advancing correlates with dying -- later sites are deadlier, moving feeds the
Shadow twilight -- and outcome-fit models learn exactly that. A progress term for cut-off
values (`--progress-weight w`: + w x ((my site/9)^2 - (their site/9)^2)) changed nothing:
69.9% (w 0.2) and 67.4% (0.5) against 69.1%, site-9 wins ~2% of search's wins throughout.
Steering one-turn lookahead does not keep a fellowship alive; the attrition happens in play
the value model never sees. Off by default.

## Re-creating human games in the engine (`HumanReplay`, 2026-10-19)

Instead of a state tracker: play each recorded human game again inside our engine, both seats
answered with the humans' answers and every shuffle forced to deal what they drew. Where the
engine asks the question the human was asked, the engine's own state at that point is the
board they saw, and the feature extractors run on it as on any bot game.

```bash
python3 -I scripts/replay_manifest.py <extract> <manifests> --format "Fellowship block"
./replay.sh HumanReplay --manifests <manifests> --jobs 2 --report r.tsv [--steps human.jsonl]
python3 -I scripts/replay_buckets.py r.tsv <manifests>     # why games diverged, cards named
```

`replay.sh` builds with `mvn package` and runs this checkout's jars ahead of the shared
classpath (no `mvn install`). `--trace` prints every comparison; `--only <name>` one game.

**How it works.**
- *Card ids line up by construction.* The 2020 server, like today's engine, numbers cards as it
  creates them: player by player in HashMap order of the names, sites, then the draw deck in
  deck-list order, then Ring-bearer and Ring; a card gets a new id each time it enters play.
  So a card's original id is its slot in its owner's deck list, and the 2020 summaries give no
  decklists at all (only ids; GEMP wrote `deckReadout` from 2022): the decks are rebuilt from
  the ids each recording shows (a drawn card keeps its id in hand). Cards never seen under
  their original id are inferred (played straight from the deck, or listed by a deck search
  more often than the seen copies explain) or filled with an inert card (The One Ring);
  unplayed sites with any site of the missing number. Built from the real player names, the
  game hands out the 2020 ids: every reproduced decision below matched them exactly.
- *Shuffles* (`GameState.DeckShuffler`, the one engine change: null by default, consulted in
  `shuffleDeck`): the cards each player's recording shows leaving the deck after this point go
  on top, in that order. Ties in the bid are settled by trying seeds until the seating shuffle
  picks the player who chose.
- *Answers* are not recorded. Each plausible answer is played on a copy of the game
  (`GameCopier`), and the events it produces -- cards placed, removed, moved, tokens,
  assignments, skirmishes, phases, twilight, and the next questions with their options --
  are held against both recordings (as a multiset per decision: the 2020 server batched some
  differently); the answer that reproduces them is kept. A decision counts as reproduced when
  the engine asked the same question (type, text as far as it survived, options) and an answer
  reproduced everything up to the next question. Candidates come from what the recordings show
  next (card ids, blueprints, AA events, numbers in messages), then the rest of the options.
  A random discard or reveal is matched by reseeding the engine's Random (357 answers).
- *Accepted differences*, each found in the data: messages and stats are not compared, nor CAC
  (the 2020 engine also flashed a card paying a cost on itself); a missing or extra CA
  (Ford of Bruinen flashed its per-turn reset then) does not break a match; repeated phase and
  twilight updates are dropped; adventure-deck and end-of-game deck reveals are today's only.
  Questions only today's engine asks are answered for the player and not counted: deck
  inspections before a search, card-action prompts with nothing to play (the human's
  auto-pass skipped them), searches with one card to take, ordering two required triggers
  (55,050 of them). Texts were reworded freely since 2020 ("Choose characters to wound" /
  "Choose cards to wound", "Frór" mangled to "Fr??r" by the 2020 files' encoding): card
  selections, multiple and arbitrary choices are compared by their options only, action texts
  by card id, and searches may now stop short (min 0).

**Fellowship block, March 2020** (1,575 games with both recordings; 80 more had no stats to read
the deck sizes from), 12 minutes on 2 threads:

| | |
|---|---|
| human decisions reproduced | **198,067 of 454,632 (43.6%)**; with something to choose 173,008 of 398,352 (43.4%) |
| games reproduced to the end | **327 of 1,575 (20.8%)**; median game 42% of its decisions; 694 games at least half |
| asked with other options than the human had (counted) | 1,874 |
| another answer fitted the recording as well (not written as data) | 8,839 |

Decisions reproduced before the first divergence, games: 1-9: 53, 10-24: 105, 25-49: 233,
50-99: 406, 100-199: 451, 200-399: 302, 400+: 25.

**Why games diverge** (the first divergence of the 1,248 that did; decisions they left unreproduced):

| Cause | Games | Decisions lost |
|---|---|---|
| engine asks a question the human was not asked | 269 | 60,418 |
| human was asked a question the engine does not ask | 236 | 47,144 |
| same point, a different question | 161 | 33,891 |
| twilight differs (TP) | 105 | 21,277 |
| a token (wound/burden) instead of the recorded question, or the reverse | 137 | 28,796 |
| other event differences (removals, phases, placements, tokens), engine ending early | 340 | 65,039 |

The cards named in the first divergence: Blade Tip 197 games, Gimli, Son of Glóin 101, Frodo
(1_289) 62, Sting 53, Bill the Pony 48, Bilbo (2_96) 45, The Bridge of Khazad-dûm 37, ... a
long tail. The ones looked at are all **the card behaving differently in today's engine than in
2020's**, i.e. errata in the broad sense -- bug fixes and rules corrections, not printed errata
(Fellowship block plays the original cards):
- Blade Tip and Black Breath: the 2020 engine kept offering "transfer this condition from your
  support area" after it had been transferred, and re-fired the trigger; today it does not.
- Bill the Pony: moving to an underground site, 2020 still applied his shadow -1 to the move's
  twilight (TP 7 recorded, 8 now); several other off-by-one twilight cases.
- Gimli: after he was used in a skirmish and the Shadow player passed, 2020 ended the skirmish;
  today the Free Peoples player is asked again.
- Aragorn (1_365, "add 2 burdens to prevent exhausting"), Galdor, Úlairë Nertëa: a question asked
  now that was not then, or the reverse.
That none of this can be read off the repository: every set 1-3 card was rewritten from Java to
hjson in 2022-24, so git history marks them all as changed. Divergences that are the harness's
own (a wrong inference) were fixed one at a time until the remaining ones were card behaviour;
the 13 copier failures (a deck view inside a pending decision) were fixed too.

**Training data.** `--steps` writes each reproduced decision in BotTeach's teacher-label form
(`LearningStep.toJson`, feature set 2 state, the board before the answer): card-action and
multiple choices one row per option, reward 10 for the human's and 0 for the others; other
types the human's answer only (reward 10); not decisions with nothing to choose, ambiguous
answers or ACTION_CHOICE. March 2020 Fellowship block: **458,737 rows** (440 MB,
`~/dev/gemp-replays/training/fotr-2020-03.jsonl`, outside the repo: other players' games):
101,730 card-action choices (67,380 as Free Peoples), 39,805 card selections, 11,937
multiple choices, 8,073 arbitrary-card choices, 7,428 assignments, 3,643 skirmish
selections, 471 numbers. `BotTeach --train-only --steps` reads it.

**A first look at using it (not tuned):** refitting `v2-real`'s models on all of it breaks the
bot (5.3% +- 1.4 against v2-real): the types written with positives only (assignments,
selections) fit a model that says yes to everything, and assigning everything to the
Ring-bearer loses on turn 1. Refitting only the card-action models (399,317 rows) loses too:
**44.0% +- 1.8** against guarded v2-real on held-out real Fellowship block decks
(`suite-all-test`, fotr_block, 3,000 games), 34.1% +- 2.9 on `starters:test`. The same
result as the teacher labels: a per-option logistic model refit on labels about the choice,
replacing one fit on ~all self-play outcomes, does not get better (see "The linear-model
ceiling"). The data is the valuable part; using it needs a model that scores state and option
together, or the labels mixed with self-play, or imitation as an auxiliary loss.

**Trees on the human labels work.** Refit only the card-action models of `v2-real` with
trees (`BotTeach --train-only --steps card-actions.jsonl --model trees --min-steps 500`,
375,443 rows; the logistic refit above lost 44.0%): **55.2% +- 1.8** against guarded
`v2-real` on held-out real Fellowship block decks (3,000 games), 46.2% +- 3.1 on
`starters:test` (the human data is all Fellowship block). It plays more like people: self-play
on the held-out FotR decks reaches site 9 in 9.8% of games against 3.3% for `v2-real`, and
games run a median 10 turns against 8 (human decided FotR games: site 9 48%, killed 38%,
corrupted 5%). Adding the human multiple-choice labels (12,588 "another move?", 6,108
mulligans) to the trees made it worse: 44.9% +- 1.8 against the card-action-only refit --
human move decisions do not suit how the bot plays the rest of the game. Models in
`bot-models-exp/human-trees` (card actions).

**More months.** April 2020 reproduced better than March: 51.4% of 1,328,111 human decisions
(4,627 games, 1,252 to the end), 1.59 M training rows; May is processed too
(`~/dev/gemp-replays/training/fotr-2020-0{3,4,5}.jsonl`). Trees on March + April card actions
(1,683,187 rows, `-Dtrees.maxRows=600000`, ~40 minutes) -> `human-trees-2m`: 52.1% +- 1.8
against the March-only `human-trees` on held-out real FotR decks, 49.7% +- 3.1 on the
starters, site 9 in 7.6% of self-play games -- a little stronger, no more human-like.
Making TreeModel's row cap configurable changed its computed serialVersionUID and broke
loading every saved tree model; it is pinned now to the old value.

**Can it scale?** The pipeline does: ~0.9 CPU-seconds a game, and the full replays run
2020-03 .. 2022-11 at 4,000-12,000 games a month -- millions of reproduced human decisions if
other months and formats reproduce as well as this one (not measured). What limits it is the
2020-22 engine's card behaviour: each fix since ends the games that touch that card, and the
gain comes card by card (the five cards named most appear in 461 of the 1,248 first
divergences). Two cheap levers: replay later months (likely closer to today's engine; not
measured), and resync instead of stopping -- every recorded event names card ids and
blueprints, so a decision's state is still right if the divergence touched nothing the
features read. Not tried: other formats (the manifests support any; set 4+ cards add their own
differences), and reseeding the engine for random draws other than from hands.

## A cheap bot instead of search (2026-10-19)

The goal is now the bot itself, cheap to run.

**Searching only the big decisions** (`BotTeach --no-card-search`: assignments and choices searched, card actions
left to the models) costs 0.3-1 CPU-seconds a game and adds nothing: `human22-ca-as` with it beats plain `v2-real`
57.8% (2 rollouts), 56.9% (8), 56.7% (8, rollouts cut off 3 turns on) -- plain `human22-ca-as` is 58.0%. The full
search's strength is in the card actions.

**Distilling the search** (BotTeach teacher mode, base `human22-ca-as`, 8 rollouts, depth 1, `value-real`, 10% of
card-action decisions, 3,000 games of `suite-train`: 24,273 decisions, 40,463 labels, 21 minutes). Trees refit on
the human labels plus these: x1 60.7%, x10 (teacher labels repeated) **61.6% +- 1.7** against plain `v2-real`
(`human22-ca-as` 58.7% in the same run), and `distill22-x10` beats `human22-ca-as` **55.1% +- 1.7** head to head.

**How the bot uses each card** (`-DcardUse=<blueprint>|all` on BotVsBot, `CardUse`; `scripts/card_use.py` holds it
against the human rate per card from the replays). The One Ring, Answer To All Riddles (4_1): people put it on in
2.1% of 13,381 offers, mostly losing the skirmish by 3+ (where wounds would kill the Ring-bearer); the bots 0%
(`v2-real`), 1.4%, 3.2% -- the same places; none uses it when -1 down, where people do (2.8%). Across 521 cards the
gaps are elsewhere: Hand Axe (discard it for archery +1) 58% against people's 15%; Double Shot (spot an Elf archer
for archery +1) 1% against 53%; The One Ring, The Ring of Rings (9_1) 0% of 38,844 against 5.2%; site abilities
1-4% against 22-39%.

**Ability features** (card feature set 3, `AbilityFeatures`): each card's abilities -- activated, event, response,
optional trigger -- read from the card definitions, their cost types (burdens, discard self, exert, twilight...) and
effect types (strength, archery total, wounds, plays a card...) by amount, appended to set 2's card vector. Self-play
with them (`bot-train.sh --bot general --features 3 --init v2-real`, 3 x 4,000 games) ties `v2-real` (50.5% +-
1.7); the human + teacher refit on them ties `distill22-x10` (50.9%) and beats `v2-real` 63.3%. Hand Axe fell to 27%
(people 15%); Double Shot stayed at 2%.

**Why Double Shot stays at 2%** (`ScoreProbe` on the 511 human decisions where it was offered; people took it 54%):
`v2-real` ranks it first 82% of the time, `human22-ca-as` 25%, `distill22-x1` 13%, `distill22-x10` 0.4% -- though 13
of its 14 teacher labels say play it. The card-action model is a per-option yes/no fit over rows pooled from every
decision, so ten copies of the teacher labels (mostly "pass was best") move the base rate of passing, not what the
model knows about the card. Top-1 agreement with people on November card actions (in-sample for the human models):
`v2-real` 43.2%, `human22-ca-as` 64.4%, `distill22-x10` 62.2%.

**Agreement with people, held out** (`ScoreProbe <models> all`, trained on October card actions, scored on 58,899
November decisions): trees as before 64.1% (54.7% where people played a card, 82.2% where they passed), with ability
features 64.7%, with 300 trees of 64 leaves (`-Dtrees.n=300 -Dtrees.nodes=64`) **66.6%** (58.0% / 83.2%). Held-out
matches in-sample (~64%): the trees were short of capacity, not data. ScoreProbe scores the one card-action model
(AnyPhaseCardActionTrainer); the bot answers most card actions with the per-phase models first. Making the one model
answer everything (`any-phase-first` file in the model directory) plays worse: 33.9% against 40.1% for the same
October models, both against `distill22-x10`.

**Bigger trees in play** (October + November, card actions and assignments): `human22-big` (set 2) beats
`human22-ca-as` 53.2% and `distill22-x10` 48.1%; `human3-big` (set 3) 51.5% / 49.0% -- the ability features add
nothing in play.

**More months.** August and September 2022 Movie Block replayed: 2,841 games, 285,390 decisions reproduced (31-32%).
Four months' card actions and assignments (1,404,402 rows) plus the teacher labels x3, big trees, 900,000 rows a
model -> `h4m-big-x3`: **52.1% +- 1.7** against `distill22-x10`, 54.2% against `human22-big`, 64.6% against `v2-real`.
The best plain bot so far, by a little.

**Where a plain game's time goes** (JFR, 800 games of `distill22-x10`, 0.1 CPU-seconds each): the engine's modifier
and filter queries ~45%, tree predictions ~15%, `Guarded`'s game copies ~10%. Refitting was the slow part of the
loop -- 17-60 minutes a model set, ~2.7 of 8 cores busy -- so `BotTeach --train-only` now fits the models side by
side, biggest first.

**Distilling again, from the better bot.** Teacher mode with `h4m-big-x3` as base (8 rollouts, 15% of card
actions, 5,000 games of `suite-train`: 63,743 decisions, 106,891 labels, 80 minutes). Refit on the four months plus
both rounds' labels x3 (1,846,464 rows; 38 minutes with the models fit side by side) -> `h4m-d2`: **53.2% +- 1.7**
against `h4m-big-x3`, 54.3% against `distill22-x10`, **67.8%** against `v2-real`. Each round's search starts from a
better policy (rollouts and the bot that branches), so its labels are better.

**A third round plateaus.** Labels from `h4m-d2` (5,000 games, 107,717 labels) -> `h4m-d3`: 52.3% +- 1.7 against
`h4m-d2` at 4 games a matchup, **51.1% +- 1.2** at 8 -- noise; 67.7% against `v2-real`, as `h4m-d2`.

**Assignment search had been off.** BotTeach searched skirmish assignments only if its bot was a FotrStarterBot;
since main games and rollouts are guarded by default it is a Guarded, so `--assign` did nothing in every run after
that -- the human value model, the move and partial searches, the distillation teachers. No log
since has an "assignment decisions searched" line. Fixed (BotTeach unwraps the guard). The +7 points it was measured
at are from before.

**Teaching assignments.** Teacher mode now labels assignments too (`--assign --assign-teach-rate 1 --teach-rate 0`:
the model's best five legal assignments and, for the Free Peoples, none, 8 rollouts each). From `h4m-d3`, 4,000
games: 33,585 assignments taught, 97,348 labels, ~40 minutes. Refit on everything before plus these x3 (2,461,659 rows,
60 minutes) -> `h4m-d4a`: **51.6% +- 1.2** against `h4m-d3` (8 games a matchup), **70.2% +- 1.6** against `v2-real`.
The best plain bot.

**All of 2022 adds nothing.** January to November 2022 Movie Block replayed: 19,439 games, 2,023,087 human
decisions reproduced (30.7-33.5% a month). All assignment rows and 60% of the card-action rows (2,742,983; all of it
did not fit in 28 GB with the fits side by side -- `-Dtrain.threads=3` now limits them, and a failed fit is reported
instead of the muted exit that hid it) plus the four rounds of teacher labels x3, 900,000 rows a model, 60 minutes
-> `h11m-d5`: **49.7% +- 1.2** against `h4m-d4a`, 68.3% against `v2-real`. Past four months, more people's games do
not make a stronger bot; `h4m-d4a` stays the best.

**A value model from the better bot ties.** Fit on 597,689 positions of `h4m-d4a` playing `suite-train`
(`value-d4a`; held-out AUC 0.752 logistic set 2, trees 0.773): search over `h4m-d4a` with it 67.5% +- 2.3 against
plain `h4m-d4a`, with `value-real` 67.8% (assignment search working again: ~7,900 assignments searched in each). Search
is still worth ~18 points over the best plain bot, at 5.5-6 CPU-seconds a game; distillation has taken part of it.

**Cheaper search, by fewer candidates.** Searching, the bot's own choice is now always a candidate; with
`--max-candidates 2` the search weighs only it against passing. Over `h4m-d4a`, against plain `h4m-d4a`: 2
candidates 57.4% +- 2.4 at 2.2 CPU-seconds a game, 3 (one random other) 64.3% at 4.2, up to 10 (in practice all)
67.8% at 6.0. Most of the search's worth is in options the model would not have picked.

**Weighting the teacher more ties.** All four rounds of teacher labels x5 instead of x3 (3,166,497 rows) ->
`h4m-x5`: 49.4% +- 1.2 against `h4m-d4a`. With round 3 (51.1%) and all of 2022 (49.7%), the per-option trees have
stopped improving with more or heavier labels; `h4m-d4a` (70.2% against `v2-real`) is where this recipe tops out.

**The 300,000-row cap.** `AbstractTrainer` sampled every model down to 300,000 rows before TreeModel's own cap, so
every human-label refit (1.4-3.8 M rows) had been fit on 300,000 of them whatever `-Dtrees.maxRows` said. Now
`-Dtrain.maxRows`. At 900,000 rows `h4m-d4a`'s recipe ties it: 50.9% +- 1.2 (87 minutes). The rows were not the ceiling
either.

**Comparing options within a decision** (`ListwiseTreeModel`, `BotTeach --model listwise`): boosted regression trees
fit to the softmax over each decision's options (each round fits `chosen - P(option | decision)`), decisions sampled
whole; the steps are grouped into decisions as they are read (one decision's rows are written together). Only the
any-phase card-action model is fit this way (its decisions hold every option and pass). On October, held out on
November (300 trees, 64 leaves): agreement 66.9% (yes/no trees 66.6%), 59.8% where people played a card (58.0%), 80.6%
where they passed (83.2%); it passes 36.7% of the time against people's 34.1% (39.2%). Double Shot, on its 511 human
decisions: ranked first **80.8%** of the time, against 25% for the yes/no trees -- the base rate of passing is gone.

**...but it does not play better.** The full recipe of `h4m-d4a` with the any-phase model listwise (`h4m-lw`, 31
minutes), against `h4m-d4a`, 8 games a matchup: listwise answering every card action (`any-phase-first`) **45.0% +-
1.2**; the per-phase yes/no models first and listwise where they do not answer 49.7%; `h4m-d4a` with only its
any-phase model swapped for the listwise one 50.4%. The per-phase models, with their own features (the skirmishing
companion and minions, the bearer of an item), play better than one model over all card actions however it is fit,
and agreeing with people on a held-out month (66.9% against 66.6%) does not track strength. Double Shot ranked right
and passing in proportion did not make a stronger bot.

**Visibility or specialisation?** The per-phase models see a little the any-phase model did not: an item's class and
its holder, whether a card can touch anyone in the current skirmish (10 numbers, `-DanyPhase.rich`, an
`any-phase-rich` file in the model directory). And each is its own model. Listwise any-phase model answering every
card action, everything else `h4m-d4a`'s (`-Dtrain.only=AnyPhaseCardActionTrainer --base h4m-d4a`), against
`h4m-d4a`: as before 45.0%; with the 10 numbers (`d4a-lwr`) 46.3% +- 1.2; with them and one listwise model per
phase context (`-DanyPhase.perContext`: fellowship, shadow, maneuver, archery, assignment, skirmish, regroup, response,
picked from the prompt; `d4a-lwrc`, 70 minutes) **52.1% +- 1.2**. Specialisation was the gap; per phase, comparing a
decision's options against each other beats the yes/no per-phase models. `d4a-lwrc` is the best plain bot, and one
scorer per phase for every option -- play, use, pass -- is what a phase planner needs.

**Which phase the search's points come from** (`-Dsearch.phases`, card actions only, over `h4m-d4a` against plain
`h4m-d4a`, 1,600 games each; all phases with assignments and choices 67.8%): Fellowship **44.5%** -- worse than not
searching; Shadow **57.8%** at 1.3 CPU-seconds a game; skirmish 49.8% (few prompts matched); maneuver, archery,
assignment, regroup 54.3%; responses ("Choose action to play", "Optional responses") 56.1%. One turn on, the value
model misjudges Fellowship plays.

**A Shadow-phase planner judged at the end of the phase fails.** Rollouts cut where the phase they branched in ends
(`-Dsearch.phaseCut`), scored by `value-real`: 30.8% +- 2.3 against plain `d4a-lwrc` (2 or 4 rollouts alike), where
cutting one turn on gets 57.8%. Fit on outcomes, the value model rates minions in hand above minions in play mid-turn;
a Shadow phase can only be judged once its skirmishes are fought.

**Longer horizons do not fix Fellowship search.** Fellowship-only search over `d4a-lwrc` against plain `d4a-lwrc`,
rollouts cut 2 turns on: 46.3% +- 2.4 (2.5 CPU-seconds a game); 3 turns: 44.5% (3.2) -- as at 1 turn. The Free Peoples'
board lasts, so a one-turn look was the suspect; it is not the problem. More likely the noise: Fellowship decisions offer
many options of near-equal worth, and two rollouts apiece pick among them nearly at random, where the model picks as
people do. Yet the Fellowship labels help a refit: dropping them (30,348 of round 3's 107,717, and the like from the
others) from `d4a-lwrc`'s recipe -> 48.2% +- 1.2 against `d4a-lwrc`. Acted on one at a time the search's noise costs
games; averaged over a hundred thousand labels it washes out and its signal stays.

**Card use by type** (`scripts/card_use.py`; plain `d4a-lwrc` in 3,200 Movie Block games against people in 2022's
replays, share of offers taken): Shadow minions 32.0% / 31.9%, Shadow conditions 41.5% / 43.0%, Shadow possessions 56.5%
/ 49.6%, Shadow events 36.4% / 41.3%, Free Peoples companions 28.3% / 26.6%, possessions 16.4% / 17.8%, conditions
28.8% / 29.3%, events 24.8% / 30.5%, site abilities 37.2% / 26.9%. Conditions -- lasting Shadow cards a one-turn view
could undervalue -- are played as people play them; events a little less, sites more.

**Distilling from the per-phase listwise bot.** Teacher mode from `d4a-lwrc` (all phases, 8 rollouts, 15% of card
actions, 5,000 games: 108,230 labels, ~95 minutes), then the per-phase listwise any-phase model refit on the four months
plus every round's labels x3 (`-Dtrain.only=AnyPhaseCardActionTrainer`, base `d4a-lwrc`, 71 minutes) -> `d4a-lwrc-d5`:
**51.9% +- 1.2** against `d4a-lwrc`, **71.4% +- 1.6** against `v2-real`. The best plain bot.

## The bot against people, on people's games (2026-10-20)

`HumanReplay --counterfactual <bot>` (`Counterfactual`): at a sampled share of the reproduced decisions of re-created
human games, the bot is asked what it would do; where it differs from the human, both answers are played on copies of
the game (the replay's forced draws off, both decks reshuffled, the bot finishing for both players), 8 times each on
the same futures, and the deciding player's wins compared. `scripts/counterfactual_report.py` sums it by kind of
decision and by the human's skill (their 2022 Movie Block win rate, 20+ games). The continuation is the bot's, which
credits answers that suit its own play; it is still the nearest thing to the bot against people without people.

November 2022 Movie Block, `d4a-lwrc-d5`, 20% of decisions: 32,120 asked, the bot agreed with the human on 59.0%;
13,175 disagreements played out: **bot - human -0.9 +- 0.3 points**. Against strong players (60%+ wins) -1.0 +- 0.6,
middling -1.1 +- 0.4, weak -0.4 +- 0.5. By kind of decision (bot - human where they differ; net = summed over them):

| Decision | Agreed | Bot - human | Net |
|---|---|---|---|
| "Do you want to make another move?" | 69.2% | **-6.0 +- 3.3** | -19.5 |
| Free Peoples assignment | 46.7% | -2.6 +- 1.3 | -16.9 |
| Card action, "Choose action to play or Pass" (skirmishes) | 76.3% | -1.5 +- 1.2 | -12.1 |
| Reconcile: card to discard | 12.4% | -0.5 +- 0.7 | -10.2 |
| Starting fellowship | 36.9% | -1.1 +- 1.1 | -8.5 |
| Choose cards to wound | 31.6% | -3.2 +- 2.8 | -5.8 |
| Choose next skirmish to resolve | 48.3% | -1.5 +- 1.2 | -5.4 |
| Card action, Shadow phase | 59.0% | +0.4 +- 0.8 | +6.1 |
| Card action, Fellowship phase | 61.9% | +0.3 +- 0.5 | +6.5 |

By type: card selections -0.8 (net -41.6), choices -3.2 (-28.1), assignments -2.4, card actions -0.3. The card
actions -- where the human labels, search labels and listwise fits went -- are at people's level; what loses is what
was never fit to people. "Move again?": in 298 of the 323 disagreements the human moved and the bot would have
stopped, and moving was worth 5.6 points; the bot said yes in 5 of 727 agreements. People race; the bot does not.

**Fixing the worst one.** `AnotherMoveTrainer` refit as trees on the 37,454 human "another move?" rows of August to
November (`-Dtrain.only=AnotherMoveTrainer`, base `d4a-lwrc-d5`) -> `d5-move`: **52.7% +- 1.2** against
`d4a-lwrc-d5`. The Free Peoples assignment model fit listwise (decisions grouped, human + teacher labels): 49.7%, a
tie; both together 52.3%. `d5-move` is the best plain bot.

**Card selections from people.** The card-selection and arbitrary-card models (which companion to exert or wound,
skirmish order, reconcile discard, starting fellowship, sanctuary heals, items to attach...) had only ever been fit to
self-play. The human labels record the cards not chosen as well (`CardSelectionAction`); six models used them as
negatives, the rest skip them, rightly for self-play outcomes, where an unchosen card's worth is unknown.
`-Dtrain.notChosen` uses them for all. Refit as trees on August-November's 188,995 human selection rows (13 models,
2,600-40,000 steps each; `-Dtrain.only=...`, base `d5-move`) -> `d5-move-sel`: **56.1% +- 1.2** against `d5-move`.
The biggest step since the human assignments.

**Against people again, after.** October 2022 (in the selection models' training months -- flattering to them),
10% of decisions, before and after the two fixes:

| | `d4a-lwrc-d5` | `d5-move-sel` |
|---|---|---|
| agreed with the human | 59.0% | **69.5%** |
| bot - human where they differ | -1.1 +- 0.4 | **-0.6 +- 0.5** |
| card selections | -0.9 (agreed 32.7%) | +0.3 (64.4%) |
| choices | -3.4 | -1.4 |
| against strong players | -1.7 +- 0.8 | -1.1 +- 1.0 |
| summed over the disagreements | -79 | -32 |
| against `v2-real` | 71.4% | **78.6% +- 1.4** |

What is left: card actions at "Choose action to play or Pass" (skirmishes, mostly) -2.7 +- 2.0 -- that prompt names
no phase, so the per-phase model sent it to the catch-all (`-DanyPhase.byPhase` now picks by the state's phase
one-hot); "Choose cards from deck" -11.1 +- 6.0, agreeing 14% -- no model answered it, the fallback picked at random
(`CardFromDeckTrainer`, optional); Free Peoples assignments -1.6; mulligans -2.7.

**Ten months, July held out.** "Move again?", the 13 selection models and the new card-from-deck model refit on
January-June and August-November (634,246 rows: reconcile 112,648, another move 105,500, starting fellowship 80,118 ...
card from deck 9,542; 17 minutes) -> `sel10`: 51.4% +- 1.2 against `d5-move-sel`.

**Picking the card-action model by the game's phase ties.** The per-phase listwise any-phase model with the phase
read from the state (`-DanyPhase.byPhase`, so skirmish prompts get their own), refit over `sel10` (67 minutes) ->
`sel10-ph`: 49.3% +- 1.2 against `sel10`. The prompt-picked models stay.

**Held out: July 2022.** No model above was fit on July. 20% of its reproduced decisions, before (`d4a-lwrc-d5`)
and after ("move again?", selections, card-from-deck: `sel10`):

| | `d4a-lwrc-d5` | `sel10` |
|---|---|---|
| asked / agreed with the human | 23,875 / 56.7% | 23,927 / **63.0%** |
| bot - human where they differ | -0.8 +- 0.3 | -0.8 +- 0.4 |
| summed over the disagreements | -85 | **-65** |
| card selections (agreed) | -0.6 (30.7%) | -0.6 (46.9%) |
| arbitrary cards (deck search, starting fellowship) | -1.1 (40.3%) | **+0.2** (75.9%) |
| choices | -2.4 | -2.7 |
| strong / middling / weak players | -1.2 / -0.9 / -0.6 | -1.0 / -1.2 / -0.4 |

The fixes make the bot answer as people do far more often; where it still differs it is about as far behind as
before, so the total lost shrinks by about a quarter, not to nothing. October, in the selection models' training
months, flattered them (agreement 69.5%, -0.6). Left, by net: skirmish card actions ("Choose action to play or Pass")
-1.9 +- 1.5; Fellowship card actions -0.5 (frequent); reconcile discards (agreeing 18.9%) -0.5; "Choose action to
perform" -4.0 +- 3.2; Free Peoples assignments -1.2; exertion choices -3.2 +- 2.7.

**A card's choice of costs.** Multiple choices no dedicated model answers -- "Discard your hand" or "Add 2 burdens",
"Make Gollum strength +3" or "Add a burden", "Add 2 burdens" or "Add 2 threats" -- were answered at random
(`FotrStarterBot` falls back to the random bot): -4.0 +- 3.2 against people in July. `GenericChoiceTrainer`
(optional): the state and words from each option's text (burden, threat, discard, hand, exert, wound, heal, add,
remove, the number...), fit listwise on 67,513 human choice rows of ten months -> `sel10-gc`: 51.0% +- 1.2 against
`sel10`. Rare in a game, so a small effect on the result, but no longer a coin toss between a card's costs.

**Another teacher round ties.** Teacher mode from `sel10` with assignments taught at every decision (stopped at the
2-hour limit after ~1,500 games: 68,033 card-action and 92,225 assignment labels), then the per-phase card-action model
and the Free Peoples assignment model refit with every round's labels (75 minutes) -> `sel10-gc-d6`: 50.0% +- 1.2
against `sel10-gc`.

**Where the night ended.** `sel10-gc`: **63.0% +- 1.7** against `d4a-lwrc-d5` (the best before the counterfactual
check), **78.9% +- 1.4** against `v2-real`. Built from `d4a-lwrc-d5` by fitting to people what had never been: "move
again?", the card-selection and arbitrary-card models, a model for deck searches, and one for a card's choice of
costs.

## Skirmish plays: what a card does, found by doing it (2026-10-21)

**Where the bot loses skirmishes to people.** July 2022 (held out), `sel10-gc`, skirmish action prompts only
(`--cf-only "play or Pass"`, 60% of them): 7,442 asked, the bot agreed on 75.4%; 1,829 disagreements played out. The
rows now carry the side, what each answer did and the skirmish margin. Nearly all the loss is passing where the human
played:

| where they differ | n | bot - human | net |
|---|---|---|---|
| Shadow: human plays, bot passes | 508 | **-3.7 +- 1.7** | -18.9 |
| Free Peoples: human plays, bot passes | 814 | -1.7 +- 1.3 | -13.6 |
| Free Peoples: different card | 224 | -1.7 +- 2.3 | -3.8 |
| Free Peoples: human passes, bot plays | 169 | +3.0 +- 2.8 | +5.1 |

What people played: abilities more than events -- Úlairë Enquëa healing itself for a burden (53), Advance Marauder,
Anduin Banks, They Stole It, Morgul Brute; Glorfindel, Círdan and Sméagol exerting for an effect. And Shadow passed
when already winning by 4 or more (-3.7, 191), where people pushed on for overwhelm, damage or a burden. "Choose
action to play or Pass" is only ever the skirmish prompt (`SkirmishActionProcedureAction`), so the per-context model
had been scoring it in its catch-all slot from the card and the skirmish as it stood, never what the card would change.

**`EffectProbe`.** At a skirmish prompt each option is given on a copy of the game (~170 us); what it asks on the way --
a target, a choice of cost -- is answered by the bots, response windows are passed, until the next skirmish prompt.
Twenty numbers from the decider's side, before against after: the margin and its change, the skirmish's result
(`ResolveSkirmishEffect.getUpcomingResult`, overwhelm either way) and its change, damage bonus, burdens, threats and
twilight signed by whom they hurt, hand, wounds on each side, characters and cards in play on each side, the
Ring-bearer's resistance, whether the skirmish or the game ended. Pass is "nothing changes". Read off people's
decisions it gets cards right: Úlairë Enquëa (enduring) -1 wound, -2 margin, +1 burden; Valor +3 margin and a lost
skirmish won.

**Fit to people, with and without it.** `HumanReplay --steps-only "^Choose action to play or Pass$" --probe-bot
safe@bot-models-exp/sel10-gc`: probed labels for every option of every reproduced skirmish decision, ten months (July
held out), ~3 minutes a month, 574,617 rows, none failed. Only the skirmish slot of `sel10-gc`'s per-context model
refit (`-DanyPhase.refitSkirmishFrom=<model>`, listwise, 300 trees x 64 nodes, ~28 minutes), every other phase as
it was; against `sel10-gc`, 8 games a matchup:

| skirmish slot | vs `sel10-gc` |
|---|---|
| people, ten months, no probe (`sel10-noprobe`) | 46.8% +- 1.2 |
| people, ten months, with the probe (`sel10-probe`) | **53.1% +- 1.2** |

The same labels, so the probe is worth ~6 points; people's skirmishes alone lose ~3 to the old slot's mix of four
months and the teacher's labels, which the refit dropped. A `skirmish-probe` file in the model directory turns it on.

**Against people again, on held-out July** (the same 60% of skirmish prompts; the sampling is seeded by game, so the
same decisions):

| | `sel10-gc` | `sel10-probe` |
|---|---|---|
| agrees with the human | 75.4% | **80.6%** |
| Shadow agrees | 67.2% | 76.0% |
| disagreements, bot - human | -1.8 +- 0.9 | -1.3 +- 1.0 |
| summed over them | -32.9 | **-18.8** |

What is left is mostly the same: Shadow passing where people play (339, -3.7 +- 2.2, -12.4), Free Peoples passing
(634, -1.3 +- 1.5, -8.2). The run took longer: every bot in every play-out now probes its skirmish options.

**The teacher's labels add nothing on top.** Teacher mode from `sel10-probe` searching every skirmish prompt and nothing
else (`-Dsearch.phases=choose` -- only the skirmish prompt among card-action prompts has the word; 8 rollouts, depth 1,
`value-real`; stopped at the 2-hour limit after ~2,260 games: 103,072 probed labels), then the skirmish slot refit on
people's labels plus the teacher's x3 (883,833 rows, 47 minutes) -> `sel10-probe-t`: 51.4% +- 1.2 against
`sel10-probe`, 53.0% +- 1.2 against `sel10-gc` (where `sel10-probe` has 53.1%). `sel10-probe`, from people alone,
stays.

**Cost.** Plain bots, 1,584 games on the test suite: neither probing 0.16 CPU-seconds a game, both probing 0.23 -- about
0.035 a bot a game, against 1.3 for the cheapest search that paid. The probe needs a `GameCopier` wherever the bot
runs (`EffectProbe.FORK`; without one the numbers are zeros and the skirmish model is blind to them), so the server
would need one too.

**Every other phase: no gain.** The probe now runs at any card-action prompt (it stops at the next card-action prompt
that is not "Optional responses"; outside a skirmish there is no margin or result) and gives two more numbers, the
change in each side's total character strength, for pumps that last until regroup -- 22 in all; a `probe-contexts`
file names the contexts whose options carry them (a `skirmish-probe` model still reads the first 20). People's
labels for every card-action prompt, ten months (July held out), ~3.5 minutes a month, 3,439,277 rows. Each context
refit from them alone (`-DanyPhase.refitFrom=<model> -DanyPhase.refitContexts=...`, fit side by side; Fellowship and
Shadow 64 minutes, the other six 38), then swapped into `sel10-probe` one at a time (`AnyPhaseCardActionTrainer` main:
`<base.model> <donor.model> <contexts> <out.model>`, no refit) and matched against it:

| context refit with the probe | vs `sel10-probe` |
|---|---|
| Fellowship | 49.9% +- 1.2 |
| Shadow | 49.3% |
| Fellowship and Shadow (0.38 CPU-seconds a game) | 48.6% |
| maneuver | 50.0% |
| archery | 50.0% |
| assignment | 49.9% |
| regroup | 49.3% |
| responses | 48.4% |
| maneuver, archery, assignment, regroup, responses | 47.5% |
| skirmish, 22 numbers instead of 20 | 49.6% |

The probe pays where a play's worth shows within the window: the skirmish is resolved a pass or two later. A
maneuver pump pays in a skirmish the probe does not reach, a Fellowship play over turns, and a response's worth is
what it prevents, which on the copy has not happened yet. People's labels with the probe do match the old contexts,
which had the teacher's labels too.

**But the probe does carry the Shadow phase.** The same labels refit without it (`canp-fs`, 56 minutes), swapped in
the same way: Fellowship 49.3% +- 1.2 (49.9% with the probe -- nothing), Shadow **46.6%** (49.3% with it). As in the
skirmish, people's labels alone lose ~3 points to the old context, which had the teacher's too, and the probe wins
them back; the Shadow player's plays -- minions, conditions -- show what they cost and add at once.

**Nor do the teacher's Shadow labels, or the hand and deck.** Teacher mode from `sel10-probe` searching only Shadow
prompts (`-Dsearch.phases=shadow`; stopped at the 2-hour limit after ~1,000 games: 77,988 probed labels), the Shadow
context refit on people's labels plus those x3 (43 minutes): 49.7% +- 1.2 against `sel10-probe`.

One hand holds both sides' cards, so a Shadow card played is a slot for a Free Peoples card at reconcile, and a card
held may be the only one of its kind (the user's point). The probe now also gives other copies of the played card in
hand, the hand's Free Peoples and Shadow cards after the play, and the draw deck's Free Peoples and Shadow cards left
(27 numbers; `length=27` in `probe-contexts`, `-DanyPhase.probeLength`). A player knows their own deck, but a
re-created human game knows only the deck cards that were seen -- the ones drawn later, so counting them would leak
the future. Every GEMP format makes a draw deck half and half (`validateShadowFPCount`), so the deck is counted from
the other side: each side's half less that side's cards out of the deck. Checked against the real deck in 792 bot
games (`PROBE_CHECK=1`): 23 of ~30,000 counts one Free Peoples card off, mid-skirmish. Fellowship and Shadow refit with
the 27 numbers (69 minutes), swapped into `sel10-probe` one at a time: Fellowship 49.8% +- 1.2 (49.9% with 22),
Shadow 48.8% (49.3%). The state already has the hand by side, minions and skirmish events; whether to play a card now
does not turn on the rest, as far as 6,336 games can tell. Where hand management is the whole decision is reconcile --
which card to discard before drawing up -- and there the bot agrees with people 18.9% of the time (July, 1,827 asked;
-0.5 +- 0.9 a disagreement, -7.2 summed).

## Reconcile: keeping the hand is an option (2026-10-22)

**The bot always discarded.** At reconcile a player may discard one card, then draws up to the hand size
(`PlayerReconcilesAction`). `ReconcileTrainer`, like every card-selection answerer, returned its `max` best-scored
cards -- one -- so the bot cycled a card every time, never keeping its hand. People keep it 48% of the time (54,045 of
112,648 reconciles in ten months of 2022's Movie Block games): 13% discard with one card in hand, 43% with four, 67%
with eight; 6,907 of their discards (12%) were dead cards.

**`ReconcileChoiceTrainer`**: "keep everything" beside each card, fit listwise on people's reconciles, with numbers
only the live game gives, written with the label (`CardSelectionAction`'s options): the card's other copies in hand,
whether it is dead (unique, with a copy already in play or in the dead pile), how many cards the answer draws, the
draw deck's Free Peoples and Shadow cards left, and the hand's after. Optional in a model directory; ten months (July
held out), 112,648 decisions, 33 minutes.

**Taking the likeliest single option keeps too much.** Played that way (`sel10-rec`): 45.8% +- 1.2 against
`sel10-probe`. On July's reconciles it kept 84% of the time where people kept 53% -- keeping is one option against seven
cards that share the rest, so it out-scored each card even when discarding something was likelier. Kept only when
keeping outweighs all the discards together (the options' softmax shares, from the listwise model's logistic
outputs): **50.9% +- 1.2**, then 50.3% +- 0.9 over twice the games -- level with always discarding. Against people, on
July (half the reconciles, the same decisions for both):

| | `sel10-probe` (always discards) | `sel10-rec` |
|---|---|---|
| agrees with the human | 19.7% | **49.6%** |
| keeps the hand | 0% | 45.3% (people 53.4%) |
| disagreements, bot - human | -0.9 +- 0.6 | +0.1 +- 0.7 |

As strong against the bot, closer to people and level with them where it differs: `sel10-rec` is the bot to use.

**The same rule for card actions does nothing.** Pass only if passing outweighs every play together (`pass-by-mass` in
the model directory), over `sel10-probe`: 49.1% +- 1.2; with the reconcile model too, 49.7%. Pass, unlike keeping, is
chosen in proportion already: the skirmish passivity is in the scores, not in how one is picked from them.

## Two scores: strength and human-likeness (2026-10-22)

**Human-likeness.** Win rate alone would have dropped the reconcile model, which ties in strength and chooses as people
do far more often. `HumanReplay --counterfactual <bot> --cf-rollouts 0` only asks: at each sampled decision of the
re-created games, did the bot choose as the human did (`same()`: the same card and action, pairings, cards)? No
play-outs, so ~3 minutes for 30% of July 2022's decisions (36,424; the sampling is seeded by game, so every bot is asked
the same ones). `scripts/human_likeness.py name=file ...` gives each kind's agreement, over all decisions (Fellowship
and Shadow plays dominate) and the mean over kinds (a rare decision counts once). Changes are judged on both: kept if
no weaker (within a standard error) and more human-like, or clearly stronger (two standard errors) and no less
human-like.

| | all decisions | mean over 29 kinds |
|---|---|---|
| `v2-real` | 43.6% | 43.1% |
| `sel10-gc` | 63.4% | 62.3% |
| `sel10-probe` | 63.9% | 62.4% |
| `sel10-rec` | 66.1% | 63.5% |
| `sel10-c` (below) | **66.5%** | **63.8%** |

## The three gaps left against people (2026-10-22)

From July's counterfactual: Free Peoples assignments (45% agreement, -1.2 a disagreement), the character chosen to exert
(-3.2 +- 2.7), Shadow passing in skirmishes. One labelling pass over the ten training months wrote all three
(`--steps-only "^Assign minions|^Choose cards to exert|^Choose action to play or Pass$"`, ~5 minutes a month, from a
snapshot of the classes: a recompile empties `target/classes` under a running job).

**Assignments: the model saw printed strengths.** `CardFeatures.getAssignmentFeatures` scored each candidate from the
cards' printed strength -- no weapon, no site or condition bonus, no vitality left, no damage. `AssignmentProbe` reads
the skirmishes an assignment sets up from the board as it is (the engine's strength, vitality, damage keyword and
overwhelm multiplier, with the assignments already made): won, lost, overwhelmed, companions and minions that would die,
the Ring-bearer losing or dying, the tightest and total margin, and what is left for the Shadow player -- minions
unassigned, their strength, the characters still free and how badly the weakest is outmatched. 15 numbers, written
with every assignment label (people's and 12 legal others), read where an `assign-probe` file names the side. The Free
Peoples model refit on 456,272 rows (9 minutes): **52.6% +- 1.2** against `sel10-rec`; the same labels without the
probe 50.1%. Agreement with people on assignments 45.1% -> **55.1%**.

**Exerts: in a skirmish the bot exerted whoever was fighting.** Any one-of card selection during a skirmish went to a
fixed rule -- the character in the skirmish, or at random -- before any model; for an exert cost that is the companion
the cost weakens most. Asking the models instead for every skirmish selection (`no-skirmish-rule`): 48.7% -- for pumps
and wounds the rule is right. `ExertChoiceTrainer` takes one-of "Choose cards to exert" (99% of them) first, listwise,
with each candidate's side, vitality before and after (one on 1 is never offered, but one left on 1 pays no more exert
costs and dies to the next wound), last exert, Ring-bearer, fighting now or assigned later, strength, wounds: 50.0%
+- 1.2, exert agreement 65.3% -> 66.2%.

**Shadow skirmish plays: no gain from a value number.** The probe gives an outcome-fit value model's chance of winning
after the play and its change (`value-real`, a `probe-value.model` in the model directory, `--probe-value`; 29
numbers): the skirmish context refit with them 49.4% +- 1.2, agreement 81.1% (81.2%); with the 27 numbers before it
49.5%.

**Going first, as people do, loses.** "Choose one" -- Go first / Go second, after the bid -- was answered "Go second"
every time, by every bot (11.0% agreement); people go first 90.6% of the time (17,931 decisions). `GoFirstTrainer`
refit on them: 47.8% +- 1.2 -- and the player going first won exactly that, 47.8% of the 6,335 games. Between these bots
going second is worth ~2 points, the reverse of what people choose; something in the bots' first turns, not the seat
choice, is the thing to look at. Not adopted.

**Together: `sel10-c`** = `sel10-rec` with the probed Free Peoples assignment model and `ExertChoiceTrainer`: **52.5% +-
0.9** against `sel10-rec` (16 games a matchup), **80.8% +- 1.4** against `v2-real`, agreement with people 66.5%. The best
bot.

## Fixed rules and random answers, replaced (2026-10-22)

What still answered without a model, in 1,582 `sel10-c` games: a fixed rule for one-of skirmish selections (kept, above),
the `Guarded` wrapper's three corruption rules, "how many to spot" (the most -- always right), Shadows-era site choice
(not in Movie Block), two hard-coded multiple choices now behind `GenericChoiceTrainer` and never reached, and ~2.7
random answers a bot a game: putting cards on top of or beneath the deck (3.8 a game for the two bots), number prompts
("how many times to heal" with Elrond, Herald to Gil-galad; X; how many times to exert Gandalf; tokens, twilight,
threats), a few arbitrary picks, and the order of simultaneous required triggers. The burden bid is a rule too: people's
overall rates drawn at random, whatever the game.

**The `Guarded` wrapper is not needed any more.** Added when the models corrupted their own Ring-bearer with burden
costs (72% of games between the most-played real decks). `sel10-c` without it (`general@`) against itself with it
(`safe@`): **50.9% +- 1.2**; corruption endings rise from ~10% to 13.2% of games (people's: 18%), and agreement with
people 66.5% -> 66.6% (skirmish plays, responses, maneuver plays, discards from hand -- where it vetoed). It never was
in the server's bot (`BotService` does not wrap); matches run `general@` from here.

**Number prompts: `NumberChoiceTrainer`.** Each value from min to max (at most 10) an option, listwise, with the
prompt's words and the value against the range; fit on people's 9,107 number decisions (July held out). With a
`number-bid` file it takes the burden bid as well. Against unwrapped `sel10-c`: 50.4% +- 1.2, with the bid 50.7%.
Agreement on July: Elrond's heal count 0.0% -> **98.6%** (people heal as often as allowed), X 38.8% -> 65.3%, the bid
89.3% (people's rates drawn at random) -> 100%.

**Mulligan from people.** `MulliganTrainer` was fit on bot games and agreed with people 65.4% for every bot since
`v2-real`; refit on people's 69,706 mulligan rows (July held out): 50.6% +- 1.2, agreement **77.6%**.

**`sel10-d`** = `sel10-c` with both, the bid included: **52.2% +- 0.9** against `sel10-c` (each alone was within noise;
together they add up), **82.6% +- 1.3** against `v2-real`; agreement with people **67.1%** over all decisions (66.6%),
**67.0%** as the mean over 35 kinds (63.7%). The best bot.

**Deck order has no labels from people.** HumanReplay does not reproduce the put-on-top choices, so the teacher gives
them: `--deck-order-teach-rate` branches "Choose card to put on top of deck" / "beneath draw deck" over the distinct
cards, and `-Dteach.pickValues=<file>` writes each decision's best and worst value -- whether the order matters at all.
From `sel10-d`, 1,500 games on the training decks (8 rollouts, a turn on, `value-real`): only 551 of these prompts
offered two different cards, 0.4 a game -- the 3.8 random answers a game were nearly all one card, or copies of one.
Of those, every option scored the same in 95% (top of deck, 452) and 98% (beneath, 99); best against worst 0.002 on
average, none 0.25 apart. Within a turn, and as the value model reads a hand, the order does not matter; left at random.
The order of simultaneous required triggers (`ACTION_CHOICE`) is the other random answer left; neither people's
replays (`TrainingSteps` skips them) nor the teacher label it yet.

## Against people again, and the server (2026-10-23)

**`sel10-d` on July 2022, played out** (10% of decisions, 8 play-outs; rows now carry the turn and phase,
`scripts/counterfactual_turns.py`): 11,939 asked, agreed 67.7%; where it differed, -0.7 +- 0.5 points a time, about as
`sel10` (-0.8), on far fewer disagreements. No kind is clearly behind any more -- skirmish plays -4.2 summed, archery
-3.6, Fellowship -3.5, Free Peoples assignments -3.1, every one within about an interval of nothing. Not the early
turns: turn 1 Free Peoples -0.0, Shadow -0.6; the most is Free Peoples decisions from turn 5 on (-10.6, -1.2 +- 1.1).

**Going first: people win with it, the bots lose with it.** In 10,606 people's 2022 Movie Block games (not conceded)
the player going first won **54.2%**; between the bots, 47.8%. The race is the likely reason -- going first is moving
first, and people end 37% of their decided games surviving site 9 to the bots' 22%.

**"Move again?" against people: moving looks better either way.** July's 4,166 move decisions, all of them (`--cf-only
"another move" --cf-rate 1`): where the human moved and the bot would have stopped, the bot's answer did 11.1 +- 3.0
points worse (turns 1-2, 303); where the human stopped and the bot would have moved, 12.9 +- 2.9 better (232) -- moving
won by 10-13 points whoever chose it. **But not between the bots.** A `move-threshold` file sets where
`AnotherMoveTrainer` says yes (0.5 by default): 0.35 -> 50.4% +- 1.2 against `sel10-d`, 0.2 -> **47.6%**. The play-outs
are the bot's, for both sides; a Shadow side that does not punish a fellowship moving on makes moving look good. The
counterfactual's verdicts are only as good as the bot finishing the games.

**The server plays a model directory as the harness does** (a subagent, in a worktree): `-Dbot.models=<dir>` makes
`BotService` build every bot as `general@<dir>`, read by `ModelDirectory.load` (shared with `BotVsBot.loadModels`:
same flags, contexts, models, byte for byte, over eleven directories). Setting `EffectProbe.FORK` was not enough:
every copy of a real server game failed -- `LotroGameMediator` gives each game a `ProductLibraryPackOpener`, whose
Semaphore the copier would not copy -- so every probe came back zeros; `GameCopier` now shares the pack opener, and
re-shares the library after an admin card reload (843 of 843 copies failed before). In 150 real mediator games:
21,420 copies, none failed (383 us), 7,302 probes all non-zero, the longest bot decision 464 ms.

**Skirmish order and character picks, seen as the board stands.** `SkirmishOrderTrainer` saw printed strengths and
learned from the chosen skirmish alone -- from people's decisions all chosen, nothing to tell the options apart (it
agreed with people 47.7%, below the self-play bot's 53.6%). `SkirmishOrderChoiceTrainer` compares every skirmish still
to fight, listwise: live strengths, margin, won, overwhelmed, who would die, the Ring-bearer, vitality, damage.
`CharacterChoiceTrainer` takes one-of archery-wound, wound and heal picks with the exert model's character numbers,
the prompt, and vitality after; asked before the skirmish rule (with a `character-outside-skirmish` file, only outside
skirmishes). One labelling pass (31,149 skirmish orders, 51,271 character picks). Against `sel10-d`: skirmish order
50.3% +- 1.2, agreement 47.7% -> **60.5%**; character picks 50.6% (outside skirmishes only 50.8%), heals 63.5% ->
**72.4%**, wounds 66.9% -> 69.9%.

**`sel10-e`** = `sel10-d` with both: **51.7% +- 0.9** against `sel10-d`, **83.6% +- 1.3** against `v2-real`; agreement
with people 67.4% (67.1%), mean over kinds 67.8% (67.0%). The best bot.

Not flaws, checked: the arbitrary-card answerers never pass, but people do not either -- the starting fellowship
"press DONE" with a character still affordable 106 times in 80,118, deck searches and discard picks take the most
allowed nearly always.

**Trigger order does not matter either.** `--trigger-order-teach-rate 1` from `sel10-e`, 1,000 games: 2,260 "Required
responses" orderings (2 a game), every order scored the same in 94%, best against worst 0.002 on average, none 0.25
apart. Left at random -- the last random answer, and like deck order, nothing in it.

**Card by card, the gaps are not losses.** The card-use audit (`sel10-e` against itself on the Movie Block test decks,
against people in October and November) has the bot using The One Ring (9_1) on 0.2% of offers to people's 5.2%, and
Saved From the Fire -- a companion to the dead pile for three cards of its culture -- on 0.5% to 33.5%; and playing
fewer Free Peoples cards overall (companions 20.6% to 26.6%, events 21.1% to 30.5%). Every July decision offering one of
the two (`--cf-offer <regex>`, all of them): with the Ring, 11,138 asked, no loss anywhere -- where the human used it and
the bot did not, -0.5 +- 3.3; Saved From the Fire, 324 asked, where the human played it the bot's other answer did
**+6.8 +- 5.3** better (88). Bot games and people's differ in where a card is offered; what matters is what an answer
does from the same position, and there these do not cost games.

**How the seats win** (BotVsBot now splits the endings by whether the winner went first). People, 7,109 Movie Block
games of 2022 not conceded (the summaries' WinReasons): surviving site 9 is won by the player who went first 67.8% of the
time, a Ring-bearer killed 47.6%, corrupted 41.3%. `sel10-e` against itself on the Movie Block test decks, 3,200 games:
going first won 49.8% (people 54.2%; the 47.8% earlier was on the mixed suite); site 9 65.8% by the first player, killed
43.3%, corrupted 45.8% -- the same shape. What differs is the mix: the bots' games end with a Ring-bearer killed 60% of
the time (people 39%), at site 9 27% (19%), corrupted 12% (18%). The bots' Shadow side kills Ring-bearers far more than
their Free Peoples side prevents -- with the audit's fewer companions played (20.6% of offers against 26.6%) a likely
part of it, though the counterfactual, played out by the bot itself, does not mark those plays as losses. Not
adopted: the probe on Shadow assignments (6,788 decisions with a choice; 49.5% +- 1.2, agreement unchanged).
From the same positions it does not hold companions back: in July's Fellowship decisions the human played a
companion and the bot passed 12 times (-2.1 +- 12.7), and played a companion where the human did in 293 more -- the
audit's gap is in the games the bots get into, not in passing companions up. Why bot Ring-bearers die so much more
often than people's is the open question.

**Who puts the minions on the Ring-bearer** (`BotDeaths` now records every assignment answered and every defender
action offered). `sel10-e` against itself on the Movie Block test decks, 800 games, 450 lost to a dead Ring-bearer, 377
of them in a skirmish (101 in the fierce round):

- the Free Peoples bot assigned the minions it died to itself in 237, the Shadow player in 47, both in 93;
- at that turn's Free Peoples assignment, other characters were left with no minion in 130 (one in 38, two in 36,
  three or more in 56) -- the minion could have gone elsewhere -- and every character already had one, with no minion
  left over, in 126: the Ring-bearer had to take one;
- a card action granting defender was offered to the Free Peoples player that turn in 36 (used in 21).

Against people, at the same positions -- July 2022's 4,401 Free Peoples assignments with the Ring-bearer and another
character free (counterfactual rows now carry the Ring-bearer and the free characters): people put a minion on their
Ring-bearer 9.6% of the time, 6.6% with another character idle; `sel10-e` 6.9% and 3.7% -- more careful than people where
people stood. In its own games it does so 14.4% and 8.3% (10,112 assignments). So the bot's own games keep reaching
positions where the Ring-bearer takes a minion -- 166 of the deaths with no companion left at all -- more than a habit of
assigning it; the 130 with a character idle are the cases to judge one by one (a search over those assignments would
say whether the idle companion was the better choice).

**The idle companion was not the better choice.** `BotTeach --rb-assign-check` (from `sel10-e`, 1,500 games on the
training decks, 16 play-outs a turn on, `value-real`): at every Free Peoples assignment where the bot put a minion on
its Ring-bearer with another character idle (1,191), its answer against the Ring-bearer's minions moved onto each idle
character where legal. The best alternative minus the bot's answer: **+0.004 +- 0.007** in win chance -- better by two
play-outs in sixteen 6% of the time, worse 6%, within that 88%; flat early, mid and late. Those assignments are not a
habit to correct.

**Where the extra companions die.** Companion deaths (not a Ring-bearer) counted alike from people's recordings (the
manifests' event streams, 19,439 Movie Block games of 2022, concessions included) and from `BotDeaths` (800 games):

| per game | bots (10.0 turns) | people (8.7 turns) |
|---|---|---|
| companions killed | **3.25** | 2.42 |
| in a skirmish | 1.91 | 1.25 |
| in the fierce round | **0.92** | 0.49 |
| maneuver / archery / Fellowship phase | 0.28 / 0.05 / 0.02 | 0.28 / 0.11 / 0.23 |
| skirmishes, normal / fierce | 17.25 / 4.45 | 14.5 / 2.95 |
| deaths per skirmish, normal / fierce | **0.112 / 0.216** | 0.086 / 0.166 |

As many skirmishes a turn (1.73 to 1.67), a few more of them fierce (0.45 to 0.34 a turn), and each about 30% deadlier
for the Free Peoples -- normal and fierce alike. People's Fellowship-phase deaths are their own sacrifices (Saved From
the Fire and the like), which the bots all but never make. Both seats are the bot, so this does not say which side is
off: a Free Peoples side losing skirmishes it should hold, or a Shadow side making them deadlier than people's do.

**Which side: the Free Peoples.** `HumanReplay --cf-deaths --cf-phases ASSIGNMENT,SKIRMISH` (`sel10-e`, July, 60% of
the decisions in those phases, the fierce round included): where the bot differs from the human, both answers played on
only to the end of the turn (8 times, the bot finishing for both, the same futures), counting the Free Peoples player's
companions killed and its Ring-bearer (`scripts/counterfactual_deaths.py`). 14,722 asked, 4,037 differing:

| | differing | companions killed, bot - human | Ring-bearer |
|---|---|---|---|
| Free Peoples decisions | 3,313 | **+0.024 +- 0.013** | +0.002 +- 0.005 |
| -- assignments | 1,264 | +0.027 +- 0.025 | |
| -- skirmish plays | 992 | +0.017 +- 0.023 | |
| -- which skirmish next | 519 | +0.025 +- 0.024 | |
| Shadow decisions | 724 | **-0.069 +- 0.025** | -0.003 +- 0.010 |
| -- skirmish plays | 452 | -0.073 +- 0.035 | |

The bots' Free Peoples choices cost a few more companions than people's, spread over assignments, skirmish plays and
skirmish order with none standing out; their Shadow choices kill *fewer* than people's -- the skirmish passivity again.
Bot games are deadlier than people's because both seats are the bot: the Free Peoples side's small losses compound
over a game, and nothing like a human Shadow player is there to show the gap the other way.

## Beyond Movie Block (2026-10-23)

Everything since the 2022 replays was fit and judged on Movie Block (with Expanded in the match suites). By format,
`suite-all-test.txt` split (`suite-by-<format>.txt`), `sel10-e` against `v2-real`:

| format | `sel10-e` vs `v2-real` | random answers a game, `sel10-e` / `v2-real` |
|---|---|---|
| Movie Block | **89.2% +- 2.0** | 1.5 / 2.3 |
| King block | 83.4% +- 4.1 | 1.6 / 2.2 |
| Towers block | 82.4% +- 3.2 | 0.2 / 1.0 |
| Expanded | 77.7% +- 3.2 | 0.9 / 2.2 |
| Fellowship block | 77.1% +- 2.4 | 0.2 / 0.7 |

Against people, on March 2020's Fellowship block games (30% of decisions, 50,005): `sel10-e` agrees 61.7% (`v2-real`
45.8%), 63.6% as the mean over kinds -- against 67.4% / 67.8% on July 2022's Movie Block. The gap is in the phase plays,
Fellowship 52.5% (Movie Block 63.0%) and Shadow 54.4% (58.2%); the decisions fit with game-state numbers -- skirmish
plays 81.8%, skirmish order 63.9%, wounds 70.3%, Elrond's heal count 98.4% -- carry over. What was learned holds outside
the format it was learned in; Fellowship-block replays would be the place to add data if that format matters.

## A teacher for the Shadow side's skirmishes: companions killed (2026-10-23)

The bots' Shadow skirmish answers killed 0.069 fewer Free Peoples companions than people's where they differed, mostly
by passing. `HumanReplay --deaths-teach <file>`: at every Shadow skirmish action prompt of people's games, each option
(pass and every play) played to the end of the turn 4 times by `sel10-e`, scored by the companions it killed and a
Ring-bearer five times over; the best labelled good, those a companion or more worse labelled bad, with the skirmish
probe's numbers (`--probe-bot`). Ten months (July held out), ~6 minutes a month: 5,369 decisions where the options
differed, 13,609 labels -- playing was best 3 times as often as passing. The skirmish context of `sel10-e` refit on
people's 574,617 skirmish labels plus these W times (`-DanyPhase.refitContexts=none`):

| | vs `sel10-e` | Shadow skirmish plays on July: companions killed, bot - human | Shadow agreement | all decisions |
|---|---|---|---|---|
| `sel10-e` | | -0.073 +- 0.035 (451) | 76% | 67.4% |
| W = 10 (`sel10-f`) | 50.5% +- 1.2 | **-0.016 +- 0.035** (455) | 76% | 67.3% |
| W = 30 | 50.7% +- 1.2 | -0.001 +- 0.030 (552) | 71% | 67.1% |

(The July runs are the same decisions: `--cf-phases SKIRMISH --cf-only "play or Pass" --cf-deaths`, 60%.) Ten times
over closes most of the gap with people and keeps choosing as they do; thirty closes it and chooses less like them.
Between the bots it changes nothing -- the opponent is the bot's own Free Peoples side -- but against a person the
Shadow side is no longer soft in a skirmish. `sel10-f` (W = 10) is the bot to use.

## What a card does, read from its definition (2026-10-24)

The models saw a card as its printed numbers, keywords, culture and race -- nothing of its game text. Feature set 3
(`AbilityFeatures`) counted cost and effect types and added nothing in play. Over all of held-out July with `sel10-f`
(121,003 decisions; `--cf-rollouts 0`, the rows now list every option offered at a card action, and
`scripts/card_gaps.py` ranks cards by |bot plays - people's plays|), the cards misjudged most were abilities the
features cannot see: Rohirrim Road (a site) used 14.9% of the times offered against people's 23.8%, Dunharrow Plateau
15.8% against 35.6%, Saved From the Fire played 0.6% against 37.6%, Úlairë Enquëa's skirmish ability 18% against 97%.
Over every card the plays the bot got wrong summed to 14,599.

**`CardTextFeatures`** reads each card's HJSON definition into tokens: the ability and its phase
(`ab:activated@regroup`), cost and who pays (`cost:exert`, `cost>self`), effect and who it lands on (`effect:heal`,
`effect>companion`), trigger (`trig:losesskirmish`), requirement (`req:canspot`, `req>dwarf`), static and granted
modifiers (`static:modifycost`, `effectmod:modifycost`), summed amounts (`effect:modifystrength#`). The vocabulary is
the 541 tokens on 5+ cards of sets 1-10 (over all 3,997 definitions a 15-card floor kept 461 and lost the kill in Saved
From the Fire's cost). Playing a card brings all its abilities, using one the activated abilities of the current
phase, an optional trigger its triggers. A `card-text` file (the vocabulary) beside the models turns it on for the
card-action model, after the probe's numbers so slots fit without it read the same vector; `card-text-selections`
names the selection models that get it too.

**Card actions.** The eight non-skirmish slots of `sel10-f`'s card-action model refit with and without card text on
the same rows. On people's four months alone (1,031,812 rows) both lose to `sel10-f` (45.0%: its slots carry the
search's labels) and tie each other (50.5% +- 1.2). On people's four months plus the surviving teacher rounds x3
(1,606,408 rows; round 2-3's Fellowship labels were not kept, so this only approximates `sel10-f`'s recipe):

| | vs `sel10-f` | vs control | all of July | Fellowship | Shadow | Maneuver | plays wrong |
|---|---|---|---|---|---|---|---|
| `sel10-f` | | | 67.4% | 62.8% | 58.0% | 81.3% | 14,599 |
| control (`sel10-ctc2`) | 50.5% +- 1.2 | | 67.6% | 64.1% | 58.3% | 81.2% | 14,153 |
| card text (`sel10-ctt2`) | **51.6% +- 0.9** | **51.4% +- 0.9** | **68.2%** | **65.2%** | **59.9%** | **84.2%** | **13,606** |

Rohirrim Road 20.2% (people 23.8%), Hate 44.5% on the people-only pair (people 44.8%, `sel10-f` 72.6%), Aragorn
Elessar Telcontar 65% (people 37%, `sel10-f` 85%). Dunharrow Plateau overshoots: 50% against 36%. The 541 numbers on
1.6 M rows ran out of 27 GB with two contexts fit side by side; one at a time took 194 minutes.

**Selections.** The six selection models where the card is the question (starting fellowship, discard from hand, from
play, card from deck, from discard, play from hand) refit on people's ten months as `sel10`'s were, with card text
(27 minutes), over `sel10-ctt2` -> `sel10-gs`: 50.4% +- 0.9 against `sel10-ctt2`, 68.5% of July. Starting fellowship
75.9 -> **81.4%** (5,152 decisions), cards to discard 66.8 -> 71.6%, cards from deck 53.2 -> 57.4%, discard down to
21.4 -> 28.2%, from hand 35.0 -> 36.2%.

**Reconcile.** The reconcile model (keep the hand or discard one card) refit on people's 112,648 reconciles as
`sel10-rec`'s was, with card text on each card option (108 minutes), over `sel10-gs` -> `sel10-gr`: 50.2% +- 0.9
against `sel10-gs`; reconcile agreement 49.7 -> 51.3% of 8,821, 68.6% of all July (keeps the hand 44.7%, people
52.7%).

**Skirmishes: nothing to add.** The skirmish slot refit as `sel10-f`'s was (people's skirmish labels plus the deaths
labels x10, with the probe) and card text after the probe (710,707 rows, 100 minutes) -> `sel10-gk`: 49.6% +- 0.9
against `sel10-gs`; skirmish agreement Free Peoples 82.0 -> 82.4%, Shadow 75.6 -> 75.8%, misjudged skirmish plays
1,461 -> 1,449 (Úlairë Enquëa 18 -> 28%, people 97%). The probe already shows what a skirmish card does, and the
skirmish prompt carried a tenth of the misjudged plays to begin with. Not kept.

**Beyond Movie Block** (the vocabulary is counted over sets 1-10): `sel10-gs` against `sel10-f` 53.4% +- 2.7 in
Expanded, 52.5% +- 2.0 in Fellowship block; against `v2-real` 89.6% +- 1.4 in Movie Block (`sel10-e` 89.2%). On March
2020's Fellowship block games it agrees with people 62.4% (`sel10-f` 61.8%; 30% of the decisions).

`sel10-gr` is the bot to use: as strong as `sel10-f` or a little stronger, and the most human-like yet.

## Going first, as people do (2026-10-24)

`GoFirstTrainer` refit on people's 17,931 seat choices over `sel10-gr` -> `sel10-gf`: it goes first every time (people
90.8% of July's; agreement on the decision 9% -> 90.8%, on all of July 68.6 -> **69.6%**, the largest single gain in
agreement so far). Between the bots it costs a point: **48.8% +- 0.6** against `sel10-gr` (32 games a matchup; Movie
Block decks 48.9% +- 1.6). `sel10-gr` always takes the second seat and `sel10-gf` the first, so `sel10-gf` went first
in every game whoever won the bid: the loss is the seat, not the bid that comes with it. Adopted anyway, at the user's
call: the bot is for playing people, who go first and win 54.2% from that seat; the bots' 49% is a weakness of their
play, not of the choice.

**Depending on the deck?** Over ten months' 10,549 games with a bid winner (the manifests' bids and first player), the
winner went second 4.2% of the time -- 56% of those by eight players, one of them 120 games out of 120 -- and 1.6%
without them. No deck goes second most of the time (Shire/Isengard the most, 17.9% without those players). A model
that could see the deck would still go first with every deck.

**Where the first seat loses** (from the endings by seat above). The first player wins 54.2% of people's games and
49.8% of the bots'. With the bots' endings mix (site 9 27%, killed 60%, corrupted 12%) and people's win rates within
each (67.8 / 47.6 / 41.3%), 51.9%; with people's mix (37 / 44 / 18%) and the bots' rates within each (65.8 / 43.3 /
45.8%), 51.6%. About half the gap is the race -- fewer games reach site 9, where the first seat wins two in three --
and half the kill races, which the first player loses more often than people do (43.3 against 47.6%): its fellowship
is a site further along and dies there.

## The race, priced as people's results price it (2026-10-24)

**What a site is worth.** `scripts/race_positions.py` reads every turn of people's games from the manifests' event
streams -- each fellowship's site (PP), companions into and out of play (PCIP/RCFP), burden tokens -- 183,630 positions
at the start of a turn from 9,802 games of ten months; `scripts/race_value.py` fits a logistic win model on both
fellowships' sites (linear and cubed), companions in play and Ring-bearer resistance. Held out on July: AUC 0.639
(the same features on `HumanReplay --values` positions, half of them from turns 1-3 because a game is re-created only
to its first unmatched decision: 0.622). In companions: one more site is worth 0.3 at site 3, 1.1 at 5, 2.3 at 7,
3.0 at 8; a point of resistance 0.16. Late in the game a site of lead is worth losing a companion or two, as players
say.

**A teacher for "move again?"** `HumanReplay --move-teach` plays both answers at every move decision of people's games
through the opponent's next turn (8 times each, `sel10-gf` for both sides) and labels the answer that model scores 0.02
or more higher. Four months: 18,727 decisions, 9,801 labelled; it agrees with people 62.6% and moves 38% of the time
(people 21%) -- less on the first two turns, half the time from turn 5. Over `sel10-gf`:

| move model | moves (July) | agreement on moves | vs `sel10-gf` |
|---|---|---|---|
| people's 105,500 moves (`sel10-gf`) | 19.3% | 81.0% | |
| + teacher x3 | 19.1% | 80.9% | 50.4% +- 0.9 |
| + teacher x10 | 19.8% | 78.9% | 50.0% +- 0.9 |
| teacher alone | 29.1% | 62.6% | **45.6% +- 0.9** |

Moving as the teacher says loses, the third time moving more has (the threshold, the search, now this). The teacher
prices a site at what it is worth to people; the bots cannot cash it in -- their fellowship does not survive the later
sites as people's does. The race waits on the Free Peoples side surviving, not on the move decision.

**The Free Peoples side's skirmishes, by companions lost: no.** `HumanReplay --deaths-sides fp` labels the Free Peoples
skirmish prompts as the Shadow ones were (each option to the end of the turn 4 times by `sel10-gf`, scored by its own
companions lost, a Ring-bearer five times over): ten months, 121,392 labels, a play the better answer 85% of the time.
The bots pass at the Free Peoples skirmish prompt 76.7% of the time, people 67.5%. The skirmish slot refit as
`sel10-f`'s plus these labels W times:

| W | vs `sel10-gf` | Free Peoples skirmish agreement | passes |
|---|---|---|---|
| 0 (`sel10-gf`) | | 82.0% | 76.7% |
| 1 | 50.6% +- 0.9 | 81.5% | 76.1% |
| 3 | **47.0% +- 0.9** | 79.8% | 74.6% |

A turn's companions lost leaves out what the cards cost: the labels teach spending them to save a companion, and the
bot pays for it later. For the Shadow side the same score worked (its cards are spent to kill, which is the point).

**Scored by the whole position: no harm, no gain.** The win model with wounds added (a wound on a companion costs
0.12 of one; hand size is 8 at every turn's start and deck size comes out backwards, -0.05 of a companion per card
left, so neither can price a spent card) scores each Free Peoples skirmish option at the deciding player's next turn,
through the opponent's turn (`--deaths-value scripts/race-value.weights`, 4 play-outs each), the best labelled good and
those 0.02 or more below it bad: four months, 38,804 decisions, 105,732 labels, pass the better answer in 40% of the
good ones. Over `sel10-gf`: W = 1 50.4% +- 0.9 (Free Peoples skirmish agreement 82.0%, passes 75.8%); W = 3 50.6% +-
0.9 (81.1%, 74.7%); the first seat won 48.3% in the W = 3 games. Not kept.

Three teachers for the Free Peoples side of the race -- the move decision, its skirmishes by companions lost, its
skirmishes by the position -- and none moves the first seat. Its losses are not in those answers alone; the
assignments (where the Free Peoples bot put the killing minion itself in 88% of its skirmish deaths) and the weight of
the bots' own Shadow side in a mirror are what is left.

**Free Peoples assignments scored by the whole position: no.** `HumanReplay --assign-teach` at every Free Peoples
assignment of people's games: the human's answer, the bot's four best and assigning nothing, each played through the
opponent's next turn 4 times by `sel10-gf` and scored by the win model, labelled both ways with AssignmentProbe's
numbers. Four months: 19,464 assignments, 87,941 labels. `FpAssignmentTrainer` refit on people's ten months of
assignments plus these W times, over `sel10-gf` (agreement on July's 4,436 Free Peoples assignments 54.3%): W = 1
49.7% +- 0.9 (53.4%), W = 3 50.0% +- 0.9 (53.7%). Four teachers, all at a turn and a half's horizon with the bot
playing out both sides, and none moves the bots' play.

**Against people's positions the first seat is not weaker.** `--cf-deaths` over all of July (`sel10-gf`, 4 play-outs
of the turn after every answer that differs from the human's: 36,655 decisions), split by whether the deciding player
went first (`scripts/counterfactual_seats.py`). Free Peoples answers, the bot's minus the human's companions lost:
going first **+0.004 +- 0.006** a differing decision, going second +0.009 +- 0.006 -- the bot loses its companions as
people do from either seat, and the first-seat weakness is a mirror's, or lies past the turn. What does stand out,
in both seats: Free Peoples **archery** answers +0.077 +- 0.041 and +0.084 +- 0.044 (76 companions over July's
reproduced games, the largest sum of any kind), assignments +0.025 / +0.047; moving again -0.08 (the bot moves less,
so loses less this turn). Shadow: the first seat's Shadow-phase plays kill fewer than people's, -0.023 +- 0.012 (sum
-65), the second seat's as many (+0.001).

**Archery, scored by the whole position: half the gap, no change in play.** `--deaths-prompts "^Play Archery action or
Pass$"` with the value score: ten months, 34,312 Free Peoples archery decisions, 55,973 labels. The archery slot
refit (with card text) on people's and the teacher rounds' archery rows plus these W times, over `sel10-gf`:

| W | vs `sel10-gf` | companions lost vs people, first / second seat | archery agreement |
|---|---|---|---|
| 0 (`sel10-gf`) | | +0.077 / +0.084 | 72.5% |
| 1 | 50.3% +- 0.9 | +0.039 / +0.053 | 71.2% |
| 3 | 49.7% +- 0.9 | +0.034 / +0.040 | 69.4% |

The labels halve what the bot's archery answers cost against people's positions, but tie between the bots and agree
with people a little less. By the rule not adopted (no stronger between bots, less human-like); the measure against
people says they help, and at the user's call W = 1 is kept: **`sel10-ar1`** is the bot to use.

**One score for all of it: the aggregate win model.** A subagent widened the win model from the event streams
(allies, possessions and conditions on each side, vitality, exhausted, dead, discard, threats, culture tokens):
held-out July AUC 0.641 -> **0.670** with 13 terms (`scripts/aggregate-value.weights`): sites cubed, companions,
resistance, wounds, and five side-of-board counts signed by the deciding player's seat (`fpsign:`). An ally in play
is worth 0.48 of a companion, a Free Peoples possession 0.27, a condition 0.24, the opponent's Shadow condition -0.60,
possession -0.67; each sign holds in all eleven months, but with a control for the deck's style the board weights
halve or more -- "decks with gear win", partly. Vitality, exhausted, dead, threats, burdens and interactions add
nothing; deck size stays backwards. With it as the score, one pass over four months labelled the Free Peoples
skirmish (97,176 labels) and archery prompts and the Free Peoples assignments (88,784); the skirmish slot, archery
slot and Free Peoples assignment model refit at W = 1 over `sel10-ar1` -> `sel10-agg`: **49.9% +- 0.9**, Free Peoples
answers against people's positions +0.004 / +0.009 companions a differing decision (unchanged), archery +0.060 /
+0.086 (back up from `sel10-ar1`'s +0.039 / +0.053 with four months of labels for ten). Not kept: a better score of
the position does not make better labels when the bot plays out both sides.

**Bigger trees, now that the options carry card text.** The Fellowship and Shadow slots of `sel10-ar1` refit on the
same rows (people's four months and the teacher rounds, 1,182,548) with 500 trees of 96 leaves instead of 300 of 64
(211 minutes, two fits side by side) -> `sel10-big`: 50.1% +- 0.9 against `sel10-ar1`; Fellowship agreement 65.2 ->
66.1%, Shadow 59.9 -> 61.1%, all of July 69.5 -> **69.9%**. With 541 more numbers an option the trees were short of
capacity again. Adopted.
The five smaller slots (maneuver, archery with its value labels, assignment, regroup, responses; 479,833 rows, 42
minutes) the same way -> `sel10-big2`: 49.9% +- 0.9 against `sel10-big`, 21 more agreements of 121,001 -- noise. They
were not short of capacity. Not kept.
The skirmish slot (people's 574,617 skirmish labels plus the Shadow deaths labels x10, with the probe; 710,707 rows,
61 minutes) the same way -> **`sel10-big3`: 51.6% +- 0.9** against `sel10-big`; skirmish agreement Free Peoples 82.0 ->
82.5%, Shadow 75.6 -> 75.8%, all of July 69.9 -> 69.9% (+46). **`sel10-big3` is the bot to use.**

(A first try at it trained on the deaths labels alone and lost 23.2%: macOS had cleaned `/tmp/skir-all.jsonl` -- and
`sel10.jsonl` and older label files -- away overnight. People's skirmish labels were regenerated, 574,617 rows as
before; label files now live in `~/dev/gemp-replays/labels/`. Check a refit's row count against the expected sum.)

The Free Peoples assignment model (people's 456,272 assignments, with the probe), reconcile (112,648, card text) and
the six card-text selection models (`sel10.jsonl` rebuilt: 634,246 rows, as before) the same way, on the data each
was fit with (232 minutes) -> `sel10-big4`: 50.1% +- 0.9 against `sel10-big3`; all of July 69.9 -> **70.1%** (+259):
reconcile 51.3 -> 53.3%, starting fellowship 81.4 -> 83.2%, cards from deck 57.4 -> 60.0%, Free Peoples assignment
54.3 -> 53.8%, discard down to 28.2 -> 21.4% (of 103).

**More data, now that the trees have room.** The Shadow slot refit on people's ten months of Shadow-phase card
actions (835,754 rows; four months had 296,599) plus the teacher rounds' Shadow rows x3 (328,809), 500 x 96 trees, at
most 900,000 rows (216 minutes, one fit) -> `sel10-sh10`: 50.5% +- 0.9 against `sel10-big3`, Shadow agreement 61.1 ->
**62.5%**. With `sel10-big4`'s other models -> **`sel10-big5`**: 49.5% +- 0.9 against `sel10-big4`, all of July **70.3%**.
**`sel10-big5` is the bot to use.**

The Fellowship slot the same way: people's ten months (1,431,284 rows) with the 52,146 surviving teacher Fellowship rows
did not fit -- 31 of 32 GB in use, the fit thrashing after four hours; seven months (917,905 rows, 216 minutes) ->
`sel10-fe7`: 49.2% +- 0.9 against `sel10-big5`, Fellowship agreement 66.1 -> 66.5%, +85 of 121,003. Not kept: a
small gain, a second point estimate under 50, and the teacher rounds' share of the slot down from 9% to 5% (their
Fellowship labels were what made the slot strong; rounds 2-3's were not kept).


## Structure from the game: the Shadow player's response, and a pool of styles (2026-10-27)

**What the Shadow player does with the twilight it is given** (a subagent; `scripts/shadow_response_data.py`,
`shadow_response_fit.py`, `scripts/shadow-response.weights`). Every Shadow phase of 2022 (206,943), read from the Free
Peoples player's own event stream: what it could know. Held-out July R2 for the minion strength fielded: twilight,
site, moves, companions and the Shadow player's hand size 0.335; with the cultures and minions it has revealed 0.367;
its decklist in hindsight 0.403; its hidden hand 0.559 -- the hand decides the Shadow phase, and what has been revealed
adds little. Strength grows 1.1-1.7 a twilight point (Moria, Sauron most, Gollum least) and levels off near 18.

**The forecast on the Fellowship options: no change.** A `response-forecast` marker (`-DanyPhase.response`) ends each
Fellowship-phase option with the twilight the Shadow player will have after it and the move (its cost, a twilight a
companion, the next site), the strength the model forecasts for it, and that less the fellowship's strength. The
Fellowship slot of `sel10-big5` refit on the same rows with them -> `sel10-resp`: 50.1% +- 0.9, Fellowship agreement
66.1% (unchanged). The trees were already combining the twilight in the state with the card's cost.

**Five styles of play** (a subagent; `scripts/play_styles_extract.py`, `play_styles_cluster.py`; lists in
`~/dev/gemp-replays/labels/styles/`): racer, builder, wide fellowship, big minions, swarm-grinder -- clusters of
player-games (k = 5, split-half ARI 0.91), 4,128-8,031 each. `HumanReplay --steps-players` writes one style's player's
decisions only; 2,500 games a style give 358,086-443,505 rows (7 minutes each).

**Style bots.** All of `sel10-big5`'s learned models refit on one style's rows alone (10-15 minutes each): 29.8-36.4%
against `sel10-big5` -- a fifth of the data, none of the teacher rounds, too weak to learn from playing. **Pool bots**:
`sel10-big5` with only the style's Fellowship and Shadow card-action slots, move-again and starting-fellowship models
(`bot-models-exp/pool-<style>`):

| pool bot | moves again (July) | vs `sel10-big5` |
|---|---|---|
| (`sel10-big5`) | 19.3% | |
| racer | **53.9%** | 41.8% +- 1.2 |
| builder | 23.7% | 43.8% +- 1.2 |
| wide fellowship | 12.2% | 42.4% +- 1.2 |
| big minions | 10.3% | 45.8% +- 1.2 |
| swarm-grinder | 7.9% | 44.9% +- 1.2 |

Distinct and competent: opponents for testing and for teachers' play-outs other than the bot itself.

**Testing against the pool, each with its style's decks.** A deck's kind is its main Free Peoples and Shadow cultures
and its minions' mean cost; `scripts/pool_suites.py` picks the 60 most-played decks of each style's kind (racer all
Elven, wide fellowship all Shire, builder Gondor and Gandalf, big minions cost 5.6, swarm 3.2) and pairs 50 of them
with test-suite decks (`decks/real/pool-<style>.txt`); `-Dbvb.fixedDecks=true` keeps each bot on its deck (A on deck
1) instead of swapping every game. 50 matchups x 16 games a style, 4,000 games a bot:

| bot | racer | builder | wide fellowship | big minions | swarm | **pool mean** |
|---|---|---|---|---|---|---|
| `sel10-f` | 38.8 | 39.0 | 54.5 | 40.6 | 37.6 | **42.1** |
| `sel10-gr` (second seat) | 43.6 | 43.0 | 53.6 | 39.9 | 42.0 | **44.4** |
| `sel10-gf` (first seat) | 45.1 | 44.6 | 51.2 | 43.9 | 38.8 | **44.7** |
| `sel10-ar1` (archery labels) | 43.1 | 44.4 | 52.3 | 39.5 | 39.8 | **43.8** |
| `sel10-big5` | 44.9 | 43.5 | 57.1 | 43.0 | 42.9 | **46.3** |

(Each style's figure +- 3.4, a pool mean +- 1.6, a difference between two bots' means about +- 2.2, all 95%.)
Against varied opponents **going first costs nothing** (44.4 -> 44.7; the mirror said 48.8%); the archery labels tie
(-0.9); card text through bigger trees and more data are real (`sel10-f` 42.1 -> `sel10-big5` 46.3, and +2.5 over
`sel10-ar1`). The means sit under 50 because the pool plays the most-played decks of its kind and the tested bot
random test decks.

**The move teacher with the pool as opponents** (`HumanReplay --cf-opponents`: in the play-outs the deciding player is
`sel10-big5` and the opponent a pool bot drawn by the play-out's seed; scored by `scripts/aggregate-value.weights`).
Four months: 18,727 move decisions, 12,653 labelled. The teacher now moves 27.5% of the time (people 24.8%; with the
bot on both sides it said 38%) and agrees with people 67.1% (62.6%): the mirror's Shadow side was what made moving
look good. In play, over `sel10-big5`:

| move model | vs `sel10-big5` | pool mean | agreement on moves | moves (July) |
|---|---|---|---|---|
| people's moves (`sel10-big5`) | | 46.3 | 81.0% | 19.3% |
| the teacher alone | 48.6% +- 0.9 | 44.4 | 68.7% | 19.7% |
| people's + teacher x3 | 50.1% +- 0.9 | 46.9 | 80.6% | 16.7% |
| people's + teacher x10 | 49.7% +- 0.9 | 45.8 | 79.4% | 14.8% |

Sensible labels at last, and no gain from them: people's own move decisions already were what the teacher now
agrees with. Not kept.

**Adapting to the opponent, learned from people: no sign of it.** People answer opponents differently, so a model
that also sees what has been seen of the opponent might learn to: `HumanReplay --opp-block` records with every step
`KnowledgeFeatures.opponent` (the 31 "oppSeen" numbers, its public cards by type and culture), and an `opp-features`
marker (`-DanyPhase.opp`) appends them to every card-action option. The Fellowship and Shadow slots of `sel10-big5`
refit on people's four months (801,593 rows; the teacher rounds left out of both arms), without and with the block:

| | Fellowship / Shadow agreement | pool mean | racer | builder | wide fellowship | big minions | swarm |
|---|---|---|---|---|---|---|---|
| without (`sel10-oppC`) | 65.5 / 61.9% | 42.6 | 44.4 | 41.9 | 51.0 | 38.0 | 37.5 |
| with (`sel10-oppT`) | 65.5 / 61.8% | 41.7 | 40.5 | 41.0 | 51.2 | 37.0 | 38.6 |

`sel10-oppT` against `sel10-oppC`: 49.4% +- 0.9. Nothing against any style. Either people's answers do not turn on what
they have seen of the opponent in ways these numbers carry, or the trees cannot find it among a thousand others.

## A neural network that sees the board's cards (2026-10-29)

**What limits the trees.** `sel10-big5` agrees with people on a month it was fit on (October) barely more than on
held-out July for card plays: Fellowship 67.4 against 66.1%, Shadow 63.3 against 62.5% (reconcile 55.1 / 53.3%; the
Free Peoples assignment model 59.8 / 53.8% does overfit). Not memorising, and not fitting its own months either: the
board as ~75 totals cannot say which sword is on whom against which minion.

**Board records.** `HumanReplay --boards` writes, for each card-action decision `--steps-only` admits, every card in
play and in the deciding player's hand as an item (card; whose; zone; what it is attached to; modified strength and
vitality; wounds; in the skirmish; assigned; Ring-bearer), the options with the item each comes from, the one chosen
and the set-2 state; `BoardDump cards` the card table (set-2 card numbers and the 541 card-text tokens for 3,997
cards). People's Fellowship and Shadow card-action decisions of 2022: 502,866 of ten months, 37,776 of July (the same
decisions the trees' July agreement counts), 1.8 GB in `~/dev/gemp-replays/labels/nn/`.

**The network** (`nn/board_net.py`, a uv project; PyTorch on the Mac's GPU): each card an item (its card-table row
through a small MLP, a learned vector for cards seen in training, hidden at random 30% of the time so it learns what a
card is and does, and its live state), a summary item for the set-2 totals and the prompt, a transformer over them,
each option scored from its card's item as read in context (pass from a learned item); cross-entropy over the
decision's options on people's choices.

| July agreement | Fellowship | Shadow | both |
|---|---|---|---|
| trees on people's four months (`sel10-oppC`) | 65.5% | 61.9% | 64.0% |
| network, d 128 x 3 layers, 6 epochs (1.3 M parameters, 4 minutes an epoch) | 65.6% | 59.4% | 63.1% |
| network, d 256 x 4 layers, 10 epochs (4.7 M) | **66.9%** | 61.2% | **64.5%** |
| `sel10-big5`'s trees (people's months and the teacher rounds) | 66.1% | 62.5% | 64.6% |

On people's choices alone the bigger network beats the trees on Fellowship plays and nearly matches them on Shadow; it
equals the current bot's trees without any of their teacher labels. It peaked at epochs 7-9 and began to overfit.

More regularisation (dropout 0.2, weight decay 0.05, the learned card vector hidden half the time) did worse: 66.2% /
59.6% -- hiding which card it is costs most on Shadow plays, where the exact minions in hand matter. Options 1 and 2
below (each option's twilight cost to play, whether the pool covers it, its ability's card-text tokens; both discard
and dead piles as items; `boards2-*.jsonl`) -> 67.0% / 61.0%, 64.5% both: ahead of the run without them at every epoch
(65.1 / 59.3% against 64.9 / 58.3% at the second) but the same at the end. The network's ceiling on people's choices
is about 64.5% with these inputs; the trees' hand-made option crossings still win Shadow plays by 1.5 points.

**Correction: the network was beating the trees all along.** Its agreement counted only the exact option the person
took; the bot's (`Counterfactual`, `TrainingSteps.canonical`) counts the same card doing the same thing -- either of
two copies of a minion in hand -- as agreeing. Counted the bot's way (`oe`, the options' equivalence classes in
`board_net.encode`), on the half of July's games the mix was not tuned on (17,508 decisions; `nn/ensemble.py`, the
trees' scores recorded on the boards with `-Dboards.trees`):

| July, test half | all | Fellowship | Shadow | few games | bottom quarter | second | third | top quarter |
|---|---|---|---|---|---|---|---|---|
| `sel10-big5`'s trees | 64.5% | 65.7% | 62.9% | 62.7% | 62.3% | 65.7% | 65.6% | 64.5% |
| the network (`board_net2-d256`) | **66.0%** | **67.5%** | **63.8%** | 61.7% | 62.9% | 66.4% | 68.1% | 66.9% |
| mix, 0.6 network + 0.4 trees (log-probabilities) | **66.5%** | **67.9%** | **64.4%** | 62.9% | 63.7% | 66.9% | 68.5% | **67.1%** |

(The trees counted this way match the bot's own July figures, 66.1 / 62.5% on all of July.) The network, from people's
choices alone, beats the trees by 1.5 points, Shadow plays included; mixed, by 2.0, and by 2.6 with the top quarter of
players (ratings: `scripts/player_ratings.py`, Elo over 2022's 19,439 Movie Block games; the regulars' quartiles
1,442 / 1,516 / 1,592). Every model agrees about a point less with the top quarter than with the middle two.

**Weighting by the player's rating (option 6): no gain in agreement.** Each decision weighted by its player's Elo
(doubling every 100 points over 1,500, 1/4 to 4; under 20 games 1): July test half 65.5% (unweighted 66.0%), top
quarter 66.9% (66.9%), bottom quarter 62.1% (62.9%); mixed with the trees 65.9% (66.5%), top quarter 67.0% (67.1%).
Leaning on strong players' decisions does not make it agree more with them and costs agreement with the rest.
Agreement cannot say whether it plays better: `board_net3-d256-rated.pt` is kept for a test in play. (The user asked
whether to train on winners only: a game's result says little about each of its decisions, it would see play from
behind less, and half the data; rating weighting was the gentler form of it, and it did not help.)

**The network in the bot** (`nn/export_onnx.py`, ONNX Runtime 1.23 from Java, `BoardNet`; a `board-net.onnx` in the
model directory mixes it with the card-action trees at Fellowship and Shadow prompts, `board-net-mix` the trees'
share). `sel10-net` = `sel10-big5` + the network at 0.6: July's Fellowship and Shadow plays through the bot 67.0%
agreement (64.6%; Fellowship 68.6, Shadow 64.8) -- the Java encoder feeds what it was trained on -- but **48.6% +- 0.9
against `sel10-big5`** and a pool mean of 43.6 (46.3). More like people, weaker: it learned people's play alone, and
the trees' strength is largely the search's labels (trees on people's games alone lost ~5 points in the mirror).
Mixing it in at 0.6 dilutes them. At 0.4 network (`sel10-net6`, `board-net-mix` 0.6): agreement 66.7% (+2.1),
**49.5% +- 0.9** against `sel10-big5`, pool mean 45.7 (46.3) -- within noise in play, nearly all the gain in
human-likeness. The way to make it stronger as well is to teach it the search's labels, as the trees were.
**`sel10-net6` is the bot to use** (adopted 2026-10-29: no weaker in play, +2.1 points of agreement with people).

**The search's labels for the network: worse.** `BotTeach --boards` writes a board record for each card-action decision
the search labels (its best option the answer, where the options' values differ by the margin). From `sel10-big5`'s
games, Fellowship and Shadow prompts searched half the time (`-Dsearch.phases=fellowship,shadow`, 8 play-outs, value
at depth 1): 1,500 games, 13,925 decisions, 6 hours (the bots are slower now: bigger trees, card text, the skirmish
probe in every play-out). The network on people's boards plus these at weight 3 (`board_netT-d256`): alone 65.3% on
July's test half (66.0% without), mixed in the bot as `sel10-net6` is -> `sel10-netT`: agreement 66.2% (66.7%),
**48.7% +- 0.9 against `sel10-net6`, 47.9% against `sel10-big5`**, pool 45.4 (45.7). A single best option from 8
noisy play-outs is a hard target for a softmax -- the trees learned the same search as good and bad labels with a
margin, and from ten times as many -- and the positions are the bot's own. Not kept.

**Ten ways to improve the network** (ranked 2026-10-29 by how likely each is to help; the user asked that the rest
not be forgotten -- 1 and 2 are being done first):
1. Tell it what each option does: the ability a "Use" fires (phase-matched card text), its twilight cost and whether
   it is affordable, the probe's numbers on skirmish prompts. The trees have these and it does not; likely most of
   the Shadow gap.
2. What a player knows but is not on the table: both discard piles and dead piles (public), what has been seen of the
   opponent. The own deck's remainder -- as a real player knows it, an unordered multiset, the decklist less every
   card seen (the user's point: the contents, never the order) -- cannot be learned from 2022's games: their
   summaries list only the cards seen in the game (49% of the deck), so the remainder they give is the future
   draws. 2024-25 summaries carry the full lists ("AllCards"), but those months' replays are not published (the CDN
   answers 403 after 2022): asking the site for them would give honest deck knowledge and twice the games (5).
3. Combine it with the trees: average their option scores (models that see the game differently err differently).
4. One network for every decision (assignments, skirmish plays, reconcile, selections, moves) with a head per kind: 3-4
   times the examples for the board encoder, and the way to replace more than the card-play trees.
5. More people's games: other years of Movie Block, other formats sharing cards.
6. Learn from better players more: weight decisions by the player's record, or a player embedding played as the best.
7. Predict the outcome as well (who wins, companions lost by the turn's end): more signal for the encoder, and a
   learned win model for teachers or search.
8. Recent history: what the opponent did last turn, moves made, the last skirmish's result.
9. Architecture: options attending to each other and to the board, size and depth, label smoothing.
10. Self-play reinforcement learning against the pool: the highest ceiling, the slowest and noisiest.

**A correction to every "+- x" in these notes:** BotVsBot prints a 95% interval (1.96 standard errors), not one
standard error. The adoption rule as applied -- "no weaker" if within the printed interval, "clearly stronger" at
twice it -- was looser on "no weaker" (about 2 SE) and stricter on "clearly stronger" (about 4 SE) than its wording.

## One network for every decision, and how the game ends (2026-10-30)

Options 4 and 7 of the ten, with the user's corrections to what the network sees: keywords per card are "typically
critical" (the state only had side totals: 2 fierce minions, not which), a player knows their own sites and the ones
played but never the opponent's unplayed ones, what the opponent has played tells you their deck and hand, the own
decklist is known (its contents, never the order), opponent skill is not wanted as an input; and a win is reached by a
route -- site 9, killing the Ring-bearer, corrupting it -- that people switch between as the game turns, which a single
"who wins" number cannot say.

**Own decklists from the same deck's other games** (`scripts/decklists.py`). 2020, 2021 and 2022 summaries all list only
the cards a game showed. But a card's original id is its slot in the decklist, and the slot order holds from game to
game: of one player's same-size game pairs, 156,397 agree on every slot both saw. Games are grouped where they agree,
and each game gets the union of its group's *other* games' slots (never its own: a deck seen once would list exactly
what that game was about to draw). Median 96% of slots known, 70% of player-games at 90% or more; the slots no game
shows are the cards played straight from the deck (in decks with 10+ games, 18,109 of 18,127 have no more unknown slots
than such plays), out of the deck by the first decision anyway. On the boards the remainder plus `myDeckUnknown` equals
the real deck size on 923 of 926 checked.

**How games end, concessions included** (`scripts/game_routes.py`). 44% of July's Fellowship-block games end in a
concession. Each game's event stream is walked to the end (positions, burdens and wounds on each Ring-bearer, characters
in play, dead piles, whose turn), and a softmax regression learns the route from the start of the last turn of games
decided on the board: 86.4% held out (69.3% before "whose turn" -- site 9 is won on your own turn, a kill on the
other's). A concession gets a route only at confidence 0.85, where decided games are 96.4% right on 61% of them (the
user: infer it, or discard if not confident): 6,014 of 9,436 concessions and time-outs (site 9 3,478, kill 2,477,
corruption 59); the rest teach only won or lost. Caveat: a concession's last turn is not a decided game's.

**Boards v4** (`BoardDump`, `HumanReplay --decklists`, `labels/scripts/boards4.sh`): every card-action prompt of every
phase, assignments (per minion, the character it went to), "move again?" and reconcile; per card its live keywords
(16, as the game has them now), resistance, active, and a hand card's cost to play now; the own adventure deck as items;
`oppSeen` (every card of the opponent's seen in a public zone, kept when it goes back to hand or deck) and `myDeck` (the
remainder, sorted). Option cards come first among the items: listed after the hand, 3.6% of boards went over the
48-card cap and 1,988 of the 5,765 options on them lost their card (586 the chosen one). 1,252,400 boards of 2022
(7.2 GB), 38 minutes.

**The network** (`nn/board_net2.py`, d 256 x 4 layers, 5.4 M parameters; 8 epochs of 42 minutes): one transformer, three
heads -- options (card plays of any phase, reconcile, move), assignment (each minion against each character, or none;
`nn/eval_assign.py` decodes the best legal Free Peoples assignment as a matching), and the outcome as six classes (won or
lost x route; a game without a route through the sum of its three). Held-out July against `sel10-net6`'s agreement on
30% of July (`labels/hl/hl-sel10-net6.tsv`; for Fellowship and Shadow plays that bot is already trees + the first
network):

| July agreement | combined network | `sel10-net6` |
|---|---|---|
| move again? | **87.3%** | 82.1% |
| reconcile | **58.3%** | 52.4% |
| assignment (Free Peoples, legal decode) | **56.2%** | 54.1% |
| archery plays | **72.7%** | 70.8% |
| regroup plays | **82.3%** | 81.5% |
| maneuver plays | 83.8% | 83.7% |
| skirmish plays (the bot has the probe) | 80.2% | 81.1% |
| optional responses | 89.2% | 90.3% |
| Fellowship plays | 67.3% | 68.6% |
| Shadow plays | 63.6% | 64.1% |
| win AUC | **0.712** (0.743 after epoch 1) | 0.670 (13-term win model) |

The outcome head overfits: its training loss falls 1.09 -> 0.08 over the 8 epochs while July AUC falls 0.743 -> 0.712
(dozens of positions a game: it can learn "this game was won"). A judge is trained on its own (`--decision-weight 0`,
more dropout, best July AUC kept). Not yet in the bot: that needs the Java encoder for v4 boards and a head per decision.

## Self-play rounds, and what the trees know (2026-10-30/31)

`scripts/selfplay.sh` (expert iteration anchored to people): each generation the bot plays 300 league games (its
parent, older generations, sel10-net6, the five style bots) in BotTeach; at 30% of card actions every option is played
out a phase and scored by the outcome-only judge (`judge2-d256-best`, July AUC 0.761: two positions of each game an
epoch -- training on every position memorised games, 0.743 -> 0.712); the network is fine-tuned on a quarter of people's
decisions plus the last three rounds' searched boards, target = its prior x exp(value / lambda) over the options tried;
adopted if no weaker than its parent and July agreement within 0.3. Speed: FlatTrees (Smile's trees as arrays, identical
on 94,000 predictions), the assignment probe's per-decision cache, one network inference a decision (BoardNet2.read
was asked twice), boards run on the smallest exported card count, play-outs ending with their phase: a generation
4-5 h -> ~3 h.

| generation | lineage, settings | vs parent | vs sel10-net6 | the network alone vs sel10-net6 | July |
|---|---|---|---|---|---|
| 1, 2 | pure network (sel10-n2p), boards x1, lambda 0.1 | 50.9, 49.3 | 34.6, 34.5 | (same) | 71.1 |
| 3 | mixed (trees 0.6; trees alone at move and skirmish), x4, lambda 0.05 | 50.6 | 49.3 | 35.6 | 71.6 |
| 4 | lambda 0.01, move boards | 49.7 | 49.7 | 35.9 | 71.5 |
| 5 | | 50.4 | | 34.7 | 71.5 |
| 6 | | 50.9 | 50.1 | 32.5 (a second run: 34.5) | 71.5 |

Why so little: at lambda 0.05 the soft target switched only 6% of the decisions the search disagreed with (0.01: 24%,
0.005: 36%); the network learned the search's choices only partly (on its own boards it picks the search's best 36.9
-> 39.5% in a round at 0.01); "move again?" was never searched while labelling (fixed); and the pure network moves
again 0.5-0.8% of the time (sel10-net6 9.3%, people 23%). In the mixed lineage the play-outs are the mixed bot's, so the
search teaches what is best when the trees play on -- the network alone did not gain (34.6 .. 32.5). The search's
overrule rate fell 65 -> 58% over the rounds at lambda 0.01: the network came to agree with it without getting stronger.

**What the trees know** (`Recording`, BotVsBot -Dbvb.boards): sel10-net6 against itself and the five style bots on the
training decks, 4,799 games, 218,410 of its decisions with its answers (35% sampled; both seats in the mirror). The
people-only network trained on people's decisions plus these (3 passes, half of each a pass, from board_net2-d256-e8):
it picks sel10-net6's choice on 84.1% of those boards (77.2% before; Shadow plays 73.1 -> 84.1, reconcile 56.9 -> 66.0),
July unchanged (Fellowship+Shadow 66.0%; through the bot 71.3%), and **alone it plays sel10-net6 39.9% +- 1.2** (34.6
before) -- more than six rounds of self-play gave. Mixed with the trees (sp-distill-mix): 50.0% +- 1.2, July 71.5%.
Generations 7-10 continue from it, recording every league position with its outcome (BotTeach -Dteach.positions), the
judge retrained on those and the trees' games each round (JUDGE_RETRAIN), turn-long play-outs for moves and Fellowship
plays (-Dsearch.turnCutFor) -- the user's point that the payoff of a decision can come turns later than the phase.

## A new best bot: sp-g07 (2026-11-01)

Generation 7 (from sp-distill-mix: the network trained on sel10-net6's decisions and people's, then one round with the
judge retrained on the league's and the trees' games and turn-long play-outs for moves and Fellowship plays): against
its parent 50.4% +- 1.2; the network alone against sel10-net6 41.1% (39.9 before the round, 34.6 before the trees).
At 16 games a matchup **against sel10-net6 51.0% +- 0.9**; the pool 46.1% (racer 46.1, builder 46.9, wide fellowship
55.5, big minions 43.0, swarm grinder 39.1; sel10-net6 45.7, sel10-big5 46.3); July agreement through the bot **71.6%**
(70.9%). No weaker, more human-like: **sp-g07 is the bot to use** (trees with the combined network mixed in at 0.4 --
trees alone at move again and skirmish plays -- `board-net2-mix`; the outcome-only judge alongside for search).

## Order, assignments, and the network's ceiling (2026-11-01)

**Agreement forgives order where it made no difference** (Counterfactual LATER_PLAYS / orderFree): when the bot plays a
card the person played later in the same phase, both orders are played on copies, and they agree when both can be
played and leave the same game -- the user's rule, a card that pays for or makes possible the next keeps its order. July
on this measure: sel10-big5 75.1%, sel10-net6 75.3%, **sp-g07 76.1%**, sel10-n2 76.4% (4-5 points over the strict one;
the strict files are kept as hl-<bot>.strict.tsv). The dashboard shows this measure from now on.

**Order-free training targets** (board_net2.py --order-alpha): at a Fellowship or Shadow play the chosen card 0.6, the
cards the person played later that phase and could play already (so needed nothing the first gave) sharing 0.4; 39% of
those plays get one. The same fine-tune from distill2 with and without: July (order-forgiving) 75.8% against 75.6%, the
network alone against sel10-net6 43.5% against 42.4% (+-1.2 each). Small, the same way on both; kept.

**The trees with the search on** (BotTeach --play from sel10-net6, half the card actions and every move searched, the
league-taught judge): 460 games, 74,536 searched decisions in 4.7 h (the search overruled the network on 72%, median value
gap 0.029); trained on with lambda 0.005 on top of the trees' 836,017 decisions: the network alone 42.6% (41.7 without).
The network alone has gone 34.6 -> 39.9 -> 41.7 -> 42.6 -> 43.5: more of the trees' and the search's choices give less
and less -- likely what the trees see that it does not (the skirmish and assignment probes' play-aheads).

**Assignments:** the trainer wrote characters with no minion ("155 ,156 ,..."); fixed, but sp-g07 against itself
unfixed is 50.1% +- 0.9 and both still have ~2.2 refused answers a game -- single pairings ('189 198') the engine
refuses that AssignmentLegality passes (rules it does not model); the fallback trims them. Left.

## Where the network alone loses, and better mixes (2026-11-01)

The newest network (order-free targets; alone 43.5% against sel10-net6) with the trees given back one decision at a
time, 8 games a matchup against sel10-net6: skirmish plays (the trees with the skirmish probe) **45.7%** (+2.2); move
again 44.0% (+0.5; the network moves again 5.8% of the time now, sel10-net6 9.7%, against <1% before the trees'
decisions); Free Peoples assignments (the assignment probe) 42.5% (none). So the probes explain about 2 of the 6.5
points, through skirmishes. The rest, one decision at a time (8 games a matchup): Shadow plays 43.1%, Fellowship plays
42.2%, reconcile 43.4% -- none; the ~4 points are spread thinner than a screen can see (maneuver, regroup, archery,
responses). sel10-net6 with the rating-weighted first network (board_net3-d256-rated) against sel10-net6: 49.2% +- 1.2,
level -- leaning on strong players' decisions helps neither agreement nor play. The day-long build
giving the network the probes' numbers would buy about 2 points for the network alone, which is not the bot in use.

Mixed like sp-g07 (trees 0.6, trees alone at move and skirmish): 50.1% +- 1.2, July 76.0%; trees 0.4: 49.6%, 76.2%;
sp-g07 51.0% +- 0.9, 76.1%. All within noise: **sp-g07 stays** the bot to use.

## Play-time search (2026-11-01)

`search@<dir>` (Searching): where the bot is unsure (the network's top option under 0.6) at a decision of
search.contexts, its top 3 options and its own answer are played out 4 times each on copies (the opponent's hand dealt
again, the same futures, a phase long; a turn for moves and Fellowship plays) and judged; answer = argmax log-prob +
value / lambda. **Skirmish plays, lambda 0.05: sp-g07 with it against sp-g07 52.1% +- 1.2** (6,336 games; 28,273
searches, 53% answered differently, 0.8 s a search, 6.0 CPU-seconds a game against ~1.6). Skirmish plays, lambda 0.1: 50.5% +- 1.2 (50% answered
differently; the two lambdas differ less in practice than in value). **Shadow plays, lambda 0.05: 52.0% +- 1.7** (3,168
games; ~10 searches a game, 30% answered differently, 1.4 s a search, 15.4 CPU-seconds a game). Each kind is worth about
2 points, on different decisions; turn-long play-outs everywhere made a search take over a minute. **Both together:
52.5% +- 1.2** against sp-g07 (not additive; 90,299 searches, 36% answered differently, 17.8 CPU-seconds a game),
July agreement 75.8% (sp-g07 76.1%). Clearly stronger, human-likeness within 0.3: **search@sp-g07 with
search.contexts=skirmish,shadow, k 3, 4 play-outs, lambda 0.05 is the strongest bot**; sp-g07 stays the cheap one.

Not a loop (traced 2026-11-02, `-Dbvb.trace=<file>` writes every decision a game answers): the "Choose card to put on
top of deck" prompts that matchup logged ~40 times a game were Gandalf, Manager of Wizards (7_37), whose skirmish
ability puts 3 cards from hand on top of the deck, and the Shadow player may answer with 3 of theirs. "cards=,
selectable=" is the tally stripping the lists, not empty prompts, and they were guesses, not refusals. 144 of 150
guesses came from EffectProbe playing the ability out on a copy before the bot chose it, and the searching bot's
play-outs multiplied them again (its 966 a game). Copies are now marked (`GameCopier.isCopy`) and the bot logs no guess
made on one: the matchup's tally fell from 56 to 1.6 a game for the plain bot (6 guesses in 4 games, the 6 real prompts
in the trace) and from 43 to 7.8 for the searching one. The real prompts stay at random, since the order made no
difference when it was measured (above, deck order).

## What search knows, without search; more people; a better judge (2026-11-02/04)

**Search stays off the server** -- the host's CPU, not a person's wait, is the limit (the user does not host it) -- so
what it knows was to go into the network. **It did not.** search@sp-g07 against itself, 1,600 games recorded 44,369
searched decisions with each candidate's value (`-Dsearch.boards`); search overrules the network on 60% of them, but
best and second-best are within 0.001 on half and more than 0.05 apart on only 10%: mostly tie-breaks. sp-g07's
network trained on all of them (sp-s1): 49.3 / 49.7 (network half the skirmish) +- 1.2 against sp-g07; also reading
the skirmish probe (sp-s1p, `--probe`, people's boards re-replayed with probes): 49.8 / 49.6 / 47.3 (network alone at
skirmishes). Only the 4,695 clear decisions, weight 8 (sp-s2): 51.1, then 49.8 on a second run. Three ties: stopped.

**2020-21's games.** GEMP's full replays go back to March 2020 and 2021's Movie Block months are bigger than 2022's.
`labels/scripts/month.sh` (download, unpack only Movie block's games, manifests, decklists, routes, HumanReplay with
probes, then gzip / tar.zst: 2.6 GB a month to ~100 MB) over 22 months: **47,859 games, 3,288,891 boards** (33-38%
of decisions reproduced, 28% in June 2021), 1.7 GB on disk. The summaries have no "Loser" field (the other player).
board_net2 reads them gzipped, `--train 21-05:0.4` for a share of a month (all of it is ~30 GB of arrays).
**sp-m1**: sp-g07's network, two epochs on 2022 + 40% of each older month (2.48M boards): July agreement card plays
73.4 -> 74.3, Fellowship 67.3 -> 68.4, Shadow 63.5 -> 64.3, skirmish 80.3 -> 80.9, reconcile 58.2 -> 59.8, win AUC
0.71 -> 0.735. As a bot at sp-g07's mix **50.2 +- 1.2** against sp-g07 and July agreement 76.37% (sp-g07 76.08% on the
same 36,426 decisions): passes the adoption rule, recommended for the server -- as strong, more human, the same cost. The network given more say
still loses (70% of most decisions 47.8; 40% of skirmishes 50.0): more data made it more human, not stronger.

**The judge.** Outcome-only, two positions a game an epoch, best on July kept (judge-g07: 0.760). The same recipe on
2022 + 40% of 2020-21 (62,968 games) and the league's positions, from judge-g07 (**judge3**): **0.776** at its best,
0.774 over its last four epochs, route 55.6%. `--td-from <judge> --td-lambda` bootstraps the outcome target from the
teacher's readings of the later positions in the game (TD(lambda), flipped where the next row is the other player's);
**judge4**, judge3's data with TD 0.9 from judge3 (targets for 2,543,780 rows of 62,968 games): 0.778 at its best,
0.776 over its last four epochs, route 56.1% -- a little over judge3 (+0.002 AUC, +0.5 route), within what epochs
vary by. Both clear judge-g07 by ~0.015; judge4 is the one to try in search. Whether a better judge makes search stronger is not
measured yet: search@sp-m1 with the new judge against search@sp-m1 with judge-g07, both seats searching, ~4 hours
(labels/scripts/judge-search.sh, cancelled on 2026-11-04 for lack of time).

**Dashboard feeds** (commit fb8b9c58c): any job appends JSON records to labels/feed/<stream>.jsonl (scripts/feed.py,
simulation.Feed, board_net2 --feed, every BotVsBot run by default) and the page's Live section draws each stream from
its fields -- progress, a matchup with its interval and a game ticker, a month calendar, counts, small charts, a log.

## Why the bots do not race (2026-11-05)

**The style gap.** `scripts/people_style.py` reads people's 2022 games (19,439) into BotVsBot's `-Dbvb.gameLog`
shape, `scripts/style_compare.py` sets them side by side (turns counted at Fellowship phases: a replay changes player
~6 times in setup). sp-m2 against itself: the player going first wins 50.3% (people 54.2%); "move again?" answered yes
10-11% (people 24-26%); board-ended games end with the Ring-bearer killed 61% (42%), at site 9 24% (38%); companions
dead 2.1-2.3 (1.7-1.9). Minions in play as the Shadow phase ends -- the one count both sides read alike -- 1.80 (1.85).

**Not the move decision alone, not the assignments.** The network decides moves badly in bot games (alone 0.3-1.8%
yes, 47.1 +- 1.2 against sp-m2) though on people's July positions it is calibrated (P(yes) 25.0% where they said yes
23.9%): the positions differ. `-Dbvb.boardsKinds=move` records a bot's move positions; `scripts/move_positions.py`:
at the same site the bots' fellowship has 2-4x the companions dead (site 2: 0.19 against 0.05; site 4: 0.67 against
0.23), more exhausted, the Ring-bearer ~0.5 vitality lower -- and at matched site, vitality or burdens the bots still say
yes about half as often. The counterfactual on people's own July games and decks (sp-m2, `--cf-deaths --cf-phases
ASSIGNMENT,SKIRMISH`): its Free Peoples choices cost +0.020 +- 0.014 companions where they differ, assignments +0.001
-- the deaths in bot games are the 2024-25 test decks and the bots' Shadow side, not the assignments. Moves
(`--cf-only "another move"`, played to the end, 16 times): where the person moved and the bot would not, the bot's
answer -12.1 +- 2.4 points; where the person stopped and the bot would move, +13.9 +- 2.6 (October's sel10-e: -11.1 /
+12.9). The play-outs are the bots', whose Shadow side lets a moving fellowship off.

**A move threshold between.** `move-threshold` 0.35 / 0.25 on sp-m2: against sp-m2 49.6 / 48.8 and 48.1 +- 1.2;
yes 17-19% / 25%; the move counterfactual on September (held out) bot - human where they differ: sp-m2 -5.7 +- 4.5,
0.35 **+5.2 +- 4.4**, 0.25 +9.5 +- 3.3; July agreement 0.35 76.36% (sp-m2 76.48%). **sp-m3 = sp-m2 with 0.35**: level
with the bots, better than people on moves. Where 0.25 loses (GameLog's movedAgainOn and deadByTurn,
`scripts/double_moves.py`, 6,334 games): not in its double-move turns (companions lost that turn 0.43, the turn after
0.37, against 0.47 / 0.40 in its other turns) but in ordinary turns (0.47 against sp-m2's 0.39) -- it meets harder
sites sooner with fewer Fellowship phases behind it. Whether that pays against people the bot league cannot say.

**The sampled network is not a human stand-in.** `board-net2-sample` (a temperature) makes the network's choices
draws from its distribution; sp-m2's network deciding alone that way won 26.5% (T 1.0), 36.7% (0.3), 34.6% (0.5)
against sp-m2 and moved again 0.4-2% of the time -- in the positions bot games reach the network rarely gives moving
much probability, and a lower temperature sharpens that. Against it (T 0.3 / 0.5, 4 games a matchup, +- 1.7): sp-m2
63.9 / 64.6, sp-m3 62.6 / 63.6, t25 61.0 / 60.9. A cautious opponent again, and racing costs against it too; the
racing question needs people at the table.

## Cheaper search, and two networks that add nothing (2026-11-06)

**search@sp-m3 with judge4 against sp-m3: 53.6 +- 1.7 at 20.9 CPU-seconds a game** (plain sp-m3 ~2.5). Searching
now records the bot's own answer and the network's top probability; `scripts/search_gate.py` on 32,590 searches:
search changed the answer 28% of the time and the top 10% of searches hold 97% of the summed gain (inflated by the
pick being the noisiest high value), but nothing known before searching finds them -- the 10/25/50% the network is
least sure of keep 10/25/52% of the gain, a gradient-boosted gate (context, certainty, options, state) 13/34/62%; the
spread of the play-outs' values 59/87/99%.

**Two rounds** (`-Dsearch.stage1=1 -Dsearch.spread=s`): one play-out a candidate, the rest only where they spread the
candidates by s or more, else the bot's own answer. Against sp-m3 (+- 1.7): s 0.05 **54.0 at 9.3 CPU-s/game** (77% of
searches stopped after the first round), 0.1 52.0 at 9.3 (90%), 0.2 51.8 at 6.4 (97%). A JFR profile of it (120
games): the network ~55% of the time (native ONNX, sampled half as often as Java), trees ~13%, engine ~13%, EffectProbe
~8%, board records ~5%, game copies ~3%. Trees-only bots playing the play-outs (`-Dsearch.policy=<dir>`, sp-m3-trees):
3.8 CPU-s/game against 7.3. Also `-Dsearch.stage1Mode=judge` (the first round judges each candidate's next position,
no play-out) and `-Dsearch.keep=N` (only the best N into the second round).

**Averaging networks: nothing.** Two of sp-m1's (board_net2 `--seed` draws other shares of the sampled months),
`nn/eval_ensemble.py`: July card plays 74.3 / 74.2 -> 74.3, Fellowship+Shadow 66.7 / 66.7 -> 66.8, AUC 0.736.
**The plan as an input: nothing.** `--plan` (how this player's game ended, six ways, hidden 30% of rows), one epoch from
sp-m1's network, `nn/eval_plan.py`: July card plays told nothing 74.6, the true ending 74.4, its own outcome head's
likeliest win 74.5 (sp-m1 74.3). Knowing the ending does not help predict people's choices: the network already reads
what they are playing for off the board. No strategy-specific networks.

## A judge for bot positions, and four cheap ideas (2026-11-07/08)

**judge5 / judge5b**: judge4's recipe plus 282,360 positions of sp-m3 against itself (20% of decisions, 6,400 games on
the training decks); judge5 d 256 from judge4, judge5b d 384 x 6 layers from scratch, 20 epochs (`nn/eval_judge.py`).
Win AUC on July's people / held-out bot positions (1,584 games on the test decks): judge4 0.778 / **0.685**, judge5
0.780 / 0.734, judge5b **0.785 / 0.750**. In two-round search against sp-m3 (+- 1.2): judge5b 54.3 at 9.3 CPU-s/game,
judge4 that night 53.0 (54.4 the night before). A much better judge of who wins, not a clearly stronger search: telling
apart one decision's nearly equal options is another question. Nor is it noise: 8 play-outs in the second round instead
of 3, 54.2 +- 1.2.

**Racing that adapts to the opponent** (`move-adaptive`: the threshold moved by the minions the opponent sent in this
player's turns, from 1.8): 0.10 a minion 50.1 +- 1.2 against sp-m3, 0.20 48.1. Nothing.

**The judge as teacher** (`board_net2 --awr-*`): 709,441 decisions of sp-m3 against itself (3,200 games), each weighted
by exp(change in judge5's estimate of its player's chance / 0.05), clamped 1/5..5 (advantage sd 0.097, 9% at the cap),
with people's games; sp-m1's network one epoch. In sp-m3's directory: 49.0 +- 1.2; the same with every weight 1:
49.7. July 74.2 / 74.3. Nothing.

**Strong players only, 2020-22** (`scripts/player_ratings_all.py`: Bradley-Terry over 67,298 games, 608 players with 20+;
the top third, 200 at 1607+, 64% wins; `board_net2 --players`): sp-m1's network one epoch on their decisions alone.
July (`nn/eval_players.py`) with them 74.58 -> 74.70%, with the rest 74.17 -> 73.81%; in sp-m3's directory 50.9 +- 1.2.
October's 2022-only weighting was level; three years and a sharper cut, level again.

## Searching more kinds of decision; tuning every dial (2026-11-08/09)

**Wider search.** Two-round search (stage1 1, spread 0.05) with judge5b, the per-game cap raised to 150, against sp-m3:

| searched | result | CPU-s/game |
|---|---|---|
| skirmish and Shadow plays | 53.9 +- 1.7 (54.3 +- 1.2 the day before) | 11.3 |
| + Fellowship plays (play-outs to the turn's end) | 56.0 +- 1.7 | 24.4 |
| + "move again?" | 53.4 +- 1.7 | 11.3 |
| + maneuver, archery, assignment and regroup plays | 56.2 +- 1.7, again 54.8 +- 1.2 | 11.6 / 11.3 |
| all of them and Fellowship | 56.4 +- 1.7 | 26.4 |

Pooled, the other phases add about a point (~55.3 against ~54.2) for nothing; Fellowship about one more for twice the
CPU; moves nothing (between bots, as every racing test). **The strong bot: search@sp-m3-j5 with
`-Dsearch.contexts=skirmish,shadow,maneuver,archery,assignment,regroup`, ~55 at ~11.5 CPU-s/game (sp-m3 ~2.5).**

**Tuning every dial** (`scripts/tune.py`, SPSA, 40 steps of theta+ against theta- on the training decks, 1,600 games a
step): the trees' share at large decisions 0.6 -> 0.865, skirmish 1.0 -> 0.93, move 1.0 -> 0.90, reconcile 0.6 -> 0.48,
Free Peoples assignments 0.6 -> 0.60, move threshold 0.35 -> 0.377. The tuned bot against sp-m3 on the test decks:
**50.7 +- 1.2.** The hand-set dials were already near the best; their combinations hide nothing.

## The strong bot at under twice the plain bot's cost (2026-11-09)

The network is ~55% of a search game's time. `nn/quantize_onnx.py`: the encoder's 24 MatMuls in 8-bit (dynamic), the
rest in float -- all layers in 8-bit changed the top choice on 5 of 200 parity boards (log-probability drift 0.57),
the encoder's alone on none (0.07), 1.4-1.6x faster a call (main 6.7 -> 4.8 ms, judge5b 16.9 -> 10.6). Wide two-round
search against sp-m3 (skirmish, Shadow, maneuver, archery, assignment, regroup; judge5b):

| | result | CPU-s/game |
|---|---|---|
| float | ~55.3 (56.2 +- 1.7, 54.8 +- 1.2) | 11.5 |
| encoder in 8-bit (sp-m3-j5-q8e) | 54.3 +- 1.7 | 8.6 |
| **and trees-only play-outs** (`-Dsearch.policy=bot-models-exp/sp-m3-trees`) | **54.4 +- 1.7, 54.1 +- 1.2** | **4.6-4.7** |

**The strong bot: search@sp-m3-j5-q8e with trees-only play-outs, ~54.2 against sp-m3 at ~4.7 CPU-s/game (sp-m3
~2.5).** Trees-only play-outs cost ~2 points when only skirmishes and Shadow plays were searched (52.1 against 54.4);
searched widely, none that shows.

*Corrected the same day:* "under twice" compares whole games, and sp-m3 plays the other side of both. A side, the
strong bot costs 4.62 - 1.11 = 3.5 CPU-s against sp-m3's 1.11: **3.1 times**. See the next section.

## A sharper yardstick, every bot on one chart, and what the network buys (2026-11-09)

**Search tuning, stopped.** Five settings of lambda and spread on the training decks, 3,200 games each, +- 1.7:

| lambda | spread | against sp-m3 | CPU-s/game |
|---|---|---|---|
| 0.02 | 0.03 | 54.4 | 5.02 |
| 0.02 | 0.05 | 53.4 | 4.58 |
| 0.02 | 0.08 | 53.2 | 4.12 |
| 0.05 | 0.03 | 52.6 | 4.95 |
| 0.05 | 0.05 (the setting in use) | 53.2 | 4.63 |

All within noise of each other; the dials stay. At +- 1.7 a setting, a one-point dial costs ~12,000 games to see, so
the yardstick came first.

**Paired seeds (`--seed N`, on by default with a random seed that is printed).** Games 2j and 2j+1 of a matchup are a
pair: the bots swap decks and both games are dealt the same cards -- the game's seed is a hash of the base seed, the
two deck names and the pair number, and the search's rollout worlds are drawn from it too. The engine's players are
named by deck ("~1", "~2"), not by bot, so the deal cannot depend on which bot sits where. A bot against itself splits
every pair 1-1 with mirror-image games (60 of 60); the same seed replays every game (120 of 120 plain, 40 of 40 with
search, the search's counters identical). The summary line gives the interval by pair, 1.96 x sd(pair scores) /
sqrt(pairs), with the binomial one beside it, and the pairs won twice, split, lost twice. `--seed off` is the old
behaviour.

| comparison | games | by pair, seeded | by pair, unseeded | binomial |
|---|---|---|---|---|
| sp-m3 against sp-m2 (close bots; 265 of 300 pairs split) | 600 | +- 1.94 | +- 3.35 | +- 4.0 |
| the strong bot against sp-m3, training decks, seed 1: **54.2** (254 / 1,227 / 119) | 3,200 | +- 1.17 | -- | +- 1.73 |
| old unseeded logs, pairing alone | 6,330 | -- | +- 1.06-1.08 | +- 1.23 |

So about four times fewer games for two near-identical bots and 2.2 times fewer for search against plain. Two runs on
the same seed against the same opponent can be matched game by game: `python3 -I scripts/paired.py x.jsonl y.jsonl`
gives X - Y (sp-m3 and sp-m2-t25 each against sp-m2: +1.5 +- 2.09 matched, +- 3.12 by pair unmatched, +- 5.66
binomial). `labels/nn/paired/strong-l0.05-s0.05-train-seed1.jsonl` is the strong bot's baseline for matched tuning.

**The Pareto chart (dashboard).** `dashboard/bots.json` holds one hand-kept entry per bot version (111): what it is,
its parent, one BotVsBot result with its interval, a CPU cost, July agreement, and where each number came from. The
page draws every version at its cost a side against its win rate against sp-m3 -- filled if it played sp-m3
directly, hollow if chained through head-to-heads (log-odds added, variances summed, so chained bars are wide) --
with the frontier as gold steps, a toggle for July agreement, and each version's explanation on tap. The old
self-play panels are gone. To add a bot, append one entry naming its parent and its sources; the page picks it up
within a minute.

**Costs under equal conditions.** Earlier costs were from different days and loads (sp-g07 read 0.80 a side, sp-m3
1.25). Each bot against itself on the first 100 test matchups x 2 games, one run at a time, one evening
(`labels/scripts/cost-bench.sh`), CPU-s a game; halve for a side:

| bot | a game | | bot | a game |
|---|---|---|---|---|
| sp-m3 (first and last run) | 2.24, 2.19 | | sel10-probe | 0.25 |
| sp-m2 | 2.20 | | sel10-gc, sel10 | 0.18 |
| sp-m1 | 2.05 | | sel10-e | 0.28 |
| sp-g07 | 2.19 | | h4m-d4a | 0.12 |
| sel10-net6 | 0.74 | | oct-v2-real | 0.07 |
| sel10-big5 | 0.30 | | the five pool styles | 0.25-0.31 |

Every bot with the combined network costs the same, ~1.1 a side; the trees bots ~0.1-0.15.

**What the network buys.** The chart's cheap end was all chained, so two direct runs: test decks, 4 games a matchup,
seed 1, 3,168 games each.

| against sp-m3 | result, by pair | pairs won twice / split / lost twice | CPU-s a side |
|---|---|---|---|
| sp-m3-trees (sp-m3 with the network taken out) | **49.8 +- 1.4** | 236 / 1,107 / 241 | 0.13 |
| sel10-big5 (the last trees-only bot, 2026-10-27) | 49.4 +- 1.4 | 237 / 1,092 / 255 | 0.21 |

**Against bots the network adds nothing that 3,168 seeded games can see, at eight times the cost a side.** What it
adds is agreement with people: 75.1% order-free for sel10-big5, 76.4% for sp-m3. So for strength against bots the base to
build on is the trees; the network is for playing like a person. The next thing to try is search with the trees
deciding at the root as well as in the play-outs, the judge the only network left.

**The network unread where it decides nothing.** sp-m3's mix gives the trees a share of 1 at skirmish actions and
"move again?", and the network was read there all the same -- an inference a decision whose answer was multiplied by
zero. `BoardNet2.treesAlone`: where the share is 1 and nothing is sampled it is not read. The seeded
trees-against-sp-m3 run again: **3,168 of 3,168 games identical** (winner, turns, every count in the game log), and
sp-m3 against itself 2.22 -> **1.73 CPU-s a game (0.87 a side, -22%)**. Costs "against sp-m3" from before carry
`opp_side: 1.11` in bots.json.

**Search on the trees (`-Dsearch.root=bot-models-exp/sp-m3-trees`).** The bot that answers is sp-m3-trees; its
scores (the logits of the listwise probabilities, softmaxed) are what the gate reads, what names the top-k
candidates and what anchors the answer; sp-m3-j5-q8e lends only its judge. Card actions only -- "move again?" is not
searched. Test decks, 4 games a matchup, seed 1, 3,168 games, the strong bot's other settings unchanged:

| against sp-m3 | result, by pair | CPU-s a game | a side | searches a game |
|---|---|---|---|---|
| search on the network's reading (the strong bot until now; unseeded, test decks) | 54.1 +- 1.2 | 4.72 | 3.6 | 18.5 |
| **search on the trees** | **55.8 +- 1.3** (336 / 1,095 / 153) | **4.23** | **3.4** | 24.3 |
| the trees alone, same seed | 49.8 +- 1.4 | 1.08 | 0.16 | -- |

Matched game for game against the trees alone: **+5.9 +- 1.6** (unmatched by pair +- 1.9, binomial +- 2.45). At
least as strong as the network-rooted search and with no policy network at all -- but not the 1.1 a side cheaper
that dropping it promised: the trees' probabilities are flatter than the network's, so the 0.6 gate lets 24 decisions
a game through instead of 18.5, and a search costs the same 0.13 s (5.1 play-outs of 14 steps and 4.9 judge
readings; 73% stop after the first round, as before). **The cost is now the search itself, ~3.2 of the 3.4: about
1.3 of it the judge (120 readings a game at ~10.6 ms) and 1.9 the play-outs (copying the game and ~14 tree
decisions, ~15 ms each).** So the next cuts are a cheaper judge and fewer searches (the gate, on the trees' scale).

**Fewer searches or fewer candidates? Fewer candidates.** A sweep on the training decks (seed 1, 3,200 games a
setting, each +- 1.4 by pair; `labels/nn/paired/trees-root-sweep.tsv`), every setting matched game for game against
gate 0.6, k 3:

| gate | k | against sp-m3 | matched against 0.6 / 3 | CPU-s a game | searches a game |
|---|---|---|---|---|---|
| 0.6 | 3 | 54.6 | -- | 4.32 | 24.5 |
| 0.5 | 3 | 53.4 | -1.2 +- 1.3 | 3.32 | 15.8 |
| 0.4 | 3 | 52.6 | -2.0 +- 1.4 | 2.52 | 10.2 |
| **0.6** | **2** | **54.1** | **-0.6 +- 1.2** | **2.92** | 24.7 |
| 0.5 | 2 | 52.5 | -2.2 +- 1.5 | 2.34 | 15.9 |

A tighter gate gives up strength in step with the searches it drops: the decisions between 0.5 and 0.6 are worth
searching. The third candidate is worth little: dropping it takes a third off the game for 0.6 of a point. (On the
same seed the trees-root search at 0.6 / 3 against the network-rooted strong bot: +0.4 +- 1.8.)

Confirmed on the test decks (seed 1, 3,168 games), gate 0.6, k 2: **54.7 +- 1.4** by pair (328 / 1,077 / 179) at
**2.99 CPU-s a game, 2.1 a side** -- 236,000 play-outs where k 3 ran 391,404, 84% of searches stopping after the
first round (73% at k 3). Matched against k 3 on the same games: **-1.1 +- 1.2** (1,218 of 1,584 pairs won exactly
the same games); against the trees alone: **+4.9 +- 1.5**. Neither difference from k 3 is outside its interval, but
both point the same way, so read it as about a point for 1.2 CPU-s a side: k 2 is the strong bot to run by default
(five-sixths of the gain at under two-thirds of the cost), k 3 the one when the last point matters. Both are on the
frontier.

**A cheaper judge: the same one read leaner, not a smaller one (2026-11-10).** A profile of the k 2 bot over 200
games: 38% of a game's CPU is the judge's ONNX call, 40% the play-outs (trees ~15%, engine 12%, the skirmish probe
8%, game copies 5%), 17% both bots' live play, 5% loading and encoding boards. Two ways at the 38%, each the same
search on the same seed (test decks, 3,168 games), matched game for game against judge5b in 8-bit:

| judge in the search | ms a board (`nn/time_onnx.py`) | against sp-m3 | matched against judge5b |
|---|---|---|---|
| judge5b, d 384 x 6, 8-bit (sp-m3-j5-q8e) | 13.2 | 54.7 +- 1.4 | -- |
| judge5, d 256 x 4, 8-bit (sp-m3-j5a-q8e) | 6.1 | 52.7 +- 1.4 | **-2.0 +- 1.3** |
| **judge5b exported lean, 8-bit (sp-m3-j5L-q8e)** | **6.8** | **54.7 +- 1.4** | **+0.0 +- 0.06**: 1,583 of 1,584 pairs the same games |

The smaller judge gives back two of the search's five points: on held-out bot positions its AUC is 0.734 against
0.750, and the search's strength has followed that number at every step so far (judge4 0.685, judge5 0.734, judge5b
0.750). The lean export (`export_onnx2.py --lean`) is judge5b itself with the work that does not depend on the board
taken out of the reading: each card's vector is looked up instead of computed (`card(table[i])` ran for every card in
play and all 288 slots of the six piles), a pile card's layer is folded into that table, and the judge file computes
the outcome head alone (the option and assignment heads were ~15% of a reading and the search never reads them).
PyTorch against PyTorch the outcome moves 3e-7; in the bot, one pair of 1,584 played differently. Both runs shared
the machine with a training job, so their CPU figures (2.82 a game lean, 2.76 small, against 2.99 measured alone)
understate the saving; a clean timing is owed. **So the judge to make cheaper is not a smaller one, and a better one
is worth points**: the next step is more bot games for it (it has seen 6,400; `labels/scripts/judge7-positions.sh`
plays 64,000 of the trees against themselves).

**A smaller judge after all, trained from scratch (2026-11-10, later).** The paragraph above read judge5's loss as
"smaller loses". It was judge5's training, not its size: judge5 was judge4 carried on at a low rate with dropout 0.3.
judge5b's own recipe from scratch at two smaller sizes (`labels/scripts/judge6.sh`, 20 epochs), win AUC on July's
people / held-out bot positions:

| judge | size | July people | bot positions | ms a board, lean 8-bit |
|---|---|---|---|---|
| judge5 | d 256 x 4 (from judge4) | 0.780 | 0.734 | 6.1 (not lean) |
| judge5b | d 384 x 6 | 0.785 | 0.750 | 6.4 |
| judge6s | d 128 x 2 | 0.776 | 0.745 | -- |
| **judge6m** | **d 192 x 3** | 0.780 | **0.752** | **1.2** |

judge6m in the same seeded search (sp-m3-j6mL-q8e, test decks, 3,168 games, the machine all but its own): **54.6 +-
1.4** against sp-m3 (327 / 1,077 / 180) at **2.52 CPU-s a game, 1.65 a side**; matched against judge5b lean **-0.1
+- 1.3** (1,209 of 1,584 pairs the same games). The search's strength followed the bot-position AUC again, and the
judge is now ~0.1 of the 1.65. **The strong bot is `search@bot-models-exp/sp-m3-j6mL-q8e`: 1.65 a side where it was
2.1 this morning and 3.4 yesterday, twice sp-m3.** What is left is the play-outs. Queued: judge7 (judge5b carried on
with the 64,000 trees games) and judge7m (judge6m's size from scratch on the same), each in this search
(`labels/scripts/judge7.sh`, `judge7m.sh`).

**Three candidates with the small judge**: 56.0 +- 1.3 against sp-m3 (331 / 1,111 / 142) at 3.46 CPU-s a game,
**2.6 a side** (3.4 with judge5b); matched against two candidates **+1.3 +- 1.2**. The third comparison of k 3 with
k 2 on seeded games (+1.1, +0.6, +1.3, each +- 1.2): about a point, for 0.95 CPU-s a side now.

**More bot games do not make the judge better (judge7).** judge5b carried on for 8 epochs with 64,000 games of
sp-m3-trees against itself added (671,782 positions; bots a tenth of its games before, half now): bot-position AUC
0.750 -> 0.755, July 0.785 -> 0.785, and in the search **54.2 +- 1.4, -0.6 +- 1.2 matched against judge5b**. The
judge is not short of bot data; its AUC is near what a position tells about the result. (That run had the machine to
itself: judge5b lean is 2.42 CPU-s a game, 1.55 a side.)

**Search more decisions: the gate opened (2026-11-10, afternoon).** With the judge nearly free a search is cheaper,
and the gate had only ever been tightened. The small-judge bot on the test decks, seed 1, 3,168 games a setting,
each +- 1.4 by pair; costs with a judge training on the GPU alongside (slightly high):

| gate | k | against sp-m3 | matched against 0.6 / 2 | CPU-s a game | a side | searches a game |
|---|---|---|---|---|---|---|
| 0.6 | 2 | 54.6 | -- | 2.52 | 1.65 | 25 |
| 0.8 | 2 | 56.0 | +1.4 +- 1.3 | 2.95 | 2.1 | 37 |
| **1 (every card action)** | **2** | **56.8** | **+2.2 +- 1.4** | 3.46 | **2.6** | 52 |
| 0.6 | 3 | 56.0 | +1.3 +- 1.2 | 3.46 | 2.6 | 25 |
| 0.8 | 3 | 56.6 | +1.9 +- 1.5 | 4.06 | 3.2 | 37 |
| 1 | 3 | 57.1 | +2.5 +- 1.6 | 4.84 | 4.0 | 52 |

The decisions the trees are fairly sure of are worth searching too: the search overturns 7% of them at gate 1
(12,100 of 164,889) against 10% under 0.6, and they add up to two points. Opening the gate buys more than the third
candidate at the same cost (56.8 against 56.0 at 2.6 a side; matched +0.9 +- 1.5), and with the gate open the third
candidate adds 0.3 for 1.4 CPU-s a side. `-Dsearch.gate=1.01` is the open gate (the 150-a-game cap is rarely met).
Six settings were compared on one seed of the test decks, so the order among neighbours is not settled; the gain
from opening the gate is (0.6 -> 0.8 -> 1 rises at both k).

**The open gate confirmed off the decks it was chosen on.** Training decks, seed 2, 3,200 games each, k 2, small
judge: gate 0.6 **53.9 +- 1.4**, gate 1 **57.3 +- 1.4**; matched game for game **+3.3 +- 1.4** (1,121 of 1,600 pairs
the same games). 2.35 and 3.42 CPU-s a game (another search ran beside the first). With the test decks' +2.2: the
open gate is worth two to three points for about one CPU-s a side. **The strong bot is gate 1, k 2.**

**The judge's AUC stops telling (judge7m).** judge6m's size from scratch on judge7's data (the 64,000 trees games
in): bot-position AUC **0.752 -> 0.773**, far the best of any judge (July 0.780 -> 0.779) -- and the same seeded
search **54.6 +- 1.3, 0.0 +- 1.4 matched against judge6m**. From 0.685 to 0.750 the search followed the AUC; past
that it does not. Whatever limits the search now, it is not how well the judge ranks whole-game positions; the judge
question is closed until the search asks something else of it (two answers' positions a few steps apart differ by
far less than two games do).

**Clean costs, and Fellowship plays (2026-11-10, evening).** Today's costs above were taken with a judge training
beside them and are ~15-20% high. Alone on the machine, the same seeded runs again (each replayed its first run
exactly, 1,584 of 1,584 pairs):

| the strong bot (small judge, k 2) | against sp-m3 | CPU-s a game | a side |
|---|---|---|---|
| gate 0.6 | 54.6 +- 1.4 | 2.03 (2.52 beside the training) | **1.16** |
| **gate 1** | **56.8 +- 1.4** | 2.93 (3.46) | **2.06** |
| gate 1 + Fellowship plays (cap 300 a game) | 57.3 +- 1.4 | 5.34 | 4.47 |

Fellowship plays on top of the open gate: **+0.5 +- 1.5** matched, for more than twice the cost (73 searches a game
against 52, play-outs of 22 steps to the turn's end against 12). Not worth it; the other phases' open gate is.
So: sp-m3 0.87 a side; the strong bot at gate 0.6 1.16 (+4.6 points for a third more CPU); at gate 1 2.06 (+6.8).
Trap: `paired/judge-k.sh` put EXTRA before its own `-Dsearch.contexts`, and the last `-D` wins, so a contexts
override did nothing (the first Fellowship run was the gate-1 run again); `judge-kx.sh` puts EXTRA last.

**Overnight 2026-11-10/11: play-outs halved for nothing, the gate on a second seed, and the other formats**
(`labels/nn/paired/overnight-1110.sh`, `.log`; the machine to itself; small judge, k 2, against sp-m3).

*Cheaper play-outs at the open gate* (test decks, seed 1, matched against gate 1's 56.8 at 2.93 CPU-s a game):

| change | against sp-m3 | matched | CPU-s a game | a side |
|---|---|---|---|---|
| **second round of 2 play-outs, not 4** (`-Dsearch.rollouts=2`) | **57.0** | **+0.2 +- 0.6** | **2.47** | **1.60** |
| second round of 3 | 56.9 | +0.1 +- 0.5 | 2.71 | 1.84 |
| spread 0.02 | 56.6 | -0.2 +- 1.3 | 3.57 | 2.70 |
| rollouts 2 and spread 0.02 | 56.3 | -0.6 +- 1.4 | 2.69 | 1.82 |
| spread 0.1 | 55.7 | -1.1 +- 1.3 | 2.64 | 1.77 |
| gate 0.9 | 56.1 | -0.7 +- 1.1 | 2.80 | 1.93 |

Two play-outs in the second round play almost the same games (the interval is +- 0.6) for 0.46 CPU-s a side less.
Spread 0.05 stays (0.02 costs more and gains nothing; 0.1 loses a point); the gate stays open.
**The strong bot: gate 1, k 2, rollouts 2 -- 57.0 +- 1.4 at 1.60 a side** (yesterday morning: 54.7 at 2.1).

*The gate on seed 2* (test decks): 0.6 54.4, 0.8 55.4 (+1.0 +- 1.3), open 55.7 (**+1.2 +- 1.4**). With seed 1's
+2.2 and the training decks' +3.3: about two points, the same sign each time.

*Other formats* (`suite-by-*`, seed 1; 1,600-2,400 games each, 800 for King):

| format | gate 0.6 | gate 1 | matched | CPU-s a game, gate 1 |
|---|---|---|---|---|
| Fellowship block | 52.5 +- 1.7 | 54.0 +- 1.7 | +1.5 +- 1.5 | 2.18 |
| Movie | 52.6 +- 1.7 | 56.4 +- 1.8 | +3.9 +- 1.9 | 2.70 |
| Expanded | 55.3 +- 1.7 | 56.5 +- 1.7 | +1.2 +- 1.8 | 2.92 |
| Towers block | 54.4 +- 2.1 | 55.9 +- 2.2 | +1.5 +- 2.0 | 2.47 |
| King block | 53.6 +- 2.7 | 55.8 +- 2.8 | +2.1 +- 2.9 | 2.70 |

The search beats sp-m3 in every format and the open gate adds to it in every one.

**One play-out is not enough** (`-Dsearch.rollouts=1`, 2026-11-11): 56.3 +- 1.4, **-0.7 +- 1.6** matched against two,
and no cheaper (2.50 CPU-s a game against 2.47) -- with one world there is no first round to stop after, so every
search answers from a single play-out and overturns 32% of decisions instead of 7%. Two stays.

**The strong bot as the trees' teacher (2026-11-11, running).** `-Dsearch.steps=<file>`: Searching writes each card
action whose search ran both rounds as BotTeach's labels (a step an option played out; the search's answer good, the
others bad; probe included), ~7 decisions a side a game. `labels/scripts/teach-1111.sh`: the open-gate bot against
itself, 40,000 games on the training decks -> `labels/nn/teach-1111/steps.jsonl`; `teach-fit-1111.sh` then refits
the skirmish, Shadow and other card-action slots in turn on their old data plus the teacher's rows (sp-m4a/b/c), each
against sp-m3 on the seeded test decks and matched against sp-m3-trees. Results in `teach-1111/fit.log`.

**The teacher's first round: the trees two points stronger at the same cost (2026-11-12).** 40,000 games of the
strong bot against itself (39,994 finished, 3.05 CPU-s a game) gave 1,705,326 label rows: 4.23M decisions searched,
845,000 through both rounds and written, 314,724 answered differently from the trees. Each slot refit on its old data
plus its teacher rows (500 x 96 trees, the old row caps, so the teacher is a quarter to a half of each fit), each
bot against sp-m3 on the test decks, seed 1, 3,168 games, matched against sp-m3-trees (49.8):

| bot | slots refit | teacher rows | fit | against sp-m3 | matched against sp-m3-trees |
|---|---|---|---|---|---|
| sp-m4a | skirmish | 771,114 | 157 min | 51.5 +- 1.4 | **+1.6 +- 1.1** |
| **sp-m4b** | + Shadow | 433,184 | 269 min | **52.0 +- 1.4** | **+2.2 +- 1.5** |
| sp-m4c | + maneuver, archery, assignment, regroup | 501,028 | 88 min | 51.8 +- 1.4 | +1.9 +- 1.7 |

The first gain to the cheap bot since sel10-big5: the skirmish slot carries most of it, the Shadow slot perhaps half
a point more, the small phases nothing. **sp-m4b is the trees to build on** (0.16 CPU-s a side, as before). A third
of the search's seven points are in the trees after one round. Not yet measured: agreement with people, the bot with
sp-m3's network on top, and the search on these trees (the second round's teacher).

**sp-m4b confirmed; the search does not stack on it.** Training decks (the teacher's own), seed 2, 3,200 games:
sp-m3-trees 49.4, sp-m4b **52.6 +- 1.4**, matched **+3.2 +- 1.4**. The open-gate search rooted and played out on
sp-m4b (test decks, seed 1): **57.0 +- 1.4 at 2.51 CPU-s a game, +0.0 +- 1.5** matched against the search on
sp-m3-trees. The trees closed two of the seven points; the search's level did not move. So a second round has no
stronger teacher -- it can only pull the trees further toward the same 57.

**sp-m4: the cheap bot with the taught trees -- stronger and as human (2026-11-12).** sp-m4 is sp-m3 with sp-m4b's
card-action trees, network and mix unchanged (the trees decide skirmishes alone, 0.6 elsewhere). Agreement with people
on held-out July (30% of decisions, 36,430 asked; `labels/hl/hl-*.tsv`), and sp-m4 against sp-m3 on the test decks,
seed 1:

| | sp-m3-trees | sp-m4b | sp-m3 | **sp-m4** |
|---|---|---|---|---|
| July agreement, all decisions | 75.1% | 75.0% | 76.4% | **76.4%** |
| mean over kinds | 72.5% | 72.4% | 73.5% | 73.5% |
| skirmish plays | 82.4% | 82.9% | 82.6% | 82.7% |
| Shadow plays | 73.5% | 72.8% | 74.0% | 74.3% |
| against sp-m3 | 49.8 +- 1.4 | 52.0 +- 1.4 | -- | **53.0 +- 1.1** (209 / 1,260 / 115) |

By the adoption rule (clearly stronger, no less like people) **sp-m4 replaces sp-m3 as the cheap bot that plays like
people, and sp-m4b replaces sp-m3-trees as the cheapest.** The search's answers did not pull the trees away from
people. The game cost 1.92 CPU-s against sp-m3's mirror 1.73 -- the same models, so longer games or noise; not
re-timed.

**The teacher's second round: under a point (2026-11-13).** 19,200 games of the search on sp-m4b against itself,
Fellowship plays searched too (7.1 CPU-s a game), 1,318,110 rows (218k Fellowship, 517k skirmish, 283k Shadow). Each
slot of sp-m4b refit in turn (`labels/scripts/teach-fit-1112.sh`), each bot against sp-m3 on the test decks, seed 1,
matched against sp-m4b (52.0):

| bot | slot refit | fit | against sp-m3 | matched against sp-m4b |
|---|---|---|---|---|
| sp-m5a | Fellowship (its first teacher rows) | 185 min | 52.8 +- 1.4 | +0.8 +- 1.2 |
| sp-m5b | + skirmish (both rounds' rows) | 368 min | 52.9 +- 1.3 | +0.9 +- 1.3 |
| sp-m5c | + Shadow (both rounds'; October's teacher rows left out) | 290 min | 52.3 +- 1.4 | +0.3 +- 1.5 |

Nothing outside its interval; what there is, is the Fellowship slot's. A teacher no stronger than the first teaches
little more. sp-m4b stays. Trap: the Shadow fit with card text runs out of a 28 GB heap at 1.88M rows, before the
row cap applies (1.6M fits).

**Who fights whom, searched: +4 points (2026-11-13).** The play-time search had only ever branched card plays. With
`assign` among `-Dsearch.contexts`, at each assignment the bot's own answer and the assignment model's next three
(`-Dsearch.assignK`) are played out through the skirmishes they set up and judged after them; the bot's own stands
unless another beats it by `-Dsearch.assignMargin`. The open-gate search on sp-m4b (k 2, rollouts 2), test decks,
seed 1, 3,168 games, matched against the same search without it (57.0 +- 1.4 at 2.51 CPU-s a game):

| margin | against sp-m3 | matched | CPU-s a game | assignments changed (of ~19,800 searched) |
|---|---|---|---|---|
| **0.03** | **61.0 +- 1.4** | **+4.0 +- 1.4** | 3.30 | 2,733 (14%) |
| 0 | 60.8 +- 1.4 | +3.8 +- 1.4 | 3.20 | 4,662 (24%) |
| 0.06 | 60.3 +- 1.4 | +3.3 +- 1.4 | 3.23 | 1,811 (9%) |

6.3 assignments a game for the searching side, half of them stopped after the first round; the margin hardly
matters. **The strong bot: the open-gate search on sp-m4b with assignments searched, 61.0 +- 1.4 against sp-m3 at
~2.4 CPU-s a side** (57.0 at 1.6 without). More in one step than the gate, the judge and the candidates together
since the trees-root search -- and a stronger teacher for the trees, which is what the second round lacked. Next:
assignment labels for FpAssignmentTrainer and ShadowAssignmentTrainer from it.

**The teacher's third round: assignment labels do not teach the assignment model (2026-11-13, night).** 20,000 games
of the assignment-searching bot against itself (5.30 CPU-s a game): 260,747 assignments searched, 35,273 answered
differently, 121,000 through both rounds and written -- 446,291 Free Peoples assignment rows (the search's answer
good, the other candidates bad). FpAssignmentTrainer of sp-m4b refit on ae-assign.jsonl's 463,060 rows plus those
(big5.sh's recipe, 902,563 rows, 17 minutes) -> sp-m6a: **51.0 +- 1.4 against sp-m3, -1.0 +- 1.3 matched against
sp-m4b.** No gain, perhaps a loss. Two readings, not yet told apart: the labels (every candidate that was not the
answer is marked bad, though most were the model's own next choices and within the margin of the answer -- BotTeach
marked only the clearly worse ones and left the rest out; the values are not in the steps, so this needs a new
labelling run to fix), or the gain itself (what the play-outs see of the skirmishes to come is not in the model's
numbers). The run's 1.2M card-action rows from this stronger teacher are unused (`labels/nn/teach-1113/steps.jsonl`).

**Against upstream's shipped bot (`fotr`), for scale (2026-11-13).** Seed 1; the strong bot is the assignment-searching
one.

| decks | strong bot | sp-m4 | how the shipped bot fares |
|---|---|---|---|
| Aragorn v Gandalf, the two decks it was trained on (400 games) | 76.8 +- 3.8 | 70.3 +- 4.1 | no guesses; games end by a dead Ring-bearer or site 9 |
| every starter (`--suite starters`, 824 games) | 89.2 +- 2.0 | 84.1 +- 2.4 | guesses 4.7 answers a game |
| real decks (suite-test, 1,584 games) | 96.5 +- 0.9 | 94.5 +- 1.1 | 1,078 games end with a Ring-bearer corrupted, mostly its own |

CPU, each bot against itself on Aragorn v Gandalf (300 games, beside a labelling run, so ~15-20% high), by card-action
prompt because the shipped bot's games are shorter (6.1 turns, 135 prompts a game, against ~8.8 and ~225): shipped
0.32 ms a prompt (0.04 CPU-s a game); sp-m4b 1.33 (0.30); sp-m4 5.87 (1.31); the strong bot 18.2 (4.26) -- 4x, 18x
and 57x the shipped bot a prompt.

**Overnight 2026-11-13/14: the assignment labels cut by value, and the search confirmed**
(`labels/scripts/teach-1114.sh`, `labels/nn/teach-1114/teach.log`).

*Labels by value.* 16,000 games of the assignment-searching bot against itself, dealt afresh (`--seed off`; **trap:
a mirror with a seed plays each pair's two games identically, so half of rounds 1-3's rows were copies**), 4
play-outs in the second round, each step carrying its option's value (`searchValue`, `searchOwn`, `searchId`).
`labels/scripts/relabel.py`: an assignment good within 0.01 of its decision's best, bad a margin or more below, the
rest left out. FpAssignmentTrainer of sp-m4b on ae-assign.jsonl plus those rows, against sp-m3 on the test decks,
seed 1, matched against sp-m4b:

| bot | labels | decisions kept | against sp-m3 | matched against sp-m4b |
|---|---|---|---|---|
| sp-m6a (round 3) | the answer good, every other candidate bad | ~121,000 | 51.0 +- 1.4 | -1.0 +- 1.3 |
| sp-m6b | margin 0.05 | 91,041 | 52.5 +- 1.4 | +0.5 +- 1.4 |
| sp-m6c | margin 0.1 | 55,216 | 52.5 +- 1.4 | +0.5 +- 1.3 |

The blunt labels were the loss; cut by value they do no harm, and no measurable good. The four points assignment
search finds are in what the play-outs see of the skirmishes to come, not in what this model reads. sp-m4b stays.

*The search itself* (on sp-m4b, open gate, k 2, against sp-m3):

| run | result | matched | CPU-s a game |
|---|---|---|---|
| training decks, seed 2, no assignment search | 58.6 +- 1.4 | -- | 2.75 |
| training decks, seed 2, **assignments searched** | **62.7 +- 1.4** | **+4.1 +- 1.4** | 3.72 |
| test decks, seed 1, five candidate assignments (`-Dsearch.assignK=5`) | 61.8 +- 1.4 | +0.8 +- 0.8 against three | 3.60 |
| test decks, seed 1, four play-outs | 61.2 +- 1.4 | +0.2 +- 0.7 against two | 4.21 |

Assignment search is +4 on both deck sets and both seeds. Five candidates may add under a point for 0.3 CPU-s a
game; four play-outs add nothing.

**Is the search cheating? (2026-11-14, the user's question.)** A play-out deals the opponent's hand again and
shuffles both decks, so it never sees the hand or a draw to come. Two things it does know that a person would not:
the opponent's exact remaining cards (the new hand is dealt from them), and how the opponent will answer (both sides
of a play-out are the search's own trees -- a close model of sp-m3, the yardstick every gain was measured against).
`labels/scripts/fair-1114.sh`:

*Hidden information.* `-Dsearch.peek` keeps the opponent's true hand in the play-outs. The strong bot, test decks,
seed 1: **62.4 +- 1.4, +1.4 +- 1.3 matched against the honest search** (61.0). Seeing the hand itself is worth a
point and a half; knowing only which cards it could be is worth less than that.

*Opponents that play differently.* The strong bot and its own trees (sp-m4b) against the five style-pool bots,
style-matched decks fixed, 16 games a matchup (800 games each, +- 3.5), seed 1:

| pool bot | sp-m4b | the strong bot | edge |
|---|---|---|---|
| racer | 46.3 | 53.8 | +7.5 |
| builder | 45.9 | 54.5 | +8.6 |
| wide fellowship | 55.8 | 62.0 | +6.2 |
| big minions | 45.4 | 55.6 | +10.2 |
| swarm grinder | 42.4 | 52.8 | +10.4 |
| mean | 47.2 | 55.7 | **+8.6** (+- ~2.2; unmatched -- fixed decks have no pairs to match) |

Against sp-m3 the same edge is 9.0 (61.0 against 52.0). **The search's edge is the same against bots of other
styles, and is not hidden information.** What this cannot show is people: the pool bots are still this line of
trees with other Fellowship, Shadow and move-again models.

**Picks and choices searched: +4 more (2026-11-14).** Three kinds of decision nothing searched, added to
`-Dsearch.contexts`: `select` (a pick of exactly one card in play: where a cost or an effect lands, who exerts, which
skirmish next), `arbitrary` (one card from a list shown) and `choice` (a multiple choice of up to four answers; "move
again?" apart). The bot's own answer against up to three others drawn at random (`-Dsearch.selectK`), played out to
the end of the phase, kept unless beaten by `-Dsearch.selectMargin` (0.03, the assignments' guess, not measured).
The strong bot with them, test decks, seed 1, 3,168 games, matched against the strong bot as it stood (61.0 +- 1.4
at 3.30 CPU-s a game):

| added | against sp-m3 | matched | CPU-s a game | searched a game (searching side) / changed |
|---|---|---|---|---|
| **select, arbitrary, choice** | **65.0 +- 1.4** | **+4.0 +- 1.6** | 4.87 | 22.6 / 2.9%, 3.7 / 9.6%, 5.1 / 7.2% |
| select alone | 63.8 +- 1.4 | +2.8 +- 1.4 | 4.50 | 22.4 / 2.9% |
| choice alone | 62.3 +- 1.4 | +1.4 +- 1.4 | 3.46 | 5.0 / 7.8% |

The parts about add up. **The strong bot: 65.0 +- 1.4 against sp-m3 at ~4.0 CPU-s a side** -- every card action,
assignment, single pick and small choice searched, on sp-m4b's trees with the small judge. 86% of the picks stop
after the first round and 3% change the answer: most of select's 1.2 CPU-s a game is spent confirming, so a gate on
which picks to search is the cost to cut next. Not yet confirmed on a second seed or the training decks.

**Picks and choices confirmed, and which of them the search overturns.** Training decks, seed 2, 3,200 games:
**66.7 +- 1.4 at 4.56 CPU-s a game, +3.9 +- 1.6** matched against the assignment-searching bot there (62.7). The same
run by prompt (searched / answered differently; `picks by prompt` in
`labels/nn/paired/m4b-assign-all-train-seed2.out`): the search overturns the bot most on the site to play (785 of
5,875), the mulligan (387 of 3,200), wounding the Ring-bearer to prevent (146 of 715), archery wounds (306 of 4,333
and 170 of 4,290), who or what to wound (165 of 4,189; 166 of 3,223), a card from the discard pile (214 of 4,015)
and "choose action to perform" (290 of 6,533); hardly ever on the next skirmish to resolve (241 of 14,166, the
commonest prompt), whose strength to modify (37 of 5,646), whom to heal (19 of 1,943), "choose one" (0 of 1,600) or
where to attach a possession (0-11 of a few hundred each). `-Dsearch.selectSkip` / `-Dsearch.selectOnly` (regexes on
the prompt) gate them.

**Gating the picks is not worth it (2026-11-14).** Test decks, seed 1, matched against every pick searched (65.0 at
4.87 CPU-s a game): the prompts the search hardly ever overturns skipped (`-Dsearch.selectSkip`) 64.5, -0.5 +- 1.4,
4.66; only the prompts it overturns most (`-Dsearch.selectOnly`) 63.6, -1.5 +- 1.5, 4.65 (both timed on a busy
machine). Half the picks go for 4% of the CPU -- they stop after one play-out each -- so all of them stay searched.

**For the upstream developers: three bots on starter decks, and a page to watch them (2026-11-14, the user's
brief).** Upstream's `fotr`, ours without search (sp-m4b, the trees alone: the user's choice for "cheap" -- no new
dependencies) and ours with search (every context, on sp-m4b), on Decipher's own starters, six a block: Fellowship
(FotR, MoM, RotEL; sets 1-3), Towers (TTT, BoHD, EoF; 4-6), King (RotK, SoG, MD; 7-10). In a block every starter
against every other under the block's format; Movie: every starter against every starter of the other two blocks;
and Aragorn v Gandalf, the two decks upstream's bot was trained on. Seed 1, `labels/scripts/share-1114b.sh`,
`labels/nn/share-1114/results.tsv`:

| starters | new bot v upstream | new bot with search v upstream | search v no search |
|---|---|---|---|
| Aragorn v Gandalf (400 games) | 66.3 +- 4.3 | 71.5 +- 4.1 | -- |
| Fellowship block (810) | 70.9 +- 2.9 | 78.4 +- 2.6 | 61.9 +- 2.6 |
| Towers block (810) | 90.7 +- 2.0 | 94.6 +- 1.5 | 64.8 +- 2.8 |
| King block (810) | 90.2 +- 2.0 | 94.4 +- 1.6 | 64.4 +- 2.9 |
| Movie block (864) | 83.4 +- 2.5 | 89.4 +- 2.1 | 59.8 +- 2.6 |

**Trap (the user caught it in the replays): `--suite starters` and `--list-starters` class a starter by its sites,
and most "starter" products are fan-made ("Allies", "Alphabet", "Knighted", "Romance", ...) with a block's sites
and cards from outside it -- not legal in the block's format, and nothing checks.** The first build of the page
used them (85 / 83 / 87 against upstream; `share-1114/old-illegal/`). `--list-starters` now prints each starter's
sets; only 18 are block-legal. The earlier `starters:train` / `starters:test` results in these notes are on the
mixed pool.

CPU a card-action decision, each bot against itself on the Fellowship starters, alone on the machine, the second
half of the run (the first is the JVM warming up -- 88 games made upstream 0.66 ms): upstream 0.22 ms, the trees
0.67 (3x), the search 15.9 (72x); 190, 238 and 240 decisions a game.

`ReplayLog` (`-Dbvb.replays=<dir>`) writes a game as the board at every decision with what was asked, the options
and the answer in words, and where a search ran what the bot alone would have answered. `scripts/replay_page.py
--results results.json --replays <dir> --out report.html` puts results and replays in one static page (charts, an
index, a step-through viewer; replays gzipped in the page; card images from GEMP's image host with the names as
text beneath): `labels/nn/share-1114/index.html`, 60 games, 1.2 MB. Checked in Chrome from file:// only.

**Teaching the trees the search's picks and choices ties (2026-11-15).** `Searching.selectionSteps` writes a searched
card pick, list pick or choice as steps (each option played out, with `searchValue` / `searchOwn` / `searchId`), as it
does card plays and assignments. 16,000 games of the full strong bot against itself on the training decks, `--seed off`
(6.4 hours, 8.05 CPU-seconds a game): 1,852,767 rows; `labels/scripts/steps-by-prompt.py` gives decisions and changed
answers by prompt (site to play 8,810 changed of 19,319 searched through both rounds -- Expanded only, numbered sites
in Movie Block leave nothing to choose, and the bot answers it by a twilight rule; mulligan 4,268 of 12,099; "Choose
action to perform" 3,437 of 15,167; archery wound on a character 3,177 of 13,774; card from discard 2,462 of 8,600;
next skirmish 2,451 of 7,690). `labels/scripts/cut-picks.py` keeps a decision whose best option leads the next by
0.03. One model each refit on sp-m4b, the data it was fit with plus those, against sp-m3 on the test decks, seed 1,
matched against sp-m4b (52.0): `MulliganTrainer` (people's 69,706 + 10,441 decisions, both options) sp-m7a 52.6,
**+0.6 +- 0.9**; `CardFromDiscardTrainer` (sel10 + 4,334 picks, 13,120 steps its own) sp-m7b 52.1, +0.0 +- 0.6;
`SkirmishOrderChoiceTrainer` (sc-all + 6,462) sp-m7c 52.0, +0.0 +- 0.5; `GenericChoiceTrainer` (people's choices
written again, `labels/choice-people.jsonl`, 67,443 rows of ten months, + 32,939 decisions) sp-m7d 52.4, +0.4 +- 0.6,
agreement with people on those choices in July 76.6 -> 75.5% of 2,706. All four together, **sp-m7: 52.3, +0.3 +- 1.2**.
Not adopted. With the assignment round (sp-m6b/c, +0.5) this is the third kind of decision where what the search
gains is not something these models learn from its answers on their features; only the card-play slots took it (+2.2).
Not tried: the archery-wound and wound picks (`CharacterChoiceTrainer`; its people's labels are not on disk either).

**Memory (2026-11-14).** Live heap after forced collections (`jcmd GC.run`, read from `-Xlog:gc`), Movie starters, each
bot against itself: upstream 71 MB with one game at a time, trees alone (sp-m4b) 291, the strong bot 465; twelve games
at once 94 / 329 / 497 (peaks 119 / 391 / 548) -- 3 to 8 MB a game in progress, two bots in each, upstream's the same.
Smallest `-Xmx` that finishes: 96 / 384 (292 by a finer search) / 512 MB. Outside the heap the network bots hold about
550 MB more (process 1,061 MB at a 512 MB heap; sp-m4 1,131 at 384), the trees nothing to speak of (573 at 384;
upstream 257 at 96). Reading `GC.heap_info` after `GC.run` instead overstates it by the garbage made in between.

**Did the refits learn the search's answers? About a quarter (2026-11-15).** The search on sp-m7 against the search on
sp-m4b, 396 seeded test games: mulligans overturned 63 -> 47 of 396, "Choose action to perform" 68 -> 44 of ~1,050,
card from discard 29 -> 21, next skirmish 27 -> 32, wound the Ring-bearer 19 -> 25. The trees did not take the lesson.

**A one-step look is not a middle bot.** `-Dsearch.stage1=0 -Dsearch.stage1Mode=judge -Dsearch.rollouts=1`: every
candidate card action applied on a copy, the judge reads this player's next position, no play-out. On sp-m4b, card
actions: **53.0 +- 1.4 at 1.99 CPU-s a game, +1.0 +- 1.75** against the trees alone (52.0 at 1.10), answering 59% of
card actions differently; the play-out search of the same decisions is 57.0 at 2.51. What the search gains is in
playing the position on, not in judging the next one.

**The search by parts: assignments and picks pay, card plays least** (sp-m4b, test decks, seed 1, 3,168 games, against
sp-m3, matched against the trees alone; CPU-s a game for both sides, the trees' side about 0.55):

| searched | vs sp-m3 | over the trees | CPU-s a game |
|---|---|---|---|
| nothing | 52.0 | | 1.10 |
| skirmish card actions | 53.9 | +1.9 +- 1.1 | 1.76 |
| every card action | 57.0 | +5.0 | 2.51 |
| **assignments** (`-Dsearch.contexts=assign`) | **57.8** | **+5.8 +- 1.4** | **1.71** |
| skirmish card actions + assignments | 58.9 | +6.8 +- 1.5 | 2.34 |
| assignments, five candidates (`-Dsearch.assignK=5`) | 58.9 | +6.8 +- 1.4 (+1.0 +- 0.8 on three) | 2.03 |
| **assignments + choices and list picks** (`assign,arbitrary,choice`) | **60.0** | **+8.0 +- 1.6** | **2.14** |
| picks and choices | 57.2 | +5.2 +- 1.5 | 2.71 |
| assignments + picks and choices | 62.1 | +10.0 +- 1.6 | 3.43 |
| everything | 65.0 | +13.0 | 4.87 |

Assignments are 6.3 searches a game (20,115 in 3,168 games, 14% answered differently) for 0.6 CPU-s; they and the
picks add (5.8 + 5.2 -> 10.0); card plays on top of both are the last 3 points for 1.4 CPU-s. Of the picks, card
selections are 69,438 searches with 3.4% changed, choices and list picks 26,747 with 8.5%.

**The ladder confirmed, and five assignment candidates (2026-11-16).** Assignment candidates on the assign-only bot
(test, seed 1): three 57.8, five 58.9 (+1.0 +- 0.8), eight 59.2 at 2.40 (+0.3 +- 0.8 on five), five with
`assignMargin=0` 58.1 (-0.8 +- 1.1). Training decks, seed 2 (trees alone 52.6 at 1.09): assignments 58.0, +5.4 +- 1.3
at 1.70; five candidates 59.3, +6.6 +- 1.4 at 1.99; assignments + choices and list picks 61.0, +8.4 +- 1.6 at 2.03 (five
candidates 61.6, +8.9 at 2.27). Five candidates in the bigger bots, test seed 1: + choices and list picks 60.1 at 2.42
(three: 60.0 at 2.14 -- nothing); those + card selections of wounds and plays from hand only
(`-Dsearch.selectOnly=wound|play.from.hand`) 60.6 at 2.40; + every pick 62.4 at 3.68 (62.1 at 3.43); everything
**65.9 at 5.13** (65.0 at 4.87), training seed 2 **67.6 at 4.84** (66.7). The middle bot: sp-m4b with
`-Dsearch.contexts=assign,arbitrary,choice`, three candidates -- 60.0 / 61.0 at ~2.1 CPU-s a game, both sides.

**Assignment play-outs are saturated (2026-11-16).** On the assign-only bot (57.8 at 1.71): play-outs on to the next
turn (`-Dsearch.assignDepth=turn`) 57.4, -0.4 +- 1.2 at 2.15; every search through both rounds (spread 0) 58.1,
+0.3 +- 0.6 at 1.98; that with four play-outs 58.3, +0.4 +- 0.7 at 2.74; next turn and spread 0 58.2, +0.3 +- 1.3.

**Three more kinds of decision searched: "move again?", reconcile, optional picks -- 69.5 (2026-11-17).**
`Searching.searchOther`, the bot's own answer against the others by play-outs, kept unless beaten by 0.03:
`movepick` (yes against no, to this player's first decision of the next turn; the old "move" context, anchored on the
network, gave nothing), `reconcile` (keep everything or one card, three others at random, to the next turn),
`optional` (a pick of at most one card, none allowed, to the end of the phase). Alone on the trees (test, seed 1):
move 53.7, +1.7 +- 1.4 at 1.41 (13,167 searched, 1,672 changed); reconcile 52.7, +0.7 +- 1.4 at 1.97; optional 52.8,
+0.8 +- 1.1 at 1.49; the three 56.2, **+4.1 +- 1.6** at 2.73. On the middle bot (assign,arbitrary,choice: 60.0 at 2.14):
+ move **62.7 at 2.55, +2.7 +- 1.4**; + the three 63.1 at 3.80 (+3.1 +- 1.6), training seed 2 63.3 at 3.59 (+2.3 +- 1.6).
On everything with five assignment candidates (65.9 at 5.13): + move 67.4 at 5.61 (+1.5 +- 1.5); + the three
**69.5 at 6.77, +3.6 +- 1.6**, training seed 2 **69.7 at 6.83, +2.1 +- 1.6** (over the trees alone +17.5 / +17.1).
**The strong bot: every context and `-Dsearch.assignK=5`; the middle bot: `assign,arbitrary,choice,movepick`.**

**Multi-card picks and number choices searched: nothing measurable (2026-11-17).** `Searching.searchMore`: `multi` (the
bot's cards against three other sets of as many, at random; the starting fellowship's picks among them) alone on the
trees 52.4, +0.4 +- 1.2 at 1.26 (12,159 searched, 1,224 changed); `number` (a range of at most six) 51.9, -0.1 +- 0.8
(2,336 searched, 94 changed). Both on the strong bot: 70.6 at 6.77, +1.1 +- 1.7 on 69.5 -- within noise, at no cost;
left out of the strong bot's contexts until measured again. The middle bot with the move search on the training decks,
seed 2: **63.7 at 2.45, +2.7 +- 1.4** on the same without it (61.0) -- as on the test decks (62.7, +2.7).

**Fellowship plays on the strong bot: still not worth it (2026-11-17).** The 69.5 bot with `fellowship` in its
contexts: 68.4 at 8.07 CPU-s a game, -1.1 +- 1.7 on the same games. Left out.

**The share-out again with the strong bot as it is** (`labels/nn/share-1117/index.html`, Decipher starters, the
cheap bot's cells carried over from share-1114): against upstream Aragorn v Gandalf 75.8 (was 71.5), Fellowship 78.8
(78.4), Towers 96.8 (94.6), King 95.6 (94.4), Movie 92.2 (89.4); against sp-m4b 64.0 / 67.3 / 67.9 / 63.0 (61.9 / 64.8 /
64.4 / 59.8). CPU a card-action decision: upstream 0.22 ms, trees 0.67, search 25.35 (15.9 before the new kinds).

**The bot said yes to every yes/no prompt: fixed, sp-m8 (2026-11-17).** Which way the search overturns the trees
(teach-1115's choices): "wound the Ring-bearer to prevent adding a burden" the bot's answer yes 1,753 of 1,753, the
search's no 1,601 times; "add burdens to prevent the opponent drawing" yes 1,064 of 1,064, no 1,016; "discard cards to
draw" yes 833 of 833, no 297; mulligan no 11,080 of 12,099, changed to yes 3,925 times. `GenericChoiceTrainer`
describes an option by the words of its own text, and "Yes" and "No" hold none of its words: the two get the same
numbers, the same score, and the first -- "Yes" -- is taken. 25,604 of people's 67,443 choice rows are yes/no.
`-Dchoice.yesNo=true` (fit) / a `choice-yes-no` file in the model folder (play): a yes or no option carries the
question's words and number, and one more number tells them apart. On sp-m4b, against sp-m3, test decks, seed 1,
matched against sp-m4b (52.0), with July's agreement with people on these 2,706 choices (sp-m4b 76.6%):
people's rows alone sp-m8p **53.1, +1.1 +- 0.7, 81.0%**; people's + the search's (32,939 decisions) **sp-m8 54.1,
+2.1 +- 0.9, 79.6%** -- the teaching that gave +0.4 before the fix. Training decks, seed 2: sp-m8 54.6, +1.9 +- 0.9.
**sp-m8 is the trees-alone bot to use** (stronger on both, more like people). Under the search it changes little, the
search already answering choices: the middle bot on sp-m8 63.1 at 2.63 (+0.4 +- 0.8), the strong bot 69.9 at 6.90
(+0.4 +- 1.0). The trees' other answers looked at the same way (first-listed option against chance, by prompt, in 60
recorded games) show nothing as stark; answers at random are ~1,000 in 750,000 decisions.

**Tried on 2026-11-17 and left out.** Optional responses searched (`respond`: each action offered and passing, alone
on the trees): 52.1, +0.1 +- 1.0 at 1.44 (35,460 searched, 3,716 changed). No search where the judge already calls the
game (`-Dsearch.decided=x`, under x or over 1 - x), on sp-m8: the middle bot (63.1 at 2.63) at 0.15 62.3 at 2.24,
-0.8 +- 0.8 (14,368 searches skipped); at 0.3 59.0 at 1.72, -4.1 +- 1.3; the strong bot (69.9 at 6.90) at 0.2 65.8 at
5.05, -4.2 +- 1.4 -- a game the judge calls 80/20 is not over, and the search earns as much there. The trees' fixed
numbers by win rate, sp-m8 matched against itself: `mulligan-threshold` (new; 0.5) 0.4 +0.3 +- 0.5, 0.3 -0.1 +- 0.8,
0.2 -0.6 +- 1.3; `move-threshold` (0.35) 0.25 -0.8 +- 0.9, 0.45 -0.2 +- 0.8. Both stay.

**Cheaper play-outs by lighter trees: not a bargain (2026-11-17).** A JFR profile of the middle bot on sp-m8 (156
games): trees 32% of the CPU (`FlatTrees$Tree.predict` 27%), the engine's filters 23%, game copies 12%, modifiers 11%,
the judge 1%. The middle bot (63.1 at 2.63) with sel10-e (the trees before the bigger ones) playing the play-outs
(`-Dsearch.policy`): 61.8 at 2.26, -1.3 +- 1.3. With the listwise models answering play-outs from their first N trees
(`-Dsearch.playoutTrees`): 200 62.3 at 2.45, -0.7 +- 1.0; 100 61.5 at 2.34, -1.5 +- 1.1; 50 61.2 at 2.41, -1.8 +- 1.2.
The play-out bot's quality does count, and its trees are not where the time can be had cheaply.

**"Move again?" taught by the search: sp-m9 (2026-11-18).** `searchOther` writes its move and reconcile searches as
labels. 16,000 games of the middle bot on sp-m8 with reconcile searched too, against itself (training decks, `--seed
off`, 4 hours): 141,547 moves searched, 16,286 changed; 288,131 reconciles, 25,029 changed; 1,035,764 rows.
`AnotherMoveTrainer` (300 x 64) on people's moves (`moves-people.jsonl`) + the search's 100,868 decisions that led by
0.03, both answers: sp-m9a 55.1 against sp-m3, +1.0 +- 1.3 matched against sp-m8 (54.1); with the old race teacher's
labels three times too (sp-m9b) 54.8, +0.7. Its `move-threshold`: 0.28 +0.1, 0.35 +1.0, 0.42 +1.0, 0.50 +1.0 (test);
at 0.50 on the training decks, seed 2: **57.6, +3.0 +- 1.3** on sp-m8 (54.6). July's 4,166 move decisions: sp-m8 agrees
with people 78.8% (moving 29.4% of the time), sp-m9a at 0.35 78.2% (25.9%), at 0.50 **79.2%** (15.3%).
**sp-m9 = sp-m8 with that model and `move-threshold` 0.50: the trees-alone bot to use.**
`ReconcileChoiceTrainer` on `rec-all.jsonl` + the search's 20,813 picks (27 GB heap -- 14 ran out -- and 4.5 hours):
sp-m9c 53.6, -0.5 +- 1.5; with the move model (sp-m9-rec) +1.6 +- 1.7 (test), +2.1 +- 1.7 (training) -- under the move
model alone. Not kept.

**The bots to use, 2026-11-18** (against sp-m3, test decks, seed 1; CPU-s a game for both sides): the trees alone
**sp-m9 55.1 at 1.1**; the middle bot, sp-m9 with `-Dsearch.contexts=assign,arbitrary,choice,movepick`, **63.9 at 2.66**
(+0.8 +- 0.8 on the same on sp-m8); the strong bot, sp-m9 with the card contexts and
`assign,select,arbitrary,choice,movepick,reconcile,optional`, `-Dsearch.assignK=5`, **69.6 at 6.93** (-0.3 +- 1.1 on
sp-m8's 69.9).

**Who takes a wound, taught by the search: a tie (2026-11-18).** Where the search changed the trees' pick (teach-1115):
archery wounds on one's own companions (3,154) -- the bot's pick the Ring-bearer 53%, the search's 9%; a companion
that dies of it 7% against 45%; other wounds (3,795) -- the Ring-bearer 30% against 7%, a character that dies 24%
against 37%. `CharacterChoiceTrainer` has those numbers (vitality, Ring-bearer, dies of it) and was fit on people's
picks alone. On sp-m9, `sc-all.jsonl` + the search's 19,983 picks that led by 0.03: sp-m10a 55.2, +0.1 +- 0.7 (training
decks, seed 2: -0.3 +- 0.8), July's agreement on wound and heal picks 69.4 -> 69.2% of 6,986; the search's three times:
sp-m10b -0.3 +- 0.9, 68.5%. Not kept.

**Rebased onto upstream 9db7eeeb3 (2026-11-18).** `git rebase --rebase-merges`; the old tip is the tag
`bot-generalisation-pre-rebase`. Upstream's engine moved 17,000 lines under us (card tests, effect forecasts, loop
handling), so **games before this date do not pair with games after it**: baselines are run again
(`labels/nn/paired/rb-*`; sp-m9 against sp-m3, test decks, seed 1: **54.4 +- 1.4 at 1.15 CPU-s a game**, 55.1 before).
What it took: upstream now has a `GameRandom` behind every random outcome, where we had put a seedable `Random`;
theirs is kept and `GameState.setRandomSeed` / `setDeckShuffler` install a seeded one of their kind. The game's own
feedback is a `LoopFeedback` in front of the players': `GameCopier.playersFeedback` reads past it (BotGame,
EffectProbe -- which tested for the old class and would have returned nothing, silently, the skirmish models playing
without their probe -- and BotCloneCheck). `GameCopier.IdentityPlan` copies the identity set LoopFeedback keeps. A
play-out that throws prints its error the first three times. BotCloneCheck: 20 of 20 copies continue identically, 40
of 40 rollouts match; a seeded search run twice is the same 40 games. A trap while two checkouts existed: the harness
reads card definitions from `gemp-lotr-cards/src/main/resources` under the directory it is run from, whatever classes
it runs (a snapshot's too) -- new engine on old card data failed on one card (`--resources` names another place).

**Upstream's no-effect flag (2026-11-18).** Every card-action decision now carries `noEffect`, a word an action:
"false", or "effect" (it would do nothing), "limit" (at its limit), "skirmish" (no one in this skirmish to act on).
Counted in `AnyPhaseCardActionTrainer.NO_EFFECT` (BotVsBot prints it): of 566,817 card-action decisions the trees
scored in 3,168 games (both bots, probes' included), 93,506 (16%) offered a flagged action and it was the trees' pick
in 4,281 (0.8% of all, 4.6% of those offering one; about 1.4 a game). With a `skip-no-effect` file the trees do not
consider a flagged action: sp-m9-skip 55.0, **+0.7 +- 0.8** matched against sp-m9. The trees already mostly leave them
alone; as a rule it is at best a small gain. Not tried: the flag as an input to the model, or in the search's
candidates.

**The bots re-measured on the rebased engine; no-effect in the search; archery wounds searched alone (2026-11-18,
evening).** Upstream 9db7eeeb3, sp-m9, test decks seed 1 (3,168 games) against sp-m3, snapshot `labels/nn/rb-1118`.
Trees alone 54.4 at 1.15 CPU-s a game (old engine 55.1). Middle bot (`assign,arbitrary,choice,movepick`)
**61.2 +- 1.4 at 2.53**, +6.8 +- 1.6 over the trees on the same games (old engine 63.9 at 2.66). Strong bot (card
plays, `assign` K 5, `select,arbitrary,choice,movepick,reconcile,optional`) **69.6 +- 1.4 at 7.03**, +15.3 +- 1.8
(old engine 69.6 at 6.93). The card-play search answered differently from the trees 8,658 times in 204,777 searches,
against 19,327 in 220,916 on the old engine; not explained.
`-Dsearch.dropNoEffect` (flagged actions not taken as candidates; 21,112 left out): 69.2 at 7.68, **-0.4 +- 1.1**
against the strong bot on the same games -- no. The trees never picking a flagged action (`skip-no-effect`), on the
training decks seed 2: 57.2 against 56.0, **+1.2 +- 0.8** (test seed 1 was +0.7 +- 0.8): two suites, the same sign,
about a point together.
Who takes an archery wound (`select`, `-Dsearch.selectOnly=character.to.assign.archery`), searched alone on the
trees: play-outs to the end of the archery phase 55.3 at 1.19, **+0.9 +- 0.8**; through the fights
(`-Dsearch.selectFights`) 55.6 at 1.36, **+1.2 +- 0.8**; about 4,480 searches, 320-340 answered differently. So the
search's wound picks are worth something by themselves, at next to no cost; the refit that tried to teach them to the
trees (sp-m10a/b) had tied.
The harness now reads card data from beside the classes it runs (`BotVsBot.defaultResources`), so a snapshot carries
its own cards.

**Picks played through the fights: the strong bot at 71.4 (2026-11-19).** Rebased engine, sp-m9, against sp-m3.
`-Dsearch.selectFights`: a pick made between the Shadow phase and the skirmishes is played out to the regroup phase,
as assignments are, not to the end of its own phase. Strong bot with it, test decks seed 1: **71.4 +- 1.4 at 8.02
CPU-s a game, +1.8 +- 1.05** matched against the strong bot (69.6 at 7.03); training decks seed 2: **72.2 at 7.78,
+2.2 +- 1.04** against 70.0 at 6.72. Both suites, the same size: kept, the strong bot from here.
What did not carry to the middle bot (61.2 at 2.53): the archery-wound search with it 60.5 at 2.44, -0.7 +- 1.5 (it
was +1.2 +- 0.8 on the trees alone -- once assignments are searched it adds nothing measurable); the skip-no-effect
trees under it 61.4, +0.2 +- 0.8 (a point on the trees alone, nothing under the search).
The share-out page on the rebased engine (`labels/nn/share-1119/index.html`, sp-m9 without the skip rule, the strong
bot without selectFights; cheap v upstream / strong v upstream / strong v cheap): home 78.8 / 82.0 / --; Fellowship
82.5 / 83.5 / 63.6; Towers 94.7 / 97.7 / 68.8; King 92.5 / 96.4 / 66.9; Movie 88.8 / 92.7 / 62.6. Per card-action
decision: upstream 0.22 ms, cheap 0.76, strong 24.78.

**sp-m10; the share page with both gains; exact savings in the play-outs worth 4-5% (2026-11-19).** sp-m10 is sp-m9
with the `skip-no-effect` file: the cheap bot from here (55.0 against sp-m3 on the test decks, +0.7 and +1.2 over
sp-m9 on two suites). The strong bot on it (fight-long picks): 71.0 at 7.97, -0.4 +- 0.9 against the same on sp-m9.
Share page `labels/nn/share-1120/index.html` (sp-m10; strong with `-Dsearch.selectFights`; cheap v upstream / strong
v upstream / strong v cheap): home 77.8 / 82.5 / --; Fellowship 82.0 / 84.8 / 65.4; Towers 94.8 / 97.4 / 68.8; King
92.6 / 96.5 / 68.4; Movie 88.7 / 93.4 / 63.3; per card-action decision 0.23 / 0.75 / 24.03 ms (profiling runs shared
the machine for part of it).
Play-outs cheaper with no answer changed (commit 0ed682988): like assignments scored once and their features
computed once, and the trees walking a shared state once. Tree nodes visited fell from 9.74 to 3.99 billion over 108
Movie-starter games, but the CPU did not follow: the same 3,168 games (test decks seed 1, sp-m9), every pair the same
(+0.0 +- 0.00) -- middle bot **2.44 CPU-s a game against 2.53 (-3.6%)**, strong bot with fight-long picks **7.63
against 8.02 (-4.9%)**. The visits saved were the assignment models' -- small models, cheap to walk; a node count is
not a cost. Not faster: the trees' nodes packed into one array. Not exact: a second copy of a card in hand given the
first's score (3 of 11,110 differed).

**Why the card-play search "changed" half as many answers on the rebased engine (2026-11-19).** Both builds side
by side (old snapshot `teach-1118`, its own cards; 120 Fellowship-starter games, seed 1, card plays searched,
`-Dsearch.boards`): 436 changed answers of 5,433 searches against 153 of 5,205. The difference is one site: on the old
engine 281 of the changes were pass turned into "Use The Bridge of Khazad-dum" in the Shadow phase, an action
offered with nothing to play (Shadow-phase records with one option: 426 against 126); on the new engine, 4.
Upstream's set-1 card work (564d9a02f) stopped offering it. The changes that went were no-ops, which is why the
strong bot's strength did not move (69.6 both). The middle bot's 61.2 against 63.9 has no such cause: it searches and
changes the same numbers on both engines (assignments 19,779 / 2,624 against 19,840 / 2,666; site picks, discards,
mulligans, moves alike), so the gap is the two engines' games being different games, at about the size two runs differ.

**Card plays played out through the fights: the strong bot at 73.2 (2026-11-19).** `-Dsearch.actionFights=<contexts>`:
a card action in those contexts is played out to the regroup phase, as picks are. On sp-m10 with fight-long picks,
test decks seed 1, matched against the same without (71.0; 7.97 CPU-s a game before the exact savings, about 7.6
with): maneuver, archery, assignment **72.3 at 7.99, +1.3 +- 0.9**; with shadow **72.8 at 8.82, +1.8 +- 1.3**; with
skirmish too **73.2 +- 1.4 at 8.73, +2.2 +- 1.3**. Training decks seed 2 (on sp-m9, against 72.2): all five
**74.3 +- 1.3 at 8.50, +2.1 +- 1.3**; the three pre-fight phases alone 72.8 at 7.79, +0.6 +- 0.9. All five kept: the
strong bot from here. sp-m10 against people, card actions, July 2022: 81.04% of 35,076 (sp-m9 81.00%): the
skip-no-effect rule is no less human.
One or two games a run were abandoned at 15 minutes, the same Expanded matchups each time (1579fca073 v fc92953dc6,
b564e923e0 v ffc806aed8; 68bfd71e83 v e81380b99f on the training decks). Not a loop: 38 CPU-s a game where it
finishes, the stacks RequirementCondition -> CanSpot -> RequirementCondition nested many deep under the modifier
lookup -- the engine item below, in one matchup.

**Picks re-taught from fight-long labels: a tie again (2026-11-20).** 16,000 games of the strong bot (picks and card
plays played out to the regroup phase, sp-m10 under it) against itself on the training decks: 13.1 hours, 16.83
CPU-s a game, 2.45 million label rows (`labels/nn/teach-1119/steps.jsonl`); 43,933 wound and heal picks kept (led by
0.03), about a third of them not the trees' own. CharacterChoiceTrainer refit on sp-m10, test decks seed 1 against
sp-m3, matched against sp-m10 (55.0): **sp-m11a** (people's picks + the search's) 55.2, **+0.2 +- 0.7**; **sp-m11b**
(the search's three times) 54.9, **-0.2 +- 0.8**. With people in July on those prompts: 71.7% and 71.0% of 2,809
(sp-m10 71.8%). The same answer as 11-18's sp-m10a/b from end-of-phase labels (+0.1, -0.3): where the play-outs stop
was not why the refit did nothing. The search's wound picks are worth a point alone on the trees (11-18), and this
model does not learn them from 44,000 examples -- what it is shown of a pick, not the label, is the next suspect.
Neither kept.

**Why the pick refits do nothing: the inputs, not the labels (2026-11-20).** Two checks (`scripts/pick-1120.sh`,
`labels/nn/pick-1120/pick.log`).
The search against itself (`-Dsearch.selfCheck`: a pick searched through both rounds is searched again in other
worlds; trees sp-m10, only wound and heal picks searched, fight-long, 3,200 games): the same pick 9,754 times in
10,266 (95%) -- character to take an archery wound 97%, characters to wound 98%, cards to wound 92%, minion to take an
archery wound 92%; where the first search had changed the trees' answer, the second named the same 1,834 times in
2,198 (83%; 90% for the archery wound on a character).
The model on picks held out (a fifth by hash; `PickCheck`), share named, chance 33.1% on the search's and 35.3% on
people's:

| CharacterChoiceTrainer fit on | the search's held-out picks (3,860) | people's held-out picks (10,168) |
|---|---|---|
| people's picks alone | 62.8 | 64.3 |
| the search's picks alone | **67.4** | 52.5 |
| both | 66.2 | 63.8 |

Character to take an archery wound: 47.4 / 56.6 / 51.5 on the search's, chance 25.7. A model fit on nothing but the
search's picks names two thirds of them where the search names its own nineteen times in twenty, and five points more
than a model that never saw one: it is not shown what decides them. (The label is the best of the bot's answer and up
to three others drawn at random, which caps the match somewhat.) People's picks are no easier for it: 64%.
Also found: of the 43,933 picks the 11-20 refit was handed, about 19,500 were ones this model reads -- sanctuary
healing is written without its options (and was counted twice, its prompt matching two filters), picks inside a
skirmish belong to another model.

**The wider pick inputs change nothing: where the search departs from the trees is not in the board's numbers
(2026-11-20).** `scripts/pick-1120b.sh`, `labels/nn/pick-1120/wide.log`. Labels written with all 49 numbers: people's
wound and heal picks from ten months of 2022 (17,733 with options), the search's from 24,000 games of sp-m10 with only
these picks searched, fight-long (25,806 that led by 0.03; 9,626 of them not the trees' own). Share of held-out picks
named, the same picks for both widths:

| fit on | 15 numbers: the search's / people's | 49 numbers: the search's / people's |
|---|---|---|
| the search's picks | 66.7 / 55.6 | 66.5 / 55.9 |
| people's picks | 58.9 / 67.5 | 58.8 / 68.1 |
| both | 65.9 / 66.7 | 65.1 / 66.6 |

And the split that explains every tied refit. The search's held-out picks, by whether it kept the trees' answer
(3,225) or changed it (1,932; chance 29.2%):

| model | kept: named | changed: named |
|---|---|---|
| sp-m10 | 99.5 | 0.5 |
| fit on the search's picks, 15 numbers | 88.2 | 30.8 |
| fit on the search's picks, 49 numbers | 87.0 | 32.4 |
| fit on both, 49 numbers | 89.6 | 24.3 |

A model fit on the search's picks learns to answer as sp-m10 does and names the search's changes at chance, with or
without ranks, keywords, assigned minions and the other side's strength. Yet the search names its own change again
83% of the time in other worlds (above): what decides it is fixed by the position and is not in the 74 state numbers
or the candidate's -- the hand, the cards in play by name, what the play-out then does with them. For these picks the
refit route is closed at this kind of input; what is left is looking ahead (the search itself), or a model that reads
the cards.

**The wide pick model in play, and the share page with the strong bot as it stands (2026-11-20).** sp-m11w (sp-m10
with the pick model fit on both, 49 numbers): 53.1 against sp-m3, test decks seed 1, **-1.9 +- 1.0** against sp-m10 on
the same games. Not kept; the pick-teaching route is closed (above).
Share page `labels/nn/share-1121/index.html`: sp-m10; the strong bot with picks and card plays played out through
the fights (cheap v upstream / strong v upstream / strong v cheap): home 77.8 / 82.3 / --; Fellowship 82.0 / 85.2 /
66.3; Towers 94.8 / 97.5 / 69.1; King 92.6 / 95.8 / 72.5; Movie 88.7 / 92.8 / 64.8. Per card-action decision:
upstream 0.21 ms, cheap 0.69, strong 26.64.

**A model that reads the cards does not learn the search's changes either (2026-11-21).** `scripts/cards-1121.sh`,
`labels/nn/cards-1121/cards.log`, `nn/learn_changes.py`. 16,000 games of sp-m10 with its card plays searched
(fight-long), both seats, training decks: 260,667 card plays searched through both rounds, each written as a board
(`-Dsearch.boards`, now with the game named) -- every card in play and in hand, the piles, the candidates' values, the
search's answer and the trees' own. Almost all are a choice of two. The card-reading network (board_net2, people-trained
checkpoints) fitted to the search's answer on four fifths of the games, asked on the rest (51,241), among the
candidates:

| | the search kept the trees' answer (39,525) | changed it (11,716) |
|---|---|---|
| before the fit (distill3) | 85.6 | 24.6 |
| after six passes | 88.2 | **46.3** |
| board_net2-d256-e8, after six | 87.6 | **46.7** |
| chance | 50.0 | 49.6 |

It learns where the search is likely to differ (it names the other candidate 12% of the time where the search kept
the trees' answer, 47% where it changed it) and not which way: a coin on the changes, as the trees' refits were on
wound picks. And the labels are not noise: the card-play search asked twice in other worlds (`-Dsearch.selfCheck`,
now for card actions too; 1,600 games) gives the same answer 24,756 times in 25,938 (95%), and where the first
changed the trees' answer the second agrees 4,998 times in 5,830 (86%; skirmish 90%, shadow 80%, regroup 76%).
So what the search changes is settled by the position and found by playing it forward; neither the trees on the
board's numbers nor a transformer over its cards recovers it from 209,000 examples. Teaching the search's answers to
a model that only looks is closed for card plays as for picks. What is left for a cheaper strong bot is a cheaper
search: with the engine's kept answers the middle bot is 1.95 CPU-s a game for 61.4, the cheap bot 1.07 for 55.0.

**The rules engine's repeated questions: answers kept while the game stands still (2026-11-21).** The change is
one commit on upstream 9db7eeeb3, branch `engine-modifier-speed` (worktree `~/dev/gemp-lotr-engine-clean`, engine
files only -- the one to offer upstream), and this branch was rebased onto it the same day (the tip before:
tag `bot-generalisation-pre-engine`); the copier's rule that the engine's transient fields are not copied is a
commit here. `engine-speed-test` (`~/dev/gemp-lotr-engine`) is where it was built and timed.
What was slow was not the conditions (95% of the "is this modifier in force" checks have none) but the repetition:
in 792 games vitality was asked 323 million times, 92% already answered since the last change; card type 5.8
billion, 93%; has-keyword 726 million, 90%. ModifiersLogic now keeps strength, vitality, resistance, text removed,
has-keyword, keyword count and card type by card, stamped with a count of changes (GameState's mutators, cards and
skirmishes changed directly, action memory, the actions environment, "as if" questions, its own modifiers and limit
counters); an answer worked out with a modifier left out is not kept, and a kept one is used inside a working-out
only if it never asked about a modifier now left out (a 256-bit mask). Off with `-Dgemp.modifierMemo=false`;
`=verify` recomputes every kept answer and throws on a difference.
Checked: the server tests in verify mode, 25,811, none failing (the first run found the one leak: initiative reads
the cards entering play, held by the actions environment); verify on 3,168 cheap-bot games and 216 strong-bot games,
no stale answer. Timed on the test decks, seed 1, 3,168 games, unchanged build against new, every game the same
(the slow Expanded matchups the old build abandons at 15 minutes now finish):

| bot | before | after |
|---|---|---|
| sp-m10 | 1.15 CPU-s a game | **1.07** (-7%) |
| middle (assign, arbitrary, choice, movepick) | 2.42 | **1.95** (-19%) |
| strong (everything, fight-long) | 8.76 | **6.29** (-28%) |

Memory: about 0.1 MB a game in progress (jmap, 12 live games: 15,000 kept answers, 1.35 MB in all).
A first attempt kept only a modifier's card-independent "holds" inside one question: 1%, dropped.

## How human is "agreement with people", and play by precedent (2026-10-31)

**The measure rewards the consensus.** The user asked whether a real person would score higher on it than the bot. No:
the bot plays the most common choice, a person samples from what people do, so a person agrees with another about
sum(p^2) of the time where the bot gets max(p). From board_net2's probabilities on July (slightly over-confident: it
expects 75.6% and gets 72.4%): the bot 72.4%, a random person with another ~67% (Fellowship 67.3 against ~62, Shadow
63.6 against ~59, reconcile 58.3 against ~47, move 87.3 against ~85). So agreement ranks bots by closeness to what
people typically do; it cannot say whether a bot would pass for a person (a bot playing exactly like one player would
score lower). For that: sample from the network instead of its top choice (variety), or a discriminator test.

**Play by precedent** (`nn/knn_policy.py`, the user's idea): every people's decision kept as the network's board token
(the 256 numbers each option is scored against), and at a July decision the K most similar of the same prompt vote
for their choice where the same card doing the same thing is on offer. Library: January, March and May, 374,918
decisions; 83,300 July decisions. Network 72.4%; precedent K=1 42.6% (a neighbour's choice on offer on 54% of
decisions), K=5 50.1%, K=25 52.0%, K=100 50.0%; winners' decisions only 51.6% at K=25. The network is not a lookup of
similar past boards: it composes what it knows of cards, costs and board, which exact precedent cannot.

## Human Movie Block games, and assignments learned from them (2026-10-19)

**2022 replays.** October and November 2022 (`GEMP-LOTR-Replays_2022-1{0,1}.zip`, ~340 MB
each, unpacked 6 GB, deleted once the manifests were built). Movie Block: 3,696 games,
1,196,110 recorded human decisions, 385,902 reproduced (32%), 554 games to the end. At first
only 27.8% reproduced (first 100 games): the 2022 server asked questions today's engine
settles by itself -- "Choose a card to play" with one card, "Choose number of Elf companions
you wish to spot", "Play Gollum from your deck / discard pile" -- and the replay stopped
there. `HumanReplay` now passes over such a recorded question when everything after it
matches (`recordedOnlyEvent`): 27.8% -> 38.5% on those 100 games. **Expanded reproduces
3.4%**: from set 11 the player chooses which site to play, and the engine builds a different
site 1 than the recording; not fixed.

**Assignments, with the ones turned down.** The first try at human labels wrote each human
assignment alone, positive, and the model learned to say yes to everything (assigning every
minion to the Ring-bearer, losing on turn 1). `TrainingSteps` now writes the human's
assignment and up to 12 others the rules allowed (`AbstractAssignmentTrainer.allAnswers`),
labelled 0; an answer the enumeration does not make, or a forced one, is skipped. Two months:
95,745 Free Peoples rows (~12,000 decisions), 1,100 Shadow (mostly forced, so skipped).

**Trees on it** (`BotTeach --train-only --model trees --min-steps 500`, base `v2-real`,
710,076 card-action rows + 96,845 assignment rows, `-Dtrees.maxRows=600000`, 17 minutes).
Plain, against guarded `v2-real`, 4 games a matchup:

| Models refit | Held-out Movie/Expanded (3,168) | Held-out FotR (1,200) |
|---|---|---|
| card actions only (`human22-ca`) | 50.7% +- 1.7 | |
| assignments only (`human22-as`) | 56.0% +- 1.7 | |
| both (`human22-ca-as`) | **58.0% +- 1.7** | 55.8% +- 2.8 |

The assignments are the gain; card play from 2022 Movie Block adds a little with them and
nothing alone (2020 FotR card play gave 55.2% on FotR). Searching (`--assign --choices`,
value-real) against plain `v2-real`: 69.6% with `human22-as`, 66.7% with `human22-ca-as`,
68.9% with `v2-real` -- search already tries the top few assignments, so it gains little.

**Endings.** The 16 most-played Movie Block decks, round robin, 20 games a pair,
both sides searching with `human22-ca-as`: corruption 16.5% (people 18%), site 9 6.1%
(people 37%, `v2-real` search ~2%). 8.2 CPU-seconds a game.

## Should the bot race? (2026-10-19)

The question: surviving to site 9 is a real strategy with a healthy fellowship, and moving
twice makes the opponent move twice to keep up, which feeds your Shadow side. The bots
barely race: search wins at site 9 in 2-3% of games, people in 37-48%.

**What people do.** 2020 Fellowship Block (March-May), 51,476 reproduced "move again?" answers: yes
23%. More with a bigger fellowship (17% with one or two companions, 28% with five, 39%
with six), more when behind (44% when the move still leaves them a site back, 17% level),
most at the end (44% from site 8). The search bot says yes 0.5% of the time (25 of 4,625).

**What people's positions are worth.** `HumanReplay --values <csv>` writes the set-2
state at every reproduced card-action decision, labelled with the recorded winner, for
`BotProbe --fit`. March 2020: 119,266 Fellowship Block positions (40,513 Movie Block from
845 games, thinner past site 6). Among people, two sites ahead wins 62%, two behind 41%,
site 8 62%, site 9 76% -- the race the right way round, where `value-real` has it backwards.
A model fit on them (`value-human03`) rates site 2 at 43% and site 8 at 84%, but it also
learned that the winner's companions carry more wounds (+0.17 per s.d. of `myWounds`) and
that dead companions hardly matter: in human games the winner is the one out in front,
fighting. Search scoring with it throws companions away: **34.1% +- 2.7** against plain
`v2-real` on held-out real FotR decks, against 65.7% for `value-real` (site 9 in 5.9% of
games against 3.1%). Human outcomes are correlation, not what an action does.

**Searching the move itself.** `--move-rollouts N [--move-depth D]` gives "move again?" its
own N rollouts, played out to the end by default: no value model judges the race, the bot's
own future play does. Against plain `v2-real`:

| Move search | FotR test (1,200) | Movie/Expanded test (1,600) | moved on |
|---|---|---|---|
| as before (2 rollouts, 1 turn) | 64.0% +- 2.7 | 68.9% +- 2.3 | 0.5% / 1.2% |
| 8 rollouts, 3 turns | 64.0% | 67.8% | 3.6% / 5.8% |
| 8 playouts | 62.3% | 64.5% | 7.1% / 9.0% |

Site-9 wins stay at 1.6-3.1% of games in every row. The human-imitation policy
(`human-trees-2m`), which survives better, the same: 59.9% -> **54.0% +- 2.8** with 8
playouts, moving on 8.5% of the time against 0.8%, site 9 7.8% either way.

So moving on more loses for these bots, measured by their own play: the extra twilight
buys the opponent minions, and the fellowship cannot take them. The race is not where the
bot is wrong; the skirmishes after a move are. The human move pattern above -- move on with
five or six companions, or to catch up -- is the target once the Free Peoples play
survives a double move. Caveat: 8 playouts decide a yes/no with a lot of noise, so some of
the extra moves are noise; 32 would tell better, at 4x the cost of those decisions.
`--move-rollouts` stays opt-in.

## Engine speed (2026-10-18)

A JFR profile of v2 self-play put most of a game's CPU in two places that do no game
work, both fixed (commit "Speed the engine up 2.5x"):

- `AddKeywordModifier.getKeywords()` built a new `HashSet` on every call, and
  `ModifiersLogic` calls it for every keyword modifier on every keyword check: 28% of
  samples. Now built once (and in `CancelKeywordBonusTargetModifier`).
- `TurnProcedure` refreshed `GameStats` after every effect, for the UI: 16%, and the
  frame the hour-long strength evaluations were found in. A game with no
  `GameStateListener` (bot against bot) now refreshes once when it stops for a decision,
  which is when bots read it; live games are unchanged.

`BotTrace` plays a fixed set of seeded games and hashes every question and answer, for
diffing two builds. Before and after: all 200 games identical, **34.1 -> 13.4
CPU-seconds**. The search player (2 rollouts, depth 1) went **18.2 -> 4.1 CPU-seconds a
game** in a quiet machine. Server tests: 6,699 run, only `PatchNotesLibraryTest` fails, as
on upstream master. Worth upstreaming: both are behaviour-preserving and the second also
narrows the hour-long-evaluation hang to decision points.

For that diff to mean anything the bots had to be repeatable too: they drew the burden
bid, exploration and fallbacks from unseeded `Random`s. They now draw from `BotRandom`, a
per-thread Random that `BotGame` seeds from the game seed and restores afterwards (a
rollout is a game inside a game); rollouts reseed it at the branch with the world.

What is left (after the fix, v2 self-play): `CharacterDeathRule.checkCharactersZeroVitality`
~20% (vitality of every character on every loop step), keyword-modifier scans ~30%
(`getKeywordModifiersAffectingCard` walks every modifier of a type for each card), the
bots' own features ~26%. In a search game 93% of CPU is engine work inside rollouts and
most of that is the prefix replay -- hence cloning (above).

Retried 2026-10-18 with the cheap search: 4 rollouts, depth 1, every option, every
card-action decision of 1,060 `starters:train` games (~104,000 labels, 25 minutes with
copies), card-action models refit (min 500 labels): **47.3% +- 3.1** against v2 on
`starters:test`. More and better labels did not help, which points at the student, not the
labels: a logistic per-option model cannot let the state change its choice (see "The
linear-model ceiling"), so it cannot hold what the search knows. Distilling needs a model
that scores state and option together -- trees on `CardFeatures.join`'s crosses lost
before; a small neural net or per-option Q-regression on rollout values is the next try.

## Feature set 2 (`--features 2`)

A model directory's `features.txt` says which set its models were trained on (none =
1); the bot reads it and feeds them only that set, so bots on either set share a
process. `CardFeatures.version()` is thread-local, set by the bot around each decision
and by BotTrain around training.

- **State** (`GeneralStateFeatures`, ~64 numbers, one layout for every decision): the
  board by *side* -- Free Peoples companions, Shadow minions -- with `iAmFp` saying which
  side the bot is on, so the Shadow bot finally sees its own minions; modified strength,
  vitality and resistance (the engine's `getResistance` already subtracts burdens);
  site, threats, initiative, move limit; hand composition; the current skirmish's
  margin from the bot's side; phase one-hot. No deck identity.
- **Card**: set 1's 22, plus resistance, unique, 22 keywords as counts (damage, fierce,
  archer, ambush, toil...), culture and race one-hot.
- **State x option** (`CardFeatures.join`): 11 state features times a 12-number summary
  of the option's card, appended wherever a trainer scores one option per card. This is
  what lets a logistic model's choice depend on the board at all.

Training a new set from models of the old one: the old models play generation 0
(`FotrStarterBot.recordWith`) and the steps record the new set's state; no old model is
copied into the new directory, and a model that cannot be fit becomes a
`ConstantModel` (every option ties).

### Do the features know who is winning? (`BotProbe`)

`BOT_MAIN=com.gempukku.lotro.bots.simulation.BotProbe ./bot-vs-bot.sh --suite starters:test --games 60`
records both sets' state at every card-action decision of the same games, fits
P(decider wins | state) on 80% of the games, and reports held-out AUC -- a one-minute
check of a feature change, where a training run takes half an hour.

- First version of set 2: **0.687 against set 1's 0.750**. It described only the active
  board, and the Shadow player's own fellowship is inactive -- invisible, though it is
  half of whether that player wins. Fixed by a per-player race block (burdens,
  resistance, companions, vitality, wounds, dead).
- After: 0.764 against 0.769 on 3,000 games, and 0.757 against 0.765 with the vitality
  fix; standardising the inputs changes neither.
  The board's information about the result is about saturated near 0.77 with summary
  features, and set 1 already had most of it. What set 2 adds is in the option terms --
  which only pay if the label rewards a good choice. That is the case for working on
  the signal (lookahead) next, with set 2 as the features the student learns from.

The set-2 directories trained before the race block (`v2`, `v2-trees`) were deleted:
the state grew, and `CardFeatures.join` refuses a state of the wrong length. So was
`v2-race` (47.5% +- 3.1 against v1, 72.1% against shipped), for a subtler reason: it
subtracted wounds from `ModifiersQuerying.getVitality`, which already has them taken off
-- a fellowship with 3 vitality left on its weakest member read as -2. Same length, so it
would have loaded and been fed differently scaled inputs. **Dump a few vectors by name
(`PROBE_DUMP=1` with BotProbe) after any feature change**; that is how this was seen.

## Other things found

- **Real decks run into the decision limit.** About 5% of games between real decks ended with a bot conceding at
  the live server's 1,000-decision limit (long games, many card actions each); the evaluations here pass
  `--max-decisions 3000`.

- **The engine can loop forever without asking for a decision.**
  `TurnProcedure.carryOutPendingActionsUntilDecisionNeeded` only stops at a pending
  decision or a winner; about 2 games in 1,000 between starters spin there (seen in
  Regroup and Archery). On the live server that table would hang. `BotGame` ends such
  a game after 60s and reports it as `engine stuck`.
- **One engine call can run for hours.** Seen in a search rollout (Big Baddies / Shadows-era
  boards): `GameStats.updateGameStats` -> `getStrength` -> keyword modifiers whose
  condition is `CanSpotSameCulture` -> `Filters.countSpottable` over the active cards ->
  `isCardType` -> modifiers again. Not a loop, a nesting that blows up with enough
  conditional modifiers in play, and it never returns to where a winner would stop it.
  A live table would hang the same way. `BotVsBot` gives up on a game after 15 minutes,
  `BotTeach` once no game has finished for 15 minutes, and both exit the JVM at the end,
  since nothing else stops such a thread.
- `FotrStartersRLGameStateFeatures` counts minions owned by the *opponent*, so when the
  bot is the Shadow player its own minions are invisible to it. Strengths are printed,
  not modified. "Deck index" is 1 for Aragorn's starter, 2 for Gandalf's, 0 for
  everything else.
- `RandomDecisionBot.chooseIntegerDecision` used `Math.min(range, 1)`, so it always
  answered the minimum -- and overflowed to an exception when max was
  `Integer.MAX_VALUE`. Now it returns the minimum on purpose.
- **Bots throwing is silent on the server**: `BotGameStateListener` falls back to a
  default answer. `BotGame.BOT_ERRORS` counts them and BotVsBot prints them;
  `BOT_TRACE=1` prints the first stack of each (add
  `JAVA_OPTS=-XX:-OmitStackTraceInFastThrow`, or a hot NPE arrives with no stack). It
  found: the set-1 features crashing on cards with no side (`getSide()` is null for
  some) -- the shipped bot answered those decisions at random off the FotR starters;
  the "general" site rule parsing temporary ids (`temp0`) and never running, which is
  part of why the extensions measured as nothing; set 2 reading hands before the deal.
- Set 1 trained the "pass" option of skirmish card actions on a different vector than
  it scored it with (`getCardFeatures(PASS, action)` vs `getPassCardFeatures()`); now
  the same. Live bots no longer keep every decision in memory when nothing collects
  them (the named server bots did, forever).
- `ActionChoiceAction` has no JSON form in `SemanticActionFactory`; those steps are
  dropped from training (no trainer reads them).

## Next steps, roughly in order

0. (2026-10-18) Next wins, in order: more and more varied training decks for the value
   model (it learns decks, not the game, from ~45 starters); distil the search with how much better each
   option scored (rollout values) rather than best/worst labels; the remaining engine
   hotspots (`checkCharactersZeroVitality`, keyword-modifier scans).

1. (Done: replays are exact; the teacher is built -- see Lookahead.)
2. (Done as feature set 2. It ties set 1 -- logistic or trees, in play and in BotProbe.)
3. A bigger, more varied training pool than ~45 starters: the Deck Library, or decks
   generated per format.
4. Better credit than "every decision in a won game was good": e.g. reward per turn
   from burdens/wounds/site reached, or comparing against the model's own estimate.

**More engine speed, on the engine branch (2026-11-21 evening).** The user wants to ship a bot with no search (a
play-out deals the opponent's hand from their exact remaining cards, which a person does not know), so the work
went to the engine, on `engine-modifier-speed` (`4cb772720`), with this branch rebased on top again. A JFR profile
of trees-only games put 40% in the trees and their inputs, ~36% in the engine, 9% in `Guarded`'s copies. Four
changes, all read from the change count the kept answers already use: `Filters.name` cleaned its name for every
card looked at (now once); the death, initiative and stats checks after every effect are skipped while the count
stands; a card's "is it active" is kept on the card; a modifier's condition is kept by condition.
`nn/engine-1120/e6.sh`, the same 3,168 seeded games, every game identical to the build before:

| bot | before | after |
|---|---|---|
| trees alone (sp-m10) | 1.07 | **1.04** CPU-s a game |
| middle | 1.95 | **1.84** |
| strong | 6.29 | **5.83** |

Verify mode: no stale answer in 792 trees games and 216 strong-bot games; upstream's 25,811 tests pass plain and
in verify mode. **The profile overstated the gain**: it showed the targeted code at ~8% of a trees-only game and
gone afterwards, and the game got 3% cheaper. JFR's shares say where to look, not what comes back. For the bot
with no search the engine is now a small lever: the trees themselves are the largest part of its time.

**Punted: picks from a list of cards answered at random (2026-11-27).** A prompt no model covers is logged
("Unknown ... action") and answered with a random legal choice (`super.chooseAction`); the bot never concedes on
one. sp-m10 over 6,862 games (test decks and the starter runs of share-1121): 1,575 such answers, about one every
four games, every one an arbitrary-card selection -- "Choose card to put on top of deck" 798, "...put beneath
draw deck" 589, "Choose an Orc to play as if from hand" 74, "Choose cards from hand to discard" 58, six others 56.
Upstream's bot does it two to three times a game outside the Fellowship block (regroup and archery actions,
"Choose action to perform", how many to spot). The label files hardly hold these prompts (230 rows for top of
deck, none for beneath). To do later: first try CardFromDeckTrainer's score (best card on top, worst beneath)
against random in one paired run; a model fit on people's picks only if that does not beat random.

## PR readiness: where we left off (2026-11-28)

The plan is two pull requests to PlayersCouncil/gemp-lotr, and a conversation with ketura first
(`BOT-OVERVIEW.md`, untracked, is the note to attach to that message). The user played one game against sp-m10 on a
local server (docker, `docker/docker-compose.override.yml` with `-Dbot.models=bot-models-exp/sp-m10`, login
asdf/asdf, the four card-dex decks saved to that account) and it "felt fine".

**Done**
- Engine branch `engine-modifier-speed`: three commits on upstream master (`7d695b546`, `4cb772720`, `c7916ef1c`),
  13 files, +584/-27. Reviewed by an Opus subagent (simplify + code review, 2026-11-27): no missed invalidation
  found; one real bug, card info asked under the shared read lock while it writes kept answers, fixed by taking
  the write lock. 25,811 tests pass plain and verify; seeded bot games identical.
- Upstream's test suite: 146 s -> 106 s (first commit) -> 80 s (second), `mvn test`, two runs each, before the
  review commit. That, not bot games, is the case for the engine PR upstream.
- This branch rebased on the engine branch (tags `bot-generalisation-pre-engine2`, `-pre-engine3` mark the
  states before). Not pushed since `6630b8692`.

**To do before the engine PR**
1. Time the test suite once more on `c7916ef1c` (the last timing run slept with the laptop).
2. PR description: what is kept, how a change is counted, the `-Dgemp.modifierMemo=false|verify` switches, the
   test-suite time, the write-lock change and why; the latent gap (a self-spotting keyword on a STACKED card would
   not switch the keeping off: StackedOnModifier wraps the condition; no card does it today).
3. Reword the commit messages for a reader who has not seen the bot work, or squash to one.
4. Left alone on purpose: ~30 more bumps that are covered by a setter they call later (kept so "every method that
   changes the game bumps" can be checked a method at a time); temporary display cards stay in the memo map.

**To do before the bot PR**
1. Hear from ketura on: how to ship 165 MB of models (LFS, download, or shrink first), whether the harness goes
   upstream, whether the engine PR is wanted.
2. Cut the branch to what the server needs to play the model set (+ the harness if wanted): it is 240 commits,
   ~16,700 lines of server code and ~15,000 of notes, scripts and dashboard. Squash to a few commits.
3. Work out which of sp-m10's files are read at play time and how small the set can be made.
4. Tests in upstream's suite: the model folder loads; a seeded starter game finishes; the same seed, the same game.
5. Justify or move the six engine files this branch touches (+101 lines: stats only when watched, ...).
6. Review pass (simplify + code review) on the cut-down bot code, as was done for the engine.
7. Whichever model set comes out of the next training round replaces sp-m10 in all of the above; re-measure the
   starter-deck table in `BOT-OVERVIEW.md` on it.
8. The picks still answered at random (below, 2026-11-28 onwards).

**The picks answered at random: mostly no choice at all; sp-m12 (2026-11-28).** `nn/gaps-1128/`. Of sp-m10's 1,041
random answers in the 3,168 test games, 99 offered one card or copies of one card, and 803 were "Choose card to
put on top of deck" / "...beneath draw deck": the ORDER in which cards already chosen (by an earlier prompt, which
has a model) are stacked, asked once a card (`PutCardsFrom...On...OfDeck`). The search, shown 281 of the first in
800 games, took a second round on one. `FotrStarterBot` now answers both kinds as before (any card) without
calling them unknown: the same games (+0.0 +- 0.00), 139 unknown answers left. People's games do not hold the rest
as list picks (none in January-March 2022, 5,800 Movie-block games), so the search labelled them: sp-m10 both
sides, only these prompts searched (fight-long, up to 6 other options), training decks, 51,200 games, 36 minutes:
492 labelled "Choose an Orc to play as if from hand" (1,530 rows), 62 "Choose cards from hand to discard" as a
list (204 rows), 12 others. Two optional models from them, trees, with card text (`PlayAsIfFromHandTrainer`,
`HandDiscardPickTrainer`; a set without the files answers at random as before): **sp-m12 = sp-m10 + the two**.

| against sp-m3 | sp-m10 | sp-m12 | matched | unknown answers |
|---|---|---|---|---|
| test decks, seed 1 | 55.0 | 55.1 | +0.0 +- 0.16 | 139 -> 39 |
| training decks, seed 2 | 57.2 | 57.2 | +0.0 +- 0.15 | 146 -> 25 |

No strength in it, as picks that come up once in thirty games could not have; what it buys is a bot that answers
at random once in a hundred games (card from the dead pile, card to reveal, cards to remove: 64 in 6,368), not once
in four. The discard model stands on 62 prompts and is not shown to beat random on its own. sp-m12 is the set to
take to a PR until the next training round replaces it.

**PR to-do items closed on 2026-11-28.** (Engine 1) `mvn test` on `c7916ef1c` against master, two runs each,
laptop kept awake: 144.5 / 144.8 s -> 75.0 / 77.9 s, 25,811 tests passing. (Bot 3) What a model set needs at
play time: sp-m12 without its five `board-net*` files (the network's card tables, read only by the search's
judge) plays the same 792 seeded games; that leaves 150 MB, 62 MB as tar.zst -19 (66 MB tar.gz). The .model files
are Java-serialised smile trees (the 38 MB any-phase model gzips to 13 MB); FlatTrees already holds them as flat
arrays in memory, so a flat file format is the next step down if ketura wants them smaller -- not built. (Bot 8)
the picks answered at random: above. The local server now runs sp-m12 on a jar built from `6a32b84b5`.

**The stacking order is a simplification, not a non-choice (the user, 2026-11-28).** Which card goes on top can
matter: it is the next card drawn, or the one a "look at the top card of your draw deck" text finds. Not often --
the search took a second round on 1 of 281 -- so the bot still stacks in any order, and says so in
`FotrStarterBot`. If it is ever worth doing: best card on top when a draw is coming, by CardFromDeckTrainer's score.
