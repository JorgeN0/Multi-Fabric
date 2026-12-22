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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Relays messages between nodes and tracks which nodes are online.
 *
 * Threads: one accepts connections, and each connection has a reader and a writer.
 * Sending only queues a message for the writer, so nothing waits on the network while
 * holding the lock.
 */
public final class Coordinator implements AutoCloseable {
    private static final int ACCEPT_BACKLOG = 50;
    private static final int OUTBOX_SIZE = 4096;

    private final ServerSocket serverSocket;
    private final String secret;
    /** Guarded by "this", so every node sees joins, leaves and messages in one order. */
    private final Map<String, Connection> nodes = new HashMap<>();

    public Coordinator(String bind, int port, String secret) throws IOException {
        if (secret == null || secret.isBlank()) throw new IllegalArgumentException("a secret is required");
        this.secret = secret;
        this.serverSocket = new ServerSocket(port, ACCEPT_BACKLOG, InetAddress.getByName(bind));
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public void start() {
        startDaemon("accept", this::acceptLoop);
    }

    @Override
    public void close() throws IOException {
        serverSocket.close();
        synchronized (this) {
            for (Connection node : nodes.values()) node.close();
        }
    }

    private void acceptLoop() {
        while (!serverSocket.isClosed()) {
            try {
                Socket socket = serverSocket.accept();
                startDaemon("node-read", () -> new Connection(socket).run());
            } catch (IOException e) {
                if (!serverSocket.isClosed()) System.err.println("accept failed: " + e);
            }
        }
    }

    private synchronized void join(Connection newcomer) {
        // This node was still saying hello when close() ran, so close() did not see it.
        if (serverSocket.isClosed()) {
            newcomer.close();
            return;
        }
        // The newest connection wins: after a network drop, the old one may look alive for a while.
        Connection old = nodes.remove(newcomer.nodeId);
        if (old != null) {
            old.close();
            broadcast(Message.of(MessageType.NODE_LEFT, newcomer.nodeId));
        }
        List<String> alreadyOnline = List.copyOf(nodes.keySet());
        newcomer.send(new Message(MessageType.WELCOME, "coordinator", alreadyOnline));
        // Announced before it is added, so it is not told about itself.
        broadcast(Message.of(MessageType.NODE_JOINED, newcomer.nodeId));
        nodes.put(newcomer.nodeId, newcomer);
        System.out.println("node online: " + newcomer.nodeId);
    }

    private synchronized void relay(Connection sender, Message message) throws IOException {
        Message relayed = message.withSource(sender.nodeId);
        // Setting the source can make the message longer than what the node sent. If it is now too
        // long, every receiver's writer would fail, so drop the sender instead.
        if (!Protocol.fits(relayed)) throw new IOException("message too large to relay: " + message.type());
        if (nodes.get(sender.nodeId) != sender) return; // replaced by a newer connection
        for (Connection node : nodes.values()) {
            if (node != sender) node.send(relayed);
        }
    }

    private synchronized void leave(Connection leaver) {
        // Does nothing if it never joined, or if a newer connection has taken its place.
        if (leaver.nodeId != null && nodes.remove(leaver.nodeId, leaver)) {
            broadcast(Message.of(MessageType.NODE_LEFT, leaver.nodeId));
            System.out.println("node offline: " + leaver.nodeId);
        }
    }

    /** Call only while holding the lock. */
    private void broadcast(Message message) {
        for (Connection node : nodes.values()) node.send(message);
    }

    private static Thread startDaemon(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /** One node's socket. run() is its reader thread. */
    private final class Connection {
        private final Socket socket;
        private final BlockingQueue<Message> outbox = new ArrayBlockingQueue<>(OUTBOX_SIZE);
        /** Null until the node's hello is accepted. */
        private String nodeId;

        Connection(Socket socket) {
            this.socket = socket;
        }

        void run() {
            Thread writer = null;
            try (socket) {
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(Protocol.READ_TIMEOUT_MS);
                DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

                Message hello = Protocol.read(in);
                String problem = findProblem(hello);
                if (problem != null) {
                    Protocol.write(out, Message.of(MessageType.REJECT, "coordinator", problem));
                    return;
                }
                nodeId = hello.source();
                writer = startDaemon("node-write-" + nodeId, () -> writeLoop(out));
                join(this);
                readLoop(in);
            } catch (IOException e) {
                System.err.println("connection " + nodeId + " closed: " + e);
            } finally {
                leave(this);
                if (writer != null) writer.interrupt();
            }
        }

        /** Returns why this node may not join, or null if it may. */
        private String findProblem(Message hello) {
            if (hello.type() != MessageType.HELLO || hello.fields().size() != 2) return "expected HELLO";
            String version = hello.fields().get(0);
            String givenSecret = hello.fields().get(1);
            if (!version.equals(Protocol.VERSION)) return "protocol version mismatch";
            if (!isSecret(givenSecret)) return "wrong secret";
            if (!Protocol.isValidNodeId(hello.source())) return "bad node id";
            return null;
        }

        /** isEqual() takes the same time wherever the texts differ, so timing gives nothing away. */
        private boolean isSecret(String given) {
            return MessageDigest.isEqual(
                    given.getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8));
        }

        /** Ends only by throwing: the connection broke, or the node sent something it may not. */
        private void readLoop(DataInputStream in) throws IOException {
            while (true) {
                Message message = Protocol.read(in);
                switch (message.type()) {
                    case HEARTBEAT -> send(message);
                    case CHAT, PLAYER_JOIN, PLAYER_LEAVE -> relay(this, message);
                    default -> throw new IOException("node may not send " + message.type());
                }
            }
        }

        private void writeLoop(DataOutputStream out) {
            try {
                while (true) Protocol.write(out, outbox.take());
            } catch (IOException | InterruptedException e) {
                close();
            }
        }

        /** Never blocks. A node too slow to keep up is dropped so it cannot stall the others. */
        void send(Message message) {
            if (!outbox.offer(message)) close();
        }

        /** Only closes the socket. That makes the read in run() fail, and run() then cleans up. */
        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // already closing
            }
        }
    }
}
