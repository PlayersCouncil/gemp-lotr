package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.framework.VirtualTableScenario;
import com.gempukku.lotro.game.CardNotFoundException;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Heed: a bot wrapped in it does not take an action the game has marked as doing nothing (Ketura, 2026-12-10: "once
 * Snaga skips noeffect actions").
 *
 * The board is Dínendal 3_12's ("Regroup: Exert Dínendal to remove (2)") in a regroup phase: with twilight in the
 * pool the action reads "false", and with none it reads "effect".  The bot wrapped is one that takes the first
 * action of whatever it is shown.
 */
public class HeedTests
{
	protected VirtualTableScenario GetScenario() throws CardNotFoundException, DecisionResultInvalidException {
		return new VirtualTableScenario(
				new HashMap<>()
				{{
					put("dinendal", "3_12");
					put("troop", "1_177");      // Goblin Patrol Troop: a minion with no text, so that there is a regroup phase
				}},
				VirtualTableScenario.FellowshipSites,
				VirtualTableScenario.FOTRFrodo,
				VirtualTableScenario.RulingRing
		);
	}

	// Takes the first action it is shown, and passes where it is shown none.
	private static final BotPlayer TAKES_THE_FIRST = new BotPlayer() {
		@Override
		public String chooseAction(GameState gameState, AwaitingDecision decision) {
			if (decision.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE)
				return "";
			String[] ids = decision.getDecisionParameters().get("actionId");
			return ids == null || ids.length == 0 ? "" : ids[0];
		}

		@Override
		public String getName() {
			return "first";
		}
	};

	private VirtualTableScenario AtRegroupWithTwilight(int twilight) throws CardNotFoundException, DecisionResultInvalidException {
		var scn = GetScenario();

		var dinendal = scn.GetFreepsCard("dinendal");
		scn.MoveAlliesToTable(dinendal);

		scn.StartGame();
		scn.FreepsPass();
		scn.MoveMinionsToTable(scn.GetShadowCard("troop"));
		scn.SkipToPhase(Phase.REGROUP);
		scn.SetTwilight(twilight);
		scn.FreepsRefreshDecision();

		assertTrue(scn.AwaitingFreepsRegroupPhaseActions());
		assertTrue(scn.FreepsActionAvailable(dinendal));
		return scn;
	}

	@Test
	public void AnActionMarkedAsDoingNothingIsNotTakenAndTheBotPasses() throws DecisionResultInvalidException, CardNotFoundException {
		var scn = AtRegroupWithTwilight(0);
		var dinendal = scn.GetFreepsCard("dinendal");
		assertEquals("effect", scn.FreepsActionNoEffect(dinendal));

		AwaitingDecision decision = scn.FreepsGetAwaitingDecision();
		// Left to itself the wrapped bot takes it.
		String own = TAKES_THE_FIRST.chooseAction(scn.gameState(), decision);
		assertFalse(own.isEmpty());

		String heeded = new Heed(TAKES_THE_FIRST, Map.of()).chooseAction(scn.gameState(), decision);
		assertEquals("", heeded);

		// The game takes the answer as a pass: he has not exerted, and it is the Shadow player's turn to act.
		scn.PlayerDecided(VirtualTableScenario.P1, heeded);
		assertEquals(0, scn.GetWoundsOn(dinendal));
		assertTrue(scn.AwaitingShadowRegroupPhaseActions());
	}

	@Test
	public void AnActionNotMarkedIsTakenAsTheWrappedBotWouldTakeIt() throws DecisionResultInvalidException, CardNotFoundException {
		var scn = AtRegroupWithTwilight(2);
		var dinendal = scn.GetFreepsCard("dinendal");
		assertEquals("false", scn.FreepsActionNoEffect(dinendal));

		AwaitingDecision decision = scn.FreepsGetAwaitingDecision();
		String own = TAKES_THE_FIRST.chooseAction(scn.gameState(), decision);
		String heeded = new Heed(TAKES_THE_FIRST, Map.of()).chooseAction(scn.gameState(), decision);
		assertFalse(own.isEmpty());
		assertEquals(own, heeded);

		scn.PlayerDecided(VirtualTableScenario.P1, heeded);
		assertEquals(1, scn.GetWoundsOn(dinendal));
		assertEquals(0, scn.GetTwilight());
	}

	@Test
	public void WatchingOnlyTheMarkedActionIsStillTaken() throws DecisionResultInvalidException, CardNotFoundException {
		var scn = AtRegroupWithTwilight(0);

		AwaitingDecision decision = scn.FreepsGetAwaitingDecision();
		String own = TAKES_THE_FIRST.chooseAction(scn.gameState(), decision);
		assertEquals(own, new Heed(TAKES_THE_FIRST, Map.of("watch", "1")).chooseAction(scn.gameState(), decision));
		// Heeding only another mark leaves this one alone.
		assertEquals(own, new Heed(TAKES_THE_FIRST, Map.of("words", "limit")).chooseAction(scn.gameState(), decision));
		assertEquals("", new Heed(TAKES_THE_FIRST, Map.of("words", "effect")).chooseAction(scn.gameState(), decision));
	}
}
