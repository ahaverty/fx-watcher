package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class SensorWarmupTest {

    @Test
    public void libreHomeScreen() {
        assertEquals(56, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup", "Wait 60 minutes", "56 mins left", "Auto mode")));
    }

    @Test
    public void otherWaysToWriteTheMinutes() {
        for (String t : new String[]{"56 mins left", "56 min left", "56 minutes left", "Wait 60 minutes\n56 mins left", "56 minutes remaining"}) {
            assertEquals(t, 56, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup", t)));
        }
        assertEquals(1, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup", "1 minute left")));
        assertEquals(-1, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup", "Wait 60 minutes")));
    }

    /** 25 Dec 2026: started 14:59, first reading 15:58, and the alarm rang at 15:19, 15:34 and 15:49. */
    @Test
    public void theStartAloneCoversTheWholeWarmup() {
        long start = 1_800_000_000_000L, min = 60_000L;
        long floor = SensorWarmup.alarmFloor(SensorWarmup.until(start, null));
        for (int m : new int[]{20, 35, 50, 59}) assertTrue(floor > start + m * min);
        assertEquals(start + 75 * min, floor);
        assertEquals(start + 45 * min, SensorWarmup.alarmFloor(SensorWarmup.until(start, "DXCMQL")));
    }

    @Test
    public void theOldSensorsValueDoesNotEndIt() {
        long at = 1_800_000_000_000L;
        assertFalse(SensorWarmup.readingEnds(at, at + 60_000L));
        assertTrue(SensorWarmup.readingEnds(at, at + SensorWarmup.OLD_READING_MS));
        assertTrue(SensorWarmup.readingEnds(0, at));
    }

    @Test
    public void needsBothLines() {
        assertEquals(-1, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup")));
        assertEquals(-1, SensorWarmup.minsLeft(Arrays.asList("Boost", "56 mins left")));
    }

    @Test
    public void floorIsBoundedByTheWarmup() {
        assertEquals(0, SensorWarmup.alarmFloor(0));
        assertEquals(1_000_000L + SensorWarmup.AFTER_MS, SensorWarmup.alarmFloor(1_000_000L));
    }

    @Test
    public void warmupIsASensorStartedWhenItBegan() {
        SensorSwap w = new SensorSwap();
        long now = 1_800_000_000_000L;
        assertEquals(SensorSwap.Kind.START, w.texts(Arrays.asList("Sensor warmup", "56 mins left"), now));
        assertEquals(now - 4 * 60_000L, w.startedAt);
        assertEquals(SensorSwap.Kind.NONE, w.texts(Arrays.asList("Sensor warmup", "50 mins left"), now + 6 * 60_000L));
    }
}
