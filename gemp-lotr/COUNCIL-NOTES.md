# Council bot notes

A bot built on Ketura's committee idea: a Free Peoples advocate, a Shadow advocate and a driver who decides whom
to listen to. It knows no card. It finds out what an answer does by giving it on a copy of the game and looking
at the board a turn later. Branch `bots/claude/fair-search`, on `feature/yuletide-2026` with josnun's
`bot-generalisation` merged in (his `GameCopier` and `BotVsBot` harness are what this stands on).

Code: `gemp-lotr-server/src/main/java/com/gempukku/lotro/bots/council/`.

## How it decides

1. The shipped bot (`FotrStarterBot`) answers first. That answer is always one of those tried.
2. `CouncilBot` lists other answers worth trying: each card action and passing (actions the game tags `noEffect`
   last), each choice, each single card to pick, the least and most of a number, and for assigning minions a
   handful of whole plans (`AssignmentIdeas`: nobody, strongest against strongest, only fights that are won, all
   on the Ring-bearer, all on the frailest, spread out, a few at random).
3. Each answer is given on copies of the game, in the same three "worlds". Both sides are then played to the
   start of the next turn by the shipped bot.
4. `CouncilJudge` reads each board and gives a chance of winning. The shipped bot's answer stands unless another
   is better by two points.

A world is the game as this bot sees it. The opponent's hand and deck are thrown away and dealt again from what
the bot supposes them to hold (`Belief.Seen`: the cards this opponent has shown this game, and the cards decks of
the format usually hold), and both decks are shuffled. No copy knows what the opponent really holds or what
either player draws next. `belief=deck` gives it the opponent's real decklist instead, as a yardstick only.

Costs are not treated specially. An action whose cost is the point (discarding two dead cards) scores well if
the board a turn later is better for it, and that is all the bot knows.

## The committee

`CouncilJudge.read` takes 43 numbers off the table, all public plus the bot's own hand.

- The **Free Peoples advocate** reads this player's fellowship: site, the Ring-bearer's vitality and resistance,
  companions, strength, wounds, burdens, threats, the dead, hand, and what Shadow is on the table against it.
- The **Shadow advocate** reads the opponent's fellowship the same way, and this player's minions in play and in
  hand.
- The **driver** has a table by race (3+ sites behind, 1-2 behind, level, 1-2 ahead, 3+ ahead), stage (sites 1-3,
  4-6, 7-9) and whose turn it is. Each row says how much each advocate counts there.

All three are fitted, not written by hand (`scripts/council_fit.py`): 157,232 boards from 8,728 games between
shipped bots, on the starters and on Red Book decks. On games held out, the judge's log loss is 0.603 against
0.693 for a coin, and it names the winner 67.5% of the time.

The fitted driver agrees with the idea in places and is noise in others. Ahead late on its own turn it listens
to Free Peoples (1.06 to Shadow's 0.47 at 1-2 ahead on sites 7-9; 1.35 to 0.89 at 3+ ahead on 4-6). Three or
more behind in the middle of the game, on the opponent's turn, Shadow counts most (1.27 to 0.92). Rows with few
boards sit at the prior (about 0.93 each). The games it was fitted on are the shipped bot's, which corrupts
itself in half of them on Red Book decks, so the table says more about that bot's games than about good play.

## Measured

Seeded, on decks neither the judge nor the usual-cards file has seen. `+-` is two standard errors.

| | decks | games | wins | CPU-s a game |
|---|---|---|---|---|
| against the shipped bot | starters, test half | 400 | 80.1% +- 3.6 | 2.5 |
| against the shipped bot, knowing the decklist | Red Book, test decks | 378 | 87.6% +- 3.1 | 2.2 |
| against the shipped bot, supposing the hidden cards | Red Book, test decks | 378 | 87.6% +- 3.2 | 1.8 |
| against the shipped bot, supposing the hidden cards | GEMP, test decks | 502 | 86.1% +- 2.9 | 2.8 |
| the same with random play in place of the shipped bot, inside and out | Red Book, test decks | 378 | 61.9% +- 5.2 | 1.6 |
| supposing against knowing, council against council | Red Book, test decks | 376 | 47.9% +- 4.1 | 7.5 |

**Not peeking costs nothing that shows.** josnun's notes end with the search set aside because a play-out deals
the opponent's hand from their exact remaining cards. Here the copies are dealt from a guess, and the bot is as
strong against the shipped bot either way, and within noise of the peeking one head to head.

**How much is wertigo's models.** The council wraps the shipped bot twice: its answer is the one to beat, and it
plays both sides in the copies. With a bot that answers at random in both places (`inner=random&policy=random`)
the council still beats the shipped bot, 61.9%, but that is a long way under 87.6%. A better bot inside should
lift it again; josnun's model sets are the obvious thing to try once they are to hand (`-Dbot.models` on the
server, `inner=general@<dir>&policy=general@<dir>` in the harness).

A decision thought over takes about 50 to 100 ms on one core here; in the test at a mediator the longest was one
second.

The shipped bot is a weak yardstick on Red Book decks: against itself about half its games end with a
Ring-bearer corrupted.

## How its games end, against people's

People's games are GEMP's published summaries, September 2024 to February 2025 (44,458 games; conceded games
left out). Bots are council against council on Red Book test decks.

| | site 9 | Ring-bearer killed | corrupted | player going first wins |
|---|---|---|---|---|
| people, all formats | 47% | 43% | 10% | |
| people, Fellowship block | 52% | 43% | 6% | 56% |
| people, Movie block | 39% | 44% | 17% | 55% |
| council against council | 11% | 60% | 28% | 41% |

The bots do not race. Asked "another move?" they say yes 3% of the time (people about 25%, by josnun's count),
the judge fitted on bot games gives a site of progress no value, and the fellowship that goes first is worn
down before site 6. josnun found the same in his bots, tried three ways of making them move more, and lost
strength each time: "the race waits on the Free Peoples side surviving, not on the move decision" (BOT-NOTES.md,
"The race, priced as people's results price it" and "Why the bots do not race"). Nothing here changes that.
Whether a bot that grinds beats people who race needs people at the table.

What the council does to the shipped bot's answers, over 42 games: in the Fellowship phase it stops a play (takes
"pass" over the card the shipped bot wanted) 142 times and starts one 12 times; in skirmishes 152 against 20; in
the maneuver phase 88 against 18. It is mostly a brake on a bot that plays whatever is offered. It also refuses
most burdens the shipped bot would take for an effect.

## Moving again, and a judge for where it is asked

Self-play in which each bot moved again a quarter of the times it would have stayed (`dare=0.25`, 1,162 games on
Red Book training decks): a player's turn with a second move was won 33.5% +- 2.5 of the time, a turn without
49.4% +- 1.4; on a player's first turn, 34.0% against 53.2%. For this bot, against itself, staying is right.

Every copy is judged as a turn opens, and the judge in `bot-models/council.json` was fitted on boards from all
through a turn. One fitted on turn-opening boards alone, from those 1,162 games, with the driver's law and six
"cliff" numbers (a Ring-bearer near corruption or death, a fellowship down to its last companions), reads such
boards better: log loss 0.609 against 0.649 on held-out decks. It does not play better: 45.8% +- 4.3 against the
old judge over 371 games. Not adopted; the code for the law and the cliffs stays, unused by the shipped file.
josnun's notes have the same result for his value model ("Refitting the value model on search games (no)").

**How hard to think.** Six worlds and eight answers a decision (`worlds=6&answers=8`) against the default three
and five: 50.3% +- 3.7 over 368 games, at 2.3 times the cost. One world and four answers
(`worlds=1&answers=4&assignments=5`): 42.6% +- 4.3 over 378, at two thirds of the cost. The default sits at the
knee.

A second hearing before overruling and a longer look for pre-game and regroup decisions, together
(`confirm=3&opening=1&late=1`): 50.1% +- 4.1 over 377 games. Off by default.

Assigning minions is where the council overrules the shipped bot most (46% of the time). A second look around
the best plan found (`refine=6&assignments=10`: six plans one step from it, three more random ones) is level
with the plain council: 50.4% +- 3.8 over 375 games. Off by default.

## Ketura's rule for the driver, tested

Fitted as a law (how much each advocate counts = a base + so much per site of lead, separately for each player's
turn) on the shipped bot's 2,340 games on Red Book decks:

- on a player's own turn the Free Peoples advocate counts 0.31 more for every site that player is ahead;
- on the opponent's turn the Shadow advocate counts 0.20 more for every site that player is behind.

That is the rule as Ketura put it: far ahead, listen to Free Peoples; far behind, listen to Shadow. In a plainer
fit with one slope for both turns the two effects are +0.15 +- 0.10 and -0.13 +- 0.11 per site (bootstrap over
games). The judge can now carry the law in place of the table (`driverLaw` in the file).

## Running it

In the harness (kinds as in BOT-NOTES.md, plus `council@<judge file>`):

```bash
./bot-vs-bot.sh --suite decks/redbook/suite-test.txt --a "council@bot-models/council.json" --b fotr --games 2 --seed 1
```

After a `?`, options for that bot alone: `belief=seen|deck|file:<usual-cards.json>`, `worlds=3`, `answers=5`,
`assignments=7`, `margin=0.02`, `perGame=400`, `millis=0`, `inner=fotr`, `policy=fotr`.

On the server, off unless asked for. In `docker/docker-compose.yml` (or an override file), the app's command
gains two properties, and the transcript lands in the logs folder:

```
java -jar -Dbot.council=bot-models/council.json -Dcouncil.transcript=/logs/council.txt ... web.jar
```

Every bot the server seats is then a council around the bot it would have seated. It reads
`bot-models/council-usual-cards.json` beside the judge, and thinks for at most 1.5 s a decision
(`-Dcouncil.millis`); a table drops a bot after five. `-Dcouncil.transcript=<file>` adds every decision it thinks
over to a file in words: the answers tried, what each advocate made of them, which was taken. With josnun's
`-Dbot.models=<directory>` as well, the council sits around his bot instead of the shipped one. `CouncilBotMediatorTest` plays whole games at a real
mediator, one of them seated through `BotService` and asked on the mediator's own bot thread. It has not been
run in a running server.

## Decks

`scripts/redbook_decks.py` writes Red Book's seed decks as `decks/redbook/<format>/<source>-<id>.txt`. About
2,400 of 6,469 are legal today; PC formats mostly fail because the decklists name cards by ids the errata have
since replaced.

`scripts/gemp_decks.py` writes the decks people played on GEMP, from the monthly Replay_Summaries zips at
https://files.lotrtcgpc.net/replays/ (one JSON a game, with both decklists). Six months give 7,700 decks played
three times or more, nearly all legal today outside the PC formats.

Both folders are git-ignored: other people's decks. `DeckSuite` keeps a folder's legal decks, holds a fifth out
per format, and writes `suite-train.txt`, `suite-test.txt` and `usual-cards.json` (card counts over the training
decks only). `bot-models/council-usual-cards.json` is the GEMP one, with Red Book's for formats nobody played in
those months.

## What I would try next

- **josnun's bot inside.** The council is a layer: whatever bot it wraps gives the first answer and plays the
  copies. Random play inside wins 62% against the shipped bot and the shipped bot inside 87%, so the inside
  matters, and his trees are a good deal stronger than the shipped models. His notes set search aside because
  it peeked at the opponent's cards; this one does not, at no measurable cost.
- **A person at the table.** Every number here is bots against bots, and bots do not race. Whether grinding
  beats people who do is not something a bot league can say. `-Dcouncil.transcript` is there so a game against
  it can be read afterwards: where it took the Shadow advocate's side, where it braked, what it thought of the
  board.
- **People's games for the judge.** The summaries say how people's games end, not what their boards looked like.
  josnun's `HumanReplay` re-creates 2020-22 games in the engine from the full replays (same site, a few hundred
  MB a month) and reaches about half of each game. Turn-opening boards from those, with who won, would give a
  judge that knows what a winning position looks like when both sides play well. His caution applies: a value
  from people's games has not yet made a bot's fellowship survive like people's.

## Not done

- Picking several cards at once is left to the shipped bot.
- The bid and who goes first are left to the shipped bot. The starting fellowship and the mulligan are thought
  over, but judged as the first turn opens, before a card is played (`opening=1` plays a turn first).
- PC formats: the decks in the GEMP summaries carry current ids, but most have been made illegal by errata
  since, so there is no suite of them yet.
- Not run in a running server. The tests seat it at a real mediator, through `BotService`, on the mediator's
  bot thread, with a pack opener as `LotroServer` gives one. That last detail mattered: before it the tests
  passed and a server's copies would all have failed.
