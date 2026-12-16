# Decisions the engine puts to a player, and how the server bots answer them

Paths are shortened. `logic/` = gemp-lotr-logic/src/main/java/com/gempukku/lotro/logic, `build/` =
gemp-lotr-logic/.../cards/build/field/effect/appender, `bots/` = gemp-lotr-server/src/main/java/com/gempukku/lotro/bots.

## The decision classes (logic/decisions)

| Class | Type | Parameters (all `String[]`) | Legal answer (`decisionMade`) | Refused (DecisionResultInvalidException) |
|---|---|---|---|---|
| IntegerAwaitingDecision | INTEGER | `min`, `max`, `defaultValue`, each **only if non-null** (bidding has no `max`; ChooseANumber may have no `max`) | decimal int, `getValidatedResult` (IntegerAwaitingDecision.java:38) | non-number, < min, > max. `getOnlyAnswer()` (min==max): PlayoutDecisionEffect.java answers it without asking, but only for decisions sent through PlayoutDecisionEffect |
| MultipleChoiceAwaitingDecision | MULTIPLE_CHOICE | `results` | index into results; `decisionMade` is final and validates (MultipleChoiceAwaitingDecision.java:90-105) | null, non-number, out of range |
| YesNoDecision (extends MC) | MULTIPLE_CHOICE | `results` = {"Yes","No"} | "0" yes, "1" no | as MC |
| ArbitraryCardsSelectionDecision | ARBITRARY_CARDS | `min`, `max`, `cardId` = **"temp0".."tempN"** (not card ids), `blueprintId`, `selectable` ("true"/"false" per card); optional `confirmOnly` (PlayerPlaysStartingFellowshipGameProcess.CONFIRM_ONLY) | comma list of temp ids, `getSelectedCardsByResponse` (ArbitraryCardsSelectionDecision.java:212) | count < min or > max (max is **not** clamped to the number selectable), id not "temp<n>", duplicate, card not selectable |
| CardsSelectionDecision | CARD_SELECTION | `min`, `max`, `cardId` (real card ids, any zone: in play, hand, stacked) | comma list of card ids; "" only if min == 0 (CardsSelectionDecision.java:530) | count out of range, id not offered, duplicate |
| CardActionSelectionDecision | CARD_ACTION_CHOICE | `actionId` ("0".."n-1"), `cardId`, `blueprintId` ("inPlay" or virtual card's bp), `actionText`, `noEffect` ("false" or the reason word), `loopBanned` ("true"/"false"). The serialized-form constructor (line 335) sets no `noEffect`/`loopBanned` | "" = pass, or an index (CardActionSelectionDecision.java:433) | non-number, out of range, a loop-banned index |
| ActionSelectionDecision | ACTION_CHOICE | `actionId`, `blueprintId` ("rules" if no card), `actionText` | an index; "" is **refused** (ActionSelectionDecision.java:105) | "", non-number, out of range |
| PlayerAssignMinionsDecision | ASSIGN_MINIONS | `freeCharacters`, `minions` (card ids), optional `maxAssignable` | "" or "fp m m,fp m" (PlayerAssignMinionsDecision.java:209) | unknown id, a character listed twice, a minion assigned twice. Legality (defender, "cannot be assigned to") is checked by the calling process, not here |

There is no ForEachYouSpotDecision or ActionsSelectionDecision class in this tree. No class outside logic/decisions
extends AbstractAwaitingDecision; every concrete decision is an anonymous subclass at its call site.

## The kinds (48), by where they are raised

| # | Kind / typical text | Class, type | Shape | Raised at |
|---|---|---|---|---|
| 1 | "Choose a number of burdens to bid" | Integer | min = minimum bid (modifiable), **no max** | logic/timing/processes/pregame/BiddingGameProcess.java:28 |
| 2 | "Choose one": "Go first"/"Go second" | MC | 2 options (fewer for later choosers with 3+ players) | pregame/ChooseSeatingOrderGameProcess.java:97 |
| 3 | "Starting fellowship - Choose next character or press DONE" | Arbitrary | deck cards, 0..1 | pregame/PlayerPlaysStartingFellowshipGameProcess.java:129 |
| 4 | "Starting fellowship - Nothing more can be added: press DONE" | Arbitrary | **0 cards, 0..0**, `confirmOnly`=true | same file :86 |
| 5 | "Do you wish to mulligan? (...draw N)" | MC | {"No","Yes"} | pregame/MulliganProcess.java:32 |
| 6 | "Play <Phase> action or Pass" | CardAction | 0..n actions | turn/general/PlayerPlaysPhaseActionsUntilPassesGameProcess.java:79, PlayersPlayPhaseActionsInOrderGameProcess.java:118 |
| 7 | "Choose action to play or Pass" (skirmish) | CardAction | 0..n | logic/actions/SkirmishActionProcedureAction.java:138 |
| 8 | "<effect> - Required \"is about to\" responses" | ActionSelection | >=1 action | logic/timing/TurnProcedure.java:269 |
| 9 | "<effect> - Optional \"is about to\" responses" | CardAction | >=1 | TurnProcedure.java:345 |
| 10 | "Optional responses" | CardAction | >=1; two offers of one card may share words (OfferedActionTexts adds " (for X)") | TurnProcedure.java:395 |
| 11 | "Required responses" | ActionSelection | >=1, order of required triggers | TurnProcedure.java:446 |
| 12 | "Choose shadow player to assign archery damage to" | MC | player names; only with >1 Shadow player | turn/archery/FellowshipPlayerChoosesShadowPlayerToAssignDamageToGameProcess.java:39 |
| 13 | "Choose character to assign archery wound to - remaining wounds: N" | CardsSel (ChooseAndWoundCharactersEffect) | 1..1 | turn/archery/FellowshipPlayerAssignsArcheryDamageGameProcess.java:32 |
| 14 | "Choose minion to assign archery wound to - remaining wounds: N" | CardsSel | 1..1 | turn/archery/ShadowPlayerAssignsArcheryDamageGameProcess.java:40 |
| 15 | "Assign minions to companions or allies at home" (FP) | Assign | maxAssignable set; minions may be empty | turn/assign/FreePeoplePlayerAssignsMinionsGameProcess.java:63 |
| 16 | same text (Shadow) | Assign | unassigned minions only | turn/assign/ShadowPlayerAssignsHisMinionsGameProcess.java:55 |
| 17 | "Choose next skirmish to resolve" (SKIRMISH phase) | CardsSel via ChooseActiveCardEffect, **shortcut off** | 1..1, even with a single option | turn/skirmish/PlayoutSkirmishesGameProcess.java:78,101 |
| 18 | "Do you want to make another move?" | MC | {"Yes","No"} | turn/regroup/FellowshipPlayerChoosesToMoveOrStayGameProcess.java:34 |
| 19 | "Choose cards to discard down to N" | CardsSel | min=size-N, max=size | logic/actions/PlayerReconcilesAction.java:117 |
| 20 | "Reconcile - choose card to discard or press DONE" | CardsSel | 0..1 | PlayerReconcilesAction.java:128 |
| 21 | "Sanctuary healing - remaining heals: N - heal the Ring-bearer or remove a burden?" | MC | {"Heal a wound","Remove a burden"} | logic/effects/ChooseHealOrRemoveBurdenEffect.java:75 |
| 22 | "Sanctuary healing - Choose companion to heal - remaining heals: N" | CardsSel | 0..1 | logic/timing/rules/SanctuaryRule.java:49 |
| 23 | threat wounds (ChooseAndWoundCharactersEffect) | CardsSel | 1..1 | rules/ThreatRule.java:67 |
| 24 | "Choose character to transfer follower to" | CardsSel | 1..1 | rules/FollowerRule.java:59 |
| 25 | "Choose cards to discard to Muster (all at once)" | CardsSel | 0..n hand | rules/MusterRule.java:42 |
| 26 | Loop: Free Peoples names a count | Integer | 1..99, default 3 | logic/timing/loops/LoopNegotiation.java:62 |
| 27 | Loop: Shadow agrees or goes lower | MC | {agreeChoice(n), lowerChoice()} | LoopNegotiation.java:68 |
| 28 | Loop: Shadow names a lower count | Integer | 0..n-1 | LoopNegotiation.java:77 |
| 29 | "LOOP DETECTED: Choose a number of times to repeat this action." | Integer | 0..99, default 3 | loops/OnePlayerLoopPrompt.java:36 |
| 30 | card text "Choose a number" etc. | Integer | max may be **null** | build/ChooseANumber.java:45 |
| 31 | "Choose how many [burdens/threats/twilight tokens/...] to spot" | Integer | 0..count, default count; min==max==0 auto-answered | build/ChooseHowManyToSpot.java:41, ChooseHowManyBurdensToSpot.java:31, ChooseHowManyThreatsToSpot.java:31, ChooseHowManyTwilightTokensToSpot.java:31, ChooseHowManyFPCulturesToSpot.java:33 |
| 32 | "Choose how much twilight to add/remove", "how many burdens/threats to add/remove" | Integer | min..max from evaluators; max can be very large | build/AddTwilight.java:41, RemoveTwilight.java:42, AddBurdens.java:55, RemoveBurdens.java:68, AddThreats.java:63, RemoveThreats.java:53, logic/effects/discount/RemoveThreatsToDiscountEffect.java:53 |
| 33 | optional effect "Do you wish to ...?" / card yes-no | YesNo or MC Yes/No | 2 | build/Optional.java:52, build/ChooseYesOrNo.java:35, logic/effects/OptionalEffect.java:43, discount/RemoveCardsFromDiscardDiscountEffect.java:72 |
| 34 | prevention ("Would you like to ... to prevent ...") | YesNo | 2 | build/PreventableEffectAppender.java:51 |
| 35 | "Choose action to perform" (card choice of effects) | MC | 1..n effect texts | build/Choice.java:127 |
| 36 | "Choose a culture" / "Choose a race" / keyword | MC | all cultures / races; keyword list may get a "none" option | build/ChooseACulture.java:36, ChooseARace.java:36, ChooseAKeyword.java:65 |
| 37 | "Choose an opponent" | MC | player names, only with >1 opponent | logic/effects/choose/ChooseOpponentEffect.java:22 |
| 38 | choose cards in play (exert, wound, heal, discard, ChooseActiveCardEffect) | CardsSel | min/max clamped to matches; shortcut skips forced answers | logic/effects/ChooseActiveCardsEffect.java:87 |
| 39 | choose/discard cards from hand | CardsSel | clamped | choose/ChooseCardsFromHandEffect.java:57, effects/ChooseAndDiscardCardsFromHandEffect.java:80 |
| 40 | choose stacked cards | CardsSel / Arbitrary | clamped max | choose/ChooseStackedCardsEffect.java:65, choose/ChooseCardsFromSingleStackEffect.java:58 |
| 41 | arbitrary set of cards, incl. "Choose card to put on top of deck" / "beneath draw deck" order prompts | Arbitrary | shown ⊇ selectable; `max` unclamped | logic/effects/ChooseArbitraryCardsEffect.java:79, build/ChooseArbitraryCards.java:69 |
| 42 | from discard / dead pile / removed pile / deck | Arbitrary | min clamped, max unclamped; deck may be shown whole 0..0 first | choose/ChooseCardsFromDiscardEffect.java:70, ChooseCardsFromDeadPileEffect.java:59, ChooseCardsFromRemovedEffect.java:61, ChooseCardsFromDeckEffect.java:65,112,121 |
| 43 | reveal / look ("Revealed card(s)", "Hand of X", "Opponent's hand", ...) | Arbitrary | **selectable none, 0..0** (an acknowledgement) | effects/RevealCardEffect.java:43, RevealCardsFromYourHandEffect.java:64, RevealTopCardsOfDrawDeckEffect.java:63, RevealBottomCardsOfDrawDeckEffect.java:53, LookAtTopCardOfADeckEffect.java:51, RevealHandEffect.java:59, RevealRandomCardsFromHandEffect.java:53, LookAtRandomCardsFromHandEffect.java:50, LookAtOpponentsHandEffect.java:48, build/OpenAndPlayFromBoosterPack.java:284 |
| 44 | "Choose the card X draws" | Arbitrary | 1..1 | effects/DrawOneCardEffect.java:122 |
| 45 | "Choose cards to remove" (discount) | Arbitrary | count..count | discount/RemoveCardsFromDiscardDiscountEffect.java:87 |
| 46 | "Choose a site from outside the game to play as site N" | Arbitrary | | effects/PlaySiteFromOutsideGameEffect.java:122 |
| 47 | booster pack: choose pack / card to play (or none) | Arbitrary | | build/OpenAndPlayFromBoosterPack.java:124,241 |
| 48 | "The scenario begins" | MC | **one option** {"Begin"} | gemp-lotr-server/.../scenario/ScenarioTable.java:609 |

Bots also build decisions of their own from parameters (serialized-form constructors): bots/shape/Offers.java:39,
rl/fotrstarters/models/cardaction/ShadowCardActionAnswerer.java:113, SkirmishShadowCardActionAnswerer.java:207,
SkirmishFpCardActionAnswerer.java:201.

## How the three server bots are built and answer

BotService.newBot (BotService.java:212): Snaga = Heed(FotrStarterBot); Goblin and Uruk =
Mulligan(CouncilBot(NotesBot(Heed(FotrStarterBot)))). Goblin's council skips every phase and only checks "another move";
Uruk's council thinks in every phase, with millis forced to 1500 (BotService.java:217). The innermost bot is always
FotrStarterBot (non-extended on the server unless BOT_MODELS is set).

- FotrStarterBot.chooseAction (rl/fotrstarters/FotrStarterBot.java:165): per type, a trained model if one's text trigger
  matches, else RandomDecisionBot. **Every answer is then re-encoded through a SemanticAction** (FotrStarterBot.java:218-231,
  `toDecisionString` at :181): cards and actions are turned into blueprints/texts and back. This round trip is where
  most of the hazards below sit. Model coverage by text: card selection = reconcile, sanctuary healing, assign archery
  wound to, choose target to attach to, skirmish order, to heal, discard, to exert, play from hand, and a catch-all
  FallBackCardSelectionTrainer; integer = "burdens to bid" only (+ "how many to spot" takes max); multiple choice = go
  first, mulligan, another move; arbitrary = starting fellowship, choose card from discard, choose cards from deck,
  as if from hand, from hand to discard; card action = per phase and optional responses; assignment = FP and Shadow.
  "Unknown ... action" is printed and RandomDecisionBot answers for everything else.
- RandomDecisionBot (bots/random/RandomDecisionBot.java): INTEGER = min; MC = random index; ARBITRARY = random subset of
  selectable; CARD_ACTION = random index or pass; ACTION_CHOICE = random index; CARD_SELECTION = random subset; ASSIGN =
  random, filtered by AssignmentLegality.
- Heed (bots/shape/Heed.java:68): only CARD_ACTION_CHOICE; strikes actions marked `noEffect`!="false" or `loopBanned`
  and re-asks the inner bot (Offers.without).
- NotesBot (bots/council/NotesBot.java:67): card actions, MC (2+ options), CARD_SELECTION 1..1 with 2+ cards, and FP
  assignments (AssignmentIdeas.byWeights, which catches RuntimeException). Skips loop-banned actions. Everything in
  `noted` is wrapped in try/catch.
- CouncilBot (bots/council/CouncilBot.java:204): candidate answers (CouncilBot.answers, :458) tried on copies; only
  1-card selections, ints min and max, every MC/action index. Returns the inner answer if nothing could be played out.
- Mulligan (bots/shape/Mulligan.java:209): any MC whose text contains "mulligan" and has Yes and No.
- In production a bot that throws gives a null answer (BotGameStateListener.java:179-183) and BotDecisionFallback
  answers at random; a refused answer also falls back (LotroGameMediator.java:1427). **A bot that hangs is not timed
  out anywhere**: BotGameStateListener runs it on a bare thread and the game waits.

## Suspected problems

Written before the test was run. Run, it failed for all three bots on exactly problems 1, 2 and 6 below (the
skirmish card selection with nothing chosen, the twin copies of which only the second may be chosen, and the bid
under a raised minimum); those three are fixed (`CardSelectionAssignedAction`, `ChooseFromArbitraryCardsAction`,
`BurdenTrainer`) and the test passes. The rest are shapes the engine does not send today, and are not fixed.

1. **NumberFormatException on an empty card selection in the skirmish phase.** FotrStarterBot.java:225-226 wraps every
   CARD_SELECTION answer in the SKIRMISH phase in CardSelectionAssignedAction, whose constructor does
   `Integer.parseInt(individualCard)` on `"".split(",")` = `[""]` for every standing assignment
   (rl/semanticaction/CardSelectionAssignedAction.java:20-22). Any skirmish-phase selection answered "" (min 0 and the
   bot picks none; a 0..0 selection; a skirmish-order prompt with no cards, which is sent because the shortcut is off,
   PlayoutSkirmishesGameProcess.java:101) throws while another assignment is still standing. All three bots.
2. **Arbitrary-card answers re-mapped to an unselectable twin.** ChooseFromArbitraryCardsAction.toDecisionString
   (rl/semanticaction/ChooseFromArbitraryCardsAction.java:67-76) turns each chosen blueprint back into the *first* temp id
   with that blueprint, ignoring `selectable`. With two copies of a card where an earlier one is shown but not selectable,
   the answer names the unselectable copy and the decision refuses it. All three bots (all ARBITRARY_CARDS answers go
   through this).
3. **CardSelection model takes exactly `max` cards**: `sortedIds.subList(0, max)`
   (rl/fotrstarters/models/cardselection/AbstractCardSelectionTrainer.java:103) throws IndexOutOfBounds when max exceeds
   the cards scored (max not clamped, or a blueprint skipped on CardNotFoundException). Engine clamps max at every
   CardsSelectionDecision site I found, so latent; a hand-built 0..5 over 2 cards trips it.
4. **RandomDecisionBot.chooseFromCardSelection** (RandomDecisionBot.java:166-173): `nextInt(max-min+1)` throws
   IllegalArgumentException when min > max or max = Integer.MAX_VALUE (overflow), and `subList(0, count)` throws when max >
   number of cards. Latent (engine clamps), and it is also the fallback's random answerer (BotDecisionFallback.java:310
   catches it).
5. **RandomDecisionBot.chooseFromArbitraryCards** (RandomDecisionBot.java:120-127): when min > number selectable, `toPick`
   exceeds the list and `selectableIndices.get(i)` throws. ChooseArbitraryCardsEffect.java:79 passes the unclamped
   `_minimum`, though its shortcut at :71 keeps that from being reached today.
6. **BurdenTrainer ignores `min`** (rl/fotrstarters/models/integerchoice/BurdenTrainer.java:36-38 returns 0/1/2): with a
   raised minimum bid (ModifiersQuerying.getMinimumBid) the bid is refused, and the fallback answers min.
7. **RandomDecisionBot INTEGER with min > max returns min** (RandomDecisionBot.java:77-79): refused. Not reachable from
   the sites above as written.
8. **Null action text**: CardActionChoiceAction.java:59 (`actionText.equals`) and :170 (`actionTexts[i].equals`) throw NPE
   if any offered action's text is null; OfferedActionTexts.java:145-150 explicitly tolerates null texts, so the engine
   can send them. Also `toDecisionString` maps by text to the first action with the same words; Heed rescues the
   loop-banned case for these three profiles because it sits directly on FotrStarterBot.
9. **Yes/No model on a prompt without Yes/No**: AbstractMultipleChoiceTrainer.java:37 throws "Option not found" when the
   text matches "mulligan"/"another move" but the options are not Yes/No; GoFirstTrainer applies whenever "Go first" is
   offered and throws when "Go second" is not (3+ players only).
10. Trivial: FotrStarterBot.java:323 and RandomDecisionBot.java:102 compute the default `max` from `cardIds.length`
    before the null check (NPE if both `cardId` and `max` are missing; never sent by the engine).
11. Engine, not bot: ChooseSeatingOrderGameProcess.java:99-100 uses the index into the list of *empty* seats as the seat
    index; wrong for the second chooser with 3+ players.
12. Behaviour, not a crash: the card-selection and arbitrary-card models always take `max` (reconcile 0..1 always
    discards, starting fellowship never presses DONE while a companion fits, AbstractArbitraryCardsTrainer.java:72).

No case found where a bot loops by itself: FotrStarterBot has repeat guards for card actions (:283-303), NotesBot
REPEATS, and the mediator concedes after 1000 bot decisions.

## The test (gemp-lotr-server/src/test/java/com/gempukku/lotro/bots/BotDecisionKindsTest.java)

Three boards on a VirtualTableScenario with the bot seated under its own name: fellowship phase as Free Peoples,
fellowship phase as Shadow, and the first of two skirmishes as Free Peoples (another assignment standing). Each
bot (Snaga, Goblin, Uruk, built by BotService.getBotForDeck with the repository's bot-models/snaga loaded as
CouncilBotMediatorTest does) is handed one hand-built decision per case on a worker thread with a 5 s limit; the
decision's `decisionMade` runs the real class's validation (getValidatedResult, getSelectedCardsByResponse,
getSelectedAction, getAssignmentsBasedOnResponse, MC's final decisionMade). All failures are collected and reported
together, each named "<bot> / <case>".

Expected to fail as written (they demonstrate problems 1 and 2): "skirmish: card selection with nothing to choose
(0..0)" and "arbitrary: twin copies, only the second selectable".

### Not covered by the draft test, and why

- Kinds whose prompt needs a decision the game itself is pending (the council plays its candidates out on copies of
  the game, which hold the game's real pending decision, not the hand-built one): the council path is exercised for
  exceptions and time only, not for the quality of its play-outs.
- Booster pack (47), site from outside the game (46): need packs/adventure decks; the shapes are covered by the generic
  arbitrary cases.
- MC with zero results, ACTION_CHOICE with zero actions: the engine never sends them and RandomDecisionBot throws
  IllegalArgumentException on them by design (RandomDecisionBot.java:91, :153).
- Card ids not in the game at all: the engine never sends them; GameState.getBlueprintId throws on them
  (GameState.java:1482), which would only show a false failure.
- Problem 8 (null action text): needs an Action whose getText returns null; none constructed by hand.
- Problems 3, 4, 5, 7 (unclamped or inverted min/max): left out because no engine site produces them today; add a case if
  you want them pinned.
- 3+ player shapes (problem 9, 11).
