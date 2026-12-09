package com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards;

/**
 * Which cards of a hand shown as a list are discarded ("Choose cards from hand to discard"); in play the same choice is DiscardFromHandTrainer's. Without a model the bot answers it at random.
 * Optional, as CardFromDeckTrainer is: a model set without the file answers at random as before.
 */
public class HandDiscardPickTrainer extends AbstractArbitraryCardsTrainer {
    @Override
    protected String getTextTrigger() {
        return "from hand to discard";
    }

    @Override
    protected boolean useNotChosen() {
        return true;
    }
}
