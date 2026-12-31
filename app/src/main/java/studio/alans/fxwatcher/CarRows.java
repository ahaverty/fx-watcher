package studio.alans.fxwatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the Android Auto screen (CarScreen) shows: a glucose row, then the mutes. Pure Java so the rules are
 * unit tested.
 *
 * The mutes are the same snooze as the phone's: urgent lows ignore it. While an urgent low is ringing there
 * is no Silence row here either, so the car can never quiet a low.
 */
final class CarRows {

    private CarRows() { }

    static final String GLUCOSE = "glucose", SILENCE = "silence", MUTE_1 = "mute1", MUTE_2 = "mute2", UNMUTE = "unmute";

    static final class Row {
        final String id, title, text, badge, colour;

        Row(String id, String title, String text, String badge, String colour) {
            this.id = id;
            this.title = title;
            this.text = text;
            this.badge = badge;
            this.colour = colour;
        }
    }

    static final class Input {
        long now;
        double glucose = -1;            // mmol/L, < 0 when none
        long glucoseAt;
        boolean stale;                  // no reading for 15 min
        String trend = "unknown";       // rising, flat, falling, unknown
        String word = "";               // the widget's word and colour, so the car never says something else
        String colour = CalmState.GREY;
        double iob = Double.NaN;        // units, NaN when unknown
        boolean iobEstimated;
        long snoozeUntil;
        boolean alarming;               // an alarm is ringing now
        boolean lowAlarm;               // ... and it is about a low
        String problem = "";            // its title
    }

    static String arrow(String trend) {
        switch (trend) {
            case "rising": return " \u2197";
            case "falling": return " \u2198";
            case "flat": return " \u2192";
            default: return "";
        }
    }

    static Row glucose(Input in) {
        if (in.stale || in.glucose < 0) {
            String text = in.glucose < 0 || in.glucoseAt <= 0 ? "No recent reading" : "Nothing since " + Store.hm(in.glucoseAt);
            return new Row(GLUCOSE, "No glucose", text, "?", CalmState.GREY);
        }
        // The time of the reading, not its age: it stays true however long the car keeps showing it.
        StringBuilder text = new StringBuilder(in.word);
        if (text.length() > 0) text.append(", ");
        text.append("at ").append(Store.hm(in.glucoseAt));
        if (in.iob >= 0.05) {               // not NaN, and not "0.0 U"
            text.append(", ").append(in.iobEstimated ? "about " : "").append(String.format(Locale.US, "%.1f U active", in.iob));
        }
        return new Row(GLUCOSE, String.format(Locale.US, "%.1f", in.glucose) + arrow(in.trend), text.toString(), "", in.colour);
    }

    static List<Row> rows(Input in) {
        List<Row> out = new ArrayList<>();
        out.add(glucose(in));
        boolean muted = in.snoozeUntil > in.now;
        if (in.alarming && !in.lowAlarm) {
            out.add(new Row(SILENCE, "Silence this alarm", in.problem, "!", CalmState.ORANGE));
        }
        if (muted) {
            out.add(new Row(UNMUTE, "Cancel mute", "Muted until " + Store.hm(in.snoozeUntil), "\u00d7", CalmState.ORANGE));
        }
        String covers = "Lows still alarm";
        out.add(new Row(MUTE_1, "Mute 1 hour", covers, "1h", CalmState.GREY));
        out.add(new Row(MUTE_2, "Mute 2 hours", covers, "2h", CalmState.GREY));
        return out;
    }

    /** Hours a row mutes for, 0 when it is not a mute. */
    static double hours(String id) {
        return MUTE_1.equals(id) ? 1 : MUTE_2.equals(id) ? 2 : 0;
    }

    /** What the player card says after a tap, read from the state after it so it never claims a mute that isn't there. */
    static String confirmation(String id, Input after) {
        switch (id) {
            case MUTE_1:
            case MUTE_2:
                return after.snoozeUntil > after.now ? "Muted until " + Store.hm(after.snoozeUntil) : "Not muted";
            case UNMUTE:
                return after.snoozeUntil > after.now ? "Still muted until " + Store.hm(after.snoozeUntil) : "Mute cancelled";
            case SILENCE:
                return after.alarming ? "Still alarming" : "Alarm silenced";
            default:
                return "";
        }
    }
}
