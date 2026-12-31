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
    public void onlyTheLast45Minutes() {
        List<double[]> w = CarGraph.window(g(9, 9, 9, 8, 8, 8, 7, 7, 7, 6, 6, 6, 6, 6), NOW);
        assertEquals(10, w.size());
        assertEquals(NOW - 45 * MIN, w.get(0)[0], 0);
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
            double[] s = CarGraph.scale(g(v));
            assertTrue(s[1] - s[0] >= CarGraph.LEAST - 1e-9);
            for (double x : v) assertTrue(x > s[0] && x < s[1]);
        }
        assertTrue(CarGraph.scale(g(6.5, 6.5, 6.5))[0] < CarGraph.LOW);
        assertTrue(CarGraph.scale(g(12, 12, 12))[0] > CarGraph.LOW);
    }

    @Test
    public void colours() {
        assertEquals(CalmState.RED, CarGraph.colour(3.8));
        assertEquals(CalmState.GREEN, CarGraph.colour(3.9));
        assertEquals(CalmState.GREEN, CarGraph.colour(10));
        assertEquals(CalmState.ORANGE, CarGraph.colour(10.1));
    }
}
