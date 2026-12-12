package com.gempukku.lotro.cards.build.field.effect.appender;

import com.gempukku.lotro.cards.build.ActionContext;
import com.gempukku.lotro.cards.build.CardGenerationEnvironment;
import com.gempukku.lotro.cards.build.InvalidCardDefinitionException;
import com.gempukku.lotro.cards.build.ValueSource;
import com.gempukku.lotro.cards.build.field.FieldUtils;
import com.gempukku.lotro.cards.build.field.effect.EffectAppender;
import com.gempukku.lotro.cards.build.field.effect.EffectAppenderProducer;
import com.gempukku.lotro.cards.build.field.effect.EffectForecast;
import com.gempukku.lotro.cards.build.field.effect.appender.resolver.TimeResolver;
import com.gempukku.lotro.cards.build.field.effect.appender.resolver.ValueResolver;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.logic.actions.CostToEffectAction;
import com.gempukku.lotro.logic.effects.AddUntilModifierEffect;
import com.gempukku.lotro.logic.modifiers.ArcheryTotalModifier;
import com.gempukku.lotro.logic.modifiers.evaluator.Evaluator;
import com.gempukku.lotro.logic.timing.Effect;
import com.gempukku.lotro.logic.timing.RuleUtils;
import org.json.simple.JSONObject;

public class ModifyArcheryTotal implements EffectAppenderProducer {
    @Override
    public EffectAppender createEffectAppender(boolean cost, JSONObject effectObject, CardGenerationEnvironment environment) throws InvalidCardDefinitionException {
        FieldUtils.validateAllowedFields(effectObject, "amount", "side", "until");

        final ValueSource valueSource = ValueResolver.resolveEvaluator(effectObject.get("amount"), environment);
        final Side side = FieldUtils.getSide(effectObject.get("side"), "side");
        final TimeResolver.Time time = TimeResolver.resolveTime(effectObject.get("until"), "end(current)");
        // A total never reads below 0 (CR 4.2 "archery total"): a printed amount that lowers it lowers nothing
        // while the total is at 0.
        final boolean lowers = effectObject.get("amount") instanceof Number number && number.intValue() < 0;

        return new DelayedAppender() {
            // Lowering a total that is at 0 now does nothing; a total raised later in the phase is not foreseen.
            @Override
            public EffectForecast forecast(ActionContext actionContext) {
                if (lowers && RuleUtils.calculateArcheryTotal(actionContext.getGame(), side) <= 0)
                    return EffectForecast.NOTHING_FOR_THE_FLAG;
                return EffectForecast.UNKNOWN;
            }

            @Override
            protected Effect createEffect(boolean cost, CostToEffectAction action, ActionContext actionContext) {
                final Evaluator evaluator = valueSource.getEvaluator(actionContext);
                final int amount = evaluator.evaluateExpression(actionContext.getGame(), null);
                return new AddUntilModifierEffect(
                        new ArcheryTotalModifier(actionContext.getSource(), side, amount), time);
            }
        };
    }

}
