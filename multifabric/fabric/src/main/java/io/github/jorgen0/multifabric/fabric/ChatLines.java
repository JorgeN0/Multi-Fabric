package io.github.jorgen0.multifabric.fabric;

import io.github.jorgen0.multifabric.common.Message;
import java.util.List;

/** Turns messages from other servers into the lines players see. No Minecraft types, so it can be tested alone. */
final class ChatLines {
    private ChatLines() {
    }

    /** Returns null for messages that are not shown, including ones with the wrong number of fields. */
    static String format(Message message) {
        List<String> fields = message.fields();
        String server = message.source();
        return switch (message.type()) {
            // [playerName, text]
            case CHAT -> fields.size() == 2 ? "[" + server + "] <" + fields.get(0) + "> " + fields.get(1) : null;
            // [playerUuid, playerName]
            case PLAYER_JOIN -> fields.size() == 2 ? "[" + server + "] " + fields.get(1) + " joined" : null;
            case PLAYER_LEAVE -> fields.size() == 2 ? "[" + server + "] " + fields.get(1) + " left" : null;
            case NODE_JOINED -> fields.isEmpty() ? "Server " + server + " is online" : null;
            // Its players left too, but a server that stops or drops sends no "left" for them.
            case NODE_LEFT -> fields.isEmpty() ? "Server " + server + " went offline" : null;
            default -> null;
        };
    }
}
