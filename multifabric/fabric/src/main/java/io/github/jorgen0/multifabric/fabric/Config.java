package io.github.jorgen0.multifabric.fabric;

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
    private static final char BYTE_ORDER_MARK = 0xFEFF;

    /**
     * Reads the file, or writes a template there if there is none.
     *
     * @throws IllegalArgumentException if the user has to fill in or fix the file
     */
    public static Config load(Path file) throws IOException {
        if (Files.notExists(file)) {
            writeTemplate(file);
            throw new IllegalArgumentException("Created " + file + ". Fill in node-id and secret, then restart.");
        }
        Properties properties = readProperties(file);
        Config config = new Config(
                value(properties, "coordinator-host", "127.0.0.1"),
                parsePort(value(properties, "coordinator-port", "7420")),
                value(properties, "node-id", ""),
                value(properties, "secret", ""));
        List<String> problems = config.findProblems();
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Fix " + file + ", then restart: " + String.join("; ", problems));
        }
        return config;
    }

    private static void writeTemplate(Path file) throws IOException {
        Path parent = file.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(file, TEMPLATE, StandardOpenOption.CREATE_NEW);
    }

    private static Properties readProperties(Path file) throws IOException {
        Properties properties = new Properties();
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            skipByteOrderMark(in);
            properties.load(in);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage());
        }
        return properties;
    }

    /** Some Windows editors start a file with this mark, which would become part of the first key. */
    private static void skipByteOrderMark(BufferedReader in) throws IOException {
        in.mark(1);
        if (in.read() != BYTE_ORDER_MARK) in.reset();
    }

    /** A missing or blank setting means the fallback. */
    private static String value(Properties properties, String key, String fallback) {
        String value = properties.getProperty(key, "").trim();
        return value.isEmpty() ? fallback : value;
    }

    /** Returns 0, which findProblems() rejects, if the text is not a number. */
    private static int parsePort(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Never quotes a value: a secret pasted on the wrong line would end up in the log. */
    private List<String> findProblems() {
        List<String> problems = new ArrayList<>();
        if (port < 1 || port > 65535) problems.add("coordinator-port must be 1-65535");
        if (!Protocol.isValidNodeId(nodeId)) problems.add("node-id must be 1-32 letters, digits, _ or -");
        if (secret.isBlank()) problems.add("secret is missing");
        else if (!Protocol.fitsInField(secret)) problems.add("secret is too long");
        return problems;
    }

    @Override
    public String toString() {
        return "Config[host=" + host + ", port=" + port + ", nodeId=" + nodeId + ", secret=hidden]";
    }
}
