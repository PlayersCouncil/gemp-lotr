package com.gempukku.lotro.async.handler;

import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.Assert.*;

/** ServerStatsCache: settled periods stay, current ones expire, ten recent periods plus the opening view are kept. */
public class ServerStatsCacheTest {
    /** a clock the test moves by hand */
    private static final class TestClock extends Clock {
        private Instant _now;

        TestClock(Instant now) {
            _now = now;
        }

        void advanceMillis(long ms) {
            _now = _now.plusMillis(ms);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return _now;
        }
    }

    private static final long DAY_MS = 24 * 60 * 60 * 1000L;
    private final TestClock _clock = new TestClock(Instant.parse("2026-12-15T15:00:00Z"));
    private final ServerStatsCache _cache = new ServerStatsCache(_clock);

    private void putMonth(LocalDate from) {
        _cache.put(from, "month", from.plusMonths(1), "month from " + from);
    }

    @Test
    public void aPeriodThatEndedIsKeptForGood() {
        putMonth(LocalDate.of(2026, 10, 1));
        _clock.advanceMillis(30 * DAY_MS);
        assertEquals("month from 2026-10-01", _cache.get(LocalDate.of(2026, 10, 1), "month"));
    }

    @Test
    public void aPeriodEndingAtTheStartOfTodayHasEnded() {
        _cache.put(LocalDate.of(2026, 12, 14), "day", LocalDate.of(2026, 12, 15), "yesterday");
        _clock.advanceMillis(DAY_MS);
        assertEquals("yesterday", _cache.get(LocalDate.of(2026, 12, 14), "day"));
    }

    @Test
    public void aPeriodTakingInTodayExpires() {
        _cache.put(LocalDate.of(2026, 12, 10), "week", LocalDate.of(2026, 12, 17), "this week");
        _clock.advanceMillis(ServerStatsCache.CURRENT_PERIOD_TTL_MS - 1);
        assertEquals("this week", _cache.get(LocalDate.of(2026, 12, 10), "week"));
        _clock.advanceMillis(1);
        assertNull(_cache.get(LocalDate.of(2026, 12, 10), "week"));
    }

    @Test
    public void aCurrentPeriodStillExpiresAfterItEnds() {
        // cached while it took in today, so it holds only part of the period
        _cache.put(LocalDate.of(2026, 12, 15), "day", LocalDate.of(2026, 12, 16), "partial day");
        _clock.advanceMillis(2 * DAY_MS);
        assertNull(_cache.get(LocalDate.of(2026, 12, 15), "day"));
    }

    @Test
    public void lengthIsPartOfThePeriod() {
        putMonth(LocalDate.of(2026, 10, 1));
        assertNull(_cache.get(LocalDate.of(2026, 10, 1), "week"));
    }

    @Test
    public void onlyTheLastTenPeriodsAreKept() {
        LocalDate first = LocalDate.of(2025, 1, 1);
        for (int i = 0; i <= ServerStatsCache.RECENT_REQUESTS; i++)
            putMonth(first.plusMonths(i));
        assertNull(_cache.get(first, "month"));
        for (int i = 1; i <= ServerStatsCache.RECENT_REQUESTS; i++)
            assertNotNull(_cache.get(first.plusMonths(i), "month"));
    }

    @Test
    public void aPeriodAskedForAgainIsKeptLonger() {
        LocalDate first = LocalDate.of(2025, 1, 1);
        for (int i = 0; i < ServerStatsCache.RECENT_REQUESTS; i++)
            putMonth(first.plusMonths(i));
        assertNotNull(_cache.get(first, "month"));
        putMonth(first.plusMonths(ServerStatsCache.RECENT_REQUESTS));
        assertNotNull(_cache.get(first, "month"));
        assertNull(_cache.get(first.plusMonths(1), "month"));
    }

    @Test
    public void theOpeningViewIsNotPushedOut() {
        putMonth(LocalDate.of(2026, 11, 15));
        LocalDate first = LocalDate.of(2025, 1, 1);
        for (int i = 0; i < 3 * ServerStatsCache.RECENT_REQUESTS; i++)
            putMonth(first.plusMonths(i));
        assertEquals("month from 2026-11-15", _cache.get(LocalDate.of(2026, 11, 15), "month"));
    }

    @Test
    public void theOpeningViewFollowsTheMonthEndAsTheHallDoes() {
        // statsUi.js steps back a month and, on a shorter month, lands on its last day
        TestClock clock = new TestClock(Instant.parse("2026-03-31T12:00:00Z"));
        ServerStatsCache cache = new ServerStatsCache(clock);
        cache.put(LocalDate.of(2026, 2, 28), "month", LocalDate.of(2026, 3, 28), "opening view");
        for (int i = 0; i < 2 * ServerStatsCache.RECENT_REQUESTS; i++)
            cache.put(LocalDate.of(2024, 1, 1).plusDays(i), "day", LocalDate.of(2024, 1, 2).plusDays(i), "day " + i);
        assertEquals("opening view", cache.get(LocalDate.of(2026, 2, 28), "month"));
    }
}
