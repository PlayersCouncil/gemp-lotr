# Threshold notes

The steps card text puts in the game, read from the card definitions. Written 2026-12-09 from a conversation with
Ketura about what shape a bot needs before any amount of bot games can teach it; the last section keeps what was
agreed there. Nothing here has been run in a bot.

## Why a table

A feature model sees "5 companions" and "6 companions" as neighbours. The game does not: at 6, Úlairë Enquëa
(1_231) wounds a companion every maneuver phase. Ketura's list of what a competent bot has to know, "by discovery or
by fiat": the rule of 6, burdens at 2 / 3 / 5, initiative, three cards on one companion against Gríma. None of it
needs discovering by play. Each is written in a card's definition as a requirement with a number in it
(`canSpot count: 6 filter: companion`, `canSpotBurdens amount: 5`, `haveInitiative`,
`hasAttachedCount(3,...)`), so one pass over the definitions lists them all, and a format's card pool says which of
them exist in a game.

## Running it

```bash
pip install hjson --break-system-packages      # once; the campaign's card reader needs it
python3 gemp-lotr/scripts/card_thresholds.py --out thresholds.tsv           # every card, one row a number
python3 gemp-lotr/scripts/card_thresholds.py --format pc_movie --summary    # one format's steps, counted
python3 gemp-lotr/scripts/card_thresholds.py --matrix fotr_block,movie      # the fellowship's steps, by format
python3 gemp-lotr/scripts/card_thresholds.py --card 1_231                   # one card
python3 gemp-lotr/scripts/threshold_decks.py --summaries <zips> --given    # which steps are in the decks played
```

Ten seconds; reads the definitions through the card test campaign's `gempcards.py`, writes nothing to the
repository. 3,997 definitions, none unread; 3,198 rows on 2,174 cards. A row is a `gate` (a requirement), a `filter`
(a number inside a filter: "bearing 3 or more cards"), a `scale` ("for each burden"; with `per-over N`, "for each
companion over N", which is a step at N with a slope behind it) or a `compare`. `relation` is `opponent` where a
Shadow card counts something of the fellowship's or a Free Peoples card something of the Shadow's, `own` where a
card counts its own side, `shared` for the twilight pool and the site.

## The steps a fellowship can walk into

Shadow cards that count the fellowship, as the number of cards behind each step in a format's pool (an erratum in
place of the card it corrects where the format names the errata set; banned cards out):

```
counted                               fotr_block  pc_fotr_block          movie       pc_movie       expanded    pc_expanded
companions         <         2                 .              1              .              1              .              1
companions         <         6                 .              .              1              1              2              2
companions         >=        2                 2              3              2              3              2              3
companions         >=        3                 .              1              .              1              .              1
companions         >=        5                 7              7              9             12             12             14
companions         >=        6                 5              5             20             22             39             41
companions         >=        7                 1              1              2              3              2              3
companions         per-over  3                 .              1              .              1              .              1
companions         per-over  4                 1              1              6              7              8              9
companions         per-over  5                 2              2              2              3              3              4
burdens            <         1                 .              1              1              2              1              2
burdens            <         2                 .              .              2              2              2              2
burdens            >=        1                 .              1              3              4              4              5
burdens            >=        2                 1              1              5              5              5              5
burdens            >=        3                 2              2              7              8              7              8
burdens            >=        4                 1              3              6              9              6              9
burdens            >=        5                 6              5              9             10             10             11
burdens            >=        6                 1              2              4              5              4              5
fp-hand            <         4                 .              .             44             47             44             47
cards-attached     >=        3                 .              .              1              1              2              2
threats            >=        1                 .              .              2              4              4              6
threats            >=        2                 .              .              2              2              2              2
threats            >=        3                 .              .              4              4              5              5
threats            >=        4                 .              .              3              3              3              3
threats            >=        5                 .              .              1              1              2              2
threats            >=        6                 .              .              1              1              1              1
fp-cultures        <         3                 .              .              1              1              1              1
fp-cultures        >=        3                 .              .              .              .              4              4
fp-cultures        >=        4                 .              .              4              4              4              4
fp-cultures        per-over  2                 .              .              3              3              6              6
resistance         <=        0                 .              .              .              .              5              5
resistance         <=        2                 .              .              .              .              5              5
resistance         <=        3                 .              .              .              .              6              6
resistance         <=        4                 .              .              .              .             13             13
resistance         <=        5                 .              .              .              .              9              9
resistance         <=        6                 .              .              .              .              1              1
resistance         >=        3                 .              .              .              .              1              1
dead-pile          >=        1                 1              1              2              2              3              3
dead-pile          >=        3                 .              .              2              2              2              2
wounds-on          >=        1                 .              1              1              2              1              2
wounds-on          >=        2                 1              1              4              4              4              4
wounds-on          >=        3                 1              1              2              2              2              2
moves-this-turn    >=        2                 2              2              4              4              4              4
twilight-pool      <         4                 .              .              .              1              .              1
twilight-pool      <         7                 .              .              1              1              1              1
twilight-pool      >=        3                 .              .              1              7              1              7
twilight-pool      >=        5                 .              .              .              .              1              1
twilight-pool      >=        6                 .              .              2              2              2              2
twilight-pool      >=        9                 .              .              2              2              2              2
twilight-pool      >=        18                .              .              .              7              .              7
twilight-pool      >=        25                .              .              .              7              .              7
```

- **The rule of 6 is in every format, and a rule of 5 sits under it.** Fellowship block: 5 cards at six companions,
  7 at five. Movie block: 20 at six, 9 at five, 6 more that grow for each companion over 4. Expanded: 39 at six.
- **Burdens step most at 5** (6 cards in Fellowship block, 9 in Movie), then 3 and 4. Easterling Captain (4_225)
  alone steps at 2, 4 and 6.
- **Initiative is 44 Shadow cards in Movie block and none in Fellowship block**, as Ketura said (set 7 on). 23 Free
  Peoples cards want the fellowship's own initiative, so a hand under four cards turns off its owner's cards as well
  as turning on the opponent's.
- **Three cards on one companion**: Gríma, Wormtongue (4_154; 54_154 in PC formats) and Lying Counsel (15_85).
- **A second move in a turn** is counted by four Shadow cards (Goblin Flankers 2_61, Goblin Pursuer 2_62, Ithilien
  Wilderness 4_237, Constantly Threatening 4_6).
- Threats step from Movie block on, resistance only from set 11 on. The twilight pool at 18 and 25 is seven PC cards.

Checked against the cards Ketura named: Úlairë Enquëa 1_231 (6 companions or 5 burdens), Nazgûl Sword 1_218
(3 burdens), Easterling Captain 4_225 and Easterling Axeman (2 burdens), Úlairë Nelya, Ringwraith in Twilight 2_84
(2 burdens), Gríma 4_154 (3 cards borne): each has its row.

## Which steps are in this game (Ketura, 2026-12-09)

The matrix counts cards in a pool. A game has one opponent's deck, and the steps differ in kind: nobody plays
Savagery to Match Their Numbers (1_139) outside an Uruk-hai deck, and Úlairë Enquëa (1_231) is splashed into
nearly every deck. So a step is respected tentatively until more is known, and dropped when what the opponent
shows rules its card out: a Moria deck holds no Savagery.

`scripts/threshold_decks.py` measures it from whole decklists: for each Shadow card with a step, the share of decks
holding it, the share among decks where its culture is a main Shadow culture (`home`: a fifth of the Shadow cards
or more), and among the rest (`away`: how far it is splashed). GEMP's game summaries, September 2024 to February
2025, a deck counted once for each game it was played in:

```bash
python3 gemp-lotr/scripts/threshold_decks.py --summaries <Replay_Summaries zips> --format fotr_block --given
python3 gemp-lotr/scripts/threshold_decks.py --redbook <redbook>/docker/data/seed-decks --format movie
```

Fellowship block, 32,948 decks met (4,868 distinct; Moria 33%, Wraith 31%, Isengard 30%, Sauron 18%):

| card | step | share | home | away | copies | among Moria / Wraith / Isengard / Sauron decks |
|---|---|---|---|---|---|---|
| Úlairë Enquëa 1_231 | 6 companions, 5 burdens | 56% | 85% | **43%** | 1.9 | 58 / 85 / 33 / 55 |
| Úlairë Nertëa 1_234 | 5 companions | 23% | 31% | **19%** | 1.5 | 38 / 31 / 11 / 16 |
| Savagery to Match Their Numbers 1_139 | 5 companions | 20% | 68% | 0% | 3.7 | 1 / 2 / 68 / 2 |
| Úlairë Toldëa 1_236 | 4 burdens | 19% | 58% | 1% | 1.9 | 1 / 58 / 9 / 8 |
| Úlairë Nelya 2_84 | 2 burdens | 17% | 53% | 0% | 2.4 | 2 / 53 / 5 / 8 |
| Nazgûl Sword 1_218 | 3 burdens | 12% | 40% | 0% | 2.1 | 0 / 40 / 1 / 1 |
| Uruk Warrior 1_156 | 6 companions | 11% | 35% | 0% | 3.0 | 0 / 2 / 35 / 0 |
| Goblin Flankers 2_61 | second move | 8% | 24% | 0% | 1.8 | 24 / 0 / 1 / 0 |

Movie block, 18,530 decks met: Enquëa 49% (away **42%**; 76% of Gollum decks), Gríma, Wormtongue 21% (away
**17%**), Gríma, Chief Counselor 7% (away 5%), Gollum, Plotting Deceiver 8% (away 5%). Every other card with a
step is at 0-2% away: Morgul Squealer, Hidden Even From Her, Gorgoroth Swarm (6 companions), Discovered and the
Easterlings (burdens), and every initiative card.

- **The cards come in the two kinds Ketura described, with almost nothing between.** In each constructed format one
  to four cards are splashed (Enquëa everywhere: 43% away in Fellowship block, 42% Movie, 28% Expanded, 44% Towers
  Standard, 50% Movie (PC); Nertëa in Fellowship block; Gríma, Wormtongue from Towers on at 14-21%; The Balrog,
  Demon of Might 15% in Expanded). Everything else is played beside its own culture and nowhere else.
- **So "tentative" is a short list by name.** Six companions and five burdens are steps against any deck in any
  format until Enquëa's copies are accounted for; three cards on a companion against any deck from Towers on. The
  rest of the steps belong to a culture and can be dropped or taken up as soon as the opponent's Shadow cultures
  are known, which is usually their first Shadow phase.
- **Seeing a culture does not clear a splashed card.** Among Moria decks Enquëa is in 58% and Nertëa in 38%;
  Savagery in 1%.
- Red Book's seed decks (each once; 2,117 Fellowship block, 514 Movie block) say the same with an older field:
  Enquëa 35% of Fellowship block decks and 21% away, 46% and 40% in Movie block; Savagery 20%, 0% away.

A step's weight in a game is then: the share of decks still possible that hold its card, times the chance a copy
has been drawn by now (1.9 copies of Enquëa in 60 cards is not a certainty on turn 2), times what the step costs.

`Belief.Seen` cannot give the first of those. It deals each hidden card by itself, either another copy of a card
already shown or a card from the format's whole bag (`council-usual-cards.json`, which counts copies and so
cannot tell four Savagery in 300 decks from one Enquëa in 1,200). An opponent who has shown only Moria is still
dealt Savagery, and a unique minion up to four times. Dealing hands that way cost nothing measurable against bots
(COUNCIL-NOTES.md); for the steps it is the question itself. Dealing from the real decklists that could have shown
what has been shown would answer it without any table.

## What the pass does not see

- **Whether the card is in the opponent's deck** (the section above). Against most decks eight burdens cost
  nothing, against a burden deck five is a cliff.
- **Whose cards an ambiguous filter counts.** "Man", "Wizard", "hunter", "mount" and [gollum] are on both sides;
  370 gates and 111 scales are `unclear`, nearly all "spot one of something".
- **Numbers that are not requirements**: a trigger that fires on the third of something, text counted in memory
  (`memoryMatches`, `forEachInMemory`: internal to one effect, left out on purpose).
- **How a definition happens to be written.** Úlairë Nertëa (1_234) says "for each companion over 4" and is written
  as a requirement of 5, one play, and a repeat for each over 5: the gate row is the step, the `per-over 5` row is
  the implementation. Read gates first.
- **What the step is worth.** `payoff` gives the effect types behind it (wound, discard, modifyStrength) and
  they mislead. Savagery reads as "+2 strength, or +4 and fierce". Ketura: on a damage +1 Uruk-hai that is two
  wounds in a skirmish it now almost surely wins and two more in the fierce one, which kills Aragorn, Gandalf,
  Boromir or any other four-vitality defender; played at the right time it is nearly as sure a kill as Enquëa, and
  most decks have only a couple of companions who can face the Uruks at all. What a step costs is found by playing
  it on a copy of the game, as the search and EffectProbe do, not by reading the card.

## Thresholds that are rules, not cards

These are in no card definition and have to be told to a bot (CR 4.2 unless noted):

- **Rule of 4**: no more than 4 cards drawn or taken into hand in a Fellowship phase.
- **Rule of 9**: companions in play and in the dead pile, 9 together. A dead companion is a slot gone for good.
- **Initiative**: the Free Peoples player's at 4 or more cards in hand.
- **Overwhelm** at double strength; a tie goes to the Shadow.
- **Threats** no more than companions in play; all of them land as wounds when a companion or ally dies.
- **Move limit** 2; the Shadow player reconciles before the choice to move again, the Free Peoples player only on
  stopping; minions stay if the fellowship moves on.
- **Roaming** +2 below a minion's site number. **Sanctuaries** at 3 and 6 heal up to 5.
- **Hand** of 8 at reconcile, one discard allowed first; a reconcile restores that player's hindered cards (CR 5.0).

## Using it

Not built. What the conversation came to:

- A Free Peoples plan starts from "play every permanent" and is searched for what to leave out. The steps above,
  weighted by the belief about the opponent's deck, are the candidates for leaving out: the sixth companion, the
  third card on one companion, the play that leaves three cards in hand, the burden that makes five.
- A Shadow plan is a choice under the pool (one 8 or two 4s), and its own steps are the `own` rows: what has to be
  in play for a card to work.
- A step is not always a wall. With Sam in play and five to seven burdens on Frodo, people let Frodo die so that
  Sam takes the Ring and the burdens go. A judge that counts the Ring-bearer's death as the end, or his vitality as
  always good, cannot find that.

## The shape, as agreed on 2026-12-09

From reading BOT-NOTES.md, COUNCIL-NOTES.md, the rules skill and `bot-models/council.json`; Ketura's corrections
are marked.

1. **The search is not the weak part, and neither is hidden information.** It is rollout policy improvement; its
   play-outs only see their own hand. Seeing the opponent's real hand was worth +1.4 +- 1.3, and dealing from a
   guess cost nothing measurable. What limits it is the judge at the end, the size of a decision, and playing the
   opponent as itself. *Ketura's correction to "hidden information is thin": the hand is thin; the decklist is not,
   and it decides which steps exist (above).*
2. **The judge fitted to who won has signs the rules contradict.** `council.json`, per unit: own site -0.007, the
   opponent's site +0.045 for this player, own Ring-bearer resistance -0.125, own Shadow support in play -0.068,
   own total vitality -0.001; a companion +0.206. It is what tells two near-equal answers apart at a 2-point
   margin. The same in the older value models (the race backwards, deck size backwards, winners with more wounds).
3. **The two sides do not add.** A win is a race: each fellowship's chance of surviving each remaining site, the
   sites left, whose turn. The driver is that arithmetic, not a fitted table of how much each advocate counts.
   Fit what happens at one site (a dozen a game) and compute the rest. *Ketura's correction: Shadow is not only a
   turn's burst. Minions go when the roles swap; the support area stays and many Shadow decks play again from the
   discard pile, so the Shadow side has a board of its own to count.* *And fewer things have a fixed sign than was
   claimed: companions (rule of 6, a twilight each on the move, rule of 9) and the Ring-bearer's vitality (Sam) do
   not. Progress and the room before corruption, counted with Sam's succession as a reset, do.*
4. **A decision is a phase's plan, not a prompt.** *Ketura: Free Peoples cards in hand are resources to spend in any
   order, not alternatives; the Free Peoples player should play permanents by default and seldom decide a play is
   not worth it, where the Shadow player has a budget and cannot play everything.* The bots do the reverse today:
   companions on 20.6% of offers against people's 26.6%, and the council stops 142 Fellowship plays for 12 it
   starts.
5. **Keep the copies of the game for the fights.** The search names its own change again in other worlds 95% of
   the time and no model names it above chance: it is arithmetic at a step, found by playing it.
6. **A bot that plays Free Peoples with one policy and Shadow with another** says which side a change moved, and
   lets one side be held still while the other learns. Bot games alone teach "moving on is death" to a fellowship
   that cannot survive, so the Shadow side never has to stop a racer.

Tests that need no league, in the order proposed: the signs of every judge under a small change to a board (the
council's are above, read from its file); the shipped, tree and council bots crossed by role; fellowships on
arrival at each site, bots against people; sites survived against a fixed Shadow as a yardstick with less noise
than who won.
