package studio.alans.fxwatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the Android Auto screen (CarScreen) shows: a glucose row, "Took 15 g glucose", then the mutes. Pure Java so the rules are
 * unit tested.
 *
 * The mutes are the same snooze as the phone's: urgent lows ignore it. While an urgent low is ringing there
 * is no Silence row here either, so the car can never quiet a low.
 */
final class CarRows {

    private CarRows() { }

    static final String GLUCOSE = "glucose", SILENCE = "silence", MUTE_1 = "mute1", MUTE_2 = "mute2", UNMUTE = "unmute",
            TOOK = "took15", UNDO = "undo";

    /** The app's purple: only ever a low treatment. */
    private static final String LOW_TREAT = "#7A5CC4";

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
        String drive = "";              // DriveCheck.row: a low, or the wait after one
        long tookAt;                    // the last low treatment logged anywhere, 0 when none
        double tookGrams;
        boolean maybeLow;
        boolean undoable;               // ... and it was the car screen's, moments ago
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
        if (!in.drive.isEmpty()) {
            return new Row(GLUCOSE, String.format(Locale.US, "%.1f", in.glucose) + arrow(in.trend),
                    in.drive + ", at " + Store.hm(in.glucoseAt), "", in.colour);
        }
        StringBuilder text = new StringBuilder(in.word);
        if (text.length() > 0) text.append(", ");
        text.append("at ").append(Store.hm(in.glucoseAt));
        if (in.iob >= 0.05) {               // not NaN, and not "0.0 U"
            text.append(", ").append(in.iobEstimated ? "about " : "").append(String.format(Locale.US, "%.1f U active", in.iob));
        }
        return new Row(GLUCOSE, String.format(Locale.US, "%.1f", in.glucose) + arrow(in.trend), text.toString(), "", in.colour);
    }

    /**
     * The full page. When the picture has the number (the graph), the words don't repeat it: the status is the big
     * line and the time the small one. Without a graph the number is here.
     */
    static Row card(Input in, boolean numberInPicture) {
        Row g = glucose(in);
        String status = in.drive.isEmpty() ? in.word : in.drive;
        if (!numberInPicture || in.stale || in.glucose < 0 || status.isEmpty()) return g;
        return new Row(GLUCOSE, status, "A" + g.text.substring(status.length() + 3), "", g.colour);
    }

    static final String RANGE = "graph_range";

    /** The buttons on the full page, at most three: 15 g when low or heading there (or its undo), the bell, and how far back the graph goes. */
    static List<String> buttons(Input in, boolean graph) {
        List<String> out = new ArrayList<>();
        if (in.undoable) out.add(UNDO);
        else if (in.maybeLow) out.add(TOOK);
        out.add(in.alarming && !in.lowAlarm ? SILENCE : in.snoozeUntil > in.now ? UNMUTE : MUTE_1);
        if (graph) out.add(RANGE);
        return out;
    }

    static String buttonName(String id) {
        switch (id) {
            case TOOK: return "Took 15 g glucose";
            case UNDO: return "Undo 15 g";
            case SILENCE: return "Silence this alarm";
            case UNMUTE: return "Cancel mute";
            case RANGE: return "Change graph time";
            default: return "Mute 1 hour";
        }
    }

    static List<Row> rows(Input in) {
        List<Row> out = new ArrayList<>();
        out.add(glucose(in));
        // Always second, so it is where you expect it. Undo comes right under it.
        boolean recent = in.tookAt > 0 && in.now >= in.tookAt && in.now - in.tookAt <= CalmState.TREATED_WINDOW;
        out.add(new Row(TOOK, recent ? "Took another 15 g" : "Took 15 g glucose",
                recent ? Math.round(in.tookGrams) + " g logged at " + Store.hm(in.tookAt) : "Logs it, not in CamAPS",
                "15", LOW_TREAT));
        if (in.undoable) out.add(new Row(UNDO, "Undo 15 g", "If that was a mistake", "\u00d7", CalmState.ORANGE));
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
            case TOOK:
                return after.undoable ? "15 g logged at " + Store.hm(after.tookAt) : "Not logged, try again";
            case UNDO:
                return after.undoable ? "Still logged" : "15 g removed";
            case SILENCE:
                return after.alarming ? "Still alarming" : "Alarm silenced";
            default:
                return "";
        }
    }
}
