package com.gempukku.lotro.cards.build.field.effect.appender;

import com.gempukku.lotro.cards.build.field.effect.EffectForecast;
import com.gempukku.lotro.cards.build.ActionContext;
import com.gempukku.lotro.cards.build.CardGenerationEnvironment;
import com.gempukku.lotro.cards.build.InvalidCardDefinitionException;
import com.gempukku.lotro.cards.build.field.FieldUtils;
import com.gempukku.lotro.cards.build.field.effect.EffectAppender;
import com.gempukku.lotro.cards.build.field.effect.EffectAppenderProducer;
import com.gempukku.lotro.logic.actions.CostToEffectAction;
import com.gempukku.lotro.logic.effects.PutOnTheOneRingEffect;
import com.gempukku.lotro.logic.timing.Effect;
import org.json.simple.JSONObject;

public class PutOnRing implements EffectAppenderProducer {
    @Override
    public EffectAppender createEffectAppender(boolean cost, JSONObject effectObject, CardGenerationEnvironment environment) throws InvalidCardDefinitionException {
        FieldUtils.validateAllowedFields(effectObject);
        return new DelayedAppender() {
            @Override
            protected Effect createEffect(boolean cost, CostToEffectAction action, ActionContext actionContext) {
                return new PutOnTheOneRingEffect();
            }

            // The Ring that is already worn is not put on.  Said to whoever asks, as "take off The One Ring" says
            // its own (TakeOffRing): the rule that withholds an offer which pays nothing and would do nothing
            // (Q-0224, IdleOffers), a choice this is a branch of, and the no-effect flag, so that a Ring whose
            // ability is paid for (a burden, an exertion) is offered while it is worn and flagged (Ketura,
            // 2026-12-09: Answer To All Riddles 4_1, Such a Weight to Carry 7_2, The Binding Ring 9_1, The Ring
            // of Doom 15_1).  This is read while the action is only on offer, so it holds where no cost of the
            // action could take the Ring off.  None of the definitions that put it on has such a cost.
            @Override
            public EffectForecast forecast(ActionContext actionContext) {
                return isPlayableInFull(actionContext) ? EffectForecast.UNKNOWN : EffectForecast.NOTHING;
            }

            @Override
            public boolean isPlayableInFull(ActionContext actionContext) {
                return !actionContext.getGame().getGameState().isWearingRing();
            }
        };
    }

}
