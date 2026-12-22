package io.github.jorgen0.multifabric.fabric;

import io.github.jorgen0.multifabric.common.Message;
import io.github.jorgen0.multifabric.common.MessageType;
import io.github.jorgen0.multifabric.common.Protocol;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/** The mod's settings, read from a properties file. */
public record Config(String host, int port, String nodeId, String secret) {
    private static final String TEMPLATE = """
            # MultiFabric settings. Restart the server after editing.
            # A backslash in a value must be written twice.
            coordinator-host=127.0.0.1
            coordinator-port=7420
            # Each server needs its own node-id: 1-32 letters, digits, _ or -
            node-id=
            # Must match MULTIFABRIC_SECRET on the coordinator.
            secret=
            """;

    /**
     * Reads the file, or writes a template there if there is none.
     *
     * @throws IllegalArgumentException if the user has to fill in or fix the file
     */
    public static Config load(Path file) throws IOException {
        if (Files.notExists(file)) {
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(file, TEMPLATE, StandardOpenOption.CREATE_NEW);
            throw new IllegalArgumentException("Created " + file + ". Fill in node-id and secret, then restart.");
        }
        Properties p = new Properties();
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            // Some Windows editors add a byte order mark, which would become part of the first key.
            in.mark(1);
            if (in.read() != 0xFEFF) in.reset();
            p.load(in);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage());
        }

        // Problems never quote a value: a secret pasted on the wrong line would end up in the log.
        List<String> problems = new ArrayList<>();
        String host = value(p, "coordinator-host", "127.0.0.1");
        int port = 0;
        try {
            port = Integer.parseInt(value(p, "coordinator-port", "7420"));
        } catch (NumberFormatException ignored) {
            // reported by the range check
        }
        if (port < 1 || port > 65535) problems.add("coordinator-port must be 1-65535");
        String nodeId = value(p, "node-id", "");
        if (!nodeId.matches("[A-Za-z0-9_-]{1,32}")) problems.add("node-id must be 1-32 letters, digits, _ or -");
        String secret = value(p, "secret", "");
        if (secret.isBlank()) {
            problems.add("secret is missing");
        } else if (!Protocol.fits(Message.of(MessageType.HELLO, "", secret))) {
            problems.add("secret is too long");
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Fix " + file + ", then restart: " + String.join("; ", problems));
        }
        return new Config(host, port, nodeId, secret);
    }

    private static String value(Properties p, String key, String fallback) {
        String value = p.getProperty(key, "").trim();
        return value.isEmpty() ? fallback : value;
    }

    @Override
    public String toString() {
        return "Config[host=" + host + ", port=" + port + ", nodeId=" + nodeId + ", secret=hidden]";
    }
}
