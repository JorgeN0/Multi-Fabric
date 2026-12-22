package io.github.jorgen0.multifabric.coordinator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.jorgen0.multifabric.common.*;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class CoordinatorMisbehaviorTest {
    private static final String SECRET = "test-secret";

    /** A node on a bare socket: it never reconnects, so being dropped is always visible. */
    private static final class RawNode implements AutoCloseable {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;

        RawNode(int port, String id, String secret) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(8000);
            in = new DataInputStream(socket.getInputStream());
            out = new DataOutputStream(socket.getOutputStream());
            send(Message.of(MessageType.HELLO, id, Protocol.VERSION, secret));
        }

        void send(Message m) throws IOException {
            Protocol.write(out, m);
        }

        Message read() throws IOException {
            return Protocol.read(in);
        }

        void expect(MessageType type, String source) throws IOException {
            Message m = read();
            assertEquals(type, m.type());
            assertEquals(source, m.source());
        }

        @Override public void close() throws IOException { socket.close(); }
    }

    private interface Misbehavior {
        void run(RawNode bad) throws IOException;
    }

    private static Coordinator startCoordinator() throws IOException {
        Coordinator c = new Coordinator("127.0.0.1", 0, SECRET);
        c.start();
        return c;
    }

    private static void onlyOffenderIsDropped(Misbehavior misbehavior) throws IOException {
        try (Coordinator c = startCoordinator(); RawNode a = new RawNode(c.port(), "a", SECRET)) {
            a.expect(MessageType.WELCOME, "coordinator");
            try (RawNode b = new RawNode(c.port(), "b", SECRET)) {
                b.expect(MessageType.WELCOME, "coordinator");
                a.expect(MessageType.NODE_JOINED, "b");
                try (RawNode bad = new RawNode(c.port(), "bad", SECRET)) {
                    bad.expect(MessageType.WELCOME, "coordinator");
                    a.expect(MessageType.NODE_JOINED, "bad");
                    b.expect(MessageType.NODE_JOINED, "bad");

                    misbehavior.run(bad);

                    assertThrows(EOFException.class, bad::read);
                    // The very next message, so nothing from the offender was relayed.
                    a.expect(MessageType.NODE_LEFT, "bad");
                    b.expect(MessageType.NODE_LEFT, "bad");
                    a.send(Message.of(MessageType.CHAT, "", "Jorge", "hello"));
                    b.expect(MessageType.CHAT, "a");
                    b.send(Message.of(MessageType.CHAT, "", "Friend", "hi"));
                    a.expect(MessageType.CHAT, "b");
                }
            }
        }
    }

    @Test void messageTooLargeOnceSourceIsAddedDropsOnlyTheSender() throws IOException {
        // Exactly MAX_FRAME while the source is empty, so adding any source makes it too large.
        // Type, source length and field count take 5 bytes; each field adds a 2-byte length.
        int fullFields = 15;
        List<String> fields = new ArrayList<>(Collections.nCopies(fullFields, "x".repeat(0xFFFF)));
        fields.add("x".repeat(Protocol.MAX_FRAME - 5 - fullFields * (2 + 0xFFFF) - 2));
        Message big = new Message(MessageType.CHAT, "", fields);
        assertTrue(Protocol.fits(big));
        assertFalse(Protocol.fits(big.withSource("bad")));
        onlyOffenderIsDropped(bad -> bad.send(big));
    }

    @Test void badFrameLengthDropsOnlyTheSender() throws IOException {
        onlyOffenderIsDropped(bad -> bad.out.writeInt(Protocol.MAX_FRAME + 1));
    }

    @Test void forbiddenTypeDropsOnlyTheSender() throws IOException {
        onlyOffenderIsDropped(bad -> bad.send(Message.of(MessageType.WELCOME, "coordinator")));
    }

    @Test void closedCoordinatorTakesNoLateNode() throws IOException {
        Coordinator c = startCoordinator();
        try (Socket late = new Socket("127.0.0.1", c.port()); RawNode a = new RawNode(c.port(), "a", SECRET)) {
            // "late" connected first. Once "a" is welcomed, "late" is accepted too, but has not said hello.
            a.expect(MessageType.WELCOME, "coordinator");
            c.close();
            late.setSoTimeout(8000);
            assertThrows(IOException.class, () -> {
                Protocol.write(new DataOutputStream(late.getOutputStream()),
                        Message.of(MessageType.HELLO, "late", Protocol.VERSION, SECRET));
                Protocol.read(new DataInputStream(late.getInputStream()));
            });
        }
    }

    @Test void wrongSecretGetsReject() throws IOException {
        try (Coordinator c = startCoordinator(); RawNode bad = new RawNode(c.port(), "bad", "nope")) {
            Message m = bad.read();
            assertEquals(MessageType.REJECT, m.type());
            assertEquals(List.of("wrong secret"), m.fields());
            assertThrows(EOFException.class, bad::read);
        }
    }
}
