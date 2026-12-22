package io.github.jorgen0.multifabric.coordinator;

import static org.junit.jupiter.api.Assertions.*;

import io.github.jorgen0.multifabric.common.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class CoordinatorTest {
    private static final String SECRET = "test-secret";

    private static final class Node implements AutoCloseable {
        final BlockingQueue<Message> inbox = new LinkedBlockingQueue<>();
        final NodeClient client;

        Node(int port, String id, String secret) {
            client = new NodeClient("127.0.0.1", port, id, secret, inbox::add);
            client.start();
        }

        /** Returns the next message of this type and discards any others before it. */
        Message await(MessageType type) throws InterruptedException {
            while (true) {
                Message m = inbox.poll(8, TimeUnit.SECONDS);
                assertNotNull(m, "timed out waiting for " + type);
                if (m.type() == type) return m;
            }
        }

        @Override public void close() { client.close(); }
    }

    /** Checks every 20 ms and gives up after 8 seconds. */
    private static void waitUntil(BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 400 && !condition.getAsBoolean(); i++) Thread.sleep(20);
        assertTrue(condition.getAsBoolean());
    }

    private static Coordinator startCoordinator(int port) throws Exception {
        Coordinator c = new Coordinator("127.0.0.1", port, SECRET);
        c.start();
        return c;
    }

    @Test void chatCrossesServersAndIsNotEchoed() throws Exception {
        try (Coordinator c = startCoordinator(0); Node a = new Node(c.port(), "a", SECRET)) {
            a.await(MessageType.WELCOME);
            try (Node b = new Node(c.port(), "b", SECRET)) {
                assertEquals(List.of("a"), b.await(MessageType.WELCOME).fields());
                assertEquals("b", a.await(MessageType.NODE_JOINED).source());
                assertTrue(a.client.send(MessageType.CHAT, "Jorge", "hello"));
                Message got = b.await(MessageType.CHAT);
                assertEquals("a", got.source());
                assertEquals(List.of("Jorge", "hello"), got.fields());
                b.client.send(MessageType.CHAT, "Friend", "hi");
                // The first chat a sees is b's reply, so its own "hello" was not sent back to it.
                assertEquals("b", a.await(MessageType.CHAT).source());
            }
        }
    }

    @Test void losingOneServerDoesNotBreakTheOthers() throws Exception {
        try (Coordinator c = startCoordinator(0);
             Node a = new Node(c.port(), "a", SECRET);
             Node b = new Node(c.port(), "b", SECRET);
             Node d = new Node(c.port(), "d", SECRET)) {
            a.await(MessageType.WELCOME);
            b.await(MessageType.WELCOME);
            d.await(MessageType.WELCOME);
            b.close();
            assertEquals("b", a.await(MessageType.NODE_LEFT).source());
            a.client.send(MessageType.CHAT, "Jorge", "still here");
            assertEquals("still here", d.await(MessageType.CHAT).fields().get(1));
        }
    }

    @Test void nodesReconnectAfterCoordinatorRestart() throws Exception {
        Coordinator first = startCoordinator(0);
        int port = first.port();
        try (Node a = new Node(port, "a", SECRET); Node b = new Node(port, "b", SECRET)) {
            a.await(MessageType.WELCOME);
            b.await(MessageType.WELCOME);
            first.close();
            waitUntil(() -> !a.client.isConnected() && !b.client.isConnected());
            assertFalse(a.client.send(MessageType.CHAT, "Jorge", "lost"));
            try (Coordinator second = startCoordinator(port)) {
                a.await(MessageType.WELCOME);
                b.await(MessageType.WELCOME);
                a.client.send(MessageType.CHAT, "Jorge", "back");
                assertEquals("back", b.await(MessageType.CHAT).fields().get(1));
            }
        } finally {
            first.close();
        }
    }

    @Test void wrongSecretIsRefused() throws Exception {
        try (Coordinator c = startCoordinator(0); Node bad = new Node(c.port(), "bad", "nope")) {
            Thread.sleep(1000); // long enough to have joined if it were allowed to
            assertFalse(bad.client.isConnected());
            assertTrue(bad.inbox.isEmpty());
        }
    }
}
