package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.LongFunction;

/** The duplicate bolus guard (DupGuard), with the real cases from Alan's data, Oct-Dec 2026. */
public class DupGuardTest {

    private static final ZoneId DUBLIN = ZoneId.of("Europe/Dublin");
    private static final long MIN = 60_000L, SEC = 1000L;
    private static final double NO = Double.NaN;

    private static long t(String s) {
        return LocalDateTime.parse(s.replace(' ', 'T')).atZone(DUBLIN).toInstant().toEpochMilli();
    }

    private static final LongFunction<String> HM = ms -> {
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.UK);
        f.setTimeZone(TimeZone.getTimeZone(DUBLIN));
        return f.format(new Date(ms));
    };

    private static DupGuard.Decision calc(DupGuard g, double carbs, long now) {
        return g.screen(DupGuard.Kind.CALC, carbs, false, now, -1, false, HM);
    }

    private static DupGuard.Decision home(DupGuard g, long now) {
        return g.screen(null, NO, false, now, -1, false, HM);
    }

    /** One calculator bolus the way the reader sees it: calculator, Deliver (countdown), delivery, home. */
    private static void bolus(DupGuard g, double carbs, double units, long at) {
        calc(g, NO, at - 40 * SEC);
        calc(g, carbs, at - 20 * SEC);
        g.screen(DupGuard.Kind.CALC, carbs, true, at, -1, false, HM);    // countdown on screen
        g.deliverTapped(carbs, units, at, false);
        g.deliverTapped(carbs, units, at + 2 * SEC, false);             // next tick of the same countdown
        calc(g, carbs, at + 10 * SEC);                                    // calculator still there after it
        g.delivered(at + 50 * SEC, units, carbs, at + 50 * SEC);
        home(g, at + 60 * SEC);
    }

    @Test
    public void riga_46g_twice_two_minutes_apart_gets_the_card() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        assertEquals(1, g.entries.size());
        assertTrue(g.entries.get(0).delivered);
        long now = t("2026-12-06 15:58");
        DupGuard.Decision first = calc(g, NO, now);
        assertEquals(DupGuard.Action.SOFT, first.action);   // opened 2 min after a bolus
        assertEquals("Last bolus 2 min ago (6.6 U).", first.message);
        DupGuard.Decision d = calc(g, 46, now + 15 * SEC);
        assertEquals(DupGuard.Action.SHOW, d.action);
        assertEquals("You already entered 46 g at 15:56 (6.6 U delivered). CamAPS can take a few minutes to show it. "
                + "Only continue if this is new food.", d.message);
        // still on screen: shown once only
        assertEquals(DupGuard.Action.NONE, calc(g, 46, now + 20 * SEC).action);
    }

    @Test
    public void the_card_counts_a_deliver_tap_not_yet_confirmed() {
        DupGuard g = new DupGuard();
        long at = t("2026-12-06 15:56");
        calc(g, 46, at - 20 * SEC);
        g.deliverTapped(46, 6.6, at, false);   // "Delivering", no Delivered yet
        home(g, at + 30 * SEC);
        DupGuard.Decision d = calc(g, 46, at + 2 * MIN);
        assertEquals(DupGuard.Action.SHOW, d.action);
        assertTrue(d.message.startsWith("You already entered 46 g at 15:56 (Deliver tapped, not confirmed yet)."));
    }

    @Test
    public void the_same_screen_after_its_own_deliver_is_not_a_duplicate() {
        DupGuard g = new DupGuard();
        long at = t("2026-12-06 15:56");
        assertEquals(DupGuard.Action.NONE, calc(g, 46, at - 30 * SEC).action);
        g.deliverTapped(46, 6.6, at, false);
        assertEquals(DupGuard.Action.NONE, calc(g, 46, at + 5 * SEC).action);
        g.delivered(at + 50 * SEC, 6.6, 46, at + 50 * SEC);
        assertEquals(DupGuard.Action.NONE, calc(g, 46, at + 70 * SEC).action);
    }

    @Test
    public void answered_once_stays_down_for_that_screen() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        long now = t("2026-12-06 15:58");
        assertEquals(DupGuard.Action.SHOW, calc(g, 46, now).action);
        g.answer();
        assertEquals(DupGuard.Action.NONE, calc(g, 46, now + 10 * SEC).action);
        assertEquals(DupGuard.Action.NONE, calc(g, 40, now + 20 * SEC).action);
        // a new visit to the calculator asks again
        home(g, now + 30 * SEC);
        assertEquals(DupGuard.Action.SHOW, calc(g, 46, now + 40 * SEC).action);
    }

    @Test
    public void leaving_the_screen_or_a_delivery_takes_the_card_down() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        long now = t("2026-12-06 15:58");
        assertEquals(DupGuard.Action.SHOW, calc(g, 46, now).action);
        assertEquals(DupGuard.Action.HIDE, home(g, now + 5 * SEC).action);
        assertEquals(DupGuard.Action.NONE, home(g, now + 6 * SEC).action);
    }

    @Test
    public void changing_the_carbs_to_something_new_lets_it_through() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        long now = t("2026-12-06 15:58");
        assertEquals(DupGuard.Action.SHOW, calc(g, 46, now).action);
        assertEquals(DupGuard.Action.HIDE, calc(g, 20, now + 10 * SEC).action);
    }

    @Test
    public void second_course_with_different_carbs_is_left_alone() {
        // 18 Oct 2026: 30 g then 43 g 26 min later; 27 Oct: 22 g then 15 g 12 min later.
        DupGuard g = new DupGuard();
        bolus(g, 30, 4.3, t("2026-10-18 17:47"));
        assertEquals(DupGuard.Action.NONE, calc(g, 43, t("2026-10-18 18:13")).action);
        DupGuard h = new DupGuard();
        bolus(h, 22, 2.6, t("2026-10-27 12:21"));
        // 15 g is not like 22 g, and the bolus was over 10 min ago: nothing at all
        assertEquals(DupGuard.Action.NONE, calc(h, 15, t("2026-10-27 12:33")).action);
    }

    @Test
    public void a_repeat_pint_after_15_minutes_only_gets_the_line() {
        // 6 Nov 2026: 16 g per pint, 20:09 and 20:25.
        DupGuard g = new DupGuard();
        bolus(g, 16, 2.3, t("2026-11-06 20:09"));
        DupGuard.Decision d = calc(g, 16, t("2026-11-06 20:25"));
        assertEquals(DupGuard.Action.SOFT, d.action);
        assertEquals("You entered 16 g 16 min ago.", d.message);
    }

    @Test
    public void under_15g_is_never_guarded() {
        DupGuard g = new DupGuard();
        bolus(g, 10, 1.3, t("2026-10-14 00:17"));
        DupGuard.Decision d = calc(g, 10, t("2026-10-14 00:24"));
        assertEquals(DupGuard.Action.SOFT, d.action);
        assertEquals("Last bolus 7 min ago (1.3 U).", d.message);
    }

    @Test
    public void older_than_30_min_is_forgotten() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:00"));
        assertEquals(DupGuard.Action.NONE, calc(g, 46, t("2026-12-06 15:40")).action);
    }

    @Test
    public void a_slow_meal_after_a_bolus_of_the_same_size_is_the_normal_split() {
        // 23 Oct 2026: 40 g bolus at 18:38, Slowly absorbed meal 40 g a minute later.
        DupGuard g = new DupGuard();
        bolus(g, 40, 5.7, t("2026-10-23 18:38"));
        assertEquals(DupGuard.Action.NONE,
                g.screen(DupGuard.Kind.SLOW, 40, false, t("2026-10-23 18:39"), -1, false, HM).action);
    }

    @Test
    public void the_same_slow_meal_added_twice_gets_the_card() {
        // 5 Dec 2026: Slowly absorbed meal 17 g at 17:30 and again at 17:53 (the plan had one).
        DupGuard g = new DupGuard();
        long at = t("2026-12-05 17:30");
        g.mealConfirmed(DupGuard.Kind.SLOW, 17, at, false);
        DupGuard.Decision d = g.screen(DupGuard.Kind.SLOW, 17, false, at + 8 * MIN, -1, false, HM);
        assertEquals(DupGuard.Action.SHOW, d.action);
        assertEquals("You already added 17 g at 17:30 (slowly absorbed meal). CamAPS can take a few minutes to show it. "
                + "Only continue if this is new food.", d.message);
        // 23 min later it is only the line
        DupGuard h = new DupGuard();
        h.mealConfirmed(DupGuard.Kind.SLOW, 17, at, false);
        assertEquals(DupGuard.Action.SOFT, h.screen(DupGuard.Kind.SLOW, 17, false, at + 23 * MIN, -1, false, HM).action);
    }

    @Test
    public void the_line_uses_camaps_own_active_insulin_when_fresh() {
        DupGuard g = new DupGuard();
        bolus(g, 30, 3.2, t("2026-12-07 12:00"));
        DupGuard.Decision d = g.screen(DupGuard.Kind.CALC, NO, false, t("2026-12-07 12:08"), 3.2, true, HM);
        assertEquals("Last bolus 8 min ago, 3.2 U still on board.", d.message);
    }

    @Test
    public void a_correction_with_no_carbs_still_gives_the_line() {
        DupGuard g = new DupGuard();
        long at = t("2026-12-07 12:00");
        g.delivered(at, 1.5, NO, at);
        assertEquals("Last bolus 5 min ago (1.5 U).", calc(g, NO, at + 5 * MIN).message);
        assertEquals(DupGuard.Action.NONE, calc(g, 20, at + 5 * MIN + 10 * SEC).action);
    }

    @Test
    public void carbs_added_later_reach_the_entry() {
        DupGuard g = new DupGuard();
        long at = t("2026-12-06 15:56");
        g.delivered(at, 6.6, NO, at);              // NEW without the calculator's carbs
        g.delivered(at, 6.6, 46, at + 30 * SEC);   // UPDATE
        assertEquals(1, g.entries.size());
        assertEquals(46, g.entries.get(0).carbs, 0.001);
        assertEquals(DupGuard.Action.SHOW, calc(g, 46, at + 2 * MIN).action);
    }

    @Test
    public void nothing_new_while_a_delivery_is_on_screen() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        long now = t("2026-12-06 15:58");
        assertEquals(DupGuard.Action.NONE, g.screen(DupGuard.Kind.CALC, 46, true, now, -1, false, HM).action);
    }

    @Test
    public void similar_carbs() {
        assertTrue(DupGuard.similar(46, 46));
        assertTrue(DupGuard.similar(20, 22));
        assertTrue(DupGuard.similar(40, 50));      // 25%
        assertTrue(DupGuard.similar(15, 20));      // 5 g
        assertFalse(DupGuard.similar(15, 22));
        assertFalse(DupGuard.similar(30, 43));
        assertFalse(DupGuard.similar(10, 10));     // under 15 g
        assertFalse(DupGuard.similar(46, NO));
    }

    @Test
    public void entries_survive_a_restart() {
        DupGuard g = new DupGuard();
        bolus(g, 46, 6.6, t("2026-12-06 15:56"));
        g.mealConfirmed(DupGuard.Kind.SLOW, 17, t("2026-12-06 15:57"), true);
        DupGuard h = new DupGuard();
        h.loadEntries(g.save());
        assertEquals(g.save(), h.save());
        assertTrue(h.entries.get(1).sim);
        assertEquals(DupGuard.Action.SHOW, calc(h, 46, t("2026-12-06 15:58")).action);
        DupGuard bad = new DupGuard();
        bad.loadEntries("garbage");
        assertEquals(0, bad.entries.size());
        assertNull(bad.match(DupGuard.Kind.CALC, 46, Long.MAX_VALUE, 0, DupGuard.GUARD_WINDOW));
        assertNotNull(h.match(DupGuard.Kind.CALC, 46, t("2026-12-06 15:58"), t("2026-12-06 15:58"), DupGuard.GUARD_WINDOW));
    }
}
