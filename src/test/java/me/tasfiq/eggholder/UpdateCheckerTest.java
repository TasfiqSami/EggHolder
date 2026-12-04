package me.tasfiq.eggholder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UpdateCheckerTest {

    @Test
    void detectsNewerVersions() {
        assertTrue(UpdateChecker.isNewer("2.3.0", "2.2.5"));
        assertTrue(UpdateChecker.isNewer("2.2.10", "2.2.9"));
        assertTrue(UpdateChecker.isNewer("v3.0", "2.9.9"));
        assertTrue(UpdateChecker.isNewer("2.2.5.1", "2.2.5"));
    }

    @Test
    void ignoresEqualOlderAndDevBuilds() {
        assertFalse(UpdateChecker.isNewer("2.2.5", "2.2.5"));
        assertFalse(UpdateChecker.isNewer("2.2.4", "2.2.5"));
        assertFalse(UpdateChecker.isNewer("2.2.5", "2.2.5-ci.12.1"));
        assertFalse(UpdateChecker.isNewer("2.2.5", "2.2.5-SNAPSHOT"));
    }

    @Test
    void toleratesGarbageInput() {
        assertFalse(UpdateChecker.isNewer(null, "2.2.5"));
        assertFalse(UpdateChecker.isNewer("abc", "2.2.5"));
        assertFalse(UpdateChecker.isNewer("2.2.5", null));
    }

    @Test
    void picksNewestStableReleaseFromModrinthJson() {
        String json = "[{\"name\":\"EggHolder 2.4.0-beta\",\"version_number\":\"2.4.0\",\"changelog\":\"say \\\"version_number\\\"\","
                + "\"version_type\":\"beta\"},"
                + "{\"name\":\"EggHolder 2.3.0\",\"version_number\":\"2.3.0\",\"version_type\":\"release\"},"
                + "{\"name\":\"EggHolder 2.2.5\",\"version_number\":\"2.2.5\",\"version_type\":\"release\"}]";
        assertEquals("2.3.0", UpdateChecker.findNewestRelease(json));
        assertNull(UpdateChecker.findNewestRelease("[]"));
        assertNull(UpdateChecker.findNewestRelease(null));
    }
}
