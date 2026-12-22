package io.github.jorgen0.multifabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    private static Message roundTrip(Message m) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Protocol.write(new DataOutputStream(bytes), m);
        return Protocol.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    private static void check(boolean fits, Message m) throws IOException {
        assertEquals(fits, Protocol.fits(m));
        if (fits) assertEquals(m, roundTrip(m));
        else assertThrows(IOException.class, () -> roundTrip(m));
    }

    @Test
    void roundTrips() throws IOException {
        check(true, Message.of(MessageType.CHAT, "node", "", "héllo €", "\0", "😀"));
    }

    @Test
    void fieldLimit() throws IOException {
        // Bytes per char: 'a' 1, 'é' and NUL 2, '€' 3.
        for (String full : List.of("a".repeat(65_535), "é".repeat(32_767) + "a",
                "\0".repeat(32_767) + "a", "€".repeat(21_845))) {
            check(true, Message.of(MessageType.CHAT, "n", full));
            check(false, Message.of(MessageType.CHAT, "n", full + "a"));
            check(true, Message.of(MessageType.CHAT, full));
            check(false, Message.of(MessageType.CHAT, full + "a"));
        }
    }

    @Test
    void frameLimit() throws IOException {
        for (String big : List.of("a".repeat(65_535), "€".repeat(21_845))) {
            List<String> fields = new ArrayList<>(Collections.nCopies(15, big));
            // Type, source "n" and field count take 6 bytes; each field adds a 2-byte length.
            int rest = Protocol.MAX_FRAME - 6 - 15 * (2 + 65_535) - 2;
            fields.add("a".repeat(rest));
            check(true, new Message(MessageType.CHAT, "n", List.copyOf(fields)));
            fields.set(15, "a".repeat(rest + 1));
            check(false, new Message(MessageType.CHAT, "n", List.copyOf(fields)));
        }
    }
}
