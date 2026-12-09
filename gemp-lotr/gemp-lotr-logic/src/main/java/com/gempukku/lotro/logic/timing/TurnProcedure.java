package com.gempukku.lotro.logic.timing;

import com.gempukku.lotro.communication.UserFeedback;
import com.gempukku.lotro.filters.Filters;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.LotroGame;
import com.gempukku.lotro.game.state.actions.DefaultActionsEnvironment;
import com.gempukku.lotro.logic.InvalidSoloAdventureException;
import com.gempukku.lotro.logic.PlayOrder;
import com.gempukku.lotro.logic.actions.OptionalTriggerAction;
import com.gempukku.lotro.logic.actions.RequiredTriggerAction;
import com.gempukku.lotro.logic.actions.SystemQueueAction;
import com.gempukku.lotro.logic.decisions.ActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.CardActionSelectionDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.effects.ResolveSkirmishEffect;
import com.gempukku.lotro.logic.timing.processes.AsksAgain;
import com.gempukku.lotro.logic.timing.processes.GameProcess;
import com.gempukku.lotro.logic.timing.results.DiscardCardsFromPlayResult;
import com.gempukku.lotro.logic.timing.results.KilledResult;
import com.gempukku.lotro.logic.timing.results.ReturnCardsToHandResult;
import com.gempukku.lotro.logic.timing.rules.CharacterDeathRule;
import com.gempukku.lotro.logic.timing.rules.InitiativeChangeRule;

import java.util.*;

// Action generates multiple Effects, both costs and result of an action are Effects.

// Decision is also an Effect.
public class TurnProcedure {
    private final UserFeedback _userFeedback;
    private final LotroGame _game;
    private final ActionStack _actionStack;
    private final CharacterDeathRule _characterDeathRule;
    private GameProcess _gameProcess;
    private boolean _playedGameProcess;
    // Set by askAgain: once the stack is empty, the process that asked is to ask again instead of being moved past
    private boolean _askingAgain;
    private final GameStats _gameStats;
    private final InitiativeChangeRule _initiativeChangeRule = new InitiativeChangeRule();

    public TurnProcedure(LotroGame lotroGame, Set<String> players, final UserFeedback userFeedback, ActionStack actionStack,
            final PlayerOrderFeedback playerOrderFeedback, final PregameSetupFeedback pregameSetupFeedback,
            CharacterDeathRule characterDeathRule) {
        _userFeedback = userFeedback;
        _game = lotroGame;
        _actionStack = actionStack;
        _characterDeathRule = characterDeathRule;

        _gameStats = new GameStats();

        _gameProcess = lotroGame.getFormat().getAdventure()
                .getStartingGameProcess(players, playerOrderFeedback, pregameSetupFeedback);
    }

    public GameStats getGameStats() {
        return _gameStats;
    }

    public void carryOutPendingActionsUntilDecisionNeeded() {
        // Live games always have someone watching, and their stats go out as they change, effect by effect.
        boolean watched = _game.getGameState().hasGameStateListeners();
        while (!_userFeedback.hasPendingDecisions() && _game.getWinnerPlayerId() == null) {
            // First check for any "state-based" effects
            _game.getModifiersEnvironment().checkSelfSpottingConditions(_game);
            _initiativeChangeRule.checkInitiativeChange(_game);
            _characterDeathRule.checkCharactersZeroVitality(_game);

            Set<EffectResult> effectResults = ((DefaultActionsEnvironment) _game.getActionsEnvironment()).consumeEffectResults();
            if (!effectResults.isEmpty()) {
                _actionStack.stackAction(new PlayOutEffectResults(effectResults));
            } else {
                if (_actionStack.isEmpty()) {
                    if (_playedGameProcess && _askingAgain) {
                        // The process's decision was withdrawn (askAgain), and whatever the state-based checks
                        // stacked has been played out: it asks again, of the board as it now stands
                        _askingAgain = false;
                        ((AsksAgain) _gameProcess).askAgain(_game);
                    } else if (_playedGameProcess) {
                        _gameProcess = _gameProcess.getNextProcess();
                        _playedGameProcess = false;
                    } else {
                        _gameProcess.process(_game);
                        if (watched && _gameStats.updateGameStats(_game))
                            _game.getGameState().sendGameStats(_gameStats);
                        _playedGameProcess = true;
                    }
                } else {
                    Effect effect = _actionStack.getNextEffect(_game);
                    if (effect != null) {
                        if (effect.getType() == null) {
                            try {
                                effect.playEffect(_game);
                            } catch (InvalidSoloAdventureException exp) {
                                _game.playerLost(_game.getGameState().getCurrentPlayerId(), exp.getMessage());
                            }
                        } else
                            _actionStack.stackAction(new PlayOutEffect(effect));
                    }
                }
            }

            if (watched && _gameStats.updateGameStats(_game))
                _game.getGameState().sendGameStats(_gameStats);

            _game.checkRingBearerCorruption();
        }
        // Unwatched (a bot-only game), the stats are only read by the bots, at a decision: refresh them once here
        // rather than after every effect, which was 16% of a bot game's CPU.
        if (!watched && _gameStats.updateGameStats(_game))
            _game.getGameState().sendGameStats(_gameStats);
    }

    /**
     * @return Whether the game is at a point where its waiting decision can be asked again (askAgain): at rest, not
     * over, nothing on the action stack, and the decision waiting the one the current game process asked directly,
     * with a process that can ask it again (AsksAgain).  A decision asked from inside an action (a choice of
     * target, an optional response) is never such a point.
     */
    public boolean canAskAgain() {
        return _game.getWinnerPlayerId() == null && _playedGameProcess && !_askingAgain && _actionStack.isEmpty()
                && _gameProcess instanceof AsksAgain asks && asks.isAsking() && _userFeedback.hasPendingDecisions();
    }

    /**
     * Withdraws the decision the game is waiting on and has it asked again, against the board as it now stands
     * (only where canAskAgain).  Nothing in an ordinary game does this: it is for a scenario's sandbox, whose board
     * is changed by hand while the game waits.  The caller then carries the game on as after an answer
     * (DefaultLotroGame.askAgain does both): the state-based checks are made first and whatever they stack is
     * played out (a character an edit left with no vitality dies), and only then does the process ask again.  If it
     * then passes by itself (nothing to play, and a phase its player is passed through), the game simply carries on.
     * @throws IllegalStateException if the game is not at such a point.
     */
    public void askAgain() {
        if (!canAskAgain())
            throw new IllegalStateException("The game is not waiting on a decision that can be asked again");
        _userFeedback.withdrawAwaitingDecision(((AsksAgain) _gameProcess).askedPlayer());
        _askingAgain = true;
    }

    private class PlayOutEffect extends SystemQueueAction {
        private final Effect _effect;
        private boolean _initialized;

        private PlayOutEffect(Effect effect) {
            _effect = effect;
        }

        @Override
        public String getText(LotroGame game) {
            return _effect.getText(game);
        }

        @Override
        public Effect nextEffect(LotroGame game) {
            if (!_initialized) {
                _initialized = true;
                appendEffect(new PlayoutRequiredBeforeResponsesEffect(this, new HashSet<>(), _effect));
                appendEffect(new PlayoutOptionalBeforeResponsesEffect(this, new OptionalTriggersUsed(), _game.getGameState().getPlayerOrder().getCounterClockwisePlayOrder(_game.getGameState().getCurrentPlayerId(), true), 0, _effect));
                appendEffect(new PlayEffect(_effect));
            }

            return getNextEffect();
        }
    }

    private class PlayEffect extends UnrespondableEffect {
        private final Effect _effect;

        private PlayEffect(Effect effect) {
            _effect = effect;
        }

        @Override
        protected void doPlayEffect(LotroGame game) {
            try {
                _effect.playEffect(game);
            } catch (InvalidSoloAdventureException exp) {
                _game.playerLost(_game.getGameState().getCurrentPlayerId(), exp.getMessage());
            }
        }
    }

    private class PlayOutEffectResults extends SystemQueueAction {
        private final Set<EffectResult> _effectResults;
        private boolean _initialized;

        private PlayOutEffectResults(Set<EffectResult> effectResults) {
            _effectResults = effectResults;
        }

        @Override
        public Effect nextEffect(LotroGame game) {
            if (!_initialized) {
                _initialized = true;
                List<Action> requiredResponses = _game.getActionsEnvironment().getRequiredAfterTriggers(_effectResults);
                if (!requiredResponses.isEmpty())
                    appendEffect(new PlayoutAllActionsIfEffectNotCancelledEffect(this, requiredResponses));

                appendEffect(
                        new PlayoutOptionalAfterResponsesEffect(this, _game.getGameState().getPlayerOrder().getCounterClockwisePlayOrder(_game.getGameState().getCurrentPlayerId(), true), 0, _effectResults));
                appendEffect(
                        new UnrespondableEffect() {
                            @Override
                            protected void doPlayEffect(LotroGame game) {
                                if (hasKilledRingBearer())
                                    _game.checkRingBearerAlive();
                            }
                        });
            }
            return getNextEffect();
        }

        private boolean hasKilledRingBearer() {
            for (EffectResult effectResult : _effectResults) {
                if (effectResult.getType() == EffectResult.Type.ANY_NUMBER_KILLED) {
                    KilledResult killResult = (KilledResult) effectResult;

                    if (Filters.acceptsAny(_game, killResult.getKilledCards(), Filters.ringBearer))
                        return true;

                    //TODO: Make a better filter that keys off of "can become ring-bearer" rather than
                    // assuming that will always be Sam.
                    //If Sam is killed as a response to triggering *his* response, then the game flounders
                    // and never properly evaluates the ring-bearer as dying.  So as a hack, we will check
                    // for *Sam's* death and see if the Ring-bearer is dead at that time as well.
                    if (Filters.acceptsAny(_game, killResult.getKilledCards(), Filters.sam)) {
                        var ringBearer = _game.getGameState().getRingBearer( _game.getGameState().getCurrentPlayerId());
                        if (ringBearer.getZone() == null || !ringBearer.getZone().isInPlay())
                            return true;
                    }
                }
                if (effectResult.getType() == EffectResult.Type.FOR_EACH_RETURNED_TO_HAND) {
                    ReturnCardsToHandResult returnResult = (ReturnCardsToHandResult) effectResult;
                    if (returnResult.getReturnedCard() == _game.getGameState().getRingBearer(_game.getGameState().getCurrentPlayerId()))
                        return true;
                }
                if (effectResult.getType() == EffectResult.Type.FOR_EACH_DISCARDED_FROM_PLAY) {
                    DiscardCardsFromPlayResult discardResult = (DiscardCardsFromPlayResult) effectResult;
                    if (discardResult.getDiscardedCard() == _game.getGameState().getRingBearer(_game.getGameState().getCurrentPlayerId()))
                        return true;
                }
            }
            return false;
        }
    }

    private class PlayoutRequiredBeforeResponsesEffect extends UnrespondableEffect {
        private final SystemQueueAction _action;
        private final Set<PhysicalCard> _cardTriggersUsed;
        private final Effect _effect;

        private PlayoutRequiredBeforeResponsesEffect(SystemQueueAction action, Set<PhysicalCard> cardTriggersUsed, Effect effect) {
            _action = action;
            _cardTriggersUsed = cardTriggersUsed;
            _effect = effect;
        }

        @Override
        protected void doPlayEffect(LotroGame game) {
            final List<Action> requiredBeforeTriggers = game.getActionsEnvironment().getRequiredBeforeTriggers(_effect);
            // Remove triggers already resolved
            requiredBeforeTriggers.removeIf(action -> _cardTriggersUsed.contains(action.getActionSource()));
            
            if (requiredBeforeTriggers.size() == 1) {
                _game.getActionsEnvironment().addActionToStack(requiredBeforeTriggers.get(0));
            } else if (requiredBeforeTriggers.size() > 1) {
                _game.getUserFeedback().sendAwaitingDecision(_game.getGameState().getCurrentPlayerId(),
                        new ActionSelectionDecision(game, 1, _effect.getText(game) + " - Required \"is about to\" responses", requiredBeforeTriggers) {
                            @Override
                            public void decisionMade(String result) throws DecisionResultInvalidException {
                                Action action = getSelectedAction(result);
                                if (action != null) {
                                    _game.getActionsEnvironment().addActionToStack(action);
                                    if (requiredBeforeTriggers.contains(action))
                                        _cardTriggersUsed.add(action.getActionSource());
                                    _game.getActionsEnvironment().addActionToStack(action);
                                    _action.insertEffect(new PlayoutRequiredBeforeResponsesEffect(_action, _cardTriggersUsed, _effect));
                                }
                            }
                        });
            }
        }
    }

    /**
     * The optional "is about to" triggers already used in one window, by trigger identifier
     * ({@link OptionalTriggerAction#getTriggerIdentifier()}): each is offered once in the window, and each text of a
     * card is a trigger of its own (F-0617; no card has two optional "is about to" texts that answer one effect, so
     * that half of the change is shown by none).
     * The skirmish's resolution window is the exception. There a response that changes the total strength of either
     * side returns the skirmish to the start of step 3 (3A of the skirmish procedure, Ketura 2026-10-20), which is
     * a new chance to answer "is about to be overwhelmed": the triggers used before the change are offered again
     * (Fishing Boat 13_48, F-0566). Responses are never held here and are offered again in any window.
     */
    private static class OptionalTriggersUsed {
        private final Set<String> _triggers = new HashSet<>();
        private List<Integer> _sideStrengths;

        /**
         * Called as each offer of the window is made. Forgets the triggers used if the window is the skirmish's
         * resolution and either side's strength is not what it was at the last offer.
         */
        private void beforeOffer(LotroGame game, Effect effect) {
            if (effect instanceof ResolveSkirmishEffect resolveSkirmish) {
                List<Integer> sideStrengths = resolveSkirmish.getSideStrengths(game);
                if (!sideStrengths.equals(_sideStrengths))
                    _triggers.clear();
                _sideStrengths = sideStrengths;
            }
        }
    }

    private class PlayoutOptionalBeforeResponsesEffect extends UnrespondableEffect {
        private final SystemQueueAction _action;
        private final OptionalTriggersUsed _cardTriggersUsed;
        private final PlayOrder _playOrder;
        private final int _passCount;
        private final Effect _effect;

        private PlayoutOptionalBeforeResponsesEffect(SystemQueueAction action, OptionalTriggersUsed cardTriggersUsed, PlayOrder playOrder, int passCount, Effect effect) {
            _action = action;
            _cardTriggersUsed = cardTriggersUsed;
            _playOrder = playOrder;
            _passCount = passCount;
            _effect = effect;
        }

        @Override
        public void doPlayEffect(LotroGame game) {
            final String activePlayer = _playOrder.getNextPlayer();

            final List<Action> optionalBeforeTriggers = game.getActionsEnvironment().getOptionalBeforeTriggers(activePlayer, _effect);
            // Remove triggers already resolved
            _cardTriggersUsed.beforeOffer(game, _effect);
            optionalBeforeTriggers.removeIf(action -> _cardTriggersUsed._triggers.contains(((OptionalTriggerAction) action).getTriggerIdentifier()));

            final List<Action> optionalBeforeActions = _game.getActionsEnvironment().getOptionalBeforeActions(activePlayer, _effect);

            List<Action> possibleActions = new LinkedList<>(optionalBeforeTriggers);
            possibleActions.addAll(optionalBeforeActions);

            if (possibleActions.size() > 0) {
                _game.getUserFeedback().sendAwaitingDecision(activePlayer,
                        new CardActionSelectionDecision(game, 1, _effect.getText(game) + " - Optional \"is about to\" responses", possibleActions) {
                            @Override
                            public void decisionMade(String result) throws DecisionResultInvalidException {
                                Action action = getSelectedAction(result);
                                if (action != null) {
                                    _game.getActionsEnvironment().addActionToStack(action);
                                    if (optionalBeforeTriggers.contains(action))
                                        _cardTriggersUsed._triggers.add(((OptionalTriggerAction) action).getTriggerIdentifier());
                                    _action.insertEffect(new PlayoutOptionalBeforeResponsesEffect(_action, _cardTriggersUsed, _playOrder, 0, _effect));
                                } else {
                                    if ((_passCount + 1) < _playOrder.getPlayerCount()) {
                                        _action.insertEffect(new PlayoutOptionalBeforeResponsesEffect(_action, _cardTriggersUsed, _playOrder, _passCount + 1, _effect));
                                    }
                                }
                            }
                        });
            } else {
                if ((_passCount + 1) < _playOrder.getPlayerCount()) {
                    _action.insertEffect(new PlayoutOptionalBeforeResponsesEffect(_action, _cardTriggersUsed, _playOrder, _passCount + 1, _effect));
                }
            }
        }
    }

    private class PlayoutOptionalAfterResponsesEffect extends UnrespondableEffect {
        private final SystemQueueAction _action;
        private final PlayOrder _playOrder;
        private final int _passCount;
        private final Collection<? extends EffectResult> _effectResults;

        private PlayoutOptionalAfterResponsesEffect(SystemQueueAction action, PlayOrder playOrder, int passCount, Collection<? extends EffectResult> effectResults) {
            _action = action;
            _playOrder = playOrder;
            _passCount = passCount;
            _effectResults = effectResults;
        }

        @Override
        public void doPlayEffect(LotroGame game) {
            final String activePlayer = _playOrder.getNextPlayer();

            final Map<OptionalTriggerAction, EffectResult> optionalAfterTriggers = _game.getActionsEnvironment().getOptionalAfterTriggers(activePlayer, _effectResults);

            final List<Action> optionalAfterActions = _game.getActionsEnvironment().getOptionalAfterActions(activePlayer, _effectResults);

            List<Action> possibleActions = new LinkedList<>(optionalAfterTriggers.keySet());
            possibleActions.addAll(optionalAfterActions);

            if (possibleActions.size() > 0) {
                _game.getUserFeedback().sendAwaitingDecision(activePlayer,
                        new CardActionSelectionDecision(game, 1, "Optional responses", possibleActions) {
                            @Override
                            public void decisionMade(String result) throws DecisionResultInvalidException {
                                Action action = getSelectedAction(result);
                                if (action != null) {
                                    _game.getActionsEnvironment().addActionToStack(action);
                                    if (optionalAfterTriggers.containsKey(action))
                                        optionalAfterTriggers.get(action).optionalTriggerUsed((OptionalTriggerAction) action);

                                    _action.insertEffect(new PlayoutOptionalAfterResponsesEffect(_action, _playOrder, 0, _effectResults));
                                } else {
                                    if ((_passCount + 1) < _playOrder.getPlayerCount()) {
                                        _action.insertEffect(new PlayoutOptionalAfterResponsesEffect(_action, _playOrder, _passCount + 1, _effectResults));
                                    }
                                }
                            }
                        });
            } else {
                if ((_passCount + 1) < _playOrder.getPlayerCount()) {
                    _action.insertEffect(new PlayoutOptionalAfterResponsesEffect(_action, _playOrder, _passCount + 1, _effectResults));
                }
            }
        }
    }

    private class PlayoutAllActionsIfEffectNotCancelledEffect extends UnrespondableEffect {
        private final SystemQueueAction _action;
        private final List<Action> _actions;

        private PlayoutAllActionsIfEffectNotCancelledEffect(SystemQueueAction action, List<Action> actions) {
            _action = action;
            _actions = actions;
        }

        @Override
        public void doPlayEffect(LotroGame game) {
            // A trigger whose card's limit on uses was taken by one carried out before it is dropped: it is
            // neither carried out nor put to the player to be ordered (F-0145).
            _actions.removeIf(action -> action instanceof RequiredTriggerAction requiredTrigger && requiredTrigger.isSpent());
            if (_actions.isEmpty())
                return;

            if (_actions.size() == 1) {
                _game.getActionsEnvironment().addActionToStack(_actions.get(0));
            } else if (areAllActionsTheSame(game)) {
                Action anyAction = _actions.get(0);
                _actions.remove(anyAction);
                _game.getActionsEnvironment().addActionToStack(anyAction);
                _action.insertEffect(new PlayoutAllActionsIfEffectNotCancelledEffect(_action, _actions));
            } else {
                _game.getUserFeedback().sendAwaitingDecision(_game.getGameState().getCurrentPlayerId(),
                        new ActionSelectionDecision(_game, 1, "Required responses", _actions) {
                            @Override
                            public void decisionMade(String result) throws DecisionResultInvalidException {
                                Action action = getSelectedAction(result);
                                _game.getActionsEnvironment().addActionToStack(action);
                                _actions.remove(action);
                                _action.insertEffect(new PlayoutAllActionsIfEffectNotCancelledEffect(_action, _actions));
                            }
                        });
            }
        }

        private boolean areAllActionsTheSame(LotroGame game) {
            Iterator<Action> actionIterator = _actions.iterator();

            Action firstAction = actionIterator.next();
            if (firstAction.getActionSource() == null)
                return false;

            while (actionIterator.hasNext()) {
                Action otherAction = actionIterator.next();
                if (otherAction.getActionSource() == null || otherAction.getActionSource().getBlueprint() != firstAction.getActionSource().getBlueprint())
                    return false;
            }
            return true;
        }
    }
}
