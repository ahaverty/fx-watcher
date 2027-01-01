package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.List;

/** A Boost or Ease-off planned for later: parsing, the plan window, the time wheel and the steps (CarbFill). */
public class CarbFillLaterTest {

    private static final long MIN = 60_000L;

    /** Today at hh:mm, local time. */
    private static long at(int h, int m) {
        Calendar c = Calendar.getInstance();
        c.set(2027, Calendar.JANUARY, 1, h, m, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static final long NOW = at(18, 10);

    // ---- the plan ----

    @Test
    public void aModeCanCarryItsStartTime() {
        List<CarbFill.Item> items = CarbFill.parseSteps("SLOW:15;BOOST:120@19:40;MEAL:45", "plan", NOW);
        assertNotNull(items);
        assertEquals(0, items.get(0).startAt);
        assertEquals(at(19, 40), items.get(1).startAt);
        assertEquals(120, items.get(1).amount);
        assertTrue(items.get(1).later());
        assertNull(CarbFill.validatePlan(items, NOW));
    }

    @Test
    public void aClockEarlierThanNowIsTomorrowAndTooFar() {
        List<CarbFill.Item> items = CarbFill.parseSteps("EASE:60@07:00", "plan", NOW);
        assertEquals(at(7, 0) + 24 * 60 * MIN, items.get(0).startAt);
        assertNotNull(CarbFill.validatePlan(items, NOW));
    }

    @Test
    public void onlyModesTakeATimeAndTheTimeMustBeAClock() {
        assertNull(CarbFill.parseSteps("MEAL:45@19:00", "plan", NOW));
        assertNull(CarbFill.parseSteps("BOOST:60@7pm", "plan", NOW));
        assertNull(CarbFill.parseSteps("BOOST:60@25:00", "plan", NOW));
        assertNull(CarbFill.parseSteps("BOOST:60@", "plan", NOW));
    }

    @Test
    public void thePlannedStartMustBeFiveMinutesToEightHoursAhead() {
        assertNotNull("too close", CarbFill.validatePlan(CarbFill.parseSteps("BOOST:60@18:13", "plan", NOW), NOW));
        assertNull(CarbFill.validatePlan(CarbFill.parseSteps("BOOST:60@18:20", "plan", NOW), NOW));
        assertNull(CarbFill.validatePlan(CarbFill.parseSteps("BOOST:60@02:10", "plan", NOW), NOW));
        assertNotNull("over 8 h", CarbFill.validatePlan(CarbFill.parseSteps("BOOST:60@02:30", "plan", NOW), NOW));
        // a plan tapped long after it was made: the start has passed
        List<CarbFill.Item> old = CarbFill.parseSteps("BOOST:60@18:30", "plan", NOW);
        assertNotNull(CarbFill.validatePlan(old, NOW + 40 * MIN));
    }

    @Test
    public void theConfirmationSaysWhenItStartsAndEnds() {
        CarbFill.Item it = CarbFill.parseSteps("BOOST:120@19:40", "plan", NOW).get(0);
        assertEquals("Boost, 2 h, planned in CamAPS for 19:40 to 21:40", CarbFill.describe(it));
        assertEquals("CamAPS starts it by itself at 19:40, nothing more to tap", CarbFill.effect(it));
        assertEquals("Ease-off, 1 h, starting now", CarbFill.describe(new CarbFill.Item(CarbFill.Kind.EASE, 60, "t")));
    }

    // ---- the steps ----

    private static CarbFill.Step later(CarbFill.Screen s, CarbFill.Phase ph, boolean running, boolean banner, CarbFill.Later l) {
        return CarbFill.decideMode(s, 0, ph, running, true, true, banner, l);
    }

    @Test
    public void aLaterBoostPicksLaterTurnsTheWheelAndConfirmsOnlyAtTheTime() {
        assertEquals(CarbFill.Step.OPEN_MODE, later(CarbFill.Screen.HOME, CarbFill.Phase.START, false, false, CarbFill.Later.NO_WHEEL));
        assertEquals(CarbFill.Step.PICK_LATER, later(CarbFill.Screen.MODE_START, CarbFill.Phase.DURATION_NEXT, false, false, CarbFill.Later.NO_WHEEL));
        assertEquals(CarbFill.Step.WAIT, later(CarbFill.Screen.MODE_START, CarbFill.Phase.LATER_PICKED, false, false, CarbFill.Later.NO_WHEEL));
        assertEquals(CarbFill.Step.SET_TIME, later(CarbFill.Screen.MODE_START, CarbFill.Phase.LATER_PICKED, false, false, CarbFill.Later.MOVE));
        assertEquals(CarbFill.Step.ABORT_MISMATCH, later(CarbFill.Screen.MODE_START, CarbFill.Phase.LATER_PICKED, false, false, CarbFill.Later.STUCK));
        assertEquals(CarbFill.Step.CONFIRM_START, later(CarbFill.Screen.MODE_START, CarbFill.Phase.LATER_PICKED, false, false, CarbFill.Later.AT_TIME));
        // never Now for a later one
        assertEquals(CarbFill.Step.ABORT_LOST, later(CarbFill.Screen.MODE_START, CarbFill.Phase.NOW_PICKED, false, false, CarbFill.Later.AT_TIME));
    }

    @Test
    public void afterConfirmItMustShowAsPlannedNotRunning() {
        assertEquals(CarbFill.Step.FINISH, later(CarbFill.Screen.HOME, CarbFill.Phase.START_CONFIRMED, false, false, CarbFill.Later.PLANNED));
        assertEquals(CarbFill.Step.WAIT, later(CarbFill.Screen.HOME, CarbFill.Phase.START_CONFIRMED, false, false, CarbFill.Later.NO_WHEEL));
        assertEquals("it started now instead", CarbFill.Step.ABORT_MISMATCH,
                later(CarbFill.Screen.HOME, CarbFill.Phase.START_CONFIRMED, true, true, CarbFill.Later.NO_WHEEL));
    }

    @Test
    public void aRunningModeIsNeverCancelledForALaterOne() {
        assertEquals(CarbFill.Step.ABORT_RUNNING, later(CarbFill.Screen.HOME, CarbFill.Phase.START, true, false, CarbFill.Later.NO_WHEEL));
        // a Boost now still replaces a running one, as before
        assertEquals(CarbFill.Step.OPEN_CANCEL, CarbFill.decideMode(CarbFill.Screen.HOME, 0, CarbFill.Phase.START, true, true, false, false));
    }

    @Test
    public void alertsStillStopALaterOne() {
        for (CarbFill.Later l : CarbFill.Later.values()) {
            assertEquals(CarbFill.Step.ABORT_BUSY, later(CarbFill.Screen.BUSY, CarbFill.Phase.LATER_PICKED, false, false, l));
            assertEquals(CarbFill.Step.ABORT_OTHER_DIALOG, later(CarbFill.Screen.OTHER_DIALOG, CarbFill.Phase.LATER_PICKED, false, false, l));
            assertEquals(CarbFill.Step.ABORT_MISMATCH, CarbFill.decideMode(CarbFill.Screen.MODE_START, 0, CarbFill.Phase.LATER_PICKED, false, false, true, false, l));
        }
    }

    // ---- the time wheel ----

    /** A wheel as CamAPS 192 shows it: three values per column, the middle one selected. */
    private static List<CarbFill.Cell> wheel(int[] hours, int[] mins) {
        List<CarbFill.Cell> c = new ArrayList<>();
        c.add(new CarbFill.Cell("Boost start", 540, 300));
        for (int i = 0; i < hours.length; i++) c.add(new CarbFill.Cell(String.format("%02d", hours[i]), 400, 500 + 100 * (i - hours.length / 2)));
        c.add(new CarbFill.Cell(":", 540, 500));
        for (int i = 0; i < mins.length; i++) c.add(new CarbFill.Cell(String.format("%02d", mins[i]), 680, 500 + 100 * (i - mins.length / 2)));
        c.add(new CarbFill.Cell("Now", 300, 800));
        return c;
    }

    @Test
    public void theWheelReadsItsMiddleValues() {
        assertEquals(19 * 60 + 32, CarbFill.wheelShows(wheel(new int[]{18, 19, 20}, new int[]{17, 32, 47})));
        assertEquals(8 * 60 + 36, CarbFill.wheelShows(wheel(new int[]{8}, new int[]{36})));
        assertEquals(-1, CarbFill.wheelShows(Arrays.asList(new CarbFill.Cell("Boost start", 0, 0), new CarbFill.Cell("Now", 0, 50))));
    }

    @Test
    public void theMinutesMoveFirstThenTheHour() {
        // shows 18:17, planned 19:40 (quarter-hour steps): 32 is closer to 40 than 17 is, so tap 32
        CarbFill.Cell tap = CarbFill.wheelTap(wheel(new int[]{17, 18, 19}, new int[]{2, 17, 32}), at(19, 40));
        assertEquals("32", tap.text);
        // shows 18:47 (nearest quarter): now the hour, 19 below it
        tap = CarbFill.wheelTap(wheel(new int[]{17, 18, 19}, new int[]{32, 47, 2}), at(19, 40));
        assertEquals("19", tap.text);
        // at 19:47 nothing gets closer, and it is within the tolerance
        List<CarbFill.Cell> done = wheel(new int[]{18, 19, 20}, new int[]{32, 47, 2});
        assertNull(CarbFill.wheelTap(done, at(19, 40)));
        assertEquals(CarbFill.Later.AT_TIME, CarbFill.wheelState(done, NOW, at(19, 40)));
    }

    @Test
    public void aWheelOfSingleMinutesIsTurnedOneAtATime() {
        assertEquals("42", CarbFill.wheelTap(wheel(new int[]{18, 19, 20}, new int[]{40, 41, 42}), at(19, 45)).text);
        assertEquals("39", CarbFill.wheelTap(wheel(new int[]{18, 19, 20}, new int[]{39, 40, 41}), at(19, 30)).text);
        assertEquals(CarbFill.Later.AT_TIME, CarbFill.wheelState(wheel(new int[]{18, 19, 20}, new int[]{44, 45, 46}), NOW, at(19, 45)));
    }

    @Test
    public void aMinuteNearTheHourPicksTheRightHour() {
        // planned 19:59, minutes at 02: the closest time is 20:02, so the hour goes to 20
        assertEquals("20", CarbFill.wheelTap(wheel(new int[]{18, 19, 20}, new int[]{47, 2, 17}), at(19, 59)).text);
        assertEquals(CarbFill.Later.AT_TIME, CarbFill.wheelState(wheel(new int[]{19, 20, 21}, new int[]{47, 2, 17}), NOW, at(19, 59)));
    }

    @Test
    public void aWheelThatCantReachTheTimeIsStuck() {
        // only one value visible per column: nothing to tap
        assertEquals(CarbFill.Later.STUCK, CarbFill.wheelState(wheel(new int[]{18}, new int[]{30}), NOW, at(19, 40)));
        assertEquals(CarbFill.Later.NO_WHEEL, CarbFill.wheelState(new ArrayList<>(), NOW, at(19, 40)));
        assertEquals(CarbFill.Later.MOVE, CarbFill.wheelState(wheel(new int[]{17, 18, 19}, new int[]{29, 30, 31}), NOW, at(19, 40)));
    }

    @Test
    public void plannedOnTheHomeScreen() {
        List<String> planned = Arrays.asList("Auto mode", "On", "Planned boost", "19:47");
        assertTrue(CarbFill.plannedShown(planned, CarbFill.Kind.BOOST, NOW, at(19, 40)));
        assertTrue(CarbFill.plannedShown(Arrays.asList("Boost", "Starts at 19:45"), CarbFill.Kind.BOOST, NOW, at(19, 40)));
        assertFalse("wrong mode", CarbFill.plannedShown(planned, CarbFill.Kind.EASE, NOW, at(19, 40)));
        assertFalse("a timer: it is running", CarbFill.plannedShown(Arrays.asList("Boost", "02:00:00", "Planned"), CarbFill.Kind.BOOST, NOW, at(19, 40)));
        assertFalse("another time", CarbFill.plannedShown(Arrays.asList("Boost", "21:00"), CarbFill.Kind.BOOST, NOW, at(19, 40)));
        assertFalse("just the button", CarbFill.plannedShown(Arrays.asList("Boost", "Ease-off"), CarbFill.Kind.BOOST, NOW, at(19, 40)));
    }
}
