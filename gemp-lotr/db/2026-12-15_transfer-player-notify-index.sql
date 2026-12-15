-- Index for the delivery-service checks on transfer.
--
-- Every hall poll and collection request checks the player's unread transfers
-- (WHERE player = ? AND notify = TRUE ...). transfer is a permanent ledger of merchant sales, opened packs, draft
-- picks and prizes, so a long-time player has tens of thousands of rows. With only an index on player, each check
-- walks all of them to find the few unread ones.
--
-- database_script.sql defines KEY player (player, notify), but the 2024-12-06 transfer rework dropped the old
-- notify column (and with it that column of the index) and renamed notify2 into its place, so databases migrated
-- through it were left with KEY player (player) alone.
--
-- Builds online: inserts and reads continue while it is built. IF NOT EXISTS makes it safe to rerun.

ALTER TABLE transfer ADD INDEX IF NOT EXISTS player_notify (player, notify), ALGORITHM=INPLACE, LOCK=NONE;
