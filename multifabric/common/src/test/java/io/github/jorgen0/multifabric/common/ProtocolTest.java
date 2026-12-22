package io.github.jorgen0.multifabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProtocolTest {
    private static Message writeAndRead(Message message) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Protocol.write(new DataOutputStream(bytes), message);
        return Protocol.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    private static void assertAccepted(Message message) throws IOException {
        assertTrue(Protocol.fits(message));
        assertEquals(message, writeAndRead(message));
    }

    private static void assertTooLarge(Message message) {
        assertFalse(Protocol.fits(message));
        assertThrows(IOException.class, () -> writeAndRead(message));
    }

    @Test
    void roundTrips() throws IOException {
        assertAccepted(Message.of(MessageType.CHAT, "node", "", "héllo €", "\0", "😀"));
    }

    @Test
    void fieldLimit() throws IOException {
        // Each text is exactly 65535 bytes: 'a' takes 1, 'é' and NUL take 2, '€' takes 3.
        for (String full : List.of("a".repeat(65_535), "é".repeat(32_767) + "a",
                "\0".repeat(32_767) + "a", "€".repeat(21_845))) {
            assertAccepted(Message.of(MessageType.CHAT, "n", full));
            assertTooLarge(Message.of(MessageType.CHAT, "n", full + "a"));
            // The source has the same limit.
            assertAccepted(Message.of(MessageType.CHAT, full));
            assertTooLarge(Message.of(MessageType.CHAT, full + "a"));
        }
    }

    @Test
    void frameLimit() throws IOException {
        int fullFields = 15;
        // Type, source "n" and field count take 6 bytes; each field adds a 2-byte length.
        int bytesLeft = Protocol.MAX_FRAME - 6 - fullFields * (2 + 65_535) - 2;
        for (String full : List.of("a".repeat(65_535), "€".repeat(21_845))) {
            List<String> fields = new ArrayList<>(Collections.nCopies(fullFields, full));
            fields.add("a".repeat(bytesLeft));
            assertAccepted(new Message(MessageType.CHAT, "n", fields));
            fields.set(fullFields, "a".repeat(bytesLeft + 1));
            assertTooLarge(new Message(MessageType.CHAT, "n", fields));
        }
    }
}
