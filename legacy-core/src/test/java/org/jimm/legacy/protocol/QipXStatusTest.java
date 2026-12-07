package org.jimm.legacy.protocol;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QipXStatusTest {
    @Test
    public void recognizesEveryQipGuidInsideCapabilities() {
        Set<String> seen = new HashSet<>();
        for (QipXStatus status : QipXStatus.values()) {
            if (status == QipXStatus.NONE) {
                continue;
            }
            byte[] guid = status.capability();
            assertEquals(16, guid.length);
            assertTrue(seen.add(Arrays.toString(guid)));
            byte[] capabilities = new byte[35];
            System.arraycopy(guid, 0, capabilities, 17, guid.length);
            assertEquals(status, QipXStatus.fromCapabilities(capabilities));
        }
        assertEquals(37, seen.size());
    }

    @Test
    public void keepsQipCapabilitiesSeparateFromMoodNumbersAndOldNames() {
        assertEquals("Angry", QipXStatus.labelForMood(23));
        assertEquals("Shopping", QipXStatus.labelForMood(0));
        assertEquals(QipXStatus.SHOPPING, QipXStatus.fromName("Shoping"));
        assertEquals(QipXStatus.CHINA4, QipXStatus.fromName("Man"));
        assertEquals("Diary", QipXStatus.fromName("RuJournal").label());
        assertEquals("Relaxing", QipXStatus.fromName("China4").label());
        assertEquals("Picnic", QipXStatus.fromName("Unknown").label());
        assertEquals("Ironing clothes", QipXStatus.fromName("Way").label());
        assertEquals("On the way", QipXStatus.labelForMood(83));
        assertEquals("Question", QipXStatus.fromName("De1").label());
        assertEquals(0, QipXStatus.NONE.sprite());
        assertEquals(37, QipXStatus.fromName("Cigarette").sprite());
        assertEquals(36, QipXStatus.fromName("Sex").sprite());
    }
}
