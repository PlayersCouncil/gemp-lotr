# Shape notes

Trials of the shape agreed in THRESHOLD-NOTES.md ("The shape, as agreed on 2026-12-09"), run the same day with
Ketura's leave to explore. Code: `gemp-lotr-server/.../bots/shape/`, the race in `CouncilJudge`, and the scripts named
below. Bots are measured on GEMP's Fellowship block decks; people are read from GEMP's replays. No bot here has met a
person or a server.

Decks: the decks people played on GEMP, September 2024 to February 2025, three games or more (`scripts/gemp_decks.py`'s
form; 2,208 Fellowship block), split by `DeckSuite`: 150 training matchups, 60 test. Against the shipped bot (`fotr`)
a row is either 360 games (six a matchup, seed 1: every council row, matched game by game with `scripts/paired.py`)
or 1,200 (twenty a matchup, seed 5: the rule rows). `+-` is 95%.

People: `GEMP-LOTR-Replays_2022-11.zip` from https://files.lotrtcgpc.net/replays/ (full replays exist for 2020-03 to
2022-11), 3,126 Fellowship Block games, read from the public events of one player's file a game. Nothing is played back.

## The short of it

1. **The bots' fellowships are a companion short of people's, and lost three times as often.** Companions as a
   fellowship's own turns 1, 2, 3 open: people 2.8, 3.8, 4.0; the shipped bot 2.2, 2.6, 2.9. People lose the
   fellowship on 2.3% of first moves and 2.6% of second moves; the bots on 7.8% and 33%.
2. **For these bots no second move is ever right.** Answered by a toss, a yes costs the shipped bot 22.6 points of
   winning, on every kind of board it reaches. People move again a quarter of the time. The decision is not what is
   broken; the fellowship that arrives at it is.
3. **The shipped bot has holes: whole classes of action it never takes.** A site's Fellowship action: offered
   1,605 times in 300 games, taken 0. Maneuver events 0 of 440. In Fellowship block the first is how Aragorn and
   the Hobbits come out of the deck. A council's play-outs are played by that bot, so no play-out shows them either.
4. **Five rules, no search and nothing learned, make the shipped bot beat itself 70.1% +- 2.6.** Four are
   people's: start as people start, use the site, mulligan as people do, and (people's in the sense that they
   pick their turns) never move again. The fifth is the bots' own: go second. Among people the player going first
   wins 58%; the shipped bot against itself, 33%.
5. **The shipped bot is a yardstick that rewards doing nothing.** A judge fitted with its dangers doubled by a
   miscount beat the same judge fitted right, because timid beats an opponent that loses its own fellowship.
6. **Ways of finding out that do not need a league**, each used above: a decision answered by a toss (what it is
   worth, on which boards); every class of action forced or forbidden by a toss (what a policy's habits are worth);
   a bot's counts of what it does beside people's; the share of fellowships lost at each site.
7. **Real decklists predict hidden cards two to four times better** than the council's card-by-card belief.
8. **Past Fellowship block the shipped bot corrupts itself with the Ring**: 53-74% of its games end that way,
   by turn four. Never using it is worth 8 to 19 points; with the five rules, 73-83% against the shipped bot in
   Movie Block, Towers Standard and Movie Block (PC).

## 1. People

`scripts/replay_moves.py parse|table`, `replay_repertoire.py`, `replay_mulligans.py`. A replay's public events say
whose turn it is (TC), where each player stands (PP), the phase (GPC) and every card entering or leaving play
(PCIP, RCFP); the summary says how the game ended.

| Fellowship Block | people (Nov 2022) | bots |
|---|---|---|
| fellowship lost on a first move | 2.3% of 27,540 (4.2% if a concession on one's own turn is a loss) | 7.8% |
| ... on a second move | 2.6% of 6,230 (4.8%) | 32.9% blind or by `fotr`'s own model; 12.5% chosen by a council |
| moves again, of the turns it could | 24.4% | `fotr` 23%; councils 2.5-10% |
| the player going first wins | 58.3% | `fotr` against itself 33%; councils 44% |
| companions as own turns 1, 2, 3 open | 2.8, 3.8, 4.0 | `fotr` 2.2, 2.6, 2.9 |
| a game's turns | 9.1 | 6.0 (`fotr`); 9.9 (two councils) |
| hands sent back at the mulligan | 19.5% | `fotr` 49-56% |
| how the loser's game ended | conceded 46%, the winner through site 9 25%, Ring-bearer dead 23%, corrupted 2% | dead 82%, corrupted 14%, through 4% (`fotr`) |

People's first moves, by the site moved to (2-9): 0.4, 0.5, 0.7, 3.2, 2.0, 3.8, 6.5, 21.8% lost. The bots':
1, 2, 6, 16, 6, 13, 14, 22%. The same shape, three to four times higher until the last site.

**Companions as a fellowship's own turn opens (% of fellowships):**

| own turn | people: mean | 2 | 3 | 4 | 5 | `fotr`: mean | `fotr` with the start and site rules of 4 |
|---|---|---|---|---|---|---|---|
| 1 | 2.8 | 26 | 67 | 6 | 0 | 2.2 (88% two) | 2.8 |
| 2 | 3.8 | 6 | 28 | 47 | 18 | 2.6 | 3.25 |
| 3 | 4.0 | 5 | 22 | 42 | 27 | 2.9 | 3.45 |
| 5 | 3.9 | 8 | 24 | 36 | 26 | 3.0 | 3.5 |

On their first turn people play 0.58 companions from hand and 0.49 from the draw deck. The shipped bot plays 0.57,
all from hand; with the start and site rules 0.70, of which 0.28 by the site. (A turn here is the fellowship's own.
A first reading of this table counted the game's turns for the bots, which put them half a companion lower still.)

**When people move again** (asked at sites 2-8): into a sanctuary (35% of asks at site 2, 32% at site 5), to finish
(43% at site 8), seldom out of one (7% at site 3, 11% at 6). With no minion on the table 34%, one 22%, two 13%,
three 10%. With two companions 15%, four 24%, five 32%, six 40%. Lost on that move: 10% with two companions, 2%
with four, 1% with five.

**When people mulligan** (6,188 hands): going first (opening as the Free Peoples player) 74% of hands with one
Free Peoples card, 45% with two, 25% with three, 14% with four, 5% with five or more; going second (opening as the
Shadow player) 53% of hands with no minion, 20% with one, 15% with two or three, 39% with seven Free Peoples cards.
Ketura's rule exactly: judged by the side the hand must open on.

**Other formats, the same month** (`replay_moves.py table`): the picture is the format's, not Fellowship block's.

| people, November 2022 | games | lost on a first move | on a second | moves again | first player wins | companions, own turns 1-3 |
|---|---|---|---|---|---|---|
| Fellowship Block | 3,126 | 2.3% | 2.6% | 24.4% | 58.3% | 2.8, 3.8, 4.0 |
| Movie Block | 1,694 | 2.7% | 3.0% | 24.5% | 54.6% | 3.3, 3.9, 4.3 |
| Expanded | 848 | 3.2% | 5.3% | 17.5% | 48.6% | 3.5, 4.2, 4.5 |
| Towers Block | 430 | 3.5% | 1.9% | 21.1% | 55.6% | 3.2, 4.0, 4.4 |
| Towers Standard | 313 | 2.2% | 3.5% | 20.3% | 62.9% | 3.4, 4.3, 4.5 |

In every one people move again most into site 3 (27-42% of asks at site 2, Expanded 19%) and to finish (36-54% at
site 8), and a third of the time with no minion on the table against a tenth with two.

Not known from this: anything that needs a hidden hand; and 46% of games end in a concession, which hides where
that fellowship would have been lost (the second figures in the first two rows count the most it could hide).
GEMP's own summaries cannot stand in: `GameRecorder` wrote `loser_site` from the winner's position, so the two
sites are equal in every game recorded up to now (fixed here; old summaries stay wrong).

## 2. The second move, by experiment

`trial[kind]?rate=0.25` (`shape.MoveTrial`), `scripts/move_trial.py`. "Another move?" is answered yes by a toss,
whatever the board and whatever the wrapped bot says, and every ask is written with the board. Asks answered yes
and asks answered no then differ by the toss alone, so the difference in games won is what the move was worth.

`fotr` against itself, training decks, 34,246 asks in 3,000 distinct games (see "Two traps"):

- **A yes costs 22.6 points of winning** (+-1.7). 30% of yeses lose the fellowship that turn; a fellowship that
  survives one wins 47% against 55% had it stayed.
- **In every slice.** By the site stood at: -22, -24, -23, -26, -22, -19, and -11 +- 14 from site 8. No minion in
  play -16, one -27, two -30. Two companions -26, three -23, four -17, five -11. Where the bot's own model said
  yes: -18 (it says yes when it is losing: those asks are won 38% if it stays).
- A policy fitted to it and held out by game says yes at 0.9% of asks, and is worth nothing over never.
- `stay[fotr]` (never move again) against `fotr`: **57.8% +- 1.6**. `stay[fotr]?when=clear` (the bot's yes stands
  with no minion in play): 55.3% +- 1.4.
- The same trial on the bot with the rules of section 4: a yes costs 19.9 +- 1.2; with no minion in play 11.5.
  One kind of board in it comes out the other way: at site 8 with no minion on the table, a yes is worth
  +25 +- 11 (70 yeses). Into a sanctuary with the table clear and four companions, where people most often say
  yes: still -9 +- 5.

So the dangers a judge must weigh at "another move?" are real, and for these fellowships they outweigh a site
everywhere. People's second moves are as safe as their first because their fellowships are a companion larger, better defended, and
they pick the turn (a sanctuary ahead, the table clear).

## 3. What the shipped bot never does

`tally[kind]` (`shape.ActionTally`) counts, by phase, playing or using, and kind of card, the prompts that offer
an action and the times it is taken; `scripts/repertoire_compare.py` sets that beside people's
(`replay_repertoire.py`). Times a turn, the largest differences:

| class | people | `fotr` | `fotr` is offered |
|---|---|---|---|
| SHADOW play MINION | 1.99 | 1.55 | 1.62 |
| FELLOWSHIP use ALLY | 0.56 | 0.18 | 0.41 |
| BETWEEN_TURNS use COMPANION | 0.51 | 0.19 | 0.19 |
| MANEUVER play EVENT | 0.26 | **0.00** | 0.24 |
| FELLOWSHIP play ALLY | 0.49 | 0.25 | 0.52 |
| FELLOWSHIP use COMPANION | 0.31 | 0.09 | 1.07 |
| FELLOWSHIP use POSSESSION | 0.34 | 0.14 | 1.53 |
| FELLOWSHIP use SITE | 0.17 | **0.00** | 0.89 |
| SHADOW use SITE | 0.09 | 0.01 | 0.84 |
| ... and what it does more than people | | | |
| MANEUVER use COMPANION | 0.01 | 0.25 | 0.25 |
| the One Ring put on, archery and skirmish | 0.04 | 0.22 | 0.22 |
| REGROUP use POSSESSION | 0.06 | 0.22 | 0.43 |

People also play, a game: 0.96 companions from the draw deck, 1.49 minions and 0.96 Shadow possessions from the
discard pile, 0.34 minions from the draw deck. The bot: none of any.

- **Sites.** The Prancing Pony ("play Aragorn from your draw deck") offered at 714 prompts in 300 games, taken at
  none; Green Dragon Inn 269 / 0; Farmer Maggot's Fields 127 / 0; The Bridge of Khazad-dum (Shadow) 1,398 / 0.
  Ketura: the Pony is top-tier, and at least half of what going first is worth is the use of one's own site 1.
  That is why people start Aragorn from only 8% of the decks that could, and why they win 58% going first.
- **The maneuver phase.** Ketura: the shipped bot was trained on the starter decks, which have next to nothing to
  do in it, and learned to pass. "In general if something is in the deck it's there to be used."
- **The starting fellowship.** Frodo and one companion in 87% of games. People: Frodo and two in 64%, all four
  twilight spent in 93% (`scripts/start_people.py`, 27,974 fellowships of 2024-25).
- **The mulligan.** It sends back half of all hands, whatever they hold.

## 4. Rules taken from people

Each a wrapper around any bot (and any inside any other). Against `fotr`, test decks, 1,200 games:

| bot | wins | |
|---|---|---|
| `start[fotr]?by=count` | 52.0% +- 2.8 | the most companions four twilight buys |
| `start[fotr]?by=bot-models/start-fotr.json` | 53.2% +- 2.8 | the likeliest start by what people start (a table: how often each companion is started by the decks that could, how much of the four twilight is spent) |
| `sites[fotr]` | 51.0% +- 2.8 | a site's Fellowship action, once a turn |
| `sites[start[fotr]...]` | 54.9% +- 2.8 | |
| `mull[fotr]` | 51.2% +- 2.8 | going first, back with two Free Peoples cards or fewer; second, with no minion or one Shadow card or fewer (sends back 11%) |
| `mull[sites[start[fotr]...]]` | 56.2% +- 2.8 | |
| `stay[fotr]` | 57.8% +- 1.6 | never move again |
| `stay[mull[sites[start[fotr]...]]]` | 64.8% +- 2.7 | all four |

- None is large alone and they add. The site rule pays only with the start rule: people's starting fellowships
  leave Aragorn in the deck for the site to fetch.
- The fellowship is still half a companion short of people's from its second turn (table in 1). The site fetches
  0.28 companions on a first turn against people's 0.49: it only works for the player whose site it is, and people
  with such a deck bid to go first.
- With all four its fellowships get through site 9 against `fotr`'s Shadow 24% of the time (`fotr`'s own: 8-15%),
  and the player going first still wins only 37%.

**The seat.** `seat[kind]?go=second&bid=1` (`shape.Seat`). The shipped bot bids 0.4 burdens on average and, given
the choice, goes first three times in four. For it that is the wrong seat: its fellowships are lost at 8% a turn
and the first to move is the first in danger.

| bot | wins against `fotr` |
|---|---|
| `seat[fotr]?go=second` (takes second when the choice is its own) | 56.9% +- 2.8 |
| `seat[fotr]?go=second&bid=1` (and bids a burden for the choice; goes second in 95% of games) | 59.2% +- 2.8 |
| `seat[fotr]?go=second&bid=2` | 59.4% +- 2.8 |
| `seat[stay[mull[sites[start[fotr]...]]]]?go=second` | 69.2% +- 2.6 |
| ... `&bid=1` | **70.1% +- 2.6** |

This rule is not people's and should not outlive the bots' weakness. Which seat is right follows from how safe
the fellowship is: the race of section 6 gives the first seat 43% at the fitted hazards and 50% at a third of
them, and people at a quarter of them win 58% from it. A bot should work its seat out from its own dangers.
- The mulligan by experiment (`trial[fotr]?ask=mulligan&rate=0.5`, 12,000 hands): sending a hand back is worth
  -3.9 +- 2.4 going first and +0.1 +- 2.4 going second; going first with one Free Peoples card +14 +- 12, with
  five -13 +- 5. Small for these bots; right in direction.

**Rules and search together** (`council@bot-models/race3.json` against `fotr`, the 360 games of section 6):

| council | wins | matched |
|---|---|---|
| as it is (`fotr` plays its play-outs and its opening) | 88.6% | |
| the start, site and mulligan rules' bot playing its play-outs and its opening (`policy=`, `inner=`) | 88.1% | -0.6 +- 3.8 on the row above |
| `seat[council...]?go=second&bid=1` | **93.9% +- 2.5** | +5.3 +- 3.4 on the first row |
| ... and the start and mulligan rules around it | 93.1% | -0.8 +- 2.7 on the row above |

- **The seat adds to search as it adds to the shipped bot.** A council leaves its opening to the bot inside it,
  so it too went first three times in four when the choice was its own.
- **The other rules add nothing to this council**, around it or inside its play-outs. Against `fotr`, search
  already finds most of what they give. Head to head, the council with the rules' bot playing its copies against
  the same council with `fotr` playing them: 51.7% +- 6.4 (234 games). The other instance's notes bot inside did
  better (56.6% +- 6.0): what a council's copies want is a bot that plays the turn better, and these rules are
  about the opening.
- So, against `fotr`: the rules alone 70%, search alone 89%, search with the one rule it cannot reach 94%.

**The five rules' bot as the opponent** (the same decks and seed; it costs nothing to run and does not lose its
own fellowship on second moves):

| council | wins against the five rules' bot | against `fotr` |
|---|---|---|
| `council@bot-models/race3.json` | 78.3% +- 4.3 | 88.6% |
| with the seat, mulligan and start rules around it | 83.9% +- 3.8 (+5.6 +- 5.2) | 93.1% |

Ten points harder than `fotr` for either council, and the opening rules are worth the same five points against
it. It is the opponent to measure against from here.

## 5. An audit of a policy's habits, by experiment

`audit[kind]?classes=<file>&rate=0.05` (`shape.Audit`), `scripts/audit_fit.py`. In each game each class of action
is, by its own toss, forced (taken whenever offered, once a turn for each card), forbidden (struck from what the
bot is offered) or left alone. The tosses are independent of each other and of the board, so one least-squares fit
of who won on both players' tosses gives every class two numbers: what forcing it is worth, and what forbidding it
costs. 41 classes, 11,849 games of `fotr` against itself, every number +-2.8:

- **What it does that matters** (forbidden): SHADOW play MINION -39, FELLOWSHIP play COMPANION -15, FELLOWSHIP
  play POSSESSION -14, SHADOW play CONDITION -11, FELLOWSHIP play CONDITION -7, SKIRMISH play EVENT -5,
  SHADOW use CONDITION -4, SHADOW play EVENT -3, SKIRMISH use MINION -3.
- **What it does for nothing** (forbidden, within +-2.8 of nought): every "use" class of the Fellowship phase,
  MANEUVER use COMPANION (taken every time offered; people almost never), allies, artifacts. Putting on the Ring:
  forbidden +2.1 in archery and +2.6 in skirmishes, each short of its interval.
- **What it does not do** (forced): MANEUVER use CONDITION +2.7, MANEUVER play EVENT +2.3, SKIRMISH play EVENT
  +2.1, FELLOWSHIP use ALLY +1.9, FELLOWSHIP use SITE +1.0 (the site rule of 4, measured directly: the same +1.0).
  None clears +-2.8. Forcing hurts most where the bot is choosy: SKIRMISH use CONDITION -2.8, use ALLY -2.3.

**Held to, and checked** (`patch[kind]?force=...&forbid=...`: the classes named forced or forbidden in every
game; against `fotr`, 1,200 games):

| patch | the audit's sum | measured |
|---|---|---|
| the Ring never put on (archery, skirmish) | +4.7 | +0.2 +- 2.8 |
| maneuver events and conditions forced | +5.0 | +2.4 +- 2.8 |
| the six best forced and the Ring forbidden | +16 | +3.4 +- 2.8 |

The largest of 82 noisy numbers are mostly noise: read the audit for what is big (the forbidden column), not for a
ranking of small things. The Ring is a clean example of a habit worth nothing either way: never worn, the bot is
corrupted in 10 games of 1,200 instead of 115 and killed in 557 instead of 431.

No single class, taken blindly, is worth more than three points to this bot: there is no one hole to fill. "If
it is in the deck it is there to be used" needs its *when*, and that is what a judge or a search is for. The
classes can be made finer (a card, a site) where a class is mixed.

## 6. The judge, and the price of danger

`scripts/race_fit.py`, `CouncilJudge.Race`: a council file with a "race" in it (the other instance built its own,
`scripts/council_race.py`; theirs should win a merge). On its own turn a fellowship moves a site and is lost there
or is not; the first through site 9 wins. The chance of winning is then arithmetic over two lists of dangers, and
what is learned from games is local: the **hazard** of a turn (from the site, the turns had, how the fellowship
stands, and for the coming turn what is known to be in hand; signs held where the rules give them) and the
**attrition** it leaves (each number by itself).

Against the shipped bot, test decks, the same 360 games; the council's search unchanged, only the judge differs:

| judge | wins | matched | moves again | A's fellowships through 9 |
|---|---|---|---|---|
| shipped (`council.json`) | 80.3% | | 7% | 48% |
| ... made to play every permanent offered (`eager[...]`) | 86.4% | +6.1 +- 3.8 on the row above | 6% | 50% |
| ... and no sixth companion (`?veto=six`) | 84.4% | | 7% | |
| the council's form refitted on the race's games (`council-d12.json`) | 85.3% | +5.0 +- 3.9 on the first row | 6% | 51% |
| race, first fit: second-move losses counted as first-move (`race.json`) | 93.3% | +7.8 +- 3.9 on the refit | 2.5% | 75% |
| race, fitted right (`race3.json`) | 88.6% | +3.3 +- 4.5 on the refit; -4.7 +- 3.5 on the first fit | 6% | 64% |
| race, fitted right, with a shift for the bot's own fellowship (`race3-own.json`) | 85.0% | -3.6 +- 3.4 on the row above | 10% | 52% |

Against the council with the shipped judge (240 games, seed 2): the first fit 55.9% +- 5.4, the right fit
54.9% +- 6.3.

- **The first fit was wrong and won more against `fotr`.** The frightened judge is the better one against an
  opponent that will lose its own fellowship if left to. Head to head the two fits are level.
- **As a forecast the race and the fitted form tie** (log loss on opening boards of games neither was fitted on:
  0.598 against 0.590; 0.671 against 0.670), and holding the signs costs nothing.
- **Racing follows the price of danger.** The same search says yes to a second move at 2.5%, 6% and 10% of asks
  as the hazard it is given for its own fellowship goes from doubled, to fitted, to fitted with its own shift.
  Scaling the fitted hazard, a site on is worth nothing at 8% lost a turn, +4 points at 6%, +8 at 5%, +12 at 3.5%.
  People are at 2.3-4.2%: for people a site is worth ten points and more, which is the 58% for going first. For
  these bots it is worth nothing, and section 2 says the same without a model.
- **The Free Peoples default holds** (Ketura: play permanents by default). The shipped bot already does (a wrapper
  that plays every permanent offered changed 57 of 5,614 prompts). The council with the shipped judge passes on a
  playable permanent at 28% of offers and is six points better made to play them.

## 7. The opponent's deck: real decklists against card-by-card

`scripts/deck_belief.py`, `shape.DeckBelief` (`belief=decks:<folder>~<suite whose decks to leave out>`). The
library is the decks of September to January; the questions are asked of February's decks with k cards shown at
random, the asked deck's own list left out:

| Fellowship block, cards shown | 0 | 2 | 4 | 8 | 12 | 20 |
|---|---|---|---|---|---|---|
| next card, log-probability: `Belief.Seen` | -5.54 | -5.60 | -5.52 | -5.56 | -5.60 | -5.52 |
| ... decklists | -5.54 | -4.96 | -4.69 | -4.69 | -4.56 | -4.55 |
| a step card still hidden, Brier: `Belief.Seen` | .133 | .123 | .115 | .105 | .097 | .084 |
| ... decklists | .117 | .079 | .068 | .062 | .060 | .059 |

`Belief.Seen` is no better than the format's bag at the next card; decklists give it 2.5 times the chance from
four cards on (Movie block: 3 to 4 times). Whether it changes play is not measured.

## 8. Three more formats: Movie Block, Towers Standard, Movie Block (PC)

At Ketura's asking, the same battery on people's GEMP decks of 2024-25 in each (60, 43 and 60 test matchups; 1,200
games a row against the shipped bot or the bot named; mirrors and trials on the 150 training matchups, `--seed off`).

**Getting a PC suite.** Every Movie Block (PC) deck in the summaries is illegal today: the format now wants a Map,
and the decks hold cards that have had errata since. `scripts/pc_deck_maps.py` gives a deck the Map of its site
path, and `BotVsBot.loadDeck` now applies the format's errata as the hall does when a deck is brought to a table.
421 of 423 one-path decks are then legal.

**The shipped bot corrupts itself with the Ring.** In Fellowship block the Ring was a habit worth nothing either
way (section 5). With the later Rings in the pool it is the first thing wrong:

| the shipped bot against itself | Fellowship | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|---|
| games ending in corruption | 14% | 74% | 53% | 68% |
| a game's turns | 6.0 | 3.8 | 4.5 | 4.4 |
| the Ring used, a game (both players) | 1.4 | 8.7 | 7.0 | 9.9 |
| fellowships through site 9 | 8% | 1% | 3% | 5% |
| the player going first wins | 33% | 40% | 30% | 39% |
| a site's Fellowship action: taken / offered | 0 / 1,605 | 0 / 2,099 | 131 / 2,304 | 0 / 2,628 |
| a maneuver event: played / offered | 0 / 440 | 0 / 660 | 0 / 372 | 3 / 641 |
| companions as own turns 1-3 open | 2.2, 2.6, 2.9 | 2.5, 2.8, 2.9 | 2.4, 2.7, 2.9 | 2.5, 2.8, 3.1 |
| people, November 2022: the same | 2.8, 3.8, 4.0 | 3.3, 3.9, 4.3 | 3.4, 4.3, 4.5 | |
| people: the player going first wins | 58% | 55% | 63% | |

People in Movie Block use the Ring 0.9 times a game, in games twice as long (`replay_repertoire.py`): 0.4 of
those are The Binding Ring's Fellowship action, which the bot never takes, and 0.3 in a skirmish, where the bot
uses it 5 times.

**Rules, against the shipped bot** (`+-` 2.1 to 2.8):

| | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|
| the Ring never used (`patch[fotr]?forbid=` every phase's `use.THE_ONE_RING`) | **69.2%** | 58.1% | **68.5%** |
| the five rules (the starting fellowship by `by=count`) | 61.3% | 62.1% | 65.3% |
| both | **82.6%** | **73.1%** | **82.9%** |

With the Ring off, games end in corruption 18%, 9% and 10% of the time and last 5.4, 5.2 and 6.0 turns.

**Each rule around the no-Ring bot, against the no-Ring bot** (points over 50, each +-2.8):

| | Fellowship (around `fotr`) | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|---|
| go second, bid a burden | +9.2 | +6.8 | +7.2 | +10.9 |
| never move again | +7.8 | +7.8 | +5.5 | +8.4 |
| the starting fellowship | +2.0 (`by=count`) | +3.9 | +1.0 | +3.6 |
| the mulligan | +1.2 | +0.8 | +1.0 | +2.0 |
| the site | +1.0 | -1.2 | -0.5 | +0.8 |
| all five | +20.1 (with people's starting table) | +12.5 | +11.1 | +16.6 |

**The second move by toss** (a yes, in points of winning):

| | Fellowship | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|---|
| the shipped bot | -22.6 | -31.8 +- 1.7 | -28.2 +- 1.5 | -28.3 +- 1.5 |
| the Ring never used | | -23.5 +- 1.3 | -27.5 +- 1.4 | -20.1 +- 1.3 |
| ... no minion in play / three or more | -16 / -30 | -14 / -46 | -18 / -47 | -12 / -39 |

- **The Fellowship block picture carries over**: the seat and the second move are the two big rules everywhere,
  the opening rules small and positive, no board where a second move pays, the first player losing.
- **The site rule does not carry**: "take the site's action once a turn" is right where the action fetches a
  companion and wrong or idle on the later paths' sites. It wants the site's own text, not a blanket rule.
- **The Ring rule is the bot's, like the seat**: "never" is right for a bot that cannot tell when; people use it
  a little. A judge that can price a burden (the race does) should take it over.
- Not done in these formats: a people's starting-fellowship table (the summaries' list of what was started cannot
  be cut cleanly where costs are discounted; the 2022 replays have it exactly), a people's row for Movie Block (PC)
  (32 games in the month held), and any council: the judges here were fitted on Fellowship block.

## 9. The game's "noEffect" mark, and Answer to All Riddles

Ketura asked whether the bots look at the mark the game puts on an action that will do nothing, expecting The One
Ring, Answer to All Riddles to carry it once the Ring is on. `heed[kind]` (`shape.Heed`) strikes marked actions
from what the wrapped bot is shown, and counts them.

**Who reads it.** The shipped bot's models are shown neither "noEffect" nor "loopBanned". josnun's search leaves
marked actions out of its candidates and his any-phase model skips them given a `skip-no-effect` file. The council
tries them last, and still tries them.

**The second use of the Ring was not marked; it is now.** In 600 Movie Block games of the shipped bot against
itself, Answer to All Riddles was offered 3,016 times with the Ring already worn, marked "false" every time, and
taken 2,068 times: two thirds of all its uses, each a burden for nothing. The Binding Ring and Such a Weight to
Carry the same in the maneuver phase. The game knew: `PutOnRing` forecast nothing while the Ring is worn, but only
to the rule of Q-0224 (an offer that pays nothing and does nothing is withheld), through the wrapper that rule's
thirteen kinds of effect were taught with (`TaughtForecast`), and these abilities pay a burden or an exertion.
Ketura, the same evening: "ATAR, SAWTC, and TROD should have noeffect if the Ring is already being worn. The
Binding Ring should have the same treatment on the Maneuver action ... This is a good fix for the engine, not just
for the bot." `PutOnRing` now says it to every asker, as `TakeOffRing` always has; 4_1, 7_2, 9_1, 15_1 and 30_48
each have a test of it; all 26,456 tests of the server module pass but one that this runner cannot run and that
the change does not touch. The table's "worn Ring" rows were first measured with the bot reading the worn Ring off
the game itself (`heed[kind]?ring=worn`); on the changed engine plain `heed[fotr]` plays the same games: 51.6%,
69.8%, 64.8%, 70.9%.

Against the shipped bot, 1,200 games a cell, +-2.8:

| | Fellowship | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|---|
| marked actions the shipped bot wants, a game | 4.3 | 2.6 | 4.1 | 2.5 |
| ... and uses of the Ring while it is worn | | 5.8 | 4.7 | 6.6 |
| `heed[fotr]`: the marks as the game set them before the change | 51.6% | 50.1% | **39.7%** | 46.2% |
| `heed[fotr]?ring=worn&words=worn`: the worn Ring alone | 50.0% | 67.5% | 62.9% | 69.5% |
| both (`heed[fotr]` on the engine as it now is) | 51.6% | **69.8%** | **64.8%** | **70.8%** |
| the Ring never used (section 8) | 50.2% | 69.2% | 58.1% | 68.5% |
| both, against the Ring never used | 51.4% | 50.5% | 56.5% | 51.6% |
| both, with the five rules | 69.1% | 81.7% | 79.2% | 84.9% |

- **Marking the worn Ring is worth as much to a bot that heeds it as never using the Ring**, and more in Towers
  Standard: 13 to 20 points. The shipped bot's models still do not look: something has to strike or down-rank
  marked actions for it, as `heed` does. The Ring is then used 5.0, 3.5 and 5.3 times a game where it was 8.7, 7.0 and 9.9
  (people: 0.9), so the first use of a turn is still far too free.
- **The other marks are worth about two points, and only once the Ring is dealt with.** Alone they
  cost the shipped bot ten points in Towers Standard: struck from what it is shown, it takes its next choice,
  and its next choice is the Ring (7.6 uses a game for 7.0, in shorter games; corruption 69% for 53%). An idle
  action costs little; what the bot does instead can cost more. A mark is a reason to rank an action last, as
  the council does, before it is a reason to forbid it.
- What it wants that is marked: a skirmish ability with nobody in the skirmish for it to act on (Smeagol 6_45,
  235 times in 600 games; Morgul Brute), a weapon's ability that changes nothing (Elven Sword, Sting), Sam's
  burden removal with no burden to remove.

**2026-12-10: the mark now also hears the effects "taught" for Q-0224** (engine, `6b82ee3a7b`). Twenty-one kinds
of effect had told only the rule that withholds free offers that they would do nothing; behind a cost, or in an
event, such an action was offered unmarked. They now tell the mark too, where no cost of the action could make
what they look at. What turns up marked in bot games that did not before: Galadriel 3_17 exerting to play a
site that is already down (offered 61 times in 600 Fellowship games, wanted 36; 87 and 46 in Movie), Hobbiton
Woods, Pathfinder, Follow Sméagol, Spider Poison and the Gondor fortifications transferred to nobody (Spider
Poison wanted 28 times of 37), Úlairë Otsëa exerting for a Blade Tip that is not there (23 of 23), Hall of the
Kings and Elrond drawing with the Rule of 4 spent, Dínendal on an empty pool. A few hundred offers in 600 games
beside some 8,500 already marked.

| `heed[fotr]` against `fotr` | Fellowship | Movie | Towers Standard | Movie (PC) |
|---|---|---|---|---|
| engine of 2026-12-09 (worn Ring marked) | 51.6% | 69.8% | 64.8% | 70.9% |
| engine of 2026-12-10 (taught kinds marked too) | 51.6% | 69.9% | 65.0% | 70.8% |

Same seeds, same decks: **nothing for the bots**; the Fellowship run came out at the same count (619 of 1,200).
These are an exertion wasted, not a burden; the Ring was the whole of the gain. The change is for people reading
the board. The shipped bot now sits inside `heed` on the server where no council is configured
(`BotService.newBot`), which is the 2026-12-10 row.

## Two traps

1. **A fellowship lost on a second move has no next board.** A hazard fitted from "is there a board as the next
   turn opens" counts it as lost on its first move: 19% a turn for 8%, and a made-up rule that being ahead of one's
   turns is dangerous. `race_fit.py --gamelogs` tells the two apart.
2. **A bot against itself under `--seed N` plays every game twice**: the two games of a pair are one deal with the
   names swapped ("A won 3000 of 6000"). Half the games are copies and intervals from them are too narrow by root
   two. `--seed off` for such runs. Here: the 3,000-game `fotr` mirror the race was fitted on is 1,500 games, and
   the first trial of section 2 is 3,000 (its intervals above are widened for it).

## What this says about the shape

- **Fix the repertoire before fitting anything.** A judge, a search and a league all learn from what the policy
  bot does. What it never does (sites, maneuvers, a full starting fellowship, a mulligan that reads the hand) is
  never seen by any of them. Sections 3-5 are ways to find such things; Ketura's rule is the prior: if it is in
  the deck it is there to be used.
- **The opening is its own player.** The bid, who goes first, the starting fellowship and the mulligan are
  settled before a board exists; no judge of boards can learn them, and people's answers are on file by the
  thousand. A table from people is the right first version of each, except the seat, which depends on the bot:
  the opening's four rules together are worth more here (about twelve points) than anything measured in a turn.
- **People are the yardstick, and they are cheap.** Fellowships lost by site, companions by turn, how often each
  thing is done: all read off replays without playing anything back, and each is a number a bot's games give too.
  A bot is nearer right when those numbers are nearer people's, whoever it beat.
- **Decisions can be priced one at a time, by toss.** "Another move?" took 3,000 games to price on every kind of
  board. The same wrapper prices the mulligan, and the audit prices a policy's every habit at once.
- **The race is not there yet to be judged.** At the bots' dangers a site is worth nothing and they are right not
  to race. Halve the dangers (bigger fellowships, better defence) and the race judge's arithmetic says the second
  move and the first seat come back by themselves. That is the order to work in.

## Not known

- What closes the last half companion on a fellowship's first two turns.
- The seat worked out from the bot's own hazard instead of fixed.
- The audit at a finer grain, and on a council.
- Councils and judges in any format but Fellowship block (section 8 is the shipped bot and rules only).

## Tools

```bash
# bots (BotVsBot --a / --b), any inside any other
"seat[stay[mull[sites[start[fotr]?by=bot-models/start-fotr.json]]]]?go=second&bid=1"   # the five rules
"start[fotr]?by=count"   "mull[fotr]?fp=2&shadow=1"   "sites[fotr]?phases=fellowship,shadow"   "stay[fotr]?when=clear"
"trial[fotr]?rate=0.25"  "trial[fotr]?ask=mulligan&rate=0.5"     # a yes-or-no question by toss: -Dshape.moves=<file>
"audit[fotr]?classes=bot-models/audit-classes-fotr.txt&rate=0.05"   # -Dshape.audit=<file>
"patch[fotr]?force=MANEUVER.play.EVENT&forbid=SKIRMISH.use.THE_ONE_RING"   # classes held to, no tosses
"tally[fotr]"                                                    # what it is offered and takes, printed at the end
"eager[council@bot-models/race3.json]"   "split[kind][kind]"   "dare[fotr]?rate=0.3"
"council@bot-models/council.json?belief=decks:decks/gemp~decks/gemp/suite-test.txt"

# a bot against itself: --seed off (trap 2)
JAVA_OPTS="-Dshape.moves=m.tsv -Dbvb.outcomes=o.jsonl" ./bot-vs-bot.sh --suite decks/gemp/suite-train.txt --seed off \
    --a "trial[fotr]?rate=0.25" --b "trial[fotr]?rate=0.25" --games 40
python3 scripts/move_trial.py --moves m.tsv --outcomes o.jsonl [--out bot-models/move.json]
python3 scripts/audit_fit.py --audit a.tsv --outcomes o.jsonl --classes bot-models/audit-classes-fotr.txt --tally tally.out

# people (the zips are other people's games: read with -I, never executed)
python3 -I scripts/replay_moves.py parse GEMP-LOTR-Replays_2022-11.zip people.jsonl --format "Fellowship Block"
python3 -I scripts/replay_moves.py table people.jsonl
python3 -I scripts/replay_repertoire.py GEMP-LOTR-Replays_2022-11.zip "Fellowship Block" > people-repertoire.tsv
python3 -I scripts/replay_mulligans.py GEMP-LOTR-Replays_2022-11.zip "Fellowship Block"
START_OUT=bot-models/start-fotr.json python3 scripts/start_people.py "Fellowship Block" <Replay_Summaries zips>
python3 scripts/repertoire_compare.py people-repertoire.tsv tally.out --games 300 --turns 6.0 --people-turns 9.1

# the race, and the yardstick that needs no winner
python3 scripts/race_fit.py --positions pos.tsv --outcomes out.jsonl --gamelogs games.jsonl --base bot-models/council.json --out bot-models/race3.json
python3 scripts/site_hazard.py run.games.jsonl
python3 scripts/deck_belief.py --zips <Replay_Summaries zips> --formats <lotrFormats.hjson> --sides sides.tsv --steps step-cards.tsv --novel
```

`race.json` is the first, miscounted fit, kept because rows above are its; `race3.json` is the one fitted right.
