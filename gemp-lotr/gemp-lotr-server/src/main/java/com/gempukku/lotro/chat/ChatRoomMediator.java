package com.gempukku.lotro.chat;

import com.gempukku.lotro.PrivateInformationException;
import com.gempukku.lotro.SubscriptionExpiredException;
import com.gempukku.lotro.db.IgnoreDAO;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.ChatCommunicationChannel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

public class ChatRoomMediator {
    private final IgnoreDAO ignoreDAO;
    private final PlayerDAO playerDAO;
    private final Logger _logger;
    private final ChatRoom _chatRoom;

    private final Map<String, ChatCommunicationChannel> _listeners = new HashMap<>();

    private final int _channelInactivityTimeoutPeriod;
    private final Set<String> _allowedPlayers;
    /** Who may post in the room; null for everybody who may be in it.  The server's own lines are always posted. */
    private volatile Set<String> _speakers;

    private final ReadWriteLock _lock = new ReentrantReadWriteLock();

    private final Map<String, ChatCommandCallback> _chatCommandCallbacks = new HashMap<>();
    private String welcomeMessage;

    public ChatRoomMediator(IgnoreDAO ignoreDAO, PlayerDAO playerDAO, String roomName, boolean muteJoinPartMessages, int secondsTimeoutPeriod, boolean allowIncognito, String welcomeMessage) {
        this(ignoreDAO, playerDAO, roomName, muteJoinPartMessages, secondsTimeoutPeriod, null, allowIncognito);
        this.welcomeMessage = welcomeMessage;
    }

    public ChatRoomMediator(IgnoreDAO ignoreDAO, PlayerDAO playerDAO, String roomName, boolean muteJoinPartMessages,
            int secondsTimeoutPeriod, Set<String> allowedPlayers, boolean allowIncognito) {
        this.ignoreDAO = ignoreDAO;
        this.playerDAO = playerDAO;
        _logger = LogManager.getLogger("chat."+roomName);
        _allowedPlayers = allowedPlayers;
        _channelInactivityTimeoutPeriod = 1000 * secondsTimeoutPeriod;
        _chatRoom = new ChatRoom(muteJoinPartMessages, allowIncognito);
    }

    /**
     * From now on only these players may post in the room; anybody else who may be in it only reads it (a scripted
     * game's room: its player talks, its spectators watch).  The server's own lines ("System", sent as admin) are
     * still posted.
     */
    public void setSpeakers(Set<String> speakers) {
        _speakers = Set.copyOf(speakers);
    }

    /** Whether a player may post in the room, if they may be in it at all. */
    public boolean canPost(String playerId) {
        return _speakers == null || _speakers.contains(playerId);
    }

    private void checkMayPost(String playerId, boolean admin) throws PrivateInformationException {
        if (!admin && _allowedPlayers != null && !_allowedPlayers.contains(playerId))
            throw new PrivateInformationException();
        if (!speaks(playerId, admin))
            throw new PrivateInformationException();
    }

    /** The server's own lines go anywhere: "System", sent as admin. */
    private static final String SYSTEM = "System";

    private boolean speaks(String playerId, boolean admin) {
        return canPost(playerId) || (admin && SYSTEM.equals(playerId));
    }

    public void addChatCommandCallback(String command, ChatCommandCallback callback) {
        _chatCommandCallbacks.put(command.toLowerCase(), callback);
    }

    public List<ChatMessage> joinUser(String playerId, boolean admin) throws PrivateInformationException, SQLException {
        _lock.writeLock().lock();
        try {
            if (!admin && _allowedPlayers != null && !_allowedPlayers.contains(playerId))
                throw new PrivateInformationException();

            Set<String> usersToIgnore = playerDAO.getBannedUsernames();
            usersToIgnore.addAll(ignoreDAO.getIgnoredUsers(playerId));
            ChatCommunicationChannel value = new ChatCommunicationChannel(usersToIgnore);
            _listeners.put(playerId, value);
            _chatRoom.joinChatRoom(playerId, value);
            final List<ChatMessage> chatMessages = value.consumeMessages();
            if (welcomeMessage != null)
                chatMessages.add(new ChatMessage(new Date(), "System", welcomeMessage, false));
            return chatMessages;
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public ChatCommunicationChannel getChatRoomListener(String playerId) throws SubscriptionExpiredException {
        _lock.readLock().lock();
        try {
            ChatCommunicationChannel gatheringChatRoomListener = _listeners.get(playerId);
            if (gatheringChatRoomListener == null)
                throw new SubscriptionExpiredException();
            return gatheringChatRoomListener;
        } finally {
            _lock.readLock().unlock();
        }
    }

    public void partUser(String playerId) {
        _lock.writeLock().lock();
        try {
            _chatRoom.partChatRoom(playerId);
            _listeners.remove(playerId);
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public void sendMessage(String playerId, String message, boolean admin) throws PrivateInformationException, ChatCommandErrorException {
        //(a command is something said in the room too)
        if (!speaks(playerId, admin))
            throw new PrivateInformationException();
        if (message.trim().startsWith("/")) {
            processIfKnownCommand(playerId, message.trim().substring(1), admin);
            return;
        }

        _lock.writeLock().lock();
        try {
            checkMayPost(playerId, admin);

            _logger.trace(playerId+": "+message);
            _chatRoom.postMessage(playerId, message, true, admin);
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public void sendMessageNoHistory(String playerId, String message, boolean admin) throws PrivateInformationException, ChatCommandErrorException {
        if (!speaks(playerId, admin))
            throw new PrivateInformationException();
        if (message.trim().startsWith("/")) {
            processIfKnownCommand(playerId, message.trim().substring(1), admin);
            return;
        }

        _lock.writeLock().lock();
        try {
            checkMayPost(playerId, admin);

            _logger.trace(playerId+": "+message);
            _chatRoom.postMessage(playerId, message, false, admin);
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public void setIncognito(String username, boolean incognito) {
        _lock.writeLock().lock();
        try {
            _chatRoom.setUserIncognitoMode(username, incognito);
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public boolean isIncognito(String username) {
        _lock.readLock().lock();
        try {
            return _chatRoom.isUserIncognito(username);
        } finally {
            _lock.readLock().unlock();
        }
    }

    public boolean isInRoom(String username) {
        _lock.readLock().lock();
        try {
            return _chatRoom.isUserInRoom(username);
        } finally {
            _lock.readLock().unlock();
        }
    }

    public void sendToUser(String from, String to, String message) {
        _lock.writeLock().lock();
        try {
            _chatRoom.postToUser(from, to, message);
        } finally {
            _lock.writeLock().unlock();
        }
    }

    private void processIfKnownCommand(String playerId, String commandString, boolean admin) throws ChatCommandErrorException {
        int spaceIndex = commandString.indexOf(" ");
        String commandName;
        String commandParameters="";
        if (spaceIndex>-1) {
            commandName = commandString.substring(0, spaceIndex);
            commandParameters = commandString.substring(spaceIndex+1);
        } else {
            commandName = commandString;
        }
        final ChatCommandCallback callbackForCommand = _chatCommandCallbacks.get(commandName.toLowerCase());
        if (callbackForCommand != null) {
            callbackForCommand.commandReceived(playerId, commandParameters, admin);
        } else {
            ChatCommandCallback callbackForNoCommand = _chatCommandCallbacks.get("nocommand");
            if (callbackForNoCommand != null) {
                callbackForNoCommand.commandReceived(playerId, commandString, false);
            }
        }
    }

    public void cleanup() {
        _lock.writeLock().lock();
        try {
            long currentTime = System.currentTimeMillis();
            Map<String, ChatCommunicationChannel> copy = new HashMap<>(_listeners);
            for (Map.Entry<String, ChatCommunicationChannel> playerListener : copy.entrySet()) {
                String playerId = playerListener.getKey();
                ChatCommunicationChannel listener = playerListener.getValue();
                if (currentTime > listener.getLastAccessed() + _channelInactivityTimeoutPeriod) {
                    _chatRoom.partChatRoom(playerId);
                    _listeners.remove(playerId);
                }
            }
        } finally {
            _lock.writeLock().unlock();
        }
    }

    public Collection<String> getUsersInRoom(boolean admin) {
        _lock.readLock().lock();
        try {
            return _chatRoom.getUsersInRoom(admin);
        } finally {
            _lock.readLock().unlock();
        }
    }

    public long getSecsSinceLastMessage() {
        return _chatRoom.getSecsSinceLastMessage();
    }
}
