package com.gempukku.lotro.collection;

import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.game.Player;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/**
 * CachedTransferDAO's per-player "nothing waiting" answers (deliveries, opened packs, league notifications): a
 * "nothing" is remembered, and a transfer the player is to be told about makes it be asked again.
 */
public class CachedTransferDAODeliveryTest {
    private final AtomicInteger _leagueChecks = new AtomicInteger();
    private final AtomicInteger _deliveryChecks = new AtomicInteger();
    private final AtomicBoolean _hasLeague = new AtomicBoolean();
    /** run inside the next league lookup, as a transfer recorded while it reads the table */
    private final AtomicReference<Runnable> _duringLeagueLookup = new AtomicReference<>();
    private final Player _player = new Player(1, "frodo", "pass", "u", null, null, null, null, false);

    private TransferDAO delegate() {
        return (TransferDAO) Proxy.newProxyInstance(TransferDAO.class.getClassLoader(), new Class<?>[]{TransferDAO.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hasUndeliveredLeagueNotifications" -> {
                        _leagueChecks.incrementAndGet();
                        Runnable during = _duringLeagueLookup.getAndSet(null);
                        if (during != null)
                            during.run();
                        yield _hasLeague.get();
                    }
                    case "hasUndeliveredPackages" -> {
                        _deliveryChecks.incrementAndGet();
                        yield false;
                    }
                    case "addTransferTo", "addTransferToRaw" -> 1;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private final CachedTransferDAO _dao = new CachedTransferDAO(delegate(), new MarkdownParser());

    private void leagueTransfer(boolean notify) {
        _dao.addTransferToRaw(notify, "frodo", "League", "Race to Mount Doom", 0, "", "A message");
    }

    @Test
    public void noLeagueNotificationsIsRemembered() {
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(1, _leagueChecks.get());
    }

    @Test
    public void waitingLeagueNotificationsAreAskedAboutEachTime() {
        _hasLeague.set(true);
        assertTrue(_dao.hasUndeliveredLeagueNotifications(_player));
        assertTrue(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(2, _leagueChecks.get());
    }

    @Test
    public void aLeagueNotificationIsSeenOnTheNextCheck() {
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        _hasLeague.set(true);
        leagueTransfer(true);
        assertTrue(_dao.hasUndeliveredLeagueNotifications(_player));
    }

    @Test
    public void aTransferThePlayerIsNotToldAboutKeepsTheAnswer() {
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        leagueTransfer(false);
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(1, _leagueChecks.get());
    }

    @Test
    public void aTransferForAnotherPlayerKeepsTheAnswer() {
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        _dao.addTransferToRaw(true, "sam", "League", "Race to Mount Doom", 0, "", "A message");
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(1, _leagueChecks.get());
    }

    @Test
    public void aTransferWithAMessageIsSeenByTheDeliveryCheck() {
        assertFalse(_dao.hasUndeliveredPackages(_player));
        _dao.addTransferTo(true, "frodo", "Prize", "permanent", 0, null, "Well played");
        assertFalse(_dao.hasUndeliveredPackages(_player));
        assertEquals(2, _deliveryChecks.get());
    }

    @Test
    public void aLookupThatRanAcrossATransferIsNotRemembered() {
        // the lookup read the table before the transfer went in, so its "nothing" may be stale
        _duringLeagueLookup.set(() -> leagueTransfer(true));
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        _hasLeague.set(true);
        assertTrue(_dao.hasUndeliveredLeagueNotifications(_player));
    }

    @Test
    public void clearCacheForgetsLeagueAnswers() {
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(1, _dao.getItemCount());
        _dao.clearCache();
        assertEquals(0, _dao.getItemCount());
        assertFalse(_dao.hasUndeliveredLeagueNotifications(_player));
        assertEquals(2, _leagueChecks.get());
    }
}
