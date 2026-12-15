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
                assertEquals(Act.ABORT, ChartRefresh.decide(Screen.BLOCKED, st(ph, Read.NONE)));
            }
        }
    }

    private static ChartRefresh.State st(Phase ph, Read rd) {
        ChartRefresh.State s = new ChartRefresh.State();
        s.phase = ph;
        s.read = rd;
        return s;
    }

    /** A chart this run opened and looked at. */
    private static ChartRefresh.State opened(Read rd, int opens) {
        ChartRefresh.State s = st(Phase.CHART, rd);
        s.opens = opens;
        s.seen = true;
        s.fresh = true;
        return s;
    }

    @Test
    public void theHappyPath() {
        assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, st(Phase.OPEN, Read.NONE)));
        ChartRefresh.State s = opened(Read.NONE, 1);
        s.chartWaited = 2_000;
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.CHART, s));
        s.read = Read.LATEST;
        assertEquals(Act.CLOSE_CHART, ChartRefresh.decide(Screen.CHART, s));
        assertEquals("or CamAPS closed it by itself", Act.OPEN_MENU, ChartRefresh.decide(Screen.HOME, s));
        s.phase = Phase.MENU;
        s.drawerFor = 300;
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.DRAWER, s));
        s.drawerFor = 1_500;
        assertEquals(Act.CLOSE_MENU, ChartRefresh.decide(Screen.DRAWER, s));
        s.menuDone = true;
        assertEquals(Act.DONE, ChartRefresh.decide(Screen.HOME, s));
    }

    @Test
    public void aChartLeftScrolledBackIsClosedAndOpenedAgain() {
        ChartRefresh.State s = st(Phase.CHART, Read.OLD);       // it was already open when the run started
        s.seen = true;
        assertEquals(Act.CLOSE_CHART, ChartRefresh.decide(Screen.CHART, s));
        assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, s));
        // opened by us, so it starts at now: still old means CamAPS has nothing newer
        assertEquals(Act.OPEN_MENU, ChartRefresh.decide(Screen.HOME, opened(Read.OLD, 1)));
    }

    @Test
    public void aChartCamapsClosedBeforeTheLookIsOpenedAgain() {
        assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, opened(Read.NONE, 1)));
        assertEquals("not for ever", Act.OPEN_MENU, ChartRefresh.decide(Screen.HOME, opened(Read.NONE, ChartRefresh.MAX_OPENS)));
        ChartRefresh.State s = opened(Read.NONE, 1);
        s.seen = false;
        s.sinceOpen = 900;
        assertEquals("still opening: no second tap", Act.WAIT, ChartRefresh.decide(Screen.HOME, s));
        s.sinceOpen = 2_600;
        assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, s));
    }

    @Test
    public void aWrongZoomIsPinchedThenReadOnTheNextOpening() {
        for (Read rd : new Read[]{Read.ZOOMED_OUT, Read.NARROW, Read.ZOOMED_IN}) {
            ChartRefresh.State s = opened(rd, 1);
            assertEquals(Act.ZOOM, ChartRefresh.decide(Screen.CHART, s));
            assertEquals("closed already: open it to pinch it", Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, s));
            s.zooms = 1;
            s.zoomedHere = true;
            s.read = Read.NONE;
            assertEquals(Act.CLOSE_CHART, ChartRefresh.decide(Screen.CHART, s));
            assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, s));
            s = opened(rd, 3);
            s.zooms = ChartRefresh.MAX_ZOOMS;
            assertEquals(Act.CLOSE_CHART, ChartRefresh.decide(Screen.CHART, s));
        }
        ChartRefresh.State f = opened(Read.FAILED, 1);
        f.fails = 1;
        assertEquals("unreadable once: look again", Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, f));
        f.fails = 2;
        assertEquals("twice: something covers it, leave", Act.OPEN_MENU, ChartRefresh.decide(Screen.HOME, f));
    }

    @Test
    public void thePinchAimsForAboutSixHours() {
        String why = "zoomed out too far: a 10 min step is 16.4 px, the line 8 px";
        assertEquals(Read.ZOOMED_OUT, ChartRefresh.failOf(why));
        assertEquals(Read.FAILED, ChartRefresh.failOf("labels off the fit"));
        assertEquals(98.4, ChartRefresh.pxOf(why), 1e-9);
        assertEquals(4.9, ChartRefresh.zoomFactor(98.4), 0.05);
        assertEquals(0.21, ChartRefresh.zoomFactor(2235), 0.01);
        // 15 Dec 2026: an hour in view was taken for zoomed out and zoomed in further
        String near = "fewer than 2 time labels";
        assertEquals(Read.ZOOMED_IN, ChartRefresh.failOf(near));
        assertTrue(ChartRefresh.zoomFactor(ChartRefresh.pxOf(near)) < 0.3);
    }

    @Test
    public void activeInsulinAlreadyReadSkipsTheMenuNotTheChart() {
        ChartRefresh.State s = st(Phase.OPEN, Read.NONE);
        s.menuDone = true;
        assertEquals(Act.OPEN_CHART, ChartRefresh.decide(Screen.HOME, s));
        s = opened(Read.LATEST, 1);
        s.phase = Phase.LEAVE;
        s.menuDone = true;
        assertEquals(Act.DONE, ChartRefresh.decide(Screen.HOME, s));
    }

    @Test
    public void heldSidewaysTheChartIsEnough() {
        ChartRefresh.State s = opened(Read.LATEST, 1);
        s.phase = Phase.LEAVE;
        assertEquals(Act.CLOSE_CHART, ChartRefresh.decide(Screen.CHART, s));
        s.sideways = true;
        assertEquals(Act.DONE, ChartRefresh.decide(Screen.CHART, s));
        s.read = Read.ZOOMED_OUT;
        s.phase = Phase.CHART;
        assertEquals("still worth a pinch", Act.ZOOM, ChartRefresh.decide(Screen.CHART, s));
        s.read = Read.NONE;
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.CHART, s));
    }

    @Test
    public void noSecondTapWhileTheScreenIsStillChanging() {
        // 15 Dec 2026: the chart was still closing 1.1 s after the tap, and the second tap kept it open
        assertTrue(ChartRefresh.tooSoon(Act.CLOSE_CHART, Act.CLOSE_CHART, 1_100));
        assertFalse(ChartRefresh.tooSoon(Act.CLOSE_CHART, Act.CLOSE_CHART, 2_600));
        assertTrue(ChartRefresh.tooSoon(Act.CLOSE_MENU, Act.OPEN_CHART, 1_000));
        assertFalse(ChartRefresh.tooSoon(Act.OPEN_CHART, Act.ZOOM, 1_000));
        assertFalse(ChartRefresh.tooSoon(null, Act.OPEN_CHART, 0));
    }

    @Test
    public void aScrolledMenuGoesToTheTopForActiveInsulin() {
        ChartRefresh.State s = st(Phase.MENU, Read.LATEST);
        s.iobShown = false;
        s.drawerFor = 2_000;
        assertEquals(Act.MENU_TOP, ChartRefresh.decide(Screen.DRAWER, s));
        s.menuTopped = true;
        assertEquals("once", Act.CLOSE_MENU, ChartRefresh.decide(Screen.DRAWER, s));
    }

    @Test
    public void latestMeansTheChartReachesNow() {
        long now = 1_765_740_000_000L;
        assertEquals(Read.LATEST, ChartRefresh.readOf(now - 60_000, now, 400));
        assertEquals(Read.OLD, ChartRefresh.readOf(now - 3_600_000, now, 400));
    }

    @Test
    public void zoomedInTooFarIsTooShortAStretch() {
        assertEquals(Read.NARROW, ChartRefresh.readOf(1_000_000, 1_000_000, 2235));
    }

    @Test
    public void aMenuLeftOpenIsClosedFirstAndHelpTipsDismissed() {
        assertEquals(Act.CLOSE_MENU, ChartRefresh.decide(Screen.DRAWER, st(Phase.OPEN, Read.NONE)));
        assertEquals(Act.DISMISS_HELP, ChartRefresh.decide(Screen.HELP, st(Phase.LEAVE, Read.LATEST)));
        assertEquals(Act.WAIT, ChartRefresh.decide(Screen.UNKNOWN, st(Phase.OPEN, Read.NONE)));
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
