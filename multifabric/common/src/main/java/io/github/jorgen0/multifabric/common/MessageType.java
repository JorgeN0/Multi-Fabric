package io.github.jorgen0.multifabric.common;

/** The wire format uses the ordinal, so only add new types at the end. */
public enum MessageType {
    /** node to coordinator: [protocolVersion, secret] */
    HELLO,
    /** coordinator to node: [ids of nodes already online...] */
    WELCOME,
    /** coordinator to node: [reason], then the connection closes */
    REJECT,
    /** source is the node that came online */
    NODE_JOINED,
    /** source is the node that went offline */
    NODE_LEFT,
    /** [playerName, text] */
    CHAT,
    /** [playerUuid, playerName] */
    PLAYER_JOIN,
    /** [playerUuid, playerName] */
    PLAYER_LEAVE,
    /** no fields; the coordinator echoes it back */
    HEARTBEAT
}
