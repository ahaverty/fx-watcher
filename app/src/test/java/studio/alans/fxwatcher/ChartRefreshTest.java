package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import studio.alans.fxwatcher.ChartRefresh.Act;
import studio.alans.fxwatcher.ChartRefresh.Phase;
import studio.alans.fxwatcher.ChartRefresh.Read;
import studio.alans.fxwatcher.ChartRefresh.Screen;

/** Fresh chart basal before a meal plan: where it goes in CamAPS, and where it stops. */
public class ChartRefreshTest {

    private static List<String> t(String... s) {
        return Arrays.asList(s);
    }

    private static final List<String> HOME = t("Glucose stable. Glucose in range", "Target", "Rotate screen", "Boost",
            "Ease-off", "Auto mode", "On");
    private static final List<String> CHART = t("CGM data by Dexcom", "Rotate screen");
    private static final List<String> MENU = t("Close options", "CamAPS FX", "Add meal", "Alerts", "Share", "Statistics",
            "Active insulin", "0.9 U", "Since refill", "9h 20min", "Info", "Settings", "About");

    @Test
    public void screensAreToldApart() {
        assertEquals(Screen.HOME, ChartRefresh.classify(HOME));
        assertEquals("home as it was on 15 Dec 2026: Dexcom logo and Rotate screen too", Screen.HOME,
                ChartRefresh.classify(t("Open options", "CamAPS FX", "Home", "Bolus calculator", "Calibration",
                        "CGM data by Dexcom", "Help", "7.5", "mmol/L", "Glucose stable. Glucose in range", "Target",
                        "Rotate screen", "Boost", "Ease-off", "Auto mode", "On")));
        assertEquals(Screen.CHART, ChartRefresh.classify(CHART));
        assertEquals(Screen.DRAWER, ChartRefresh.classify(MENU));
        assertEquals(Screen.DRAWER, ChartRefresh.classify(t("Statistics", "Active insulin", "0.9 U", "Since refill", "Settings")));
        assertEquals(Screen.HELP, ChartRefresh.classify(t("Help", "Acknowledge and dismiss", "Your personal glucose target")));
        assertEquals(Screen.UNKNOWN, ChartRefresh.classify(t("Connecting to pump")));
    }

    @Test
    public void anythingThatTakesNumbersOrDeliversIsLeftAlone() {
        String[][] blocked = {
                {"Meal size", "Glucose", "Carbs", "g CHO", "---", "Total Units", "Deliver"},      // calculator
                {"Carbohydrates", "Confirm", "Cancel"},                                         // entry box
                {"Navigate up", "Add meal", "Help", "1", "g CHO", "Meal or snack", "Continue"},   // Add meal page
                {"Delivery will start in 5 seconds"},
                {"Delivering 2.1 U"},
                {"Alert", "Very low level of insulin in reservoir.", "Acknowledge and dismiss"},   // a real alert: not ours
                {"Information", "Delivered 1.3 U of insulin.", "Acknowledge and dismiss"},
                {"Boost duration", "2", "Hrs", ":", "0", "Mins", "Cancel", "Next"},
                {"Boost start", "Now", "Later", "Confirm"},
        };
        for (String[] b : blocked) {
            assertEquals(Arrays.toString(b), Screen.BLOCKED, ChartRefresh.classify(t(b)));
            for (Phase ph : Phase.values()) {
                assertEquals(Act.ABORT, ChartRefresh.decide(Screen.BLOCKED, ph, Read.NONE, 0, 0, 0, 0, false));
            }
        }
    }

    @Test
    public void theHappyPath() {
        // home -> chart
        assertEquals(Act.TAP_ROTATE, ChartRefresh.decide(Screen.HOME, Phase.OPEN, Read.NONE, 0, 0, 0, 0, false));
        // on the chart: wait for the reader, then leave once it has the latest
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.NONE, 0, 0, 2_000, 0, false));
        assertEquals(Act.TAP_ROTATE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.LATEST, 0, 0, 2_000, 0, false));
        // back home: the side menu for active insulin
        assertEquals(Act.OPEN_MENU, ChartRefresh.decide(Screen.HOME, Phase.LEAVE, Read.LATEST, 0, 0, 0, 0, false));
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.DRAWER, Phase.MENU, Read.LATEST, 0, 0, 0, 300, false));
        assertEquals(Act.CLOSE_MENU, ChartRefresh.decide(Screen.DRAWER, Phase.MENU, Read.LATEST, 0, 0, 0, 1_500, false));
        assertEquals(Act.DONE, ChartRefresh.decide(Screen.HOME, Phase.MENU, Read.LATEST, 0, 0, 0, 0, true));
    }

    @Test
    public void scrolledOrZoomedOutChartsAreFixedAtMostTwice() {
        assertEquals(Act.SWIPE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.OLD, 0, 0, 1_000, 0, false));
        assertEquals(Act.SWIPE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.OLD, 1, 0, 1_000, 0, false));
        assertEquals(Act.TAP_ROTATE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.OLD, 2, 0, 1_000, 0, false));
        assertEquals(Act.ZOOM, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.ZOOMED_OUT, 0, 0, 1_000, 0, false));
        assertEquals(Act.TAP_ROTATE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.ZOOMED_OUT, 0, 2, 1_000, 0, false));
        assertEquals("other failures: leave", Act.TAP_ROTATE, ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.FAILED, 0, 0, 1_000, 0, false));
        assertEquals("no verdict for too long: leave", Act.TAP_ROTATE,
                ChartRefresh.decide(Screen.CHART, Phase.CHART, Read.NONE, 0, 0, ChartRefresh.CHART_WAIT_MS + 1, 0, false));
        assertEquals(Read.ZOOMED_OUT, ChartRefresh.failOf("zoomed out too far: a 10 min step is 3.0 px, the line 2 px"));
        assertEquals(Read.FAILED, ChartRefresh.failOf("labels off the fit"));
    }

    @Test
    public void latestMeansTheChartReachesNow() {
        long now = 1_765_740_000_000L;
        assertEquals(Read.LATEST, ChartRefresh.readOf(now - 60_000, now));
        assertEquals(Read.OLD, ChartRefresh.readOf(now - 3_600_000, now));
    }

    @Test
    public void aMenuLeftOpenIsClosedFirstAndHelpTipsDismissed() {
        assertEquals(Act.CLOSE_MENU, ChartRefresh.decide(Screen.DRAWER, Phase.OPEN, Read.NONE, 0, 0, 0, 0, false));
        assertEquals(Act.DISMISS_HELP, ChartRefresh.decide(Screen.HELP, Phase.LEAVE, Read.LATEST, 0, 0, 0, 0, false));
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.UNKNOWN, Phase.OPEN, Read.NONE, 0, 0, 0, 0, false));
    }

    @Test
    public void freshDataNeedsNoTrip() {
        long now = 1_765_740_000_000L, min = 60_000L;
        assertTrue(ChartRefresh.fresh(now - 5 * min, now - 3 * min, now, 12 * min));
        assertFalse("chart old", ChartRefresh.fresh(now - 40 * min, now - 3 * min, now, 12 * min));
        assertFalse("insulin old", ChartRefresh.fresh(now - 5 * min, now - 90 * min, now, 12 * min));
        assertFalse("never read", ChartRefresh.fresh(0, now, now, 12 * min));
    }

    @Test
    public void storedActiveInsulinIsParsed() {
        assertEquals(1765740000000L, ChartRefresh.iobAt("0.9|{}@1765740000000"));
        assertEquals(0.9, ChartRefresh.iobValue("0.9|{}@1765740000000"), 1e-9);
        assertEquals(0L, ChartRefresh.iobAt(""));
        assertTrue(Double.isNaN(ChartRefresh.iobValue("")));
    }
}
