package com.gempukku.lotro.async.handler;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Answers of the Server Stats endpoint, so that viewing them doesn't rescan game_history.
 *
 * A period that ended by the start of today (UTC) can no longer change, so its answer is kept until something pushes
 * it out; a period that takes in today (or the future) is kept for {@link #CURRENT_PERIOD_TTL_MS}.  The last
 * {@link #RECENT_REQUESTS} periods asked for are kept, plus the period Server Stats opens on (the month up to today),
 * which nothing pushes out.
 */
final class ServerStatsCache {
    static final long CURRENT_PERIOD_TTL_MS = 5 * 60 * 1000L;
    static final int RECENT_REQUESTS = 10;
    /** the period length Server Stats opens on (statsUi.js: a month, starting a month before today) */
    static final String DEFAULT_LENGTH = "month";

    private record Entry(String key, String json, long at, boolean settled) {}

    private final Clock _clock;
    private Entry _defaultView;
    private final Map<String, Entry> _recent = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > RECENT_REQUESTS;
        }
    };

    ServerStatsCache(Clock clock) {
        _clock = clock;
    }

    /** The cached answer for the period from {@code from} of the given length, or null when there is none to use. */
    synchronized String get(LocalDate from, String length) {
        String key = key(from, length);
        Entry entry = isDefaultView(key) ? _defaultView : _recent.get(key);
        if (entry == null || !entry.key().equals(key))
            return null;
        if (!entry.settled() && _clock.millis() - entry.at() >= CURRENT_PERIOD_TTL_MS)
            return null;
        return entry.json();
    }

    /** Keeps the answer for the period from {@code from} to {@code to} (the start of the day after it). */
    synchronized void put(LocalDate from, String length, LocalDate to, String json) {
        String key = key(from, length);
        Entry entry = new Entry(key, json, _clock.millis(), !to.isAfter(today()));
        if (isDefaultView(key))
            _defaultView = entry;
        else
            _recent.put(key, entry);
    }

    private boolean isDefaultView(String key) {
        return key.equals(key(today().minusMonths(1), DEFAULT_LENGTH));
    }

    private LocalDate today() {
        return LocalDate.now(_clock.withZone(ZoneOffset.UTC));
    }

    private static String key(LocalDate from, String length) {
        return from + "/" + length;
    }
}
