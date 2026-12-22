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
    private static final int MAX_SHORT = 0xFFFF;
    private static final MessageType[] TYPES = MessageType.values();

    private Protocol() {}

    /** True if write() will accept this message. */
    public static boolean fits(Message m) {
        if (m.fields().size() > MAX_SHORT || utfLength(m.source()) > MAX_SHORT) return false;
        long size = 1 + 2 + utfLength(m.source()) + 2;
        for (String f : m.fields()) {
            long length = utfLength(f);
            if (length > MAX_SHORT) return false;
            size += 2 + length;
        }
        return size <= MAX_FRAME;
    }

    /** Bytes writeUTF uses for the text itself; it stores the length in two bytes. */
    private static long utfLength(String s) {
        long length = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            length += c >= 1 && c <= 0x7F ? 1 : c <= 0x7FF ? 2 : 3;
        }
        return length;
    }

    public static void write(DataOutputStream out, Message m) throws IOException {
        if (!fits(m)) throw new IOException("message too large: " + m.type());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream body = new DataOutputStream(bytes);
        body.writeByte(m.type().ordinal());
        body.writeUTF(m.source());
        body.writeShort(m.fields().size());
        for (String f : m.fields()) body.writeUTF(f);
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
