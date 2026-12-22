package io.github.jorgen0.multifabric.common;

import java.util.List;

/** source is always set by the coordinator when relaying, so a node cannot pose as another. */
public record Message(MessageType type, String source, List<String> fields) {
    public Message {
        fields = List.copyOf(fields);
    }

    public static Message of(MessageType type, String source, String... fields) {
        return new Message(type, source, List.of(fields));
    }

    public Message withSource(String newSource) {
        return new Message(type, newSource, fields);
    }
}
