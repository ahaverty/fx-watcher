package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class TreatEarlyTest {

    static final long NOW = 1_796_850_000_000L, MIN = TreatEarly.MIN;

    /** mmol/L every 5 min, the last one at `end`. */
    static List<double[]> fall(long end, double... v) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < v.length; i++) out.add(new double[]{end - (v.length - 1 - i) * 5 * MIN, v[i]});
        return out;
    }

    static TreatEarly.Decision run(TreatEarly.State st, List<double[]> r, long now, double iob, long foodAt) {
        return TreatEarly.decide(st, r, now, iob, foodAt, false, false);
    }

    @Test
    public void firesAboutFifteenMinutesAhead() {
        TreatEarly.State st = new TreatEarly.State();
        TreatEarly.Decision d = run(st, fall(NOW, 6.3, 5.9, 5.5, 5.1), NOW, 2.0, 0);
        assertEquals(TreatEarly.Action.FIRE, d.action);
        assertEquals(5, d.grams);
        assertEquals(15, d.aheadMin);
        assertEquals("Treat early: 5.1 falling", TreatEarly.title(d.glucose));
        assertEquals("Low likely in about 15 min. 5 g fast carbs now could head it off.", TreatEarly.text(d.aheadMin, d.grams));
        assertTrue(st.out);
    }

    @Test
    public void notYetWhenTheLowIsFurtherAway() {
        // 6.0 falling 0.05 a minute: 3.9 in 42 min
        assertEquals(TreatEarly.Action.NONE, run(new TreatEarly.State(), fall(NOW, 6.75, 6.5, 6.25, 6.0), NOW, 2.0, 0).action);
    }

    @Test
    public void needsInsulinOnBoard() {
        List<double[]> r = fall(NOW, 6.3, 5.9, 5.5, 5.1);
        assertEquals(TreatEarly.Action.NONE, run(new TreatEarly.State(), r, NOW, 0.8, 0).action);
        assertEquals(TreatEarly.Action.NONE, run(new TreatEarly.State(), r, NOW, Double.NaN, 0).action);
    }

    @Test
    public void notAfterCarbsOrATreatment() {
        List<double[]> r = fall(NOW, 6.3, 5.9, 5.5, 5.1);
        assertEquals(TreatEarly.Action.NONE, run(new TreatEarly.State(), r, NOW, 2.0, NOW - 10 * MIN).action);
        assertEquals(TreatEarly.Action.FIRE, run(new TreatEarly.State(), r, NOW, 2.0, NOW - 20 * MIN).action);
    }

    @Test
    public void notWhenTheFallHasLevelledOff() {
        // the 15 min line still says low within 15, the last 10 min are flat
        assertEquals(TreatEarly.Action.NONE, run(new TreatEarly.State(), fall(NOW, 7.0, 5.0, 5.0, 5.0), NOW, 2.0, 0).action);
    }

    @Test
    public void notWhileLowComingOrTreating() {
        List<double[]> r = fall(NOW, 6.3, 5.9, 5.5, 5.1);
        assertEquals(TreatEarly.Action.NONE, TreatEarly.decide(new TreatEarly.State(), r, NOW, 2.0, 0, true, false).action);
        assertEquals(TreatEarly.Action.NONE, TreatEarly.decide(new TreatEarly.State(), r, NOW, 2.0, 0, false, true).action);
    }

    @Test
    public void tenGramsWhenAlreadyUnderFourAndAHalfAndFallingFast() {
        TreatEarly.Decision d = run(new TreatEarly.State(), fall(NOW, 6.1, 5.5, 4.9, 4.3), NOW, 2.0, 0);
        assertEquals(TreatEarly.Action.FIRE, d.action);
        assertEquals(10, d.grams);
        assertEquals(5, TreatEarly.grams(4.4, -0.06));
        assertEquals(5, TreatEarly.grams(4.8, -0.2));
    }

    @Test
    public void onePerEpisodeAndClearsWhenBackUp() {
        TreatEarly.State st = new TreatEarly.State();
        assertEquals(TreatEarly.Action.FIRE, run(st, fall(NOW, 6.3, 5.9, 5.5, 5.1), NOW, 2.0, 0).action);
        assertEquals(TreatEarly.Action.NONE, run(st, fall(NOW + 5 * MIN, 6.3, 5.9, 5.5, 5.1, 4.8), NOW + 5 * MIN, 2.0, 0).action);
        long t = NOW + 20 * MIN;
        TreatEarly.Decision d = run(st, fall(t, 5.1, 4.8, 4.7, 4.8, 5.0), t, 1.5, 0);
        assertEquals(TreatEarly.Action.CLEAR, d.action);
        assertFalse(st.out);
        // falling again 5 min later: still inside the 30 min cooldown
        assertEquals(TreatEarly.Action.NONE, run(st, fall(t + 5 * MIN, 6.3, 5.9, 5.5, 5.1), t + 5 * MIN, 2.0, 0).action);
        assertEquals(TreatEarly.Action.FIRE, run(st, fall(NOW + 31 * MIN, 6.3, 5.9, 5.5, 5.1), NOW + 31 * MIN, 2.0, 0).action);
    }

    @Test
    public void clearsUnderLowAfterCarbsAndAfter45Minutes() {
        TreatEarly.State st = new TreatEarly.State();
        run(st, fall(NOW, 6.3, 5.9, 5.5, 5.1), NOW, 2.0, 0);
        assertEquals(TreatEarly.Action.CLEAR, run(st, fall(NOW + 10 * MIN, 5.1, 4.4, 3.8), NOW + 10 * MIN, 2.0, 0).action);
        // and nothing for 30 min after the low
        assertEquals(TreatEarly.Action.NONE, run(st, fall(NOW + 35 * MIN, 6.3, 5.9, 5.5, 5.1), NOW + 35 * MIN, 2.0, 0).action);

        st = new TreatEarly.State();
        run(st, fall(NOW, 6.3, 5.9, 5.5, 5.1), NOW, 2.0, 0);
        assertEquals(TreatEarly.Action.CLEAR, run(st, fall(NOW + 5 * MIN, 5.9, 5.5, 5.1, 4.8), NOW + 5 * MIN, 2.0, NOW + 2 * MIN).action);

        st = new TreatEarly.State();
        run(st, fall(NOW, 6.3, 5.9, 5.5, 5.1), NOW, 2.0, 0);
        assertEquals(TreatEarly.Action.CLEAR, run(st, fall(NOW + 45 * MIN, 4.6, 4.5, 4.4), NOW + 45 * MIN, 2.0, 0).action);
    }

    @Test
    public void stateRoundTrips() {
        TreatEarly.State st = new TreatEarly.State();
        st.firedAt = 123;
        st.lowAt = 45;
        st.out = true;
        TreatEarly.State b = TreatEarly.State.load(st.save());
        assertEquals(123, b.firedAt);
        assertEquals(45, b.lowAt);
        assertTrue(b.out);
        assertFalse(TreatEarly.State.load("junk").out);
    }

    @Test
    public void wordsAreCalmAndCarbsOnly() {
        for (int g : new int[]{5, 10}) {
            String s = TreatEarly.title(4.4) + TreatEarly.text(10, g);
            assertFalse(s, s.contains("–") || s.contains("—") || s.matches(".*\\d\\s*U\\b.*"));
        }
    }
}
