package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class CarGraphTest {

    private static final long NOW = 1_798_000_000_000L, MIN = 60_000L;

    private static List<double[]> g(double... v) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < v.length; i++) out.add(new double[]{NOW - (v.length - 1 - i) * 5 * MIN, v[i]});
        return out;
    }

    @Test
    public void onlyTheLastHalfHour() {
        List<double[]> w = CarGraph.window(g(9, 9, 9, 8, 8, 8, 7, 7, 7, 6, 6, 6, 6, 6), NOW, 30 * MIN);
        assertEquals(8, w.size());
        assertEquals(NOW - 35 * MIN, w.get(0)[0], 0);     // one from just before, for the left edge
    }

    @Test
    public void theButtonGoesRoundAndBackToTheUsual() {
        assertEquals(60, CarGraph.nextRange(CarGraph.CARD_MIN));
        assertEquals(15, CarGraph.nextRange(60));
        assertEquals(30, CarGraph.nextRange(15));
    }

    @Test
    public void nothingIsDrawnFromOldReadings() {
        List<double[]> w = g(6, 6, 6);
        assertTrue(CarGraph.drawable(w, NOW + 15 * MIN));
        assertFalse(CarGraph.drawable(w, NOW + 16 * MIN));
        assertFalse(CarGraph.drawable(g(6), NOW));
    }

    @Test
    public void theScaleHoldsEveryReadingAndDoesNotExaggerate() {
        for (double[] v : new double[][]{{6, 6.1, 6}, {2.2, 2.6, 3}, {14, 18, 22}, {1.7, 1.7, 1.7}, {3, 9, 15}}) {
            for (boolean low : new boolean[]{true, false}) {
                double[] s = CarGraph.scale(g(v), 4, low);
                assertTrue(s[1] - s[0] >= 4 - 1e-9);
                for (double x : v) assertTrue(x > s[0] && x < s[1]);
            }
        }
        assertTrue(CarGraph.scale(g(5.8, 5.8, 5.8), 4, true)[0] < CarGraph.LOW);
        assertTrue(CarGraph.scale(g(12, 12, 12), 4, true)[0] > CarGraph.LOW);
    }

    @Test
    public void theCurveStaysBetweenTheReadings() {
        List<double[]> w = g(9, 8.9, 8.2, 6.1, 6.0, 6.4, 6.4, 5.1, 3.7, 3.9);
        double[] m = CarGraph.slopes(w);
        for (int i = 1; i < w.size(); i++) {
            double[] a = w.get(i - 1), z = w.get(i);
            double h = z[0] - a[0], lo = Math.min(a[1], z[1]), hi = Math.max(a[1], z[1]);
            for (double t = 0; t <= 1; t += 0.05) {
                double p1 = a[1] + m[i - 1] * h / 3, p2 = z[1] - m[i] * h / 3, q = 1 - t;
                double v = q * q * q * a[1] + 3 * q * q * t * p1 + 3 * q * t * t * p2 + t * t * t * z[1];
                assertTrue(i + " " + v, v >= lo - 1e-6 && v <= hi + 1e-6);
            }
        }
    }
}
