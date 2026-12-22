package io.github.jorgen0.multifabric.coordinator;

import io.github.jorgen0.multifabric.common.Message;
import io.github.jorgen0.multifabric.common.MessageType;
import io.github.jorgen0.multifabric.common.Protocol;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/** Relays messages between nodes and tracks which nodes are online. */
public final class Coordinator implements AutoCloseable {
    private static final int TIMEOUT_MS = 10_000;
    private static final int OUTBOX_SIZE = 4096;

    private final ServerSocket server;
    private final String secret;
    /** Guarded by "this", so every node sees joins, leaves and messages in one order. */
    private final Map<String, Connection> nodes = new HashMap<>();

    public Coordinator(String bind, int port, String secret) throws IOException {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("a secret is required");
        this.secret = secret;
        this.server = new ServerSocket(port, 50, InetAddress.getByName(bind));
    }

    public int port() {
        return server.getLocalPort();
    }

    public void start() {
        daemon("accept", () -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    daemon("node-read", () -> new Connection(s).run());
                } catch (IOException e) {
                    if (!server.isClosed()) System.err.println("accept failed: " + e);
                }
            }
        });
    }

    private synchronized void join(Connection c) {
        // It was still saying hello when close() ran, so close() did not see it.
        if (server.isClosed()) {
            c.close();
            return;
        }
        // The newest connection wins: after a network drop, the old one may look alive for a while.
        Connection old = nodes.remove(c.nodeId);
        if (old != null) {
            old.close();
            broadcast(Message.of(MessageType.NODE_LEFT, c.nodeId));
        }
        List<String> online = new ArrayList<>(nodes.keySet());
        c.send(new Message(MessageType.WELCOME, "coordinator", online));
        broadcast(Message.of(MessageType.NODE_JOINED, c.nodeId));
        nodes.put(c.nodeId, c);
        System.out.println("node online: " + c.nodeId);
    }

    private synchronized void leave(Connection c) {
        if (c.nodeId != null && nodes.remove(c.nodeId, c)) {
            broadcast(Message.of(MessageType.NODE_LEFT, c.nodeId));
            System.out.println("node offline: " + c.nodeId);
        }
    }

    private synchronized void relay(Connection from, Message m) throws IOException {
        Message relayed = m.withSource(from.nodeId);
        // The node id can push a large message over the limit, which would break every receiver's writer.
        if (!Protocol.fits(relayed)) throw new IOException("message too large to relay: " + m.type());
        if (nodes.get(from.nodeId) != from) return;
        for (Connection c : nodes.values()) if (c != from) c.send(relayed);
    }

    private void broadcast(Message m) {
        for (Connection c : nodes.values()) c.send(m);
    }

    @Override
    public void close() throws IOException {
        server.close();
        synchronized (this) {
            for (Connection c : nodes.values()) c.close();
        }
    }

    private static void daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    private final class Connection {
        private final Socket socket;
        private final BlockingQueue<Message> outbox = new ArrayBlockingQueue<>(OUTBOX_SIZE);
        private String nodeId;

        Connection(Socket socket) {
            this.socket = socket;
        }

        void run() {
            Thread writer = null;
            try (socket) {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(TIMEOUT_MS);
                DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                Message hello = Protocol.read(in);
                String problem = check(hello);
                if (problem != null) {
                    Protocol.write(out, Message.of(MessageType.REJECT, "coordinator", problem));
                    return;
                }
                nodeId = hello.source();
                writer = new Thread(() -> writeLoop(out), "node-write-" + nodeId);
                writer.setDaemon(true);
                writer.start();
                join(this);
                while (true) {
                    Message m = Protocol.read(in);
                    switch (m.type()) {
                        case HEARTBEAT -> send(m);
                        case CHAT, PLAYER_JOIN, PLAYER_LEAVE -> relay(this, m);
                        default -> throw new IOException("node may not send " + m.type());
                    }
                }
            } catch (IOException e) {
                System.err.println("connection " + nodeId + " closed: " + e);
            } finally {
                leave(this);
                if (writer != null) writer.interrupt();
            }
        }

        private String check(Message hello) {
            if (hello.type() != MessageType.HELLO || hello.fields().size() != 2) return "expected HELLO";
            if (!hello.fields().get(0).equals(Protocol.VERSION)) return "protocol version mismatch";
            byte[] given = hello.fields().get(1).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(given, secret.getBytes(StandardCharsets.UTF_8))) return "wrong secret";
            if (!hello.source().matches("[A-Za-z0-9_-]{1,32}")) return "bad node id";
            return null;
        }

        /** Never blocks. A node too slow to keep up is dropped so it cannot stall the others. */
        void send(Message m) {
            if (!outbox.offer(m)) close();
        }

        private void writeLoop(DataOutputStream out) {
            try {
                while (true) Protocol.write(out, outbox.take());
            } catch (IOException | InterruptedException e) {
                close();
            }
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // already closing
            }
        }
    }
}
