-- Index for the Server Stats queries on game_history.
--
-- Server Stats (GET /stats) counts games, players and per-format results with WHERE end_date BETWEEN :from AND :to,
-- four queries per answer. Without an index on end_date each of them scans the whole table, however short the
-- period asked for.
--
-- Builds online: games keep being recorded while it is built. IF NOT EXISTS makes it safe to rerun.

ALTER TABLE game_history ADD INDEX IF NOT EXISTS game_history_end_date (end_date), ALGORITHM=INPLACE, LOCK=NONE;
