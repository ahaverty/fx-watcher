package studio.alans.fxwatcher;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A new CGM sensor's warm-up. The status notification only says "Attempting" with no glucose, which
 * looks like signal loss, so it is known from either of two things:
 *   the sensor's start (SensorSwap: "Sensor paired successfully." etc., or a new Dexcom bond), or
 *   CamAPS's home screen: "Sensor warmup", "Wait 60 minutes", "56 mins left" (Libre 3 Plus, seen
 *   25 Dec 2026), which has the exact minutes but only if that screen is opened. On that day the
 *   start was seen at 14:59 and the countdown never was, so the start has to be enough by itself.
 * While it holds, the no-glucose / auto mode alarm waits until a little after the warm-up should have
 * ended. Bounded: never more than 75 min after the start or the last countdown read, and it ends with
 * the first new reading or if the sensor is stopped. Lows are never held. Pure.
 */
final class SensorWarmup {

    private SensorWarmup() { }

    static final long AFTER_MS = 15 * 60_000L;   // auto mode takes a few readings to come back

    static final long LIBRE_MS = 60 * 60_000L;
    static final long DEXCOM_MS = 30 * 60_000L;
    static final long OLD_READING_MS = 5 * 60_000L;

    private static final Pattern LEFT = Pattern.compile("\\b(\\d{1,2})\\s*min(?:ute)?s?\\s+(?:left|remaining)\\b");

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

    /** When a sensor started at {@code startedAt} ends its warm-up. name: its Bluetooth name, null if not seen. */
    static long until(long startedAt, String name) {
        boolean dexcom = name != null && name.startsWith(SensorSwap.BOND_PREFIX);
        return startedAt + (dexcom ? DEXCOM_MS : LIBRE_MS);
    }

    /**
     * Whether a glucose value means the warm-up is over. CamAPS can still show the old sensor's last
     * value for a moment, so a value that was already there when the warm-up was noticed doesn't count
     * for 5 min. oldValueAt: when that was, 0 if there was no value then or it has gone since.
     */
    static boolean readingEnds(long oldValueAt, long now) {
        return oldValueAt == 0 || now - oldValueAt >= OLD_READING_MS;
    }

    /** When the alarm may sound for a warm-up ending at {@code until} (0 = none): no earlier than this. */
    static long alarmFloor(long until) {
        return until > 0 ? until + AFTER_MS : 0;
    }
}
