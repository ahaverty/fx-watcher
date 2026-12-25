package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class SensorWarmupTest {

    @Test
    public void libreHomeScreen() {
        assertEquals(56, SensorWarmup.minsLeft(Arrays.asList("Sensor warmup", "Wait 60 minutes", "56 mins left", "Auto mode")));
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
