package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
    public void theButtonsFollowWhatIsGoingOn() {
        CarRows.Input in = in();
        assertEquals("[" + CarRows.MUTE_1 + ", " + CarRows.RANGE + "]", CarRows.buttons(in, true).toString());
        in.maybeLow = true;
        assertEquals("[" + CarRows.TOOK + ", " + CarRows.MUTE_1 + ", " + CarRows.RANGE + "]", CarRows.buttons(in, true).toString());
        in.undoable = true;
        in.snoozeUntil = in.now + 60_000;
        assertEquals("[" + CarRows.UNDO + ", " + CarRows.UNMUTE + "]", CarRows.buttons(in, false).toString());
        in.alarming = true;
        assertEquals(CarRows.SILENCE, CarRows.buttons(in, false).get(1));
        in.lowAlarm = true;                                        // a low is never offered a silence here
        assertEquals(CarRows.UNMUTE, CarRows.buttons(in, false).get(1));
    }

    @Test
    public void theFullPageSaysTheNumberOnce() {
        CarRows.Input in = in();
        assertEquals("Steady", CarRows.card(in, true).title);
        assertTrue(CarRows.card(in, true).text.startsWith("At " + Store.hm(in.glucoseAt)));
        assertEquals(CarRows.glucose(in).title, CarRows.card(in, false).title);
        in.drive = "OK to drive from 18:20";
        assertEquals("OK to drive from 18:20", CarRows.card(in, true).title);
        assertTrue(CarRows.card(in, true).text.startsWith("At " + Store.hm(in.glucoseAt)));
        in.drive = "";
        in.word = "";
        assertEquals(CarRows.glucose(in).title, CarRows.card(in, true).title);
        in.word = "Steady";
        in.stale = true;
        assertEquals("No glucose", CarRows.card(in, true).title);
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
        assertEquals(Arrays.asList("glucose", "took15", "mute1", "mute2"), ids(in));
        in.snoozeUntil = NOW - 1;
        assertEquals(Arrays.asList("glucose", "took15", "mute1", "mute2"), ids(in));
        in.snoozeUntil = NOW + HOUR;
        assertEquals(Arrays.asList("glucose", "took15", "unmute", "mute1", "mute2"), ids(in));
        assertEquals(1, CarRows.hours("mute1"), 0);
        assertEquals(2, CarRows.hours("mute2"), 0);
        for (String id : new String[]{"glucose", "silence", "unmute", "took15", "undo", "tab", ""}) assertEquals(0, CarRows.hours(id), 0);
    }

    @Test
    public void silenceOnlyWhileRingingAndNeverForALow() {
        CarRows.Input in = in();
        in.alarming = true;
        assertEquals(Arrays.asList("glucose", "took15", "silence", "mute1", "mute2"), ids(in));
        in.lowAlarm = true;
        assertFalse(ids(in).contains("silence"));
    }

    @Test
    public void took15AndUndo() {
        CarRows.Input in = in();
        assertEquals("Took 15 g glucose", CarRows.rows(in).get(1).title);
        assertEquals("Not logged, try again", CarRows.confirmation("took15", in));
        in.tookAt = NOW - 1000;
        in.tookGrams = 15;
        in.undoable = true;
        assertEquals(Arrays.asList("glucose", "took15", "undo", "mute1", "mute2"), ids(in));
        assertEquals("15 g logged at " + Store.hm(in.tookAt), CarRows.rows(in).get(1).text);
        assertEquals("15 g logged at " + Store.hm(in.tookAt), CarRows.confirmation("took15", in));
        in.undoable = false;
        assertEquals("15 g removed", CarRows.confirmation("undo", in));
        CarTreat.Pending q = new CarTreat.Pending();
        q.at = NOW;
        q.prevAt = 5;
        q.prevGrams = 8;
        q.prevMmol = 4.1f;
        CarTreat.Pending b = CarTreat.Pending.load(q.save());
        assertEquals(5, b.prevAt);
        assertEquals(4.1f, b.prevMmol, 0);
        assertEquals(true, CarTreat.undoable(b, NOW, NOW + 119_000));
        assertFalse(CarTreat.undoable(b, NOW, NOW + 120_000));
        assertFalse(CarTreat.undoable(b, NOW + 5, NOW + 10));       // something newer was logged since
        assertEquals(true, CarTreat.repeat(b, NOW + 59_000));
        assertFalse(CarTreat.repeat(b, NOW + 60_000));
        assertFalse(CarTreat.undoable(CarTreat.Pending.load(""), 0, NOW));
    }

    @Test
    public void theWaitAfterALowReplacesTheWord() {
        CarRows.Input in = in();
        in.drive = "OK to drive from 18:20";
        assertEquals("OK to drive from 18:20, at " + Store.hm(in.glucoseAt), CarRows.glucose(in).text);
        in.stale = true;
        assertEquals("No glucose", CarRows.glucose(in).title);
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
