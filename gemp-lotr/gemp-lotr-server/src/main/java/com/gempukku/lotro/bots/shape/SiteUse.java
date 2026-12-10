package com.gempukku.lotro.bots.shape;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.ReadsLiveGame;
import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecisionType;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;

/**
 * A bot that uses the site it stands at: once a turn (and phase), where a site offers an action, it is taken,
 * whatever the bot it wraps would do.
 * <p>
 * Measured on 2026-12-09 (SHAPE-NOTES.md): the shipped bot was offered a site's Fellowship action at 1,605 prompts
 * of 600 games and took none of them. In Fellowship block those are how a deck gets its companions down ("Play
 * Aragorn from your draw deck" at the first site, a Hobbit at another), and people's fellowships grow by a companion
 * on their first turn where the bot's grow by a fifth of one.
 * <p>
 * {@code phases=fellowship} (the default), or a list: {@code phases=fellowship,shadow}. {@code sites=1} (or a
 * list of site numbers) keeps the rule to those sites: on the later paths a site's action is often wrong or idle,
 * where the first site's is the companion a deck was built to fetch. An action the game marks as doing nothing,
 * or has barred after a loop, is never taken for the rule's sake.
 */
public final class SiteUse implements BotPlayer, ReadsLiveGame {
    public static final AtomicLong offered = new AtomicLong(), taken = new AtomicLong();

    private final BotPlayer inner;
    private final Set<Phase> phases = EnumSet.noneOf(Phase.class);
    /** The site numbers the rule holds at; empty for every site. */
    private final Set<Integer> sites = new HashSet<>();
    private final Set<String> used = new HashSet<>();
    private int usedTurn = -1;

    public SiteUse(BotPlayer inner, Map<String, String> options) {
        this.inner = inner;
        for (String p : options.getOrDefault("phases", "fellowship").split(","))
            phases.add(Phase.valueOf(p.trim().toUpperCase()));
        for (String site : options.getOrDefault("sites", "").split(","))
            if (!site.isBlank())
                sites.add(Integer.parseInt(site.trim()));
    }

    @Override
    public void readLiveGameUnder(Lock lock) {
        if (inner instanceof ReadsLiveGame reader)
            reader.readLiveGameUnder(lock);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d) {
        return chooseAction(gs, d, AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gs, AwaitingDecision d, AssignmentLegality legality) {
        String own = inner.chooseAction(gs, d, legality);
        if (d.getDecisionType() != AwaitingDecisionType.CARD_ACTION_CHOICE || !gs.isInit() || gs.getCurrentPhase() == null
                || !phases.contains(gs.getCurrentPhase()) || !(sites.isEmpty() || sites.contains(gs.getCurrentSiteNumber())))
            return own;
        if (gs.getTurnNumber() != usedTurn) {
            usedTurn = gs.getTurnNumber();
            used.clear();
        }
        Map<String, String[]> p = d.getDecisionParameters();
        String[] ids = p.getOrDefault("actionId", new String[0]), cards = p.getOrDefault("cardId", new String[0]),
                texts = p.getOrDefault("actionText", new String[0]), idle = p.get("noEffect"), banned = p.get("loopBanned");
        for (int i = 0; i < ids.length && i < cards.length && i < texts.length; i++) {
            PhysicalCard card;
            try {
                card = gs.findCardById(Integer.parseInt(cards[i]));
            } catch (NumberFormatException e) {
                continue;
            }
            if (card == null || card.getBlueprint().getCardType() != CardType.SITE || texts[i].startsWith("Play"))
                continue;
            if (idle != null && i < idle.length && !"false".equals(idle[i]) || banned != null && i < banned.length && "true".equals(banned[i]))
                continue;
            offered.incrementAndGet();
            if (used.add(gs.getCurrentPhase() + ":" + cards[i])) {
                taken.incrementAndGet();
                return ids[i];
            }
        }
        return own;
    }

    @Override
    public String getName() {
        return inner.getName();
    }
}
