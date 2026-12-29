package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class PressureTest {
    private static final long MIN = 60_000L, NOW = 1_800_000_000_000L;

    /** {minutes before now, mmol/L} pairs, oldest first. */
    private static List<double[]> r(double... v) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < v.length; i += 2) out.add(new double[]{NOW + v[i] * MIN, v[i + 1]});
        return out;
    }

    private static final double[] CLIFF = {-30, 5.0, -25, 5.1, -20, 5.0, -15, 5.1, -10, 5.2, -7, 5.0, -4, 4.4, -2, 3.8, 0, 3.4};

    @Test
    public void cliffOutOfALevelLineAtNight() {
        assertTrue(Pressure.suspect(r(CLIFF), NOW, true, 0));
        assertTrue("bolus 3 h ago", Pressure.suspect(r(CLIFF), NOW, true, NOW - 180 * MIN));
    }

    @Test
    public void notByDayNorSoonAfterABolus() {
        assertFalse(Pressure.suspect(r(CLIFF), NOW, false, 0));
        assertFalse(Pressure.suspect(r(CLIFF), NOW, true, NOW - 120 * MIN));
    }

    @Test
    public void aSteadySlideIsNotPressure() {
        List<double[]> slide = new ArrayList<>();
        for (int m = -40; m <= 0; m += 2) slide.add(new double[]{NOW + m * MIN, 3.4 - m * 0.2});
        assertFalse(Pressure.suspect(slide, NOW));
        assertFalse("26 Dec: slow fall to 3.0", Pressure.suspect(r(-30, 4.6, -25, 4.3, -20, 4.0, -15, 3.7, -10, 3.5, -5, 3.2, 0, 3.0), NOW));
    }

    @Test
    public void needsHistoryAndFreshReadings() {
        assertFalse(Pressure.suspect(r(-4, 5.2, -2, 4.0, 0, 3.4), NOW));
        assertFalse(Pressure.suspect(r(CLIFF), NOW + 10 * MIN));
    }

    @Test
    public void suspicionFades() {
        assertFalse(Pressure.active(0, NOW));
        assertTrue(Pressure.active(NOW - 20 * MIN, NOW));
        assertFalse(Pressure.active(NOW - 21 * MIN, NOW));
    }

    /** The low rules do not know about pressure: the same cliff still warns. */
    @Test
    public void theLowRulesStillFireOnACliff() {
        List<double[]> c = r(-30, 5.6, -25, 5.7, -20, 5.6, -15, 5.7, -10, 5.7, -7, 5.6, -4, 4.8, -2, 4.4, 0, 4.0);
        assertTrue(Pressure.suspect(c, NOW, true, 0));
        LowWarning.Params p = LowWarning.preset(LowWarning.FAST);
        assertEquals(LowWarning.Action.WARN,
                new LowWarning.Tracker().update(NOW, 4.0, LowWarning.project(c, NOW, p), p, false, Double.NaN));
        assertTrue(Pressure.wanted(GlanceStatus.compute(c, NOW, Double.NaN)));
    }

    @Test
    public void theWordsAlwaysSayTreatIt() {
        assertTrue(Pressure.TEXT.contains("treat it as a low") && Pressure.LINE.contains("treat it as a low"));
    }
}
