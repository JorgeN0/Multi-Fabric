package io.github.jorgen0.multifabric.fabric;

import io.github.jorgen0.multifabric.common.Message;
import java.util.List;

/** Turns relayed messages into the lines players see. No Minecraft types, so it can be tested alone. */
final class Relay {
    private Relay() {
    }

    /** Returns null for messages that are not shown, including ones with the wrong number of fields. */
    static String text(Message m) {
        List<String> f = m.fields();
        String node = m.source();
        return switch (m.type()) {
            case CHAT -> f.size() == 2 ? "[" + node + "] <" + f.get(0) + "> " + f.get(1) : null;
            case PLAYER_JOIN -> f.size() == 2 ? "[" + node + "] " + f.get(1) + " joined" : null;
            case PLAYER_LEAVE -> f.size() == 2 ? "[" + node + "] " + f.get(1) + " left" : null;
            case NODE_JOINED -> f.isEmpty() ? "Server " + node + " is online" : null;
            // Also covers its players: leaves queued at shutdown are lost.
            case NODE_LEFT -> f.isEmpty() ? "Server " + node + " went offline" : null;
            default -> null;
        };
    }
}
