package io.github.jorgen0.multifabric.common;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * TCP is a byte stream with no message boundaries, so each message is sent as a
 * 4-byte length followed by that many bytes.
 */
public final class Protocol {
    public static final String VERSION = "1";
    public static final int MAX_FRAME = 1 << 20;
    private static final MessageType[] TYPES = MessageType.values();

    private Protocol() {}

    public static void write(DataOutputStream out, Message m) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream body = new DataOutputStream(bytes);
        body.writeByte(m.type().ordinal());
        body.writeUTF(m.source());
        body.writeShort(m.fields().size());
        for (String f : m.fields()) body.writeUTF(f);
        if (bytes.size() > MAX_FRAME) throw new IOException("message too large: " + bytes.size());
        out.writeInt(bytes.size());
        bytes.writeTo(out);
        out.flush();
    }

    public static Message read(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 1 || length > MAX_FRAME) throw new IOException("bad frame length: " + length);
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        DataInputStream body = new DataInputStream(new ByteArrayInputStream(bytes));
        int type = body.readUnsignedByte();
        if (type >= TYPES.length) throw new IOException("unknown message type: " + type);
        String source = body.readUTF();
        int count = body.readUnsignedShort();
        List<String> fields = new ArrayList<>();
        for (int i = 0; i < count; i++) fields.add(body.readUTF());
        return new Message(TYPES[type], source, fields);
    }
}
