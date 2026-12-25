package studio.alans.fxwatcher;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A new CGM sensor's warm-up, read from CamAPS's home screen: "Sensor warmup", "Wait 60 minutes",
 * "56 mins left" (Libre 3 Plus, seen 25 Dec 2026). The status notification only says "Attempting"
 * with no glucose, which looks like signal loss, so the screen is the only proof. While it holds,
 * the no-glucose / auto mode alarm waits until a little after the warm-up should have ended. Bounded:
 * never more than 75 min after the screen was last read, and it ends with the first reading. Pure.
 */
final class SensorWarmup {

    private SensorWarmup() { }

    static final long AFTER_MS = 15 * 60_000L;   // auto mode takes a few readings to come back

    private static final Pattern LEFT = Pattern.compile("\\b(\\d{1,2})\\s*mins? left\\b");

    /** Minutes of warm-up left, or -1 if this screen doesn't show a warm-up. */
    static int minsLeft(List<String> texts) {
        boolean warmup = false;
        int mins = -1;
        for (String t : texts) {
            String l = t == null ? "" : t.toLowerCase(Locale.UK);
            if (l.contains("sensor warmup") || l.contains("sensor warm-up")) warmup = true;
            Matcher m = LEFT.matcher(l);
            if (m.find()) mins = Integer.parseInt(m.group(1));
        }
        return warmup && mins >= 0 && mins <= 60 ? mins : -1;
    }

    /** When the alarm may sound for a warm-up ending at {@code until} (0 = none): no earlier than this. */
    static long alarmFloor(long until) {
        return until > 0 ? until + AFTER_MS : 0;
    }
}
