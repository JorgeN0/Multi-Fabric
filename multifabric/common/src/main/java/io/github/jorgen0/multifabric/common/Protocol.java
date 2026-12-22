package io.github.jorgen0.multifabric.common;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The rules nodes and the coordinator share.
 *
 * TCP is a byte stream with no message boundaries, so each message is sent as a frame:
 * a 4-byte length followed by that many bytes.
 */
public final class Protocol {
    public static final String VERSION = "1";
    public static final int MAX_FRAME = 1 << 20;

    /** How often a node sends a heartbeat. The coordinator echoes each one. */
    public static final int HEARTBEAT_MS = 3_000;
    /** Both ends drop a link that stays silent this long, so keep it well above HEARTBEAT_MS. */
    public static final int READ_TIMEOUT_MS = 10_000;

    /** The field count and the length of each string are sent as unsigned shorts. */
    private static final int MAX_UNSIGNED_SHORT = 0xFFFF;
    private static final MessageType[] TYPES = MessageType.values();

    private Protocol() {}

    public static void write(DataOutputStream out, Message message) throws IOException {
        if (!fits(message)) throw new IOException("message too large: " + message.type());
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        DataOutputStream body = new DataOutputStream(frame);
        body.writeByte(message.type().ordinal());
        body.writeUTF(message.source());
        body.writeShort(message.fields().size());
        for (String field : message.fields()) body.writeUTF(field);
        out.writeInt(frame.size());
        frame.writeTo(out);
        out.flush();
    }

    public static Message read(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 1 || length > MAX_FRAME) throw new IOException("bad frame length: " + length);
        byte[] frame = new byte[length];
        in.readFully(frame);
        DataInputStream body = new DataInputStream(new ByteArrayInputStream(frame));
        int type = body.readUnsignedByte();
        if (type >= TYPES.length) throw new IOException("unknown message type: " + type);
        String source = body.readUTF();
        int fieldCount = body.readUnsignedShort();
        List<String> fields = new ArrayList<>();
        for (int i = 0; i < fieldCount; i++) fields.add(body.readUTF());
        return new Message(TYPES[type], source, fields);
    }

    /** True if write() will accept this message. */
    public static boolean fits(Message message) {
        return message.fields().size() <= MAX_UNSIGNED_SHORT
                && fitsInField(message.source())
                && message.fields().stream().allMatch(Protocol::fitsInField)
                && frameLength(message) <= MAX_FRAME;
    }

    /** True if the text is short enough to be one field of a message. */
    public static boolean fitsInField(String text) {
        return utfLength(text) <= MAX_UNSIGNED_SHORT;
    }

    /** Node ids are 1-32 letters, digits, _ or -. */
    public static boolean isValidNodeId(String id) {
        return id.matches("[A-Za-z0-9_-]{1,32}");
    }

    /** The size of the frame write() builds, added up in the order it writes the parts. */
    private static long frameLength(Message message) {
        long length = Byte.BYTES; // type
        length += Short.BYTES + utfLength(message.source());
        length += Short.BYTES; // field count
        for (String field : message.fields()) length += Short.BYTES + utfLength(field);
        return length;
    }

    /** The bytes writeUTF needs for the text itself, without the short it puts in front. */
    private static long utfLength(String text) {
        long length = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 1 && c <= 0x7F) length += 1;
            else if (c <= 0x7FF) length += 2; // NUL lands here too: writeUTF never writes a zero byte
            else length += 3;
        }
        return length;
    }
}
