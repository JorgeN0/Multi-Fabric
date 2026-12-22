package io.github.jorgen0.multifabric.fabric;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.jorgen0.multifabric.common.Message;
import io.github.jorgen0.multifabric.common.MessageType;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChatLinesTest {
    private static String format(MessageType type, String... fields) {
        return ChatLines.format(Message.of(type, "b", fields));
    }

    @Test
    void formatsEveryShownType() {
        assertEquals("[b] <Alex> hi there", format(MessageType.CHAT, "Alex", "hi there"));
        assertEquals("[b] Alex joined", format(MessageType.PLAYER_JOIN, "uuid", "Alex"));
        assertEquals("[b] Alex left", format(MessageType.PLAYER_LEAVE, "uuid", "Alex"));
        assertEquals("Server b is online", format(MessageType.NODE_JOINED));
        assertEquals("Server b went offline", format(MessageType.NODE_LEFT));
    }

    @Test
    void ignoresWrongFieldCounts() {
        for (MessageType type : Set.of(MessageType.CHAT, MessageType.PLAYER_JOIN, MessageType.PLAYER_LEAVE)) {
            assertNull(format(type));
            assertNull(format(type, "one"));
            assertNull(format(type, "one", "two", "three"));
        }
        assertNull(format(MessageType.NODE_JOINED, "extra"));
        assertNull(format(MessageType.NODE_LEFT, "extra"));
    }

    @Test
    void ignoresOtherTypes() {
        for (MessageType type : Set.of(MessageType.HELLO, MessageType.WELCOME, MessageType.REJECT,
                MessageType.HEARTBEAT)) {
            assertNull(format(type));
            assertNull(format(type, "one", "two"));
        }
    }
}
