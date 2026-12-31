package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CarRowsTest {

    private static final long NOW = 1_798_000_000_000L, HOUR = 3_600_000L;

    private static CarRows.Input in() {
        CarRows.Input in = new CarRows.Input();
        in.now = NOW;
        in.glucose = 6.42;
        in.glucoseAt = NOW - 120_000L;
        in.trend = "falling";
        in.word = "Steady";
        in.colour = CalmState.GREEN;
        return in;
    }

    private static List<String> ids(CarRows.Input in) {
        List<String> out = new ArrayList<>();
        for (CarRows.Row r : CarRows.rows(in)) out.add(r.id);
        return out;
    }

    @Test
    public void glucoseRow() {
        CarRows.Input in = in();
        in.iob = 1.26;
        in.iobEstimated = true;
        CarRows.Row r = CarRows.glucose(in);
        assertEquals("6.4 \u2198", r.title);
        assertEquals("Steady, at " + Store.hm(in.glucoseAt) + ", about 1.3 U active", r.text);
        in.iobEstimated = false;
        in.trend = "unknown";
        assertEquals("6.4", CarRows.glucose(in).title);
        assertEquals("Steady, at " + Store.hm(in.glucoseAt) + ", 1.3 U active", CarRows.glucose(in).text);
        in.iob = 0.04;
        assertEquals("Steady, at " + Store.hm(in.glucoseAt), CarRows.glucose(in).text);
        in.iob = Double.NaN;
        assertEquals("Steady, at " + Store.hm(in.glucoseAt), CarRows.glucose(in).text);
    }

    @Test
    public void anOldNumberIsNeverShown() {
        CarRows.Input in = in();
        in.stale = true;
        CarRows.Row r = CarRows.glucose(in);
        assertEquals("No glucose", r.title);
        assertFalse(r.text.contains("6.4"));
        assertEquals(CalmState.GREY, r.colour);
    }

    @Test
    public void mutesAndCancel() {
        CarRows.Input in = in();
        assertEquals(Arrays.asList("glucose", "mute1", "mute2"), ids(in));
        in.snoozeUntil = NOW - 1;
        assertEquals(Arrays.asList("glucose", "mute1", "mute2"), ids(in));
        in.snoozeUntil = NOW + HOUR;
        assertEquals(Arrays.asList("glucose", "unmute", "mute1", "mute2"), ids(in));
        assertEquals(1, CarRows.hours("mute1"), 0);
        assertEquals(2, CarRows.hours("mute2"), 0);
        for (String id : new String[]{"glucose", "silence", "unmute", "tab", ""}) assertEquals(0, CarRows.hours(id), 0);
    }

    @Test
    public void silenceOnlyWhileRingingAndNeverForALow() {
        CarRows.Input in = in();
        in.alarming = true;
        assertEquals(Arrays.asList("glucose", "silence", "mute1", "mute2"), ids(in));
        in.lowAlarm = true;
        assertFalse(ids(in).contains("silence"));
    }

    @Test
    public void confirmationSaysWhatIsTrue() {
        CarRows.Input in = in();
        assertEquals("Not muted", CarRows.confirmation("mute1", in));
        assertEquals("Mute cancelled", CarRows.confirmation("unmute", in));
        in.snoozeUntil = NOW + HOUR;
        assertEquals("Muted until " + Store.hm(NOW + HOUR), CarRows.confirmation("mute1", in));
        assertEquals("Alarm silenced", CarRows.confirmation("silence", in));
        in.alarming = true;
        assertEquals("Still alarming", CarRows.confirmation("silence", in));
        assertEquals("", CarRows.confirmation("glucose", in));
    }
}
