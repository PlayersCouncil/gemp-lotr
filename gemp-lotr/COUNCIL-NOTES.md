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

| against | decks | games | wins | CPU-s a game |
|---|---|---|---|---|
| shipped bot | starters, test half | 400 | 80.1% +- 3.6 | 2.5 |
| shipped bot | Red Book, test decks, knowing the decklist | 378 | 87.6% +- 3.1 | 2.2 |

A decision thought over takes about 50 to 100 ms on one core here; in the test at a mediator the longest was one
second.

The shipped bot is a weak yardstick on Red Book decks: against itself about half its games end with a
Ring-bearer corrupted.

## Running it

In the harness (kinds as in BOT-NOTES.md, plus `council@<judge file>`):

```bash
./bot-vs-bot.sh --suite decks/redbook/suite-test.txt --a "council@bot-models/council.json" --b fotr --games 2 --seed 1
```

After a `?`, options for that bot alone: `belief=seen|deck|file:<usual-cards.json>`, `worlds=3`, `answers=5`,
`assignments=7`, `margin=0.02`, `perGame=400`, `millis=0`, `inner=fotr`, `policy=fotr`.

On the server, off unless asked for:

```
-Dbot.council=bot-models/council.json
```

Every bot the server seats is then a council around the bot it would have seated. It reads
`bot-models/council-usual-cards.json` beside the judge, and thinks for at most 1.5 s a decision
(`-Dcouncil.millis`); a table drops a bot after five. `CouncilBotMediatorTest` plays whole games at a real
mediator, one of them seated through `BotService` and asked on the mediator's own bot thread. It has not been
run in a running server.

## The Red Book decks

`scripts/redbook_decks.py` writes Red Book's seed decks as `decks/redbook/<format>/<source>-<id>.txt`
(git-ignored). `DeckSuite` keeps the decks that are legal today, holds a fifth out per format, and writes
`suite-train.txt` (587 matchups), `suite-test.txt` (189) and `usual-cards.json` (card counts over the training
decks only). About 2,400 of 6,469 decks are legal. PC formats mostly fail because the decklists name cards by
ids the errata have since replaced.

## Not done

- A judge fitted on better games than the shipped bot's.
- Picking several cards at once (reconciling, discarding to a cost) is left to the shipped bot.
- The pre-game (bid, starting fellowship, mulligan) is left to the shipped bot.
- PC formats, until decklist ids are mapped to current errata.
- Showing who won the argument for a decision. `CouncilJudge.opinion` already returns both advocates' counts.
