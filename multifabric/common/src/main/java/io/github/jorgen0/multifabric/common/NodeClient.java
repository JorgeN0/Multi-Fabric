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
 */
public final class NodeClient implements AutoCloseable {
    private static final int HEARTBEAT_MS = 3_000;
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_BACKOFF_MS = 10_000;

    private final String host;
    private final int port;
    private final String nodeId;
    private final String secret;
    private final Consumer<Message> listener;
    private final int heartbeatMs;
    private final int timeoutMs;
    private volatile boolean running = true;
    /** The current connection's queue, or null while disconnected. */
    private volatile BlockingQueue<Message> outbox;
    private volatile Socket socket;

    public NodeClient(String host, int port, String nodeId, String secret, Consumer<Message> listener) {
        this(host, port, nodeId, secret, listener, HEARTBEAT_MS, TIMEOUT_MS);
    }

    NodeClient(String host, int port, String nodeId, String secret, Consumer<Message> listener,
               int heartbeatMs, int timeoutMs) {
        this.host = host;
        this.port = port;
        this.nodeId = nodeId;
        this.secret = secret;
        this.listener = listener;
        this.heartbeatMs = heartbeatMs;
        this.timeoutMs = timeoutMs;
    }

    public void start() {
        daemon("multifabric-link-" + nodeId, this::connectLoop);
    }

    public boolean isConnected() {
        return outbox != null;
    }

    /**
     * Returns false if the message was dropped: not connected, the queue is full, or it is
     * too large for the protocol. True means queued, not delivered.
     */
    public boolean send(MessageType type, String... fields) {
        BlockingQueue<Message> queue = outbox;
        if (queue == null) return false;
        Message m = Message.of(type, nodeId, fields);
        return Protocol.fits(m) && queue.offer(m);
    }

    private void connectLoop() {
        int backoff = 250;
        while (running) {
            try (Socket s = new Socket()) {
                socket = s;
                if (!running) return;
                s.connect(new InetSocketAddress(host, port), 5_000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(timeoutMs);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                Protocol.write(out, Message.of(MessageType.HELLO, nodeId, Protocol.VERSION, secret));
                Message reply = Protocol.read(in);
                if (reply.type() != MessageType.WELCOME) {
                    throw new IOException("coordinator refused: " + reply.fields());
                }
                BlockingQueue<Message> queue = new ArrayBlockingQueue<>(1024);
                outbox = queue;
                backoff = 250;
                daemon("multifabric-send-" + nodeId, () -> sendLoop(s, out, queue));
                deliver(reply);
                while (running) {
                    Message m = Protocol.read(in);
                    if (m.type() != MessageType.HEARTBEAT) deliver(m);
                }
            } catch (IOException e) {
                if (running) System.err.println("[multifabric] " + nodeId + " link down: " + e);
            } finally {
                outbox = null;
            }
            if (!running) return;
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException e) {
                return;
            }
            backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
        }
    }

    private void sendLoop(Socket s, DataOutputStream out, BlockingQueue<Message> queue) {
        long interval = TimeUnit.MILLISECONDS.toNanos(heartbeatMs);
        long nextHeartbeat = System.nanoTime() + interval;
        try {
            while (!s.isClosed()) {
                Message m = queue.poll(nextHeartbeat - System.nanoTime(), TimeUnit.NANOSECONDS);
                if (m != null) Protocol.write(out, m);
                // On a timer, not only when idle: the coordinator's replies keep our read alive.
                if (System.nanoTime() - nextHeartbeat >= 0) {
                    Protocol.write(out, Message.of(MessageType.HEARTBEAT, nodeId));
                    nextHeartbeat = System.nanoTime() + interval;
                }
            }
        } catch (IOException | InterruptedException e) {
            closeQuietly(s);
        }
    }

    private void deliver(Message m) {
        try {
            listener.accept(m);
        } catch (RuntimeException | Error e) {
            // An Error too: one that escaped would end the reconnect thread for good.
            System.err.println("[multifabric] listener failed on " + m.type() + ": " + e);
        }
    }

    @Override
    public void close() {
        running = false;
        Socket s = socket;
        if (s != null) closeQuietly(s);
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closing
        }
    }

    private static void daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }
}
