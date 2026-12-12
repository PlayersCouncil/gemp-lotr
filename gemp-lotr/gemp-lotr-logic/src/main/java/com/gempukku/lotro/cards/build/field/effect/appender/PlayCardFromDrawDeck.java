package com.gempukku.lotro.cards.build.field.effect.appender;

import com.gempukku.lotro.cards.build.*;
import com.gempukku.lotro.cards.build.field.FieldUtils;
import com.gempukku.lotro.cards.build.field.effect.EffectAppender;
import com.gempukku.lotro.cards.build.field.effect.EffectAppenderProducer;
import com.gempukku.lotro.cards.build.field.effect.EffectForecast;
import com.gempukku.lotro.cards.build.field.effect.appender.resolver.CardResolver;
import com.gempukku.lotro.cards.build.field.effect.appender.resolver.ValueResolver;
import com.gempukku.lotro.common.Filterable;
import com.gempukku.lotro.common.SpotOverride;
import com.gempukku.lotro.filters.Filters;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.LotroGame;
import com.gempukku.lotro.logic.PlayUtils;
import com.gempukku.lotro.logic.actions.CostToEffectAction;
import com.gempukku.lotro.logic.actions.PlayPermanentAction;
import com.gempukku.lotro.logic.effects.ShuffleDeckEffect;
import com.gempukku.lotro.logic.effects.StackActionEffect;
import com.gempukku.lotro.logic.modifiers.ModifierFlag;
import com.gempukku.lotro.logic.modifiers.evaluator.ConstantEvaluator;
import com.gempukku.lotro.logic.modifiers.evaluator.RangeEvaluator;
import com.gempukku.lotro.logic.timing.Effect;
import com.gempukku.lotro.logic.timing.ExtraFilters;
import com.gempukku.lotro.logic.timing.FailedEffect;
import org.json.simple.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class PlayCardFromDrawDeck implements EffectAppenderProducer {
    @Override
    public EffectAppender createEffectAppender(boolean cost, JSONObject effectObject, CardGenerationEnvironment environment) throws InvalidCardDefinitionException {
        FieldUtils.validateAllowedFields(effectObject, "select", "on", "discount", "mustExist", "memorize", "shuffle", "showAll", "exhausted");

        final String select = FieldUtils.getString(effectObject.get("select"), "select");
        final String onFilter = FieldUtils.getString(effectObject.get("on"), "on");
        final ValueSource costModifierSource = ValueResolver.resolveEvaluator(effectObject.get("discount"), 0, environment);
        final String memorize = FieldUtils.getString(effectObject.get("memorize"), "memorize", "_temp");
        // "It comes into play exhausted" (F-0500): the card is placed exhausted, before its play is answered.  Only a
        // card played to the table can be a character; anything else is played as it would be.
        final boolean exhausted = FieldUtils.getBoolean(effectObject.get("exhausted"), "exhausted", false);
        boolean shuffle = FieldUtils.getBoolean(effectObject.get("shuffle"), "shuffle");
        boolean showAll = FieldUtils.getBoolean(effectObject.get("showAll"), "showAll");

        final boolean mustExist = FieldUtils.getBoolean(effectObject.get("mustExist"), "mustExist", false);

        // If the card is not in the deck, you can still attempt this action to no effect.
        // If the card is in the deck, you can choose to not play it.
        final ValueSource countSource = actionContext -> new RangeEvaluator(0, 1);

        final FilterableSource onFilterableSource = (onFilter != null) ? environment.getFilterFactory().generateFilter(onFilter, environment) : null;

        final FilterableSource playableFilterSource = (actionContext) -> {
            final LotroGame game = actionContext.getGame();
            final int costModifier = costModifierSource.getEvaluator(actionContext).evaluateExpression(game, actionContext.getSource());
            if (onFilterableSource != null) {
                final Filterable onFilterable = onFilterableSource.getFilterable(actionContext);
                return Filters.and(Filters.playable(costModifier), ExtraFilters.attachableTo(game, costModifier, onFilterable));
            }
            return Filters.playable(costModifier, 0, false, false, true);
        };

        // HOWEVER, if we are in a situation where a card can be played "from draw deck or discard pile", we
        // DO NOT WANT to pretend that there is a card in the draw deck if it's not actually there.  Else the
        // player will be offered a "play from draw deck" button that lies to them and will cause the effect to
        // fizzle.  mustExist therefore asks that the deck hold such a card before the effect is offered.  It
        // does not make the player play one once the deck is being looked through: that choice stays 0 to 1
        // ("There is no penalty if you ... choose not to play a card you are looking for").  This appender is
        // only ever asked whether it could be carried out; it is never added to the result.
        final EffectAppender existenceCheck = !mustExist ? null :
                CardResolver.resolveCardsInDeck(select, playableFilterSource,
                        actionContext -> new ConstantEvaluator(1), memorize, "you", "you", showAll, "Choose card to play", environment);

        // A play of a card of a title named outright ("Play Sam from your draw deck"), and whether a card of that
        // title can be found in the deck.  The deck is looked at only once a reason in plain view rules the play
        // out: a unique card of each title named is in play.
        final List<FilterableSource> titlesNamed = titlesNamed(select, environment);
        final EffectAppender playableInDeck = titlesNamed == null ? null :
                CardResolver.resolveCardsInDeck(select, playableFilterSource,
                        actionContext -> new ConstantEvaluator(1), memorize, "you", "you", showAll, "Choose card to play", environment);

        // As a branch of a choice: a deck may always be looked through for the card, so the play is certain to do
        // nothing only where the deck is asked to hold such a card (mustExist) and holds none.
        MultiEffectAppender result = new MultiEffectAppender() {
            @Override
            public boolean isCertainToDoNothingIfChosen(ActionContext actionContext) {
                return existenceCheck != null && EffectForecast.findsNoCardNow(actionContext, existenceCheck);
            }

            // A unique card of each title named is in play, so no card of those titles can be played, and none
            // is found in the deck: the play does nothing but look through the deck.  That is for the no-effect
            // flag alone; with no such card in play the deck is a hidden zone, and an empty look is not judged.
            @Override
            public EffectForecast forecast(ActionContext actionContext) {
                if (titlesNamed != null && everyTitleIsUniqueInPlay(actionContext, titlesNamed)) {
                    final Collection<PhysicalCard> playable = EffectForecast.cardsFoundNow(actionContext, playableInDeck);
                    if (playable != null && playable.isEmpty())
                        return EffectForecast.NOTHING_FOR_THE_FLAG;
                }
                return super.forecast(actionContext);
            }
        };
        result.setPlayabilityCheckedForEffect(true);

        result.addEffectAppender(
                CardResolver.resolveCardsInDeck(select, playableFilterSource,
                        countSource, memorize, "you", "you", showAll, "Choose card to play", environment));
        result.addEffectAppender(
                new DelayedAppender() {
                    @Override
                    protected List<? extends Effect> createEffects(boolean cost, CostToEffectAction action, ActionContext actionContext) {
                        final Collection<? extends PhysicalCard> cardsToPlay = actionContext.getCardsFromMemory(memorize);
                        if (cardsToPlay.size() == 1) {
                            final int costModifier = costModifierSource.getEvaluator(actionContext).evaluateExpression(actionContext.getGame(), actionContext.getSource());

                            Filterable onFilterable = (onFilterableSource != null) ? onFilterableSource.getFilterable(actionContext) : Filters.any;

                            final CostToEffectAction playCardAction = PlayUtils.getPlayCardAction(actionContext.getGame(), cardsToPlay.iterator().next(), costModifier, onFilterable, false);
                            if (exhausted && playCardAction instanceof PlayPermanentAction playPermanentAction)
                                playPermanentAction.setComesIntoPlayExhausted();
                            // showAll is the player looking through the whole deck for the card.  A card that goes
                            // onto a bearer and an event shuffle the deck they leave in any case; a card played to
                            // the table or the support area does so only when told the deck was looked through.
                            if (showAll && playCardAction instanceof PlayPermanentAction playPermanentAction)
                                playPermanentAction.setDeckLookedThrough();
                            return List.of(new StackActionEffect(playCardAction));
                        } else if (shuffle) {
                            // The deck was looked through and nothing was played from it: it is reshuffled all the
                            // same (CR 4.2 "draw deck"; Q-0013), and here, ahead of the FailedEffect, because an
                            // action carries out no cost after one that has failed, and the shuffle after this
                            // appender would never be reached where the play is a cost (Captured by the Ring 7_53;
                            // F-0494).  That shuffle is then left out, so that an effect shuffles once, as before.
                            return List.of(new ShuffleDeckEffect(actionContext.getPerformingPlayer()), new FailedEffect());
                        } else {
                            // This will notify any effect that uses playing from deck as a cost, that the cost was not "paid"
                            return List.of(new FailedEffect());
                        }
                    }

                    @Override
                    public boolean isPlayableInFull(ActionContext actionContext) {
                        final LotroGame game = actionContext.getGame();
                        if (existenceCheck != null && !existenceCheck.isPlayableInFull(actionContext))
                            return false;
                        return !game.getModifiersQuerying().hasFlagActive(game, ModifierFlag.CANT_PLAY_FROM_DISCARD_OR_DECK,
                                actionContext.getPerformingPlayer());
                    }

                    @Override
                    public boolean isPlayabilityCheckedForEffect() {
                        return true;
                    }
                });
        if (shuffle)
            result.addEffectAppender(
                    new DelayedAppender() {
                        @Override
                        protected Effect createEffect(boolean cost, CostToEffectAction action, ActionContext actionContext) {
                            // With no card played the deck has been shuffled already, above.
                            if (actionContext.getCardsFromMemory(memorize).size() != 1)
                                return null;
                            return new ShuffleDeckEffect(actionContext.getPerformingPlayer());
                        }
                    });

        return result;
    }

    // The titles a select names and nothing else: "choose(name(Sam))", or "choose(or(name(Merry),name(Pippin)))",
    // each as a filter.  Null for a select of any other kind.
    private static List<FilterableSource> titlesNamed(String select, CardGenerationEnvironment environment) throws InvalidCardDefinitionException {
        if (select == null)
            return null;
        final String trimmed = select.trim();
        if (!trimmed.toLowerCase().startsWith("choose(") || !trimmed.endsWith(")"))
            return null;
        final String filter = trimmed.substring("choose(".length(), trimmed.length() - 1).trim();
        final List<String> parts = new ArrayList<>();
        if (filter.toLowerCase().startsWith("or(") && filter.endsWith(")")) {
            final String inner = filter.substring(3, filter.length() - 1);
            int depth = 0;
            int start = 0;
            for (int i = 0; i <= inner.length(); i++) {
                final char c = i < inner.length() ? inner.charAt(i) : ',';
                if (c == '(')
                    depth++;
                else if (c == ')')
                    depth--;
                else if (c == ',' && depth == 0) {
                    parts.add(inner.substring(start, i).trim());
                    start = i + 1;
                }
            }
        } else {
            parts.add(filter);
        }
        final List<FilterableSource> titles = new ArrayList<>();
        for (String part : parts) {
            final String lower = part.toLowerCase();
            if (!(lower.startsWith("name(") || lower.startsWith("title(")) || !part.endsWith(")")
                    || part.indexOf(')') != part.length() - 1)
                return null;
            titles.add(environment.getFilterFactory().generateFilter(part, environment));
        }
        return titles;
    }

    private static boolean everyTitleIsUniqueInPlay(ActionContext actionContext, List<FilterableSource> titles) {
        final LotroGame game = actionContext.getGame();
        for (FilterableSource title : titles) {
            if (!Filters.canSpot(game, 1, SpotOverride.INCLUDE_ALL, title.getFilterable(actionContext), Filters.unique))
                return false;
        }
        return true;
    }
}
