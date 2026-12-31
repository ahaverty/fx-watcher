package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class DriveCheckTest {

    private static final long NOW = 1_798_000_000_000L, MIN = 60_000L;

    /** Readings 5 min apart, the last one at NOW. */
    private static List<double[]> g(double... v) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < v.length; i++) out.add(new double[]{NOW - (v.length - 1 - i) * 5 * MIN, v[i]});
        return out;
    }

    private static DriveCheck.Kind kind(double... v) {
        return DriveCheck.decide(g(v), NOW).kind;
    }

    private static DriveCheck.Result r(DriveCheck.Kind k) {
        DriveCheck.Result r = new DriveCheck.Result();
        r.kind = k;
        r.glucose = 4.8;
        return r;
    }

    @Test
    public void theLimits() {
        assertEquals(DriveCheck.Kind.OK, kind(5.1, 5.1, 5.1, 5.1));
        assertEquals(DriveCheck.Kind.SNACK, kind(5.0, 5.0, 5.0, 5.0));
        assertEquals(DriveCheck.Kind.SNACK, kind(4.0, 4.0, 4.0, 4.0));
        assertEquals(DriveCheck.Kind.LOW, kind(4.2, 4.1, 4.0, 3.9));
        assertEquals(DriveCheck.Kind.OK, kind(12, 12, 12));
        assertEquals(DriveCheck.Kind.NO_DATA, kind());
        assertEquals(DriveCheck.Kind.NO_DATA, DriveCheck.decide(g(7, 7, 7), NOW + 16 * MIN).kind);
        assertEquals(DriveCheck.Kind.OK, kind(7));                    // one reading, no trend yet
    }

    @Test
    public void headingForFive() {
        assertEquals(DriveCheck.Kind.SNACK, kind(7.0, 6.6, 6.2, 5.8));    // 0.08 a minute: 4.6 in 15 min
        assertEquals(DriveCheck.Kind.OK, kind(9.2, 8.8, 8.4, 8.0));
        assertEquals(DriveCheck.Kind.OK, kind(4.8, 5.0, 5.2, 5.4));
        assertEquals("Glucose 5.8 and falling", DriveCheck.title(DriveCheck.decide(g(7.0, 6.6, 6.2, 5.8), NOW)));
    }

    @Test
    public void fortyFiveMinutesAfterALow() {
        DriveCheck.Result r = DriveCheck.decide(g(3.8, 4.5, 5.2, 6.0, 6.5), NOW);
        assertEquals(DriveCheck.Kind.WAIT, r.kind);
        assertEquals(NOW - 10 * MIN + 45 * MIN, r.okFrom);                // from the 5.2, not the 4.5
        assertEquals("OK to drive from " + Store.hm(r.okFrom), DriveCheck.row(r));
        r = DriveCheck.decide(g(3.8, 4.5, 4.9), NOW);
        assertEquals(DriveCheck.Kind.WAIT, r.kind);
        assertEquals(0, r.okFrom);
        assertTrue(DriveCheck.row(r).startsWith("Wait until 45 min"));
        assertEquals(DriveCheck.Kind.OK, kind(3.8, 6, 6, 6, 6, 6, 6, 6, 6, 6, 6));        // 45 min on
        assertEquals(DriveCheck.Kind.WAIT, kind(3.8, 6, 6, 6, 6, 6, 6, 6, 6, 6));         // 40 min
        assertEquals(DriveCheck.Kind.WAIT, kind(3.8, 6, 6, 6, 6, 6, 6, 6, 6, 3.9, 6));    // a second low starts again
        assertEquals("", DriveCheck.row(DriveCheck.decide(g(7, 7, 7), NOW)));
    }

    @Test
    public void silentWhenFineAndEveryTwoHours() {
        DriveCheck.State st = new DriveCheck.State();
        assertNull(DriveCheck.step(st, false, r(DriveCheck.Kind.LOW), NOW));
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.OK), NOW));
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 60 * MIN));
        DriveCheck.Say s = DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 120 * MIN);
        assertNotNull(s);
        assertTrue(s.moving);
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 125 * MIN));
    }

    @Test
    public void startOfTheDrive() {
        DriveCheck.State st = new DriveCheck.State();
        DriveCheck.Say s = DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW);
        assertNotNull(s);
        assertFalse(s.moving);
        assertEquals("Have a snack before you drive.", DriveCheck.text(s.result, s.moving));
        st = DriveCheck.State.load(st.save());
        DriveCheck.step(st, false, r(DriveCheck.Kind.SNACK), NOW + 2 * MIN);
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 4 * MIN));      // dropped cable
        DriveCheck.step(st, false, r(DriveCheck.Kind.SNACK), NOW + 5 * MIN);
        assertNotNull(DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 40 * MIN));  // a new drive
    }

    @Test
    public void aLowOnTheWayIsSaidOnce() {
        DriveCheck.State st = new DriveCheck.State();
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.OK), NOW));
        DriveCheck.Say s = DriveCheck.step(st, true, r(DriveCheck.Kind.LOW), NOW + 30 * MIN);
        assertNotNull(s);
        assertEquals("Stop when it's safe and treat the low.", DriveCheck.text(s.result, s.moving));
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.LOW), NOW + 35 * MIN));
        assertNotNull(DriveCheck.step(st, true, r(DriveCheck.Kind.LOW), NOW + 60 * MIN));
    }

    @Test
    public void aReadingThatComesBackIsChecked() {
        DriveCheck.State st = new DriveCheck.State();
        assertNotNull(DriveCheck.step(st, true, r(DriveCheck.Kind.NO_DATA), NOW));
        assertNull(DriveCheck.step(st, true, r(DriveCheck.Kind.NO_DATA), NOW + 5 * MIN));
        assertNotNull(DriveCheck.step(st, true, r(DriveCheck.Kind.SNACK), NOW + 6 * MIN));
    }

    @Test
    public void badStateStartsAgain() {
        for (String s : new String[]{"", "x", "1,2", "1,2,3,4,NOPE"}) assertFalse(DriveCheck.State.load(s).connected);
    }
}
