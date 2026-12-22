package io.github.jorgen0.multifabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class NodeClientTest {
    private final BlockingQueue<Message> welcomes = new LinkedBlockingQueue<>();
    private final BlockingQueue<Message> chats = new LinkedBlockingQueue<>();
    private ServerSocket server;
    private NodeClient client;

    /** One accepted link on the fake coordinator. */
    private record Link(Socket socket, DataInputStream in) {}

    private void start(int heartbeatMs) throws IOException {
        server = new ServerSocket(0);
        server.setSoTimeout(5_000);
        client = new NodeClient("localhost", server.getLocalPort(), "n", "secret", m -> {
            if (m.type() == MessageType.WELCOME) welcomes.add(m);
            if (m.type() == MessageType.CHAT) {
                chats.add(m);
                throw new AssertionError("listener bug");
            }
        }, heartbeatMs, 10_000);
        client.start();
    }

    private Link accept() throws Exception {
        Socket s = server.accept();
        s.setSoTimeout(5_000);
        DataInputStream in = new DataInputStream(s.getInputStream());
        assertEquals(MessageType.HELLO, Protocol.read(in).type());
        Protocol.write(new DataOutputStream(s.getOutputStream()), Message.of(MessageType.WELCOME, "c"));
        assertNotNull(welcomes.poll(5, TimeUnit.SECONDS));
        return new Link(s, in);
    }

    @AfterEach
    void stop() throws IOException {
        client.close();
        server.close();
    }

    @Test
    void sendsHeartbeatsWhileBusy() throws Exception {
        start(200);
        Link link = accept();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        while (System.nanoTime() < end) {
            client.send(MessageType.CHAT, "busy");
            Thread.sleep(20);
        }
        client.send(MessageType.CHAT, "end");
        int heartbeats = 0;
        for (Message m = Protocol.read(link.in); !m.fields().contains("end"); m = Protocol.read(link.in)) {
            if (m.type() == MessageType.HEARTBEAT) heartbeats++;
        }
        assertTrue(heartbeats >= 3, "heartbeats while busy: " + heartbeats);
    }

    @Test
    void reconnectKeepsEveryMessageInOrder() throws Exception {
        start(5_000);
        Link link = accept();
        for (int round = 0; round < 10; round++) {
            Thread.sleep(50); // let the sender start waiting on its outbox
            link.socket.close();
            link = accept();
            for (int i = 0; i < 500; i++) assertTrue(client.send(MessageType.CHAT, "" + i));
            for (int i = 0; i < 500; i++) {
                assertEquals("" + i, Protocol.read(link.in).fields().get(0), "round " + round);
            }
        }
    }

    @Test
    void listenerErrorKeepsLink() throws Exception {
        start(5_000);
        DataOutputStream out = new DataOutputStream(accept().socket.getOutputStream());
        for (int i = 0; i < 2; i++) {
            Protocol.write(out, Message.of(MessageType.CHAT, "c", "" + i));
            assertNotNull(chats.poll(5, TimeUnit.SECONDS), "message " + i);
        }
    }

    @Test
    void refusesOversizedMessageAndKeepsLink() throws Exception {
        start(5_000);
        Link link = accept();
        assertFalse(client.send(MessageType.CHAT, "a".repeat(65_536)));
        assertTrue(client.send(MessageType.CHAT, "ok"));
        assertEquals("ok", Protocol.read(link.in).fields().get(0));
    }
}
