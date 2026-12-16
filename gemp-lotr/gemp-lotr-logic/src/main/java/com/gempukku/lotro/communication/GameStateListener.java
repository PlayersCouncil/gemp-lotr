package com.gempukku.lotro.communication;

import com.gempukku.lotro.common.Token;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.PreGameInfo;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.timing.GameStats;

import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface GameStateListener {

    boolean isLiveConnection();
    default void cardCreated(PhysicalCard card) {
        cardCreated(card, false, false);
    }
    void cardCreated(PhysicalCard card, boolean overrideOwnerVisibility, boolean forceVisible);

    void cardMoved(PhysicalCard card);
    void cardsFlipped(Collection<PhysicalCard> cards, boolean down);

    default void cardsRemoved(String playerPerforming, Collection<PhysicalCard> cards) {
        cardsRemoved(playerPerforming, cards, false);
    }
    void cardsRemoved(String playerPerforming, Collection<PhysicalCard> cards, boolean forceVisible);

    void initializeBoard(List<String> playerIds, boolean discardIsPublic);
    void initializePregameBoard(PreGameInfo preGameInfo);

    void setPlayerPosition(String playerId, int i);

    void setTwilight(int twilightPool);

    void setCurrentPlayerId(String playerId, Set<PhysicalCard> inactiveCards);
    String getAssignedPlayerId();

    void setCurrentPhase(String currentPhase);

    void addAssignment(PhysicalCard fp, Set<PhysicalCard> minions);

    void addPendingAssignment(PhysicalCard fp, PhysicalCard minion);

    void removeAssignment(PhysicalCard fp);

    void removePendingAssignment(PhysicalCard freePeople, PhysicalCard minion);

    void startSkirmish(PhysicalCard fp, Set<PhysicalCard> minions);

    void addToSkirmish(PhysicalCard card);

    void removeFromSkirmish(PhysicalCard card);

    void finishSkirmish();

    void addTokens(PhysicalCard card, Token token, int count);

    void removeTokens(PhysicalCard card, Token token, int count);

    void sendMessage(String message);

    void setSite(PhysicalCard card);

    void sendGameStats(GameStats gameStats);

    void cardAffectedByCard(String playerPerforming, PhysicalCard card, Collection<PhysicalCard> affectedCard);

    void eventPlayed(PhysicalCard card);

    void cardActivated(String playerPerforming, PhysicalCard card);

    void decisionRequired(String playerId, AwaitingDecision awaitingDecision);

    void sendWarning(String playerId, String warning);

    void endGame();

    /**
     * Something a scenario wants shown to one player: a step of its script, or how it ended.  See
     * GameState.showScenarioEvent.  Only a scenario game ever sends one.
     * @param playerId Who it is for.
     * @param json What to show, as the scenario wrote it for the client.
     */
    default void scenarioEvent(String playerId, String json) { }

    /**
     * Something a scenario wants shown to everybody at the game, spectators included: only what the table itself
     * shows anyway (the name the scripted opponent goes by).  See GameState.showSharedScenarioEvent.
     * @param json What to show, as the scenario wrote it for the client.
     */
    default void sharedScenarioEvent(String json) { }

    /**
     * The game has been taken back to an earlier point, and this listener has just been sent the whole table as it
     * now stands.
     * @param requester Who asked for it; empty if nobody did.
     * @param tier What it undid for them (GREEN, YELLOW, RED); empty if nobody asked.
     * @param message Words for it.
     * @param skipFrom For a listener that keeps everything it is sent: how many events it had been sent when the
     *                 game was last where it now is again.  Everything from there to this call is either play that
     *                 has been undone or the table being sent again, and counts for nothing.
     */
    default void gameReverted(String requester, String tier, String message, int skipFrom) { }
}
