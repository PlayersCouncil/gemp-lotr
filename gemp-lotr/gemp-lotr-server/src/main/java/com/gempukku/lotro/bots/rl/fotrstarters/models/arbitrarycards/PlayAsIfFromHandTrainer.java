package com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards;

/**
 * Which of the cards shown is played as if from hand ("Choose an Orc to play as if from hand."). Without a model the bot answers it at random.
 * Optional, as CardFromDeckTrainer is: a model set without the file answers at random as before.
 */
public class PlayAsIfFromHandTrainer extends AbstractArbitraryCardsTrainer {
    @Override
    protected String getTextTrigger() {
        return "as if from hand";
    }

    @Override
    protected boolean useNotChosen() {
        return true;
    }
}
