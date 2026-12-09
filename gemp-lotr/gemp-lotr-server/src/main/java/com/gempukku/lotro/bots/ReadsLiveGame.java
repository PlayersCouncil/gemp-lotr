package com.gempukku.lotro.bots;

import java.util.concurrent.locks.Lock;

/**
 * A bot that reads the whole of the game it plays in while it thinks (to copy it), on the thread it is asked on.
 * At a table that thread is not the game's: whoever seats such a bot gives it the lock under which the game may be
 * read, and the bot holds it for as long as it reads the live game and no longer.
 */
public interface ReadsLiveGame {
    void readLiveGameUnder(Lock lock);
}
