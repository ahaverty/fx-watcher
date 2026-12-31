package studio.alans.fxwatcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;

import org.json.JSONObject;

import java.util.List;
import java.util.Locale;

/**
 * Treat early (10 Dec 2026, Alan: "I don't get any proactive kind of ping, so I don't want it alarming me. But an
 * obvious enough notification to suggest that I treat the low early"). Fast carbs take about 10 to 15 min to
 * work, so the heads-up comes when the glance projection says 3.9 is about 15 min away: treat then and it lands
 * before the low.
 *
 * Fires when (all of): the glance's straight line reaches 3.9 within 15 min (GlanceStatus.lowInMin), glucose 3.9
 * to 8, 1 U or more on board (the glance's insulin gate; unknown insulin never fires), still falling over the
 * last 10 min (2+ readings, 0.02 a minute or more), no hypo treatment or carbs logged in the last 15 min, not
 * treating, no "Low coming" from FX Watcher in the last 30 min. One per episode: none again for 30 min, nor while
 * one is out, nor for 30 min after a reading under 3.9.
 * Goes away when glucose is back above 4.5 and flat or rising, under 3.9 (CamAPS has it then), carbs are logged,
 * or after 45 min.
 *
 * Backtest on 58 days of Nightscout (10 Dec 2026): 78 heads-ups, 9.3 a week; 49% went under 3.9 within 45 min,
 * 37% bottomed 3.9 to 4.5, 14% bottomed above 4.5. Of the 27 lows the glance had called "Falling, may go low",
 * 17 got one (15 of them 10+ min ahead, median 10 min); 6 of the 10 missed already had carbs logged.
 *
 * The amount follows his team's leaflet: 5 g heading low, 10 g when already under 4.5 and falling fast
 * (0.1 a minute or more). Never insulin units. Delivery: one short buzz, no sound, no repeat, no full-screen
 * intent, its own channel ("Treat early") so it can be tuned in Android settings. Pure rules are unit tested.
 */
final class TreatEarly {

    private TreatEarly() { }

    static final long MIN = 60_000L;
    static final int AHEAD_MIN = 15;
    static final double LOW = 3.9, BELOW = 8.0, IOB_MIN = 1.0;
    static final double TURN_RATE = 0.02;                 // flat or rising over the last 10 min: not now
    static final double BIG_BELOW = 4.5, FAST_RATE = 0.10;
    static final double CLEAR_ABOVE = 4.5;
    static final int SMALL_G = 5, BIG_G = 10;
    static final long FOOD_QUIET = 15 * MIN, COOLDOWN = 30 * MIN, AFTER_LOW = 30 * MIN, LIFE = 45 * MIN;
    static final long RECENT_WINDOW = 11 * MIN, RECENT_SPAN = 4 * MIN, MAX_AGE = 7 * MIN;

    static final String CH = "treat_early";
    static final int ID = 41;
    private static final int REQ_SMALL = 411, REQ_BIG = 412, REQ_NOT_NOW = 413, REQ_OPEN = 414;
    static final String LABEL = "treat early";

    enum Action { NONE, FIRE, CLEAR }

    static final class State {
        long firedAt, lowAt;
        boolean out;               // a heads-up is out and not cleared yet

        String save() {
            return firedAt + "," + lowAt + "," + (out ? 1 : 0);
        }

        static State load(String s) {
            State st = new State();
            if (s == null || s.isEmpty()) return st;
            try {
                String[] a = s.split(",");
                st.firedAt = Long.parseLong(a[0]);
                st.lowAt = Long.parseLong(a[1]);
                st.out = "1".equals(a[2]);
            } catch (Exception e) {
                return new State();
            }
            return st;
        }
    }

    static final class Decision {
        Action action = Action.NONE;
        double glucose;
        int grams, aheadMin;
        String why = "";
    }

    /** mmol/L a minute over the readings in the last 11 min (2+ spanning 4+ min), NaN when there are not enough. */
    static double recentSlope(List<double[]> items, long now) {
        int n = items.size();
        if (n < 2) return Double.NaN;
        double last = items.get(n - 1)[0];
        if (now - last > MAX_AGE) return Double.NaN;
        int j = n - 1;
        while (j > 0 && items.get(j - 1)[0] >= last - RECENT_WINDOW) j--;
        if (n - j < 2 || last - items.get(j)[0] < RECENT_SPAN) return Double.NaN;
        double mx = 0, my = 0;
        for (int k = j; k < n; k++) {
            mx += (items.get(k)[0] - last) / MIN;
            my += items.get(k)[1];
        }
        mx /= n - j;
        my /= n - j;
        double sxx = 0, sxy = 0;
        for (int k = j; k < n; k++) {
            double x = (items.get(k)[0] - last) / MIN - mx;
            sxx += x * x;
            sxy += x * (items.get(k)[1] - my);
        }
        return sxx == 0 ? Double.NaN : sxy / sxx;
    }

    /** 10 g when already under 4.5 and falling 0.1 a minute or faster, else 5 g. */
    static int grams(double glucose, double slope) {
        return glucose < BIG_BELOW && !Double.isNaN(slope) && slope <= -FAST_RATE + 1e-9 ? BIG_G : SMALL_G;
    }

    /**
     * Feed every reading. foodAt: the last hypo treatment or carbs logged (0 = none). lowComing: FX Watcher's own
     * "Low coming" went out in the last 30 min. Updates st.
     */
    static Decision decide(State st, List<double[]> readings, long now, double iob, long foodAt,
                           boolean lowComing, boolean treating) {
        Decision d = new Decision();
        int n = readings.size();
        if (n == 0 || now - readings.get(n - 1)[0] > MAX_AGE) return d;
        double g = readings.get(n - 1)[1];
        d.glucose = g;
        double recent = recentSlope(readings, now);
        if (g < LOW) {
            st.lowAt = now;
            if (st.out) {
                st.out = false;
                d.action = Action.CLEAR;
                d.why = "under 3.9";
            }
            return d;
        }
        if (st.out) {
            boolean back = g > CLEAR_ABOVE && !Double.isNaN(recent) && recent > -TURN_RATE;
            boolean fed = foodAt > st.firedAt;
            boolean old = now - st.firedAt >= LIFE;
            if (back || fed || old || treating) {
                st.out = false;
                d.action = Action.CLEAR;
                d.why = back ? "back above 4.5 and not falling" : fed ? "carbs logged" : treating ? "treating" : "45 min up";
            }
            return d;
        }
        if (treating || lowComing) return d;
        if (now - st.firedAt < COOLDOWN || now - st.lowAt < AFTER_LOW) return d;
        if (foodAt > 0 && now >= foodAt && now - foodAt < FOOD_QUIET) return d;
        if (g >= BELOW || Double.isNaN(iob) || iob < IOB_MIN) return d;
        if (Double.isNaN(recent) || recent > -TURN_RATE) return d;
        GlanceStatus.Result r = GlanceStatus.compute(readings, now, iob);
        if (r.lowInMin < 0 || r.lowInMin > AHEAD_MIN) return d;
        st.firedAt = now;
        st.out = true;
        d.action = Action.FIRE;
        d.grams = grams(g, r.slope);
        d.aheadMin = GlanceStatus.inMin(r.lowInMin);
        d.why = String.format(Locale.US, "glucose %.1f, falling %.2f/min, 3.9 in about %d min, %.1f U on board",
                g, -r.slope, r.lowInMin, iob);
        return d;
    }

    static String title(double glucose) {
        return String.format(Locale.US, "Treat early: %.1f falling", glucose);
    }

    static String text(int aheadMin, int grams) {
        return "Low likely in about " + aheadMin + " min. " + grams + " g fast carbs now could head it off.";
    }

    // ---- on the phone ----

    static boolean enabled(SharedPreferences p) {
        return p.getBoolean(Store.TREAT_EARLY, true);
    }

    /** Called with every CamAPS reading, after LowWarnings. */
    static synchronized void reading(Context c, NudgeRules.GlucoseLog g, long now) {
        SharedPreferences p = Store.p(c);
        State st = State.load(p.getString(Store.TREAT_EARLY_STATE, ""));
        boolean wasOut = st.out;
        if (!enabled(p)) {
            if (wasOut) dismiss(c);
            p.edit().putString(Store.TREAT_EARLY_STATE, "").apply();
            return;
        }
        LowWarning.Tracker t = LowWarning.Tracker.load(p.getString(Store.LOWWARN_TRACKER, ""));
        boolean lowComing = t.lastWarnAt > 0 && now - t.lastWarnAt < COOLDOWN && t.warnAt == t.lastWarnAt;
        long foodAt = Math.max(p.getLong(Store.HYPO_AT, 0), p.getLong(Store.MEAL_AT, 0));
        boolean treating = p.getLong(Store.TREAT_UNTIL, 0) > now;
        Decision d = decide(st, g.items, now, LowWarnings.iob(p, now), foodAt, lowComing, treating);
        p.edit().putString(Store.TREAT_EARLY_STATE, st.save()).apply();
        if (d.action == Action.FIRE) {
            Store.logCam(c, "Treat early sent (" + d.why + "), " + d.grams + " g");
            String text = text(d.aheadMin, d.grams) + Pressure.line(c, now);
            show(c, title(d.glucose), text);
            DriveWatch.mirror(c, CarText.treatEarly(d.glucose, d.grams));
            CamapsListener.cancelCopilotLow(c);
            note(c, title(d.glucose) + ". " + text, now);
        } else if (d.action == Action.CLEAR) {
            Store.logCam(c, "Treat early cleared (" + d.why + ")");
            dismiss(c);
        }
    }

    private static void note(Context c, String msg, long now) {
        if (!Nightscout.configured(c)) return;
        try {
            JSONObject t = Nightscout.treatment("Note", now, "fx-watcher-treat-early");
            t.put("notes", NudgeRules.note(msg));
            Nightscout.postTreatment(c, t);
        } catch (Exception ignored) { }
    }

    static void channel(Context c) {
        NotificationChannel ch = new NotificationChannel(CH, "Treat early", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("A heads-up to take a few grams of fast carbs about 15 min before a likely low. "
                + "One short buzz, no sound.");
        ch.setSound(null, null);
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 220});
        ch.setShowBadge(false);
        ch.enableLights(false);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private static PendingIntent took(Context c, int grams, int req) {
        Intent i = new Intent(c, CarbFillActivity.class)
                .putExtra(CarbFillActivity.EXTRA_GRAMS, grams)
                .putExtra(CarbFillActivity.EXTRA_LABEL, LABEL)
                .putExtra(CarbFillActivity.EXTRA_LOW, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void show(Context c, String title, String text) {
        channel(c);
        PendingIntent open = PendingIntent.getBroadcast(c, REQ_OPEN,
                new Intent(c, ActionReceiver.class).setAction(ActionReceiver.NUDGE_OPEN),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent notNow = PendingIntent.getBroadcast(c, REQ_NOT_NOW,
                new Intent(c, ActionReceiver.class).setAction(ActionReceiver.TREAT_EARLY_NOT_NOW),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Icon icon = Icon.createWithResource(c, R.drawable.ic_stat);
        Notification.Builder b = new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setShowWhen(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(LIFE)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(icon, "Took " + SMALL_G + " g", took(c, SMALL_G, REQ_SMALL)).build())
                .addAction(new Notification.Action.Builder(icon, "Took " + BIG_G + " g", took(c, BIG_G, REQ_BIG)).build())
                .addAction(new Notification.Action.Builder(icon, "Not now", notNow).build());
        c.getSystemService(NotificationManager.class).notify(ID, b.build());
    }

    static void dismiss(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID);
    }

    /** "Not now": the note goes, and nothing more this episode (the state stays out until it clears). */
    static void notNow(Context c) {
        Store.logCam(c, "Treat early: Not now");
        dismiss(c);
    }

    /** A "Took N g" button: the note goes; CarbFill then enters the treatment in CamAPS (Add meal, hypo). */
    static void took(Context c, int grams) {
        Store.logCam(c, "Treat early: took " + grams + " g");
        dismiss(c);
    }

    /**
     * CamAPS could not be filled in (Carbs for CamAPS off, reader off): keep the treatment anyway, as FX Watcher
     * records a hypo treatment it reads in CamAPS, and as a "#hypo N g" note in Nightscout like Meal Log's.
     */
    static void logOnly(Context c, int grams, long now) {
        SharedPreferences p = Store.p(c);
        p.edit().putLong(Store.HYPO_AT, now).putFloat(Store.HYPO_G, grams)
                .putFloat(Store.HYPO_MMOL, p.getFloat(Store.MMOL, -1f)).apply();
        Calm.refresh(c);
        if (!Nightscout.configured(c)) return;
        try {
            JSONObject t = Nightscout.treatment("Note", now, "fx-watcher-treat-early");
            t.put("notes", "#hypo " + grams + " g (Treat early, not entered in CamAPS)");
            Nightscout.postTreatment(c, t);
        } catch (Exception ignored) { }
    }

    /** What it looks like, for the settings test button and adb. Nothing is saved or sent. */
    static void test(Context c) {
        show(c, title(5.1), text(15, SMALL_G));
        DriveWatch.mirror(c, CarText.treatEarly(5.1, SMALL_G));
    }
}
