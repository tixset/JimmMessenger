package org.jimm.legacy.protocol;

import org.junit.Test;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SsiPrivacyTest {
    @Test
    public void createsAndReadsPrivacyModeWithExistingRosterId() {
        SsiPrivacy.Item item = SsiPrivacy.updated(SsiPrivacy.newItem(7), SsiPrivacy.Mode.CONTACTS);
        assertArrayEquals(new byte[] {0, 0, 0, 0, 0, 7, 0, 4, 0, 33,
                        0, (byte) 0xCA, 0, 1, 5, 0, (byte) 0xD0, 0, 1, 1,
                        0, (byte) 0xD1, 0, 1, 1, 0, (byte) 0xD2, 0, 1, 1,
                        0, (byte) 0xD3, 0, 1, 1, 0, (byte) 0xCB, 0, 4, -1, -1, -1, -1},
                item.wire());

        ByteBuffer roster = ByteBuffer.allocate(3 + item.wire().length + 4)
                .put((byte) 0).putShort((short) 1).put(item.wire()).putInt(0);
        SsiPrivacy.Fragment fragment = SsiPrivacy.readRoster(roster.array());
        assertTrue(fragment.groupZeroIds().get(7));
        assertEquals(SsiPrivacy.Mode.CONTACTS, fragment.item().mode());
        assertEquals(SsiPrivacy.Mode.NOBODY, SsiPrivacy.updated(fragment.item(), SsiPrivacy.Mode.NOBODY).mode());
    }

    @Test
    public void keepsOtherPrivacyAttributesOnUpdate() {
        byte[] existing = {0, 0, 0, 0, 0, 7, 0, 4, 0, 6, 0, (byte) 0xCC, 0, 2, 1, 2};
        byte[] roster = ByteBuffer.allocate(3 + existing.length).put((byte) 0)
                .putShort((short) 1).put(existing).array();
        SsiPrivacy.Item current = SsiPrivacy.readRoster(roster).item();
        assertArrayEquals(new byte[] {0, 0, 0, 0, 0, 7, 0, 4, 0, 11,
                        0, (byte) 0xCC, 0, 2, 1, 2, 0, (byte) 0xCA, 0, 1, 1},
                current.withMode(SsiPrivacy.Mode.EVERYONE));
    }

    @Test
    public void offersQipModeOrderAndSelectsDenyListByDefault() {
        int[] codes = new int[SsiPrivacy.Mode.values().length];
        for (SsiPrivacy.Mode mode : SsiPrivacy.Mode.values()) {
            codes[mode.ordinal()] = SsiPrivacy.newItem(7).withMode(mode)[14];
        }
        assertArrayEquals(new int[] {1, 3, 4, 5, 2}, codes);
        assertEquals(SsiPrivacy.Mode.DENY_LIST, SsiPrivacy.newItem(7).mode());
        assertEquals(SsiPrivacy.Mode.NOBODY, SsiPrivacy.Mode.fromLabel("Invisible to all"));
    }

    @Test
    public void readsGroupMembershipAndPreservesBuddyAttributesWhenMoving() {
        byte[] group = {0, 3, 'I', 'C', 'Q', 0, 5, 0, 0, 0, 1, 0, 6, 0, (byte) 0xC8, 0, 2, 0, 9};
        byte[] buddy = {0, 3, '1', '2', '3', 0, 5, 0, 9, 0, 0, 0, 9, 0, 0x66, 0, 0,
                1, 0x31, 0, 1, 'A'};
        byte[] packet = ByteBuffer.allocate(3 + group.length + buddy.length + 4)
                .put((byte) 0).putShort((short) 2).put(group).put(buddy).putInt(0).array();
        SsiPrivacy.Fragment fragment = SsiPrivacy.readRoster(packet);
        SsiPrivacy.RosterEntry decodedGroup = fragment.entries().get(0);
        assertEquals("ICQ", decodedGroup.name());
        assertEquals(5, decodedGroup.group());
        assertArrayEquals(new byte[] {0, 9}, decodedGroup.attribute(0x00C8));
        assertArrayEquals(group, decodedGroup.wire());
        SsiPrivacy.RosterEntry decodedBuddy = fragment.entries().get(1);
        assertEquals(9, decodedBuddy.id());
        assertArrayEquals(new byte[0], decodedBuddy.attribute(0x0066));
        assertArrayEquals(new byte[] {'A'}, decodedBuddy.attribute(0x0131));

        SsiPrivacy.RosterEntry moved = new SsiPrivacy.RosterEntry(
                decodedBuddy.name(), 7, 11, decodedBuddy.type(), decodedBuddy.attributes());
        assertArrayEquals(new byte[] {0, 3, '1', '2', '3', 0, 7, 0, 11, 0, 0, 0, 9,
                0, 0x66, 0, 0, 1, 0x31, 0, 1, 'A'}, moved.wire());
        assertArrayEquals(new byte[0], moved.withAttribute(0x0131, new byte[] {'B'}).attribute(0x0066));
    }

    @Test
    public void readsBothPrivateListsAndKeepsServerItemIds() {
        byte[] permit = {0, 3, '1', '2', '3', 0, 0, 0x12, 0x34, 0, 2, 0, 0};
        byte[] deny = {0, 3, '4', '5', '6', 0, 0, 0x23, 0x45, 0, 3, 0, 0};
        byte[] packet = ByteBuffer.allocate(3 + permit.length + deny.length + 4)
                .put((byte) 0).putShort((short) 2).put(permit).put(deny).putInt(0).array();
        SsiPrivacy.Fragment fragment = SsiPrivacy.readRoster(packet);

        SsiPrivacy.RosterEntry visible = fragment.entries().get(0);
        SsiPrivacy.RosterEntry invisible = fragment.entries().get(1);
        assertEquals(SsiPrivacy.Rule.VISIBLE, SsiPrivacy.Rule.fromType(visible.type()));
        assertEquals(SsiPrivacy.Rule.INVISIBLE, SsiPrivacy.Rule.fromType(invisible.type()));
        assertTrue(fragment.groupZeroIds().get(0x1234));
        assertTrue(fragment.groupZeroIds().get(0x2345));
        assertArrayEquals(permit, visible.wire());
        assertArrayEquals(deny, invisible.wire());
    }

    @Test(expected = BufferUnderflowException.class)
    public void rejectsTruncatedRoster() {
        SsiPrivacy.readRoster(new byte[] {0, 0, 1, 0, 20});
    }
}
