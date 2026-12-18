# Council bot notes

A bot built on Ketura's committee idea: a Free Peoples advocate, a Shadow advocate and a driver who decides whom
to listen to. It knows no card. It finds out what an answer does by giving it on a copy of the game and looking
at the board a turn later. Branch `bots/claude/fair-search`, on `feature/yuletide-2026` with josnun's
`bot-generalisation` merged in (his `GameCopier` and `BotVsBot` harness are what this stands on).

Code: `gemp-lotr-server/src/main/java/com/gempukku/lotro/bots/council/`.

## Where it stands (10 December)

Two bots come out of this, and the server's named bots are built from them (`BotProfile`; see "Running it":
Snaga is the shipped bot, Goblin the notes bot with the regroup check, Uruk the council):

- **The notes bot**: the shipped bot answering from a table of what a council found each card's
  actions worth, never moving twice, and assigning by weights fitted to a council's assignments. No search, no
  cost at the table.
- **The council**: the notes bot's answers tried on copies of the game and judged a turn later
  by how long each fellowship is likely to live and who wins the race. 50 to 90 ms a decision, five to ten
  CPU-seconds a game.

Held-out decks from people's GEMP games, bots against bots (+- is two standard errors):

| | all formats | Fellowship block |
|---|---|---|
| notes bot against the shipped bot | 81.3% +- 1.9 | 67.2% +- 3.5 |
| council (notes inside) against the shipped bot | 94.4% +- 2.8 | 81.5% +- 5.5 |
| council against the notes bot | 82.1% +- 4.7 | 83.0% +- 5.1 |
| council against the council of 8 December | 69.2% +- 5.4 | |

Fellowships lost, by the site the turn began at (each bot's own turns; the opponent is a bot, and a person's
Shadow is likely harder to live through):

| site | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 |
|---|---|---|---|---|---|---|---|---|
| people, Fellowship block, first moves | 0.4% | 0.5% | 0.7% | 3.2% | 2.0% | 3.8% | 6.5% | 21.8% |
| council against the notes bot, Fellowship block (1,093 turns) | 0.0% | 0.6% | 1.1% | 1.3% | 1.4% | 9.5% | 9.0% | 14.6% |
| council against the notes bot, all formats (1,416 turns) | 0.0% | 0.4% | 0.9% | 2.3% | 5.5% | 7.0% | 8.4% | 18.2% |
| the notes bot in that last match | 0.4% | 1.2% | 3.3% | 12.8% | 10.5% | 18.9% | 16.4% | |
| the shipped bot against the council, Fellowship block | 6.0% | 6.7% | 23.2% | 31.1% | 14.1% | 30.8% | 28.0% | |

On 8 December the council lost 18% of its turns begun at site 4 and 46% at site 8. Against a bot it now lives
as people do through site 5 and dies about twice as often at sites 6 and 7.

**Not a hang after all: slow boards, and what was mistaken for one.** On 9 December this section said the council
hangs on `decks/gemp/limited_hunters/67444cac21d3.txt` against `bbc60efca900.txt`. It does not. The harness ends
any game that has not finished within 60 seconds of wall time and reports it as "engine stuck: no decision asked
for 60s" (`BotGame.STUCK_SECONDS`, `-Dbvb.stuckSeconds`); that message was read as a decision that never came
back. With the limit raised to 900 seconds the same matchup plays its games out with no error (11 of 11 before
the run was stopped, about 100 seconds of wall time a game on two shared cores), and the thread dumps taken "in
the hang" show both games inside ordinary play-outs. The same false alarm appeared wherever two councils played
each other with `millis=1500` while other jobs shared the machine (fourteen games in the site-rule runs).

What is true of that matchup: its boards are slow to play out. With no time limit a decision there took up to 130
seconds; with `millis=1500` and a play-out given up between steps once the time has passed, the longest of 3,729
decisions took 9.1 seconds and two took over four. What is slow is one step of a copy, not the number of steps:
each time the thinking was caught late it was inside the engine working out a card's strength for a text that
holds while a character of some strength can be spotted, which asks every card's strength again, several texts
deep (from `GameStats.updateGameStats` after a step, or from a question the bot playing the copy asked). In the
all-formats suite and the three-bot tournament (3,200 games) no
decision took over four seconds; the longest was 1.8.

The engine's kept answers (`-Dgemp.modifierMemo`, on unless set to false; this branch has had the code since it
was cut) were on in every run here, but on this matchup they are mostly out of use by their own rule: nothing is
kept while a modifier whose condition spots itself is in the game, and deck `67444cac21d3` plays the two cards
that have one, Sentry Uruk (15_170) and Ravaging Wild Man (15_91). Counted over six games of the matchup (one
seeded run each, so indicative): 1.63 billion questions asked of `ModifiersLogic`, 36% answered from kept, 55%
worked out afresh because a self-spotting condition was in the game, 7% not kept because a left-out modifier was
met; 315 ms a decision. With kept answers switched off altogether, 338 ms a decision: no real difference. With
those two cards swapped for a second copy of another minion each: 489 million questions, 80% answered from kept,
190 ms a decision, and the six games in 131 seconds where they took 202. So most of what makes this matchup slow
is those two cards turning the kept answers off, in copies and in the played game alike; the rest is that
hunters boards carry more modifiers (Fellowship block is about 75 ms a decision).

**Answering in time.** At a table `LotroGameMediator` has a bot that has not answered in time lose the game ("Bot
got stuck on a decision"), so on boards like these Uruk would now and then have forfeited. A council seated by
`BotService` now thinks on a thread of its own and is waited for five seconds (`BotService.ANSWERS_WITHIN_MILLIS`);
after that the bot gives the best answer the copies have shown so far (the wrapped bot's own until a copy has
said otherwise; "stay" while a second move is being checked), and the thinking left behind stops at its next
step. The table's cut-off for a bot is eight seconds (`LotroGameMediator.BOT_DECISION_SECONDS`), so a bot that
runs away still loses its game. In the harness the wait is off unless `-Dcouncil.answerWithin=<ms>` is given, and
the summary line counts the answers cut short.

The first version of this (`58fb87ff2`) broke games: 2 of 6 on that matchup ended in an
`IndexOutOfBoundsException` inside `ModifiersLogic`. A game keeps what it is working out in itself, so it cannot
be asked a question by two threads at once, and thinking that had passed its last check could still be reading
the played game (there, writing its record of the sitting) when the answer was given and the game went on. Now
the thinking reads the played game only in one guarded stretch before its copy is made and asks everything after
that of the copy, and giving the answer early waits for that stretch to end (`CouncilBot.Sitting`). With the wait
shortened to 1.6 seconds to force the case: before, 21 answers cut short in 8 games, one game broken and 16
play-outs failed; after, 56 cut short in 16 games, none broken and no play-out failed. With five seconds, 8 games,
none broken, the longest answer 4.7 seconds. A seeded run of 64 games gives the same 55 wins to 9, game for game,
as before the change, and the same recorded sittings but for four values that differ in the fourth decimal.

What is not known: how any of it plays against a person. Every number here is a bot against a bot, and it has
not been run in a running server, only seated through `BotService` at a real mediator in tests.

What was learned, shortest first:
1. Search pays most in the Free Peoples player's assignment, and that distils into a rule ("Where search pays").
2. A second move costs these bots about 20 points of winning; the regroup check takes the few that are free
   ("The runner").
3. The shipped bot's own second moves had poisoned the judge and every copy it played ("The afternoon").
4. A card and a phase is as much as a table can usefully know, plus how the skirmish stands ("The evening").
5. Outside Fellowship block the shipped bot is far weaker than in it, so most of the gain is there ("By block").
6. Did nothing when measured: cards by name in the judge, the opponent's replies, notes for the starting
   fellowship, bidding to go second against an equal, context outside the skirmish, climbing among
   assignments, a Fellowship-only training round.

## On another set of models: sp-m12 (15 December)

Josnun's sp-m12 models, seated as the server seats them (`BOT_MODELS`; BotVsBot's `server@<bot name>` kind builds
the bot through `BotService` itself, `?models=<dir>` for the model directory and `BotProfile.with`'s dials to try
a profile out). Held-out decks, seed 1, the first bot's wins, +- two standard errors:

| | Fellowship block | Movie block | Expanded |
|---|---|---|---|
| Snaga on sp-m12 v Snaga on the shipped models (128 games) | 86.7 +- 5.9 | 91.4 +- 4.7 | 93.0 +- 4.3 |
| Goblin v Snaga, both on sp-m12 (128) | 26.6 +- 6.9 | 23.4 +- 6.9 | 34.4 +- 6.9 |
| Uruk v Snaga, both on sp-m12 (32) | 50.0 +- 15.5 | | |
| Uruk without the notes v Snaga, both on sp-m12 (48) | 64.6 +- 13.5 | | |

Goblin's layers one at a time on sp-m12, against plain sp-m12, Fellowship block, 128 games each: the mulligan rule
50.0 +- 3.1; the notes 23.4 +- 6.2; the notes and the assignment weights 22.7 +- 6.5; the regroup check for a
second move 53.1 +- 7.5.

So on sp-m12 the bots as profiled are in the wrong order: Goblin loses three games in four to Snaga and Uruk is
level with it. It is the notes. They are what councils of the *shipped* bot found each card's actions worth, a
number by card, action, phase and side with nothing of the board but how the skirmish stands, and a bot with notes
answers from them wherever a card was tried five times. That is better than the shipped models' own answer and
worse than sp-m12's. (Which part of the notes costs most, actions, choices, cards picked or never moving twice,
was not separated.) The council is worth to sp-m12 about what it is worth to the shipped bot once the notes are
out of its copies. On sp-m12 it thought 130 to 137 ms a decision, the longest 1.6 seconds, none cut short.

`scripts/council_notes_readable.py` writes the notes out with the cards' names (22,000 lines).

**The second move was not it.** Until 15 December a bot with notes answered "another move?" with no. Goblin and
Uruk never gave that answer at a table (the council's regroup check answers for both), so it stood only for a notes
bot without a council and in a council's copies. Taken out, on Ketura's word that the point is to check whether
moving again kills the fellowship and not never to move: the notes alone on sp-m12 against plain sp-m12 went from
23.4% +- 6.2 to 30.5% +- 6.8; Goblin on sp-m12 played the same games, 34 to 94; Uruk on the shipped models against
Snaga 59 to 5 before and 58 to 6 after. What costs sp-m12 is the notes' worth of cards and actions put in place of
its own answers.

**Seven bots against each other, Fellowship block** (16 held-out matchups, seed 1; 128 games a cell where neither
bot is a council, 64 where one is; the row bot's wins, +- 6 to 12). Snaga, Goblin and Uruk on the shipped models;
Goblin2 and Uruk2 the same profiles on sp-m12; plain sp-m12 is Snaga's profile on sp-m12; Uruk3 is Uruk on sp-m12
without the notes and their assignment weights (`server@~Uruk-bot?models=<dir>&notes=0&assigns=0`: the council,
the first site's action and the mulligan rule).

| | Snaga | Goblin | Goblin2 | plain sp-m12 | Uruk | Uruk2 |
|---|---|---|---|---|---|---|
| Goblin | 68.8 | | | | | |
| Goblin2 | 71.9 | 64.1 | | | | |
| plain sp-m12 | 86.7 | 79.7 | 73.4 | | | |
| Uruk | 90.6 | 76.6 | 73.4 | 48.4 | | |
| Uruk2 | 90.6 | 89.1 | 76.6 | 48.4 | 54.7 | |
| Uruk3 | 95.3 | 92.2 | 90.6 | 62.5 | 68.8 | 64.1 |

Uruk, Uruk2 and plain sp-m12 are level; Uruk3 is above all three by 12 to 19 points; Goblin2 is sp-m12 made
worse. No game ended in an error, no answer was cut short, and the longest decision of any council was 1.8 seconds.

The cells played in Movie block and Expanded too (the same decks' formats' held-out suites, same counts):

| | Fellowship | Movie | Expanded |
|---|---|---|---|
| Goblin v Snaga | 68.8 | 77.3 | 80.5 |
| Goblin2 v Snaga | 71.9 | 81.3 | 84.4 |
| Goblin2 v Goblin | 64.1 | 65.6 | 64.8 |
| plain sp-m12 v Snaga | 86.7 | 91.4 | 93.0 |
| plain sp-m12 v Goblin | 79.7 | 88.3 | 79.7 |
| plain sp-m12 v Goblin2 | 73.4 | 75.8 | 65.6 |
| Uruk3 v Snaga | 95.3 | 95.3 | 98.4 |
| Uruk3 v Goblin2 | 90.6 | 79.7 | 92.2 |
| Uruk3 v plain sp-m12 | 62.5 | 65.6 | |
| Uruk3 v Uruk | 68.8 | 67.2 | |

The order is the same in all three: Snaga, Goblin, Goblin2, plain sp-m12, Uruk3. Ketura, 15 December: the release
is likely Snaga as it is, Goblin2 as Goblin and Uruk3 as Uruk. Sixty-four games of Uruk3
against plain sp-m12, two at a time on two cores, took 580 seconds in Fellowship block and 1,105 in Movie block.

## The three bots against each other (10 December)

Snaga, Goblin and Uruk as `BotProfile` has them (in the harness: `heed[fotr]`; `mull[council@...?skip=<every
phase>&run=price&millis=1500]` and `mull[council@...?millis=1500]`, each around the notes over `heed[fotr]`), 16
held-out matchups a format; 384 games for Goblin against Snaga and 128 for each of Uruk's. The Movie Block (PC)
decks are people's, given their Maps by the other instance's `scripts/pc_deck_maps.py`.

| format | Goblin beats Snaga | Uruk beats Snaga | Uruk beats Goblin |
|---|---|---|---|
| Fellowship block | 67.4% +- 4.6 | 86.7% +- 6.3 | 75.8% +- 7.6 |
| Movie block | 76.3% +- 3.8 | 92.2% +- 4.5 | 83.6% +- 5.8 |
| Towers standard | 65.1% +- 4.1 | 89.1% +- 6.0 | 82.8% +- 6.6 |
| Movie block (PC) | 72.7% +- 4.2 | 90.6% +- 4.8 | 81.3% +- 6.4 |
| Expanded | 76.0% +- 3.7 | 93.8% +- 4.1 | 87.5% +- 5.3 |

No game of the 3,200 ended in an error or hung, and with `millis=1500` no decision of Uruk's took over four
seconds (the longest 1.64).

How they play, from the same games:

| | Snaga | Goblin (against Snaga / against Uruk) | Uruk |
|---|---|---|---|
| fellowship lost, of its turns: Fellowship block | 10% | 7% / 13% | 2 to 3% |
| Movie block | 19% | 7% / 17% | 2% |
| Towers standard | 14% | 9% / 17% | 3% |
| Movie block (PC) | 17% | 7% / 18% | 3 to 4% |
| Expanded | 20% | 7% / 18% | 2 to 3% |

- Snaga with the heeding fix is no longer corrupted in most of its losses everywhere, but still in half of them
  in Movie block and two thirds in Expanded (a quarter in Fellowship block and Movie PC, a fifth in Towers
  standard).
- Goblin loses the same way in Expanded (64% of its losses to Snaga by corruption, 57% of those to Uruk) and
  Uruk's few losses there are half corruption too: in that format corruption is what the decks do.
- Goblin's wins over Snaga are a third at site 9 in Fellowship block and under a tenth elsewhere; against Uruk,
  what it wins it wins by the race (48% of its wins at site 9 in Fellowship and Movie block), because Uruk's
  fellowship seldom dies.
- Goblin moves twice at 3 to 12% of asks against Snaga and 10 to 30% against Uruk: the regroup check runs when
  it is behind in the race.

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

## The second day (9 December)

Ketura's direction for the day: a Free Peoples goal that is "keep the fellowship, and the Ring-bearer most of all,
healthy"; a goal of its own for "can we get away with another move", asked in the regroup phase on the board as it
stands; a driver that chooses between running and hiding; a runner that follows the standing wisdom; bids; and
every Shadow kill route covered. Everything below is on held-out GEMP decks (`/tmp/cn/screen.txt` in the run: every
other matchup of `decks/gemp/suite-test.txt`, 126 matchups, both ways round), seeded, +- two standard errors.
About 64% of pairs split (the same deck wins whichever bot holds it), so 250 games do not tell three points
from none.

### What was wrong, found by reading games

**The bots' fellowships die where people's arrive.** People's decided games end at site 9 47% of the time; the
council's 6-15%. A council fellowship dies in 10-12% of its turns, the shipped bot's in 18-19% (6.6% in the very
first turn, 27% in a turn begun at site 3). People, from how their games end: about 6%. On the turns a council
Ring-bearer was killed he began the turn with 4 vitality left and 3.2 companions (17.8 strength) and faced 2.8
minions (27 strength); on turns he lived, 3.5 companions faced 1.5 minions. He is not worn down. He is run over,
and the fellowship is small: offered a companion in the Fellowship phase, the shipped bot wants to play one 86% of
the time and the council lets it 53%.

**Going first is a handicap for these bots.** The first player wins 41% between council bots and 30% between
shipped bots (people: 56%, and 71% of site-9 wins). Their games are death races and the first player is exposed
first. Until a bot's fellowship survives, a burden bid for the first seat buys a disadvantage.

**The judge fitted to who won had the rules backwards.** It wanted a Ring-bearer with less resistance and gave
his vitality and a site of progress nothing. In one game read move by move the council assigned a strength-10
troll to Frodo with Arwen free (Sam inheriting scored higher). Held to the rules' signs
(`council_fit.py --signs`), the games clamp site, Ring-bearer vitality and resistance to zero: they cannot teach
them. Measured by doing it instead (`Worth`: a wound or a burden put on a copy, both played to the end on shared
luck, 15,000 pairs with the shipped bot playing): a burden costs 2.1 +- 0.4 points of winning, a companion wound
1.3 +- 0.5, a Ring-bearer wound 0.7 +- 0.3, two twilight 1.7 +- 1.3. The shipped bot does not go after a weak
Ring-bearer, so against people those understate.

**In the Fellowship phase the council was not answering the question.** In a copy the shipped bot plays
everything else afterwards, so every action came to "this, and then all the rest" and two thirds of sittings had
every action level. All it decided was when to stop. `marginal=FELLOWSHIP` tries each answer alone (the bot's
side then passes for the rest of the phase).

**The copies are too hopeful where the opponent chooses.** From one sitting to the next in the same turn, the
value of what was chosen falls 15.7 points after the Shadow side places minions, 3.9 after a Free Peoples skirmish
action, 2.4 after a Shadow play (part of each is choosing the best of several noisy numbers). The shipped bot
defends worse than the opponent at the table will.

### What was built, and what it was worth

| | against | games | wins |
|---|---|---|---|
| the shipped bot plays the Fellowship phase (`skip=FELLOWSHIP`) | the council as it was | 247 | 54.7% +- 4.7 |
| each Fellowship answer tried alone (`marginal=FELLOWSHIP`) | the council as it was | 249 | 54.2% +- 4.8 |
| every phase that way (`marginal=all`) | Fellowship only | 251 | 49.4% +- 4.9 |
| judge held to the rules' signs, wounds read (c4) | the judge as it was (c1) | 247 | 53.0% +- 5.1 |
| Ring-bearer wounds and low vitality pinned by hand (c5) | c4 | 249 | 46.6% +- 4.9 |
| **Ketura's assigning rules (`sound=1`)** | the same without | 246 | **58.1% +- 4.4** |
| the race judge (below) | c5, both with `sound=1` | 247 | 48.2% +- 5.5 |

**Assigning (`sound=1`).** Two rules of Ketura's, held at the table and inside the copies. The Free Peoples player
leaves no minion for the Shadow player to place while a character could take one, the Ring-bearer last and then
the weakest ("it is so fantastically rare for the correct move to be permitting your opponent to choose who
skirmishes what"). The Shadow player's first thought is everything on the Ring-bearer. "Assign nobody" and "only
the fights that are won" are no longer among the plans tried; a character with defender takes the strongest
minions it may, as a plan of its own, and spare minions go to a defender before they go to the Ring-bearer (which
is also what makes "exert for defender +1" worth something in a copy: before, nothing there ever used the room).
With it the fellowship dies in 8.5% of its turns against 12.0%, and its Shadow side kills 94 Ring-bearers to 50.
The shipped bot already assigned fully and piled on the Ring-bearer; the damage was the council's own list.

**The race judge (`CouncilJudge.Race`, `scripts/council_race.py`).** This is Ketura's four goals and the other
instance's "a win is a race" (THRESHOLD-NOTES.md) as arithmetic:

- the health goal: will this player's fellowship live through its next turn ("fellowshipNow" as its own turn
  opens, "fellowshipNext" as the opponent's does);
- the Shadow goal: will the opponent's ("opponentNow", "opponentNext");
- the driver: turn about, each fellowship moves on and lives or does not, each later site a little worse, the
  first to site 9 alive wins. No table: a multiplication.
- "can we get away with another move" is then a question it can answer, because a site of progress is worth what
  the race makes it worth. The second move is played on a copy of the board as it stands in the regroup phase.

The four models are fitted to whether a fellowship died in a turn, which happens a dozen times a game and follows
from the board, where who won happens once and follows from the decks. Held out by game on 50,000 shipped-bot
games: 0.363 log loss a turn against 0.465 for the base rate; who won, 0.6125, with one number (the drift) tuned
to wins; on the 3,136-game set the wins-fitted judge was fitted on, 0.594 against its 0.600. The weights mostly
come out the right way round unforced: a turn begun a site later +0.39 log-odds of dying in it, a point of
Ring-bearer resistance -0.27, resistance under 4 +0.56 a point, a burden +0.36 on the turn after, a card in the
opponent's hand +0.45, down to one companion +0.92. `--retune` keeps the weights and fits how steep and how high
to another bot's games: council fellowships die in 10.3% of turns where the shipped bot's weights say 17.0%.
Against c5 it is level, 48.2% +- 5.5, never having been told who won. Kept as the judge to build on.

**Cards by name (`--cards`).** The same models with a weight for each card in each place it can be seen (own
Free Peoples cards in play and in hand, own Shadow cards in hand and in play, the opponent's cards in play), from
the 50,000 games. It predicts who won better (0.586 against 0.613), and nearly all of that is knowing which deck
is which: with a weight for each deck taken out first, 0.600. What is left is not fit to decide by. "Putting this
card on the table" comes out helping for 53% of companions and 27% of possessions, with a spread of 0.36 log-odds
from card to card, which is the shipped bot's games confounding when a card gets played with how the game is
going. The code reads a file with cards if given one; none is shipped.

**Other things, level or not adopted.** `reply=4` (an answer is worth what the worst of four replies of the
opponent's leaves) was built for assigning before `sound`, which does most of the same for nothing. Using the
Ring: the shipped bot wants to about 2.4 times a game and the council lets it 1.2 times under c5, alone or not.

### The afternoon: a bot distilled from the council, and what people's games changed

**Two traps, both the other instance's finding (SHAPE-NOTES.md).** A fellowship lost on a second move was being
counted against the board its turn opened with; the shipped bot moves twice when its fellowship is strong, and a
third of those are lost, so the survival models learned that strong fellowships are dangerous. And a bot playing
itself with a seed plays every game twice with the names swapped.

**The notes bot (`NotesBot`, `scripts/council_notes.py`, kind `notes@<file>`).** A table: for each card and kind
of action (play, use, transfer; by phase and whose turn), how much better the council judged it than passing,
averaged over every sitting in which that was asked honestly (the answer alone, then pass: `marginal`); the same
for choices and for cards picked. The shipped bot answers unless the table has a view; an action the table likes
is taken, one it does not is passed on; an action is taken on the table's word at most three times in one phase
(an ability usable again for nothing was otherwise used until the game called a loop); and it never moves twice.
No search: 0.07 CPU-seconds a game. From about 70,000 sittings of one day's council games:

| against the shipped bot, 1,506 games on held-out decks | wins |
|---|---|
| the shipped bot that only never moves twice | 55.9% +- 1.3 |
| the notes, with the shipped bot's own moves | 61.8% +- 2.2 |
| **both** | **70.8% +- 2.2** |
| with the other instance's site, starting-fellowship and mulligan rules outside it | 71.6% +- 2.2 |

On training decks its notes never saw: 58.5% +- 2.2 (before the two fixes; 60.0% on the test decks then). It lost
3 games in 502 to corruption where the shipped bot lost 149: it leaves the Ring alone and refuses burdens. It
knows Enquëa is the best thing in its Shadow hand and Hobbit Stealth the best in a skirmish.

Deaths per turn, by the site the turn began at:

| site | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 |
|---|---|---|---|---|---|---|---|---|
| council against council (9,088 turns; it moves twice 2-5% of the time) | 0.8% | 1.8% | 8.0% | 18.0% | 14.5% | 23.6% | 26.6% | 45.9% |
| notes bot against itself (238,823 turns, no second moves) | 1.3% | 1.8% | 7.9% | 18.0% | 14.0% | 18.8% | 16.8% | 21.1% |
| people, Fellowship block, first moves (the other instance's parse of November 2022) | 0.4% | 0.5% | 0.7% | 3.2% | 2.0% | 3.8% | 6.5% | 21.8% |

So the notes bot plays a copy as the council itself would, where the shipped bot made every extra site look like
death (its own second moves: asked "another move?" it says yes 13% of the time, minions on the table or not, and
it said so on the council's behalf inside copies until `stay=1`). The regroup check priced a second move from site
1 at 21 points for that reason. And the bots match people through site 3 and then lose their fellowships four to
six times as often.

**The council with the notes bot inside** (`inner=notes@<file>&policy=notes@<file>`): 56.6% +- 6.0 against the
council with the shipped bot inside (249 games); its fellowship dies in 6.2% of its turns against 9.4%.

**The loop.** Council decides; its honest sittings are distilled into notes; the notes bot plays the copies, and
50,000 games in half an hour for the survival models; the council decides again. Each round's notes bot can be
measured to +-2 in two minutes, which a council never could be. (`/tmp/loop/loop.sh` in the run; the steps are
`council_notes.py` over the sittings, then a council with `marginal=all&answers=8&worlds=2` and the new notes
inside playing 392 games on a fresh slice of the training decks with `--seed off`.)

**What a companion is worth.** The council tried "use The Prancing Pony" 688 times in a day and took it almost
never: 5.5 points worse than passing. After it, the judged board has a companion more and the Ring-bearer half a
wound worse, and the judge called that a loss. From the people's games: each companion cuts the odds of losing
the fellowship in a turn by more than half (-0.80 log-odds with the site held fixed; 28.6% of turns begun with one
companion are lost, 6.5% with two, 2.6% with three, 1.8% with four). The same fit on the notes bot's games: about
-0.2 for a strength-6 companion. Judge "r8" is the fit on games with no second moves, with a companion pinned at
people's figure (`--pin companions=-0.4 strength=-0.06` and the same for the opponent's). What it makes of one
change to a board, in points of winning: a companion lost -12.5 to -15 (r6: -7); a wound on the Ring-bearer -5
(r6: -1.6); a burden -1 to -3; a site of its own progress +3 to +5 (r6: 0); the opponent a site further on +5 to
+7 (still: in bot games the later sites are that much deadlier).

### The runner

Ketura's wisdom: always double from site 1; double again from 3 or from 4; the late game turns on doubling from
6. And: guess in the Fellowship phase if you like, but decide in the regroup phase, on the board as it stands.

**What a second move costs these bots, by experiment.** The other instance's `trial[...]` answers "another move?"
with yes by a coin a quarter of the time, so asks answered yes and no differ by the coin alone. On the notes bot
(53,872 asks, 9,256 games): a yes costs **19.5 +- 0.9 points** of winning; standing at site 2, 18.1; at 3 to 6,
19 to 23; at 7, 11.7; at 8, 3.5 +- 6.6. With no minion on the table 9.5, one 21.5, two 29.9, three or more 35.8.
With five companions 10.0, six or more 7.1. A policy fitted to it says yes at 4.9% of asks.

**Why.** In 300 recorded games of that trial, a site played as a turn's second move lost the fellowship 25.4% of
the time; as its first, 7.1%. The fellowship arriving is 2.9 companions (17.6 strength); 0.77 minions are still
on the table from the first site, and with a fresh Shadow hand it faces 1.90 minions (18.6 strength) where a
first move faces 1.15 (10.9). People lose 2.6% of their second moves (2.3% of first): they arrive with four
companions, having killed what was on the table.

**Three runners**, each a council with the notes bot inside, against its twin that never moves twice:

| | wins | moved | site-9 wins / losses |
|---|---|---|---|
| `run=price&veto=0`: move where the regroup check finds it costs nothing | 53.6% +- 5.0 | 76 of 1,225 asks | 49 / 7 |
| `run=rules&runFrom=1&plan=1&veto=0.1`: double from site 1, the turn planned for it, the check allowing 10 points | 47.4% +- 5.1 | 107 of 242 site-1 turns | 42 / 13 |
| (the morning, old judge, shipped bot inside) rule sites with no check | 16.4% +- 3.2 | 939 of 1,077 | |
| (the morning) rule sites with the check allowing 10 points | 45.6% +- 5.1 | 146 of 681 | 23 / 7 |

The regroup check (`CouncilBot.moveAgain`: both answers played on six copies of the board as it stands) priced a
second move from site 2 at a median 16.6 points in the first of those, where the coin says 18.1. In the morning,
with the shipped bot playing the copies, it said 21, and part of that was the shipped bot's own play. What
predicts the price is what Ketura said would: minions still on the table (none 9, one 24, two 21, three or more
33 points at the median) and the size of the fellowship; twilight left in the pool predicts nothing.

So the check is right and the rule is not yet affordable: `run=price&veto=0` is what I would run. It runs when
running is free and wins the race when it does. `veto` takes a price by site (`1:0.3/3:0.15/*:0`) for when a
fellowship can pay Ketura's rule; the place to look for that is fellowship size, which the judge with people's
worth of a companion has moved (companions as own turns 1 to 4 open: shipped bot 2.4, 2.8, 3.1, 3.4; that council
3.2, 3.7, 3.8, 3.7; people 2.8, 3.8, 4.0, 4.0).

**Among people a fellowship is lost by site, not by turn** (site +0.49, turn +0.03 with both in the fit), so a
double does not dodge anything: its whole worth is the race, and the race is worth what the fellowships' chances
of living make it. With people's chances (2 to 4% a site) it is nearly everything; with these bots' (9% a turn),
little. The race judge works that out from its own survival models, which is the driver choosing between running
and hiding.

### The evening: the loop's rounds, which side the council is for, and notes that see the skirmish

**The loop plateaus without context.** Rounds of the loop above, each notes bot against the shipped bot and
against the round before (1,506 games on held-out decks):

| notes | against shipped | against the round before |
|---|---|---|
| n1 (the day's sittings) | 70.8% +- 2.2 | |
| n2 (+ a round with n1 inside) | 73.8% +- 2.1 | 54.1% +- 2.1 |
| n3 (+ a round with n2 inside) | 74.0% +- 2.0 | 50.7% +- 1.6 |
| **n4: n3's data and one round more, notes knowing how the skirmish stands** | **77.0% +- 2.0** | **55.2% +- 1.7** |
| n5: n4 with context in the other phases too (fellowship size, minions on the table) | 76.0% +- 2.0 | 48.5% +- 1.7 |

A card and a phase is as much as the first three know, and more sittings of the same kind stop adding.
`Notes.context` gives a note on a skirmish action two letters more: W or L (this player's side winning or losing
as the strengths stand; a tie is the Shadow's), or O (the fellowship's character about to be overwhelmed), and R
when that character is the Ring-bearer. With them the table says what a player would: a Free Peoples play with
the Ring-bearer about to be overwhelmed is worth 10.8 points, an ability used when the skirmish is already won
costs 2.2. `bot-models/bot-notes/council-notes.json` is n4. The same idea in the other phases (n5) found differences in the
averages (a Shadow play with three or more minions already out +4.7 points, with one or two +2.4) and no wins, so
it is not in. Not tried: a second round of skirmish-context games; context for cards picked and choices.

**Which side the council is for.** The council (judge r8, notes n1 inside) against the shipped bot, thinking over
only one side's decisions and leaving the other to the notes bot (`side=fp`, `side=shadow`; 250 games each):

| the council thinks over | wins against shipped |
|---|---|
| nothing (the notes bot alone) | 70.8% +- 2.2 |
| its Shadow's decisions | 74.2% +- 4.9 |
| its Fellowship's decisions | 89.3% +- 3.6 |
| both | 91.7% +- 3.4 |

Nearly all of what search adds is on the Fellowship side: keeping the fellowship alive is where a wrong answer
costs a game, and it is where the notes know least. `side=fp` is about half the thinking for that.

**Tonight's council against last night's**: 69.4% +- 5.4 (245 games). Its fellowship is lost in 5.0% of its
turns against 11.9%; it moved twice 66 times in 1,085 asks. That is the day: sound assigning, a judge that counts
turns to live and the race, a companion at people's worth, the notes bot inside, never moving twice in a copy and
moving twice at the table only where the regroup check finds it free.

**The opponent's replies.** `reply=4&replyIn=all` (where the next decision in the phase is the opponent's, an
answer is worth the least it comes to over four of the opponent's replies, in every phase): 49.6% +- 3.7 against
the council without it (244 games), for a tenth more thinking. It tried 40,291 answers against more than one
reply and 7,906 came out worth less. `reply=0` stays the default.

**Bids and going first.** Among people the first player wins 56 to 58%. Between shipped bots it is 30% (my guess at
why, not measured: its second moves, which it makes 13% of the time and loses a third of, come a turn sooner for
whoever goes first). Measured tonight:

| | |
|---|---|
| notes bot against notes bot (neither moves twice) | first player wins 50 to 51% (3,012 games) |
| council choosing to go second against council choosing to go first, both bidding nothing | second wins 45.7% +- 6.0 (247 games); the one behind in the race moved twice at 16% of asks against 7%, and lost its fellowship in 9.4% of turns against 7.4% |
| notes bot bidding 1 to go second (the other instance's `seat[...]`), against shipped | n2: 76.8% +- 2.0 against 73.8% without; n4: 79.1% +- 2.0 against 77.0% |

So going second is worth two or three points against the shipped bot and nothing, perhaps less than nothing,
against an equal; and people's games say first. The council's `bid` and `seat` stay as its inside bot gives them.
A bot that knew it was playing the shipped bot would go second; one playing people should not pay to.

**The other instance's opening rules around the notes bot** (`mull[sites[start[...]?by=count]]`): 71.6% +- 2.2
with n1, no better than n1 alone, and with `start[...]?by=count` around the seat rule 74.2% against 76.8%
without. Picking a starting fellowship by size alone costs the notes bot what it knows about which companions.
Notes for the starting fellowship itself (cards picked before the game) were tried and lost four points
(69.8% against 73.8%): the council judges an opening before a card is played, and that judgement is noise.

### Where search pays: the Free Peoples assignment, and a rule distilled from it

**One phase at a time.** The council (judge r8, notes n4 inside and playing its copies) thinking over its own
side's decisions in one phase only (`side=fp&skip=<every other phase>`), against the notes bot n4 alone; 502
games each on held-out decks. All but the last two also make the regroup check for a second move (`run=price`),
which is the first row:

| the council thinks over | wins against the notes bot | CPU-s a game |
|---|---|---|
| nothing but "another move?" at regroup | 52.8% +- 2.6 | 0.27 |
| + the assignment | **65.3% +- 3.5** | 0.61 |
| + the Fellowship phase | 57.8% +- 3.5 | 0.98 |
| + the skirmish | 57.8% +- 3.2 | 0.62 |
| + the regroup phase (reconciling, what to discard) | 56.6% +- 3.2 | 0.58 |
| the assignment, never moving twice | 58.2% +- 3.1 | 0.37 |
| its Shadow phase alone (`side=shadow`) | 56.2% +- 3.4 | 0.84 |

Who fights whom is worth more than any other one thing, at 50 ms a decision; its fellowship is lost in 5.9% of
its turns against 8.9%. The shipped bot's assignments are already sound (every minion given to someone:
`AssignmentIdeas.sound` changed 11 in 883) and are still the weakest thing it does.

**The rule.** `AssignmentIdeas.fights` puts an assignment in numbers as the strengths stand, a row a fight
(strength, vitality left, the minions' strength, how many, whether it is the Ring-bearer or an ally, damage
bonuses), and `AssignmentIdeas.features` counts eighteen things of them: fights won, lost, overwhelmed; the
Ring-bearer's fights, losses, being overwhelmed, dying; other deaths; margins; close fights either way; minions
absorbed by one character beyond the first; minions left unassigned and their strength. A sitting records both
for every assignment tried. `scripts/council_assign.py` fits a weight a feature so that, within a sitting, the
weighted counts follow the council's values (a ridge regression on differences from the sitting's mean) and
writes them into the notes file as `"assign"`. `NotesBot` then picks, among the wrapped bot's own answer and the
sound ideas the council would have tried, the one the weights like best. No play-outs.

From 8,480 assignments thought over (a round of the assignment-only council, four worlds, ten ideas each): held
out, the pick is worth 1.1 +- 0.14 points an assignment in the council's own values. The weights, in points of
winning: the Ring-bearer overwhelmed -25, the Ring-bearer dying -8, a loss by two or less -4, each point of
strength left unassigned -3, another character's death -3, a minion absorbed beyond the first -2.6.

| 1,506 games, held-out decks | wins |
|---|---|
| notes with the assignment weights (n4a) against notes without (n4) | **57.4% +- 1.6** |
| the same against the shipped bot | **81.3% +- 1.9** (n4: 77.0%) |
| assignment search around n4a, against n4a (502 games) | 53.0% +- 2.6: what search still adds |
| weights refitted with that round's sittings, against n4a | 50.1% +- 0.5 |
| the best idea, then climbing to the best assignment one change away, by the same weights | 49.9% +- 0.8 |

**By block.** The held-out decks are of every format people play on GEMP, and the notes bot's lead over the
shipped bot is not the same in all of them (the same 1,506 games, and the 1,506 of the rule against no rule):

| formats | notes with the rule against shipped | the rule against no rule |
|---|---|---|
| Fellowship block (fotr_block, its PC, poorman and highlander forms) | 63.9% +- 7.2 | 51.7% +- 7.4 |
| Towers (ttt_block, towers_standard, rev_tow_sta) | 83.7% +- 4.4 | 56.6% +- 5.8 |
| King and Movie (king_block, movie, movie_exp, rotk_sta) | 84.8% +- 5.0 | 58.6% +- 6.8 |
| War of the Ring and after (war_block, war_standard, standard) | 80.1% +- 5.9 | 58.6% +- 7.2 |
| Expanded and open | 87.1% +- 4.1 | 57.6% +- 6.1 |
| Limited | 81.5% +- 4.0 | 59.5% +- 5.0 |

On 100 Fellowship block matchups made of decks in neither suite (600 games): 67.2% +- 3.5 against shipped, and
the rule against no rule 52.5% +- 2.2. A round of council games on Fellowship block decks alone, added to the notes, changed
nothing there (66.7% +- 3.6 against shipped; 51.3% +- 2.7 against the notes without it). The shipped bot's models were trained on the Fellowship starters, and that is where it is hardest to
beat and where its assignments need no help; "81%" is the figure across what people play, "64 to 66%" the
figure in the shipped bot's own block.

So the rule takes most of what the search found, and with these counts there is no more to take: what is left
(three points) wants to know what the cards in the skirmish will do. `bot-models/bot-notes/council-notes.json` carries the
weights; `-Dnotes.assign=inner` in the harness plays without them. Tried on the recorded fights and not worth
building: margins in buckets and a few more counts (1.23 points held out against 1.10), and weights that differ
late in the game, in a small fellowship, or against three or more minions (no difference).

**What search is worth around the notes with the rule** (n4a inside; against n4a alone, held-out decks):

| the council thinks over (its Fellowship's side) | wins against the notes bot | CPU-s a game |
|---|---|---|
| "another move?" only | 53.6% +- 2.8 | 0.3 |
| the assignment only, never moving twice | 53.0% +- 2.6 | 0.4 |
| assignment, Fellowship phase, skirmish, and "another move?" | 71.7% +- 3.6 (fellowship lost in 4.9% of turns) | 2.3 |
| everything on its Fellowship's side | 78.5% +- 5.1 (fellowship lost in 3.5% of turns) | 4.3 |

A sitting takes 50 to 90 ms, and a whole game's thinking a handful of CPU-seconds: on a server the council is
cheap enough to leave on, and `side=fp` or a `skip` list is for a machine that is short of processor, not a
default. 3.5% of turns is where people's fellowships are lost (2 to 4% a site through site 7).

**The second move does not distil.** The regroup check's two values, from 11,232 asks: yes is better in 6.7% of
them (29% at site 8), and a linear reading of the board that says yes where it predicts a gain is right to
(+5.6 points where it does) but says so at 1.3% of asks: 0.08 points an ask against the check's own 0.58. The
check is a quarter of a CPU-second a game; it stays a check.

### The Shadow's ways of winning, by the kind of deck

Ketura's list: corruption, beatdown, swarm, archery. The other instance's `suite-arch-*` suites are twenty
decks of each kind from people's games, and `scripts/archetype_report.py` gives the record of those decks beside
people's with them. Each bot against itself; the notes bot 1,200 games a suite, the council (notes n4a inside,
its defaults) 120, so its win rates are +- 9:

| kind of deck | | shipped bot | notes bot | council | people |
|---|---|---|---|---|---|
| corruption | the decks win | 47% | 41% | 46% | 44% |
| | of their Shadow wins, by corruption | 52% | 32% | 41% | 70% |
| beatdown | win | 54% | 59% | 53% | 66% |
| | by corruption | 50% | 26% | 20% | 14% |
| swarm | win | 64% | 40% | 50% | 50% |
| | by corruption | 34% | 4% | 4% | 0% |
| archery | win | 51% | 62% | 50% | 48% |
| | by corruption | 67% | 12% | 11% | 15% |

The shipped bot is corrupted in half its losses whatever it faces (it puts the Ring on and takes burdens), and
1 to 3% of its wins are at site 9. The notes bot and the council lose the way people do: killed by beatdown,
swarm and archery decks, corrupted by corruption decks and seldom by anything else, and a fifth to a quarter of
their wins are at site 9. Two differences from people are left. Both pilot a corruption deck more by killing
than people do (a third to two fifths of its Shadow wins by corruption against people's 70%). And the notes bot
alone wins too often with archery decks and too seldom with swarm; under the council both are level with
people's. Search in the archery phase alone is not what closes the archery gap (52.1% +- 2.3 against the notes
bot on that suite), so it is not who takes the archery wounds.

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

On the server each bot plays by its `BotProfile` (`bots/BotProfile.java`): the dials are set there, in code, a
bot at a time, the model weights it plays on among them, and nothing about how a bot plays is read from the
environment. The bots as released on 16 December (Ketura: Snaga as it is, Goblin the sp-m12 models alone, Uruk
the Uruk3 of the trial above):

| bot, as the Play screen lists it | models | heeds the no-effect mark | notes and their assignment weights | people's mulligan | council |
|---|---|---|---|---|---|
| `~Snaga-bot`, "Snaga - Pathetic" (and `~bot` and the starter bots, under their own names) | shipped (`bot-models/snaga`) | yes | no | no | none |
| `~Goblin-bot`, "Goblin - Easy" | sp-m12 | yes | no | no | none |
| `~Uruk-bot`, "Uruk - Medium" | sp-m12 | yes | no | yes | every decision of both its sides (the defaults); and, as a rule outside the council, the first site's action once a turn (`sites=1`) |

sp-m12 does not come with the game (150 MB). `BotService` reads it at start beside the shipped models, from
`bot-models-exp/sp-m12` (in docker, the `external-bot-models` folder beside the repository) or from the folder
`BOT_MODELS` names. On a machine that has not got it the server says so and Goblin and Uruk play on the shipped
models by the profiles they had there (`BotProfile.on`), so every bot is always seated:

| without sp-m12 | models | notes and their assignment weights | people's mulligan | council |
|---|---|---|---|---|
| `~Goblin-bot` | shipped | yes | yes | thinks in no phase; only checks, in the regroup phase, whether a second move is free (`skip=<every phase>&run=price`) |
| `~Uruk-bot` | shipped | yes | yes | every decision of both its sides; `sites=1` |

**On a server a council ran it out of heap (16 December), and it was the copier.** A `GameCopier` finds what every
game shares by walking from the card library, the formats and the static fields of the engine's classes. On a
server the library also held its refresh callbacks, which are the server's services (the collections manager, the
patch notes, the model directory), and the walk went through them into everything they hold; and "the engine's
classes" were found as the classes in the engine's jar, which on a server is the one jar that holds everything.
Ketura's local server died in `GameCopier.<init>` six seconds into seating Uruk, every time. A probe with one
service that had asked for reloads and held 20,000 cached collections: 8.2 million objects taken for shared
before, 176,491 after, the same from one jar as from separate ones, and the classes looked over on every copy down
from 33,328 to about 1,000 in the one jar. Now the callbacks are transient in the library, the engine's classes are
told by package (`GameCopier.isEngine`), and a walk does not look into an object of the server's. `GameCopierTest`
holds all three, and fails with them taken out. Play is the same game for game (Uruk 61 to 3, without sp-m12 58 to
6, and 61 to 3 run from one jar). The server prints how many objects its copies share when the first council is
seated; a number far from the harness's says something of the server's is being walked again.

In the harness `server@~Uruk-bot` is the bot a server seats, with sp-m12 if the machine has it, and
`server@~Uruk-bot?models=none` the one a server without it seats. Each reproduces the trial game for game
(Fellowship block, seed 1, against Snaga): Goblin 111 to 17 as plain sp-m12 did, Uruk 61 to 3 as Uruk3 did, and
without the set Goblin 88 to 40 and Uruk 58 to 6 as they did before. The tests that seat the bots through
`BotService` (`BotDecisionKindsTest`, `CouncilBotMediatorTest`) do it both ways, and the ones on sp-m12 are
skipped where the set is not on the machine. A harness process held about 540 MB of heap with sp-m12 read and
about 255 MB without, mid-run after a collection.

Heeding, the mulligan rule and the site rule are the other instance's (`bots/shape`, SHAPE-NOTES.md). The site
rule as written takes the action of whatever site the bot stands at, which is wrong or idle on the later paths;
Uruk has it for site 1 only, on Ketura's word that using the first site is a must (in Fellowship block it plays
the companion a deck was built to fetch there). Uruk with the rule against Uruk without: Fellowship block
48.6% +- 4.7 (256 games), Movie block 49.6% +- 4.4, Expanded 48.4% +- 3.2, Towers standard 54.3% +- 5.6,
Movie block (PC) 52.3% +- 6.3 (128 each): no difference a bot match can see, so it is on as how the game is
played, not as a measured gain. Left to its council Uruk took The Prancing Pony's action in half
the turns it was offered (33 of 59 and 30 of 60 in two runs) and found it worth -0.3 to -0.5 points against
passing. Two more rules exist as wrappers and are not dials, because measured they do not make these bots better:
bidding to go second (two or three points against the shipped bot, nothing against an equal, and among people the
first player wins) and the starting fellowship by size (which cost the notes bot what it knows of its cards).

A profile's council is `CouncilBot.Options` as the harness writes them after a `?` (`side=fp`, `skip=<phases>`,
`run=never|price`, `millis`); a name that is not an option is refused. `BotService` adds `millis=1500` where a
profile gives none. The notes (`bot-models/bot-notes/council-notes.json`), the judge (`council-race.json`) and the usual
cards (`council-usual-cards.json`) are read from `bot-models/bot-notes/` the first time a bot that needs them is seated,
and a profile's bot is given its account then too. `LotroGameMediator` seats a participant with a profile's name
as it seats `~bot`. Play > Play Against Bots has a Choose Bot field with the three, sent to `/hall/solo` as
`botName`; a client that sends none (the legacy hall) gets the bot it always got. `db/2026-12-10_bot-names.sql`
gives the three their accounts.

What `docker/.env` still holds is where files are, not how anything plays: `BOT_MODELS` (the folder of the
sp-m12 set, where it is not in its usual place) and `BOT_COUNCIL_TRANSCRIPT` (a file every decision a council thinks over is written out
to, in words). `AppConfigTest` fails if `gemp-lotr.properties` reads a variable `docker/.env.example` does not
list. The harness's `-D` flags (`council.worlds`, `notes.least` and the like) are experiment settings for
`bot-vs-bot.sh`.

With the server's limit on (`millis=1500`) the harness plays as well as without it (94.0% +- 2.8 against the
shipped bot, 82.1% +- 4.7 against the notes bot, 252 games each, all formats), and of 39,114 decisions thought
over the longest took 1.74 seconds and none four: a play-out in hand when the limit passes is finished, and none
ran away. On one matchup outside that suite decisions overran (9.1 seconds at worst): "Not a hang after all"
at the top of this file.

`CouncilBotMediatorTest` plays whole games at a real mediator, two of them seated through `BotService` by a
profile's name (Uruk and Goblin) and asked on the mediator's own bot thread. Neither has been run in a running
server. One thing seen there: the notes bot will take an action up to three times in a phase, which is also where
the engine's own loop check steps in and asks how many times to repeat; the bot answers and the engine blocks the
action, so nothing hangs, but the server prints "Unknown integer action" when it happens.

## Decks

`scripts/redbook_decks.py` writes Red Book's seed decks as `decks/redbook/<format>/<source>-<id>.txt`. About
2,400 of 6,469 are legal today; PC formats mostly fail because the decklists name cards by ids the errata have
since replaced.

`scripts/gemp_decks.py` writes the decks people played on GEMP, from the monthly Replay_Summaries zips at
https://files.lotrtcgpc.net/replays/ (one JSON a game, with both decklists). Six months give 7,700 decks played
three times or more, nearly all legal today outside the PC formats.

Both folders are git-ignored: other people's decks. `DeckSuite` keeps a folder's legal decks, holds a fifth out
per format, and writes `suite-train.txt`, `suite-test.txt` and `usual-cards.json` (card counts over the training
decks only). `bot-models/bot-notes/council-usual-cards.json` is the GEMP one, with Red Book's for formats nobody played in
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
- The bid and who goes first are left to the shipped bot (measured, and left there on purpose: "Bids and going
  first" above). The starting fellowship and the mulligan are thought
  over, but judged as the first turn opens, before a card is played (`opening=1` plays a turn first).
- PC formats: the decks in the GEMP summaries carry current ids, but most have been made illegal by errata
  since, so there is no suite of them yet.
- Not run in a running server. The tests seat it at a real mediator, through `BotService`, on the mediator's
  bot thread, with a pack opener as `LotroServer` gives one. That last detail mattered: before it the tests
  passed and a server's copies would all have failed.
