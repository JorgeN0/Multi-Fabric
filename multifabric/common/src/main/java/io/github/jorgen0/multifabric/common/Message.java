package io.github.jorgen0.multifabric.common;

import java.util.List;

/**
 * One message between a node and the coordinator. MessageType lists the fields of each type.
 *
 * source is the node the message came from, or the node it is about for NODE_JOINED and
 * NODE_LEFT. WELCOME and REJECT use "coordinator". When relaying, the coordinator always
 * sets it, so a node cannot pose as another.
 */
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
