package io.github.jorgen0.multifabric.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.jorgen0.multifabric.common.Message;
import io.github.jorgen0.multifabric.common.MessageType;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RelayTest {
    private static String text(MessageType type, String... fields) {
        return Relay.text(Message.of(type, "b", fields));
    }

    @Test
    void formatsEveryShownType() {
        assertEquals("[b] <Alex> hi there", text(MessageType.CHAT, "Alex", "hi there"));
        assertEquals("[b] Alex joined", text(MessageType.PLAYER_JOIN, "uuid", "Alex"));
        assertEquals("[b] Alex left", text(MessageType.PLAYER_LEAVE, "uuid", "Alex"));
        assertEquals("Server b is online", text(MessageType.NODE_JOINED));
        assertEquals("Server b went offline", text(MessageType.NODE_LEFT));
    }

    @Test
    void ignoresWrongFieldCounts() {
        for (MessageType type : Set.of(MessageType.CHAT, MessageType.PLAYER_JOIN, MessageType.PLAYER_LEAVE)) {
            assertNull(text(type));
            assertNull(text(type, "one"));
            assertNull(text(type, "one", "two", "three"));
        }
        assertNull(text(MessageType.NODE_JOINED, "extra"));
        assertNull(text(MessageType.NODE_LEFT, "extra"));
    }

    @Test
    void ignoresOtherTypes() {
        for (MessageType type : Set.of(MessageType.HELLO, MessageType.WELCOME, MessageType.REJECT,
                MessageType.HEARTBEAT)) {
            assertNull(text(type));
            assertNull(text(type, "one", "two"));
        }
    }
}
