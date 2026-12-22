package io.github.jorgen0.multifabric.fabric;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigTest {
    @TempDir
    Path dir;

    private Path write(String text) throws IOException {
        return Files.writeString(dir.resolve("multifabric.properties"), text, StandardCharsets.UTF_8);
    }

    private static String problems(Path file) {
        String message = assertThrows(IllegalArgumentException.class, () -> Config.load(file)).getMessage();
        assertTrue(message.contains(file.toString()), message);
        return message;
    }

    @Test
    void loadsAndTrimsValues() throws IOException {
        Path file = write("coordinator-host= example.org \ncoordinator-port= 1234 \n"
                + "node-id= node_A-1 \nsecret= s\u00e9cret \n");
        assertEquals(new Config("example.org", 1234, "node_A-1", "s\u00e9cret"), Config.load(file));
    }

    @Test
    void ignoresAByteOrderMark() throws IOException {
        Path file = write("\uFEFFcoordinator-port=1234\r\nnode-id=a\r\nsecret=s\r\n");
        assertEquals(new Config("127.0.0.1", 1234, "a", "s"), Config.load(file));
    }

    @Test
    void missingOrBlankHostAndPortMeanTheDefault() throws IOException {
        Config expected = new Config("127.0.0.1", 7420, "a", "s");
        assertEquals(expected, Config.load(write("node-id=a\nsecret=s\n")));
        assertEquals(expected, Config.load(write("coordinator-host= \ncoordinator-port=\nnode-id=a\nsecret=s\n")));
    }

    @Test
    void writesATemplateWhenTheFileIsMissing() throws IOException {
        Path file = dir.resolve("config/sub/multifabric.properties");
        String first = problems(file);
        assertTrue(first.contains("restart"), first);
        String template = Files.readString(file);
        for (String key : new String[] {"coordinator-host", "coordinator-port", "node-id", "secret"}) {
            assertTrue(template.contains("\n" + key + "="), key);
        }
        assertTrue(template.contains("MULTIFABRIC_SECRET"));

        String second = problems(file);
        assertTrue(second.contains("node-id"), second);
        assertTrue(second.contains("secret"), second);
        assertFalse(second.contains("coordinator-port"), second);
    }

    @Test
    void neverOverwritesAnExistingFile() throws IOException {
        for (String text : new String[] {"", "node-id=bad id\r\n", "node-id=a\nsecret=s"}) {
            Path file = write(text);
            byte[] before = Files.readAllBytes(file);
            try {
                Config.load(file);
            } catch (IllegalArgumentException expected) {
                // invalid files must be left alone too
            }
            assertArrayEquals(before, Files.readAllBytes(file));
        }
    }

    @Test
    void listsEveryProblemAtOnceWithoutTheSecret() throws IOException {
        String secret = "hunter2".repeat(10_000);
        String message = problems(write("coordinator-port=0\nnode-id=bad id\nsecret=" + secret));
        assertTrue(message.contains("coordinator-port"), message);
        assertTrue(message.contains("node-id"), message);
        assertTrue(message.contains("secret is too long"), message);
        assertFalse(message.contains("hunter2"));
    }

    @Test
    void checksThePortRange() throws IOException {
        for (String port : new String[] {"0", "65536", "-1", "abc", "99999999999"}) {
            String message = problems(write("coordinator-port=" + port + "\nnode-id=a\nsecret=s\n"));
            assertTrue(message.contains("coordinator-port"), message);
        }
        for (int port : new int[] {1, 65535}) {
            assertEquals(port, Config.load(write("coordinator-port=" + port + "\nnode-id=a\nsecret=s\n")).port());
        }
    }

    @Test
    void checksTheNodeId() throws IOException {
        for (String id : new String[] {"", "a b", "a.b", "\u00e9", "a".repeat(33)}) {
            String message = problems(write("node-id=" + id + "\nsecret=s\n"));
            assertTrue(message.contains("node-id"), message);
        }
        assertEquals("a".repeat(32), Config.load(write("node-id=" + "a".repeat(32) + "\nsecret=s\n")).nodeId());
    }

    @Test
    void rejectsABlankSecret() throws IOException {
        assertTrue(problems(write("node-id=a\nsecret=   \n")).contains("secret"));
    }

    @Test
    void theSecretMustFitInAProtocolField() throws IOException {
        assertEquals(65535, Config.load(write("node-id=a\nsecret=" + "x".repeat(65535))).secret().length());
        assertTrue(problems(write("node-id=a\nsecret=" + "x".repeat(65536))).contains("secret is too long"));
    }

    @Test
    void reportsABadEscapeAgainstTheFile() throws IOException {
        problems(write("node-id=a\nsecret=\\uZZZZ\n"));
    }

    @Test
    void toStringHidesTheSecret() {
        String text = new Config("h", 1, "a", "hunter2").toString();
        assertFalse(text.contains("hunter2"), text);
        assertTrue(text.contains("nodeId=a"), text);
    }
}
