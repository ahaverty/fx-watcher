package studio.alans.fxwatcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.List;

/**
 * Might be pressure (29 Dec 2026, Alan: compression lows in bed since the Libre 3 Plus). Lying on the sensor makes
 * it read low for a while: a sudden cliff out of a level line, where a real low bends down more slowly.
 *
 * suspect(): at least 1.5 below the highest reading of the last 8 min, with the 25 min before that peak not already
 * falling (0.04 a minute or faster). Night hours only, and never within 2.5 h of a bolus, when a real low is likelier.
 * Checked against past nights: docs/pressure-low-backtest.md.
 *
 * It only ever ADDS words: a line on the Low coming and Treat early notes, or, when neither is going out and the
 * glance says low or low soon, one silent note of its own. It never holds, delays or softens a low alert, never says
 * not to treat, and cannot change what CamAPS sees or does. The shape is a hint, not proof: hence the fingerstick.
 */
final class Pressure {

    private Pressure() { }

    static final long MIN = 60_000L;
    static final double DROP = 1.5, CALM_RATE = 0.04;
    static final long DROP_WINDOW = 8 * MIN, BEFORE = 25 * MIN, BEFORE_SPAN = 12 * MIN, MAX_AGE = 7 * MIN;
    static final long BOLUS_QUIET = 150 * MIN;
    /** The suspicion lasts this long after the cliff was last seen; one note of its own an hour. */
    static final long HOLD = 20 * MIN, COOLDOWN = 60 * MIN, LIFE = 30 * MIN;

    static final String CH = "pressure";
    static final int ID = 42;
    static final String TITLE = "Might be pressure on the sensor";
    static final String TEXT = "Sudden drop. Roll off that arm and fingerstick. If you can't, treat it as a low.";
    static final String LINE = " Might be pressure: roll off that arm and fingerstick. If you can't, treat it as a low.";

    /** The cliff shape at the newest reading. readings {ms, mmol/L} oldest first. */
    static boolean suspect(List<double[]> r, long now) {
        int n = r.size();
        if (n < 4) return false;
        double[] last = r.get(n - 1);
        if (now - last[0] > MAX_AGE) return false;
        int peak = -1;
        for (int i = n - 2; i >= 0 && last[0] - r.get(i)[0] <= DROP_WINDOW; i--) {
            if (peak < 0 || r.get(i)[1] > r.get(peak)[1]) peak = i;
        }
        if (peak < 0 || r.get(peak)[1] - last[1] < DROP - 1e-9) return false;
        int from = peak;
        while (from > 0 && r.get(peak)[0] - r.get(from - 1)[0] <= BEFORE) from--;
        int cnt = peak - from + 1;
        if (cnt < 3 || r.get(peak)[0] - r.get(from)[0] < BEFORE_SPAN) return false;
        double mx = 0, my = 0;
        for (int i = from; i <= peak; i++) {
            mx += (r.get(i)[0] - last[0]) / MIN / cnt;
            my += r.get(i)[1] / cnt;
        }
        double sxx = 0, sxy = 0;
        for (int i = from; i <= peak; i++) {
            double x = (r.get(i)[0] - last[0]) / MIN - mx;
            sxx += x * x;
            sxy += x * (r.get(i)[1] - my);
        }
        return sxx > 0 && sxy / sxx >= -CALM_RATE;
    }

    /** lastBolusAt: 0 when none is known. */
    static boolean suspect(List<double[]> r, long now, boolean night, long lastBolusAt) {
        if (!night || (lastBolusAt > 0 && now - lastBolusAt < BOLUS_QUIET)) return false;
        return suspect(r, now);
    }

    /** Whether a cliff seen at suspectAt still counts now. */
    static boolean active(long suspectAt, long now) {
        return suspectAt > 0 && now >= suspectAt && now - suspectAt <= HOLD;
    }

    /** Worth its own note: low or low soon, not a fast fall from up high. */
    static boolean wanted(GlanceStatus.Result r) {
        return r.loud() && r.value < GlanceStatus.SOON_BELOW;
    }

    // ---- on the phone ----

    static boolean active(Context c, long now) {
        return active(Store.p(c).getLong(Store.PRESSURE_AT, 0), now);
    }

    /** Before the low notes are worked out, so they can carry the line. */
    static void before(Context c, NudgeRules.GlucoseLog g, long now) {
        try {
            SharedPreferences p = Store.p(c);
            long bolus = 0;
            for (NudgeRules.Bolus b : NudgeRules.BolusLog.load(p.getString(Store.NUDGE_BOLUSES, "")).items) {
                if (b.at <= now) bolus = Math.max(bolus, b.at);
            }
            if (!suspect(g.items, now, Phone.night(c, now), bolus)) return;
            if (!active(c, now)) Store.logCam(c, "Sudden night drop: might be pressure on the sensor");
            p.edit().putLong(Store.PRESSURE_AT, now).apply();
        } catch (Exception ignored) { }      // a hint must never stop a low warning
    }

    /** After the low notes: a silent note of its own if neither of them has just gone out to say it. */
    static void after(Context c, NudgeRules.GlucoseLog g, long now) {
        try {
            SharedPreferences p = Store.p(c);
            GlanceStatus.Result r = GlanceStatus.compute(g.items, now, Double.NaN);
            if (!wanted(r)) {
                if (r.value >= GlanceStatus.LOW_SIDE) dismiss(c);
                return;
            }
            if (!active(c, now) || now - p.getLong(Store.PRESSURE_SAID, 0) < COOLDOWN) return;
            show(c);
            said(c, now);
            Store.logCam(c, "Might be pressure note shown (silent)");
        } catch (Exception ignored) { }
    }

    /** The line to add to a low note going out now ("" when there is no suspicion). */
    static String line(Context c, long now) {
        try {
            if (!active(c, now)) return "";
            said(c, now);
            return LINE;
        } catch (Exception e) {
            return "";
        }
    }

    private static void said(Context c, long now) {
        Store.p(c).edit().putLong(Store.PRESSURE_SAID, now).apply();
    }

    static void show(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH, "Might be pressure", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("At night, when a sudden drop looks like lying on the sensor. Silent, no buzz.");
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setShowBadge(false);
        ch.enableLights(false);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getBroadcast(c, 421,
                new Intent(c, ActionReceiver.class).setAction(ActionReceiver.OPEN_CAMAPS),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(ID, new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(TITLE)
                .setContentText(TEXT)
                .setStyle(new Notification.BigTextStyle().bigText(TEXT))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(LIFE)
                .setContentIntent(open)
                .build());
    }

    static void dismiss(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID);
    }
}
