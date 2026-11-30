package studio.alans.fxwatcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WidgetConfirmTest {

    @Test
    public void onlyTheSameButtonWithinSixSecondsIsArmed() {
        String k = WidgetConfirm.lowKey(15);
        assertTrue(WidgetConfirm.armed(k, k, 1_000L, 1_000L));
        assertTrue(WidgetConfirm.armed(k, k, 1_000L, 6_999L));
        assertFalse("too late", WidgetConfirm.armed(k, k, 1_000L, 7_000L));
        assertFalse("another button", WidgetConfirm.armed(WidgetConfirm.lowKey(20), k, 1_000L, 2_000L));
        assertFalse("nothing armed", WidgetConfirm.armed(k, null, 0L, 2_000L));
        assertFalse("clock went back", WidgetConfirm.armed(k, k, 5_000L, 4_000L));
    }

    @Test
    public void hypoAmountsAreValidLowTreatments() {
        assertTrue(CarbOptions.validLow(CarbOptions.LOW_DEFAULT_G));
    }
}
