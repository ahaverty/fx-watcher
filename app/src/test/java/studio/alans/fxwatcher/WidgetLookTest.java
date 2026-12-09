package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The calm widget's words and colours (v3.18.0 redesign). */
public class WidgetLookTest {

    @Test
    public void amountsAreCarbsNeverInsulin() {
        assertEquals("15 g", CalmCarbWidget.faceText(15, null));
        assertEquals("15 g  hypo", CalmCarbWidget.faceText(15, "hypo"));
        assertEquals("32 g  plan", CalmCarbWidget.faceText(32, "plan"));
        assertFalse(CalmCarbWidget.faceText(20, null).contains("bolus"));
        assertFalse(CalmCarbWidget.faceText(20, null).contains("U"));
    }

    @Test
    public void onlyInRangeIsQuiet() {
        CalmState.Result r = new CalmState.Result();
        r.color = CalmState.GREEN;
        assertTrue(CalmCarbWidget.quiet(r));
        r.color = "#1FA47F";
        assertTrue("case does not matter", CalmCarbWidget.quiet(r));
        r.color = CalmState.RED;
        assertFalse(CalmCarbWidget.quiet(r));
        r.color = "#c29000";
        assertFalse("low side is coloured", CalmCarbWidget.quiet(r));
        r.color = CalmState.GREEN;
        r.stale = true;
        assertFalse("no data is never quiet green", CalmCarbWidget.quiet(r));
    }

    @Test
    public void everyBandColourHasALightPartner() {
        for (String key : new String[]{"low", "low_soon", "low_side", "ok", "high", "very_high"}) {
            assertEquals(key, GlanceStatus.colourOf(key, false), CalmCarbWidget.lightOf(GlanceStatus.colourOf(key, true)));
        }
        assertEquals("#d0312d", CalmCarbWidget.lightOf(CalmState.RED));
        assertEquals("#123456", CalmCarbWidget.lightOf("#123456"));
    }
}
