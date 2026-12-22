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
    private ServerSocket coordinator;
    private NodeClient client;

    /** The fake coordinator's end of one connection. */
    private record Link(Socket socket, DataInputStream in) {}

    private void startClient(int heartbeatMs) throws IOException {
        coordinator = new ServerSocket(0);
        coordinator.setSoTimeout(5_000);
        client = new NodeClient("localhost", coordinator.getLocalPort(), "n", "secret", this::listen, heartbeatMs);
        client.start();
    }

    /** Every chat makes the listener fail. listenerErrorKeepsLink depends on that. */
    private void listen(Message message) {
        if (message.type() == MessageType.WELCOME) welcomes.add(message);
        if (message.type() == MessageType.CHAT) {
            chats.add(message);
            throw new AssertionError("listener bug");
        }
    }

    /** Waits for the client to connect and lets it in. */
    private Link acceptClient() throws Exception {
        Socket socket = coordinator.accept();
        socket.setSoTimeout(5_000);
        DataInputStream in = new DataInputStream(socket.getInputStream());
        assertEquals(MessageType.HELLO, Protocol.read(in).type());
        Protocol.write(new DataOutputStream(socket.getOutputStream()), Message.of(MessageType.WELCOME, "c"));
        assertNotNull(welcomes.poll(5, TimeUnit.SECONDS));
        return new Link(socket, in);
    }

    @AfterEach
    void stop() throws IOException {
        client.close();
        coordinator.close();
    }

    @Test
    void sendsHeartbeatsWhileBusy() throws Exception {
        startClient(200);
        Link link = acceptClient();
        // One second of chat with no pause as long as a heartbeat.
        for (int i = 0; i < 50; i++) {
            client.send(MessageType.CHAT, "busy");
            Thread.sleep(20);
        }
        client.send(MessageType.CHAT, "end");

        int heartbeats = 0;
        Message message = Protocol.read(link.in);
        while (!message.fields().contains("end")) {
            if (message.type() == MessageType.HEARTBEAT) heartbeats++;
            message = Protocol.read(link.in);
        }
        assertTrue(heartbeats >= 3, "heartbeats while busy: " + heartbeats);
    }

    @Test
    void newConnectionGetsEveryMessageInOrder() throws Exception {
        startClient(5_000);
        Link link = acceptClient();
        for (int round = 0; round < 10; round++) {
            Thread.sleep(50); // let the old sender wait on its outbox: it must not take the new link's messages
            link.socket.close();
            link = acceptClient();
            for (int i = 0; i < 500; i++) assertTrue(client.send(MessageType.CHAT, "" + i));
            for (int i = 0; i < 500; i++) {
                assertEquals("" + i, Protocol.read(link.in).fields().get(0), "round " + round);
            }
        }
    }

    @Test
    void listenerErrorKeepsLink() throws Exception {
        startClient(5_000);
        DataOutputStream out = new DataOutputStream(acceptClient().socket.getOutputStream());
        for (int i = 0; i < 2; i++) {
            Protocol.write(out, Message.of(MessageType.CHAT, "c", "" + i));
            assertNotNull(chats.poll(5, TimeUnit.SECONDS), "message " + i);
        }
    }

    @Test
    void refusesOversizedMessageAndKeepsLink() throws Exception {
        startClient(5_000);
        Link link = acceptClient();
        assertFalse(client.send(MessageType.CHAT, "a".repeat(65_536)));
        assertTrue(client.send(MessageType.CHAT, "ok"));
        assertEquals("ok", Protocol.read(link.in).fields().get(0));
    }
}
