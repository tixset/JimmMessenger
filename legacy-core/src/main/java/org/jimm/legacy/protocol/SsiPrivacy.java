package org.jimm.legacy.protocol;

import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

public final class SsiPrivacy {
    public enum Mode {
        EVERYONE(1, "Visible for All"),
        PERMIT_LIST(3, "Visible only for Visible List"),
        DENY_LIST(4, "Visible for All except Invisible List"),
        CONTACTS(5, "Visible only for Contact List"),
        NOBODY(2, "Invisible for All");

        public static final Mode DEFAULT = DENY_LIST;

        private final int code;
        private final String label;

        Mode(int code, String label) {
            this.code = code;
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static Mode fromLabel(String label) {
            for (Mode mode : values()) {
                if (mode.label.equalsIgnoreCase(label)) {
                    return mode;
                }
            }
            return switch (label == null ? "" : label) {
                case "Visible to all" -> EVERYONE;
                case "Visible only to visible list" -> PERMIT_LIST;
                case "Hidden from invisible list" -> DENY_LIST;
                case "Visible to contact list" -> CONTACTS;
                case "Invisible to all" -> NOBODY;
                default -> throw new IllegalArgumentException("Invalid visibility mode");
            };
        }
    }

    public enum Rule {
        VISIBLE(0x0002, "Visible list"),
        INVISIBLE(0x0003, "Invisible list");

        private final int type;
        private final String label;

        Rule(int type, String label) {
            this.type = type;
            this.label = label;
        }

        public int type() {
            return type;
        }

        public String label() {
            return label;
        }

        public static Rule fromType(int type) {
            for (Rule rule : values()) {
                if (rule.type == type) return rule;
            }
            return null;
        }
    }

    private static final int SETTINGS_CLASS = 0x0004;
    private static final int MODE_TLV = 0x00CA;

    private SsiPrivacy() {}

    public record Item(int id, int group, byte[] wire, int attributesOffset, int modeOffset) {
        public Mode mode() {
            if (modeOffset >= 0) {
                for (Mode mode : Mode.values()) {
                    if (mode.code == Byte.toUnsignedInt(wire[modeOffset])) {
                        return mode;
                    }
                }
            }
            return null;
        }

        public byte[] withMode(Mode mode) {
            if (modeOffset >= 0) {
                byte[] updated = wire.clone();
                updated[modeOffset] = (byte) mode.code;
                return updated;
            }
            return ByteBuffer.allocate(wire.length + 5).put(wire)
                    .putShort((short) MODE_TLV).putShort((short) 1).put((byte) mode.code)
                    .putShort(attributesOffset - 2, (short) (wire.length - attributesOffset + 5)).array();
        }
    }

    public record RosterEntry(String name, int group, int id, int type, byte[] attributes) {
        public byte[] attribute(int tag) {
            ByteBuffer data = ByteBuffer.wrap(attributes);
            while (data.hasRemaining()) {
                int current = Short.toUnsignedInt(data.getShort());
                int length = Short.toUnsignedInt(data.getShort());
                if (current == tag) {
                    byte[] value = new byte[length];
                    data.get(value);
                    return value;
                }
                skip(data, length);
            }
            return null;
        }

        public RosterEntry withAttribute(int tag, byte[] value) {
            ByteArrayOutputStream updated = new ByteArrayOutputStream();
            ByteBuffer data = ByteBuffer.wrap(attributes);
            while (data.hasRemaining()) {
                int start = data.position();
                int current = Short.toUnsignedInt(data.getShort());
                skip(data, Short.toUnsignedInt(data.getShort()));
                if (current != tag) {
                    updated.write(attributes, start, data.position() - start);
                }
            }
            if (value != null) {
                byte[] tlv = ByteBuffer.allocate(4 + value.length)
                        .putShort((short) tag).putShort((short) value.length).put(value).array();
                updated.write(tlv, 0, tlv.length);
            }
            return new RosterEntry(name, group, id, type, updated.toByteArray());
        }

        public byte[] wire() {
            byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
            return ByteBuffer.allocate(10 + nameBytes.length + attributes.length)
                    .putShort((short) nameBytes.length).put(nameBytes)
                    .putShort((short) group).putShort((short) id).putShort((short) type)
                    .putShort((short) attributes.length).put(attributes).array();
        }
    }

    public record Fragment(Item item, BitSet groupZeroIds, List<RosterEntry> entries) {}

    public static Fragment readRoster(byte[] packet) {
        ByteBuffer data = ByteBuffer.wrap(packet);
        data.get(); // SSI version
        int count = Short.toUnsignedInt(data.getShort());
        BitSet ids = new BitSet();
        Item privacy = null;
        List<RosterEntry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int start = data.position();
            byte[] name = new byte[Short.toUnsignedInt(data.getShort())];
            data.get(name);
            int group = Short.toUnsignedInt(data.getShort());
            int id = Short.toUnsignedInt(data.getShort());
            int type = Short.toUnsignedInt(data.getShort());
            int size = Short.toUnsignedInt(data.getShort());
            int attributes = data.position();
            skip(data, size);
            if (type == 0 || type == 1 || Rule.fromType(type) != null) {
                byte[] raw = java.util.Arrays.copyOfRange(packet, attributes, data.position());
                RosterEntry entry = new RosterEntry(new String(name, StandardCharsets.UTF_8), group, id, type, raw);
                // Validate the TLV framing before publishing a roster snapshot.
                entry.attribute(-1);
                entries.add(entry);
            }
            if (group == 0) {
                ids.set(id);
            }
            if (type == SETTINGS_CLASS) {
                byte[] wire = new byte[data.position() - start];
                System.arraycopy(packet, start, wire, 0, wire.length);
                privacy = decodeItem(id, group, wire, attributes - start);
            }
        }
        return new Fragment(privacy, ids, entries);
    }

    public static Item newItem(int id) {
        // QIP sends the privacy mode with four auxiliary modes and a class mask.
        ByteBuffer data = ByteBuffer.allocate(43)
                .putShort((short) 0).putShort((short) 0).putShort((short) id)
                .putShort((short) SETTINGS_CLASS).putShort((short) 33)
                .putShort((short) MODE_TLV).putShort((short) 1).put((byte) Mode.DEFAULT.code);
        for (int tag = 0x00D0; tag <= 0x00D3; tag++) {
            data.putShort((short) tag).putShort((short) 1).put((byte) 1);
        }
        data.putShort((short) 0x00CB).putShort((short) 4).putInt(-1);
        return new Item(id, 0, data.array(), 10, 14);
    }

    public static Item updated(Item item, Mode mode) {
        return decodeItem(item.id, item.group, item.withMode(mode), item.attributesOffset);
    }

    private static Item decodeItem(int id, int group, byte[] wire, int attributes) {
        ByteBuffer data = ByteBuffer.wrap(wire);
        data.position(attributes);
        int modeOffset = -1;
        while (data.hasRemaining()) {
            int tag = Short.toUnsignedInt(data.getShort());
            int length = Short.toUnsignedInt(data.getShort());
            if (tag == MODE_TLV && length == 1) {
                modeOffset = data.position();
            }
            skip(data, length);
        }
        return new Item(id, group, wire, attributes, modeOffset);
    }

    private static void skip(ByteBuffer data, int length) {
        if (length > data.remaining()) {
            throw new BufferUnderflowException();
        }
        data.position(data.position() + length);
    }
}
