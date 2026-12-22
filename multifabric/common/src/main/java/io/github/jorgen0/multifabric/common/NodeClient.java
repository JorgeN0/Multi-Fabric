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
    private final BlockingQueue<Message> outbox = new ArrayBlockingQueue<>(1024);
    private volatile boolean running = true;
    private volatile boolean connected;
    private volatile Socket socket;

    public NodeClient(String host, int port, String nodeId, String secret, Consumer<Message> listener) {
        this.host = host;
        this.port = port;
        this.nodeId = nodeId;
        this.secret = secret;
        this.listener = listener;
    }

    public void start() {
        daemon("multifabric-link-" + nodeId, this::connectLoop);
    }

    public boolean isConnected() {
        return connected;
    }

    /** Returns false if the message was dropped. True means queued, not delivered. */
    public boolean send(MessageType type, String... fields) {
        return connected && outbox.offer(Message.of(type, nodeId, fields));
    }

    private void connectLoop() {
        int backoff = 250;
        while (running) {
            try (Socket s = new Socket()) {
                socket = s;
                if (!running) return;
                s.connect(new InetSocketAddress(host, port), 5_000);
                s.setTcpNoDelay(true);
                s.setSoTimeout(TIMEOUT_MS);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
                DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                Protocol.write(out, Message.of(MessageType.HELLO, nodeId, Protocol.VERSION, secret));
                Message reply = Protocol.read(in);
                if (reply.type() != MessageType.WELCOME) {
                    throw new IOException("coordinator refused: " + reply.fields());
                }
                outbox.clear();
                connected = true;
                backoff = 250;
                daemon("multifabric-send-" + nodeId, () -> sendLoop(s, out));
                deliver(reply);
                while (running) {
                    Message m = Protocol.read(in);
                    if (m.type() != MessageType.HEARTBEAT) deliver(m);
                }
            } catch (IOException e) {
                if (running) System.err.println("[multifabric] " + nodeId + " link down: " + e);
            } finally {
                connected = false;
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

    private void sendLoop(Socket s, DataOutputStream out) {
        try {
            while (!s.isClosed()) {
                Message m = outbox.poll(HEARTBEAT_MS, TimeUnit.MILLISECONDS);
                // An old connection's sender must not write a message meant for the new one.
                if (s.isClosed()) {
                    if (m != null) outbox.offer(m);
                    return;
                }
                Protocol.write(out, m != null ? m : Message.of(MessageType.HEARTBEAT, nodeId));
            }
        } catch (IOException | InterruptedException e) {
            closeQuietly(s);
        }
    }

    private void deliver(Message m) {
        try {
            listener.accept(m);
        } catch (RuntimeException e) {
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
