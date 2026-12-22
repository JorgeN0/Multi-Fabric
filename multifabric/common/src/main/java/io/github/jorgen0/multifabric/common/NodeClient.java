package io.github.jorgen0.multifabric.common;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * A server's link to the coordinator. It reconnects by itself.
 *
 * send() never blocks, so it is safe on Minecraft's main thread. The listener runs on
 * a network thread: the mod must hop to the main thread (server.execute) before
 * touching the game.
 *
 * Threads: one link thread connects, reads and calls the listener for as long as the
 * client runs. Each connection also gets its own sender thread.
 */
public final class NodeClient implements AutoCloseable {
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int FIRST_RETRY_MS = 250;
    private static final int MAX_RETRY_MS = 10_000;
    private static final int OUTBOX_SIZE = 1024;

    private final String host;
    private final int port;
    private final String nodeId;
    private final String secret;
    private final Consumer<Message> listener;
    private final int heartbeatMs;

    private volatile boolean running = true;
    /** Kept so that close() can close it, which ends a connect or read that is waiting. */
    private volatile Socket currentSocket;
    /**
     * Messages waiting to be sent, or null while disconnected. Each connection gets a new
     * one, so a sender left over from the last connection cannot take messages from it.
     */
    private volatile BlockingQueue<Message> currentOutbox;

    public NodeClient(String host, int port, String nodeId, String secret, Consumer<Message> listener) {
        this(host, port, nodeId, secret, listener, Protocol.HEARTBEAT_MS);
    }

    /** Lets tests choose the heartbeat: short to see several, long to keep them out of the way. */
    NodeClient(String host, int port, String nodeId, String secret, Consumer<Message> listener,
               int heartbeatMs) {
        this.host = host;
        this.port = port;
        this.nodeId = nodeId;
        this.secret = secret;
        this.listener = listener;
        this.heartbeatMs = heartbeatMs;
    }

    public void start() {
        startDaemon("multifabric-link-" + nodeId, this::connectLoop);
    }

    public boolean isConnected() {
        return currentOutbox != null;
    }

    /**
     * Returns false if the message was dropped: not connected, the queue is full, or it is
     * too large for the protocol. True means queued, not delivered: whatever is still queued
     * when the connection breaks is lost.
     */
    public boolean send(MessageType type, String... fields) {
        BlockingQueue<Message> outbox = currentOutbox; // read once: the link thread may clear it
        if (outbox == null) return false;
        Message message = Message.of(type, nodeId, fields);
        return Protocol.fits(message) && outbox.offer(message);
    }

    @Override
    public void close() {
        running = false;
        Socket socket = currentSocket;
        if (socket != null) closeQuietly(socket);
    }

    private void connectLoop() {
        int retryDelayMs = FIRST_RETRY_MS;
        while (running) {
            try (Socket socket = new Socket()) {
                currentSocket = socket;
                if (!running) return; // close() may have run before it could see this socket
                socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(Protocol.READ_TIMEOUT_MS);
                DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));

                Message welcome = logIn(in, out);
                retryDelayMs = FIRST_RETRY_MS;
                startSender(socket, out);
                deliver(welcome);
                receiveLoop(in);
            } catch (IOException e) {
                if (running) System.err.println("[multifabric] " + nodeId + " link down: " + e);
            } finally {
                currentOutbox = null;
            }
            if (!running) return;
            try {
                Thread.sleep(retryDelayMs);
            } catch (InterruptedException e) {
                return;
            }
            retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
        }
    }

    private Message logIn(DataInputStream in, DataOutputStream out) throws IOException {
        Protocol.write(out, Message.of(MessageType.HELLO, nodeId, Protocol.VERSION, secret));
        Message reply = Protocol.read(in);
        if (reply.type() != MessageType.WELCOME) {
            throw new IOException("coordinator refused: " + reply.fields());
        }
        return reply;
    }

    private void startSender(Socket socket, DataOutputStream out) {
        BlockingQueue<Message> outbox = new ArrayBlockingQueue<>(OUTBOX_SIZE);
        currentOutbox = outbox;
        startDaemon("multifabric-send-" + nodeId, () -> sendLoop(socket, out, outbox));
    }

    private void receiveLoop(DataInputStream in) throws IOException {
        while (running) {
            Message message = Protocol.read(in);
            // An echoed heartbeat has done its job by arriving: it kept the read from timing out.
            if (message.type() != MessageType.HEARTBEAT) deliver(message);
        }
    }

    private void deliver(Message message) {
        try {
            listener.accept(message);
        } catch (RuntimeException | Error e) {
            // An Error too: one that escaped would end the link thread for good.
            System.err.println("[multifabric] listener failed on " + message.type() + ": " + e);
        }
    }

    /** Once the socket is closed, this ends at the next heartbeat at the latest. */
    private void sendLoop(Socket socket, DataOutputStream out, BlockingQueue<Message> outbox) {
        long interval = TimeUnit.MILLISECONDS.toNanos(heartbeatMs);
        long nextHeartbeat = System.nanoTime() + interval;
        try {
            while (!socket.isClosed()) {
                Message message = outbox.poll(nextHeartbeat - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (message != null) Protocol.write(out, message);
                // Even when busy: the echo may be the only thing we receive before the read times out.
                if (nextHeartbeat - System.nanoTime() <= 0) {
                    Protocol.write(out, Message.of(MessageType.HEARTBEAT, nodeId));
                    nextHeartbeat = System.nanoTime() + interval;
                }
            }
        } catch (IOException | InterruptedException e) {
            closeQuietly(socket); // makes the link thread's read fail, so it reconnects
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closing
        }
    }

    private static void startDaemon(String name, Runnable task) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }
}
