package studio.alans.fxwatcher;

import java.util.List;
import java.util.Locale;

/**
 * The glance status every glucose surface shows (9 Dec 2026, Alan: "it's often saying I'm steady despite me
 * getting notified about lows coming in 20 mins, so they should all really be talking the same logic").
 *
 * A port of the glucose co-pilot's glance.py (nightscout repo, mcp/glance.py), which is the canonical copy.
 * Both run the same vectors (src/test/resources/glance_vectors.json, identical to mcp/glance_vectors.json):
 * change a rule in both places and the vectors together.
 *
 *   trend   least squares over the readings in the last 15 min (3+ readings spanning 9+ min, newest at most
 *           7 min old), never one delta. Rising / falling at 0.02 a minute (0.3 over 15 min).
 *   level   urgent  under 3.9 ("Low", under 3.0 "Significant low")
 *           act     low within 30 min (from under 8), falling 0.3+ a minute over 10 min, or under 4.5 and
 *                   falling 0.05+ a minute
 *           watch   under 5, over 10, high soon (9.0 or more, 10 within 20 min and up 0.1+ on about 5 min
 *                   ago), or falling with 1 U+ still on board and low within
 *                   45 min, within 40 min when a meal or carbs went in the last 45 min (Think Like a Pancreas:
 *                   insulin on board keeps a fall going; tuned 10 Dec 2026, most false alarms came soon after
 *                   a meal)
 *           ok      in range; none: no reading for 15 min
 *   word    in range, "Rising" only from 0.055 a minute, where the arrow leaves Flat too; slower is "Steady"
 *           (29 Dec 2026: 5.7 to 6.1 said "Rising" beside a flat arrow). The trend itself, and falls, keep 0.02.
 *   key     colour key for the glucose band palette (low, low_soon, low_side, ok, high, very_high, none)
 *
 * Display only: it never decides when an alert fires.
 */
final class GlanceStatus {

    private GlanceStatus() { }

    static final long MIN = 60_000L;
    static final double LOW = 3.9, SIGNIFICANT = 3.0, LOW_SIDE = 5.0, HIGH = 10.0, VERY_HIGH = 13.9;
    static final double TREND = 0.02, RISING_WORD = 0.055;
    static final int FIT_MIN = 15, FIT_SPAN_MIN = 9, FIT_MAX_AGE_MIN = 7, STALE_MIN = 15;
    static final int SOON_MIN = 30;
    static final double SOON_BELOW = 8.0;
    static final double FAST_RATE = 0.3;
    static final int FAST_WINDOW_MIN = 10;
    static final double FLOOR_BELOW = 4.5, FLOOR_RATE = 0.05;
    static final double IOB_ACTIVE = 1.0;
    static final int IOB_SOON_MIN = 45, HIGH_SOON_MIN = 20;
    /** "High in ~N min" only from here up, and only while up HIGH_CLIMB on about 5 min ago. */
    static final double HIGH_FROM = 9.0, HIGH_CLIMB = 0.1;
    /** A meal or carbs this recent: "Falling, may go low" only when the low is MEAL_SOON_MIN away or closer. */
    static final int MEAL_RECENT_MIN = 45, MEAL_SOON_MIN = 40;

    static final String NONE = "none", OK = "ok", WATCH = "watch", ACT = "act", URGENT = "urgent";
    private static final String[] LEVELS = {NONE, OK, WATCH, ACT, URGENT};

    static final class Result {
        String level = NONE, key = NONE, label = "No data", trend = "unknown", arrow;
        double value = Double.NaN, slope = Double.NaN, forecast20 = Double.NaN;
        int lowInMin = -1;              // -1 when not falling
        int ageMin = -1;

        String colour() {
            return colourOf(key, false);
        }

        String colourDark() {
            return colourOf(key, true);
        }

        boolean loud() {
            return ACT.equals(level) || URGENT.equals(level);
        }
    }

    /** The glucose band palette (Meal Log Treat a low page, walks.alans.studio), light and dark. */
    static String colourOf(String key, boolean dark) {
        switch (key) {
            case "low":
            case "low_soon": return dark ? "#e8506e" : "#d0312d";
            case "low_side": return dark ? "#c29000" : "#c48a00";
            case "ok": return dark ? "#1fa47f" : "#00866a";
            case "high": return dark ? "#e47426" : "#d96a00";
            case "very_high": return dark ? "#a378f0" : "#9446d8";
            default: return "#9aa0a6";
        }
    }

    /** Level a is more urgent than level b. */
    static boolean worse(String a, String b) {
        return rank(a) > rank(b);
    }

    static int rank(String level) {
        for (int i = 0; i < LEVELS.length; i++) if (LEVELS[i].equals(level)) return i;
        return 0;
    }

    /** mmol/L a minute over the readings in the last windowMin before the newest; NaN when there is no fit. */
    static double fit(List<double[]> items, long now, int windowMin, int spanMin) {
        int n = items.size();
        if (n < 3) return Double.NaN;
        double last = items.get(n - 1)[0];
        if (now - last > FIT_MAX_AGE_MIN * MIN) return Double.NaN;
        int j = n - 1;
        while (j > 0 && items.get(j - 1)[0] >= last - windowMin * MIN) j--;
        int cnt = n - j;
        if (cnt < 3 || last - items.get(j)[0] < spanMin * MIN) return Double.NaN;
        double mx = 0, my = 0;
        for (int k = j; k < n; k++) {
            mx += (items.get(k)[0] - last) / MIN;
            my += items.get(k)[1];
        }
        mx /= cnt;
        my /= cnt;
        double sxx = 0, sxy = 0;
        for (int k = j; k < n; k++) {
            double x = (items.get(k)[0] - last) / MIN - mx;
            sxx += x * x;
            sxy += x * (items.get(k)[1] - my);
        }
        return sxx == 0 ? Double.NaN : sxy / sxx;
    }

    /** Up HIGH_CLIMB or more on the reading about 5 min before the newest (4 to 11 min back): the fit lags a turn. */
    static boolean climbing(List<double[]> pts) {
        double[] last = pts.get(pts.size() - 1);
        for (int i = pts.size() - 2; i >= 0; i--) {
            double back = last[0] - pts.get(i)[0];
            if (back > 11 * MIN) return false;
            if (back >= 4 * MIN) return last[1] - pts.get(i)[1] >= HIGH_CLIMB - 1e-9;
        }
        return false;
    }

    static String arrowOf(double s) {
        if (Double.isNaN(s)) return null;
        if (s >= 0.17) return "DoubleUp";
        if (s >= 0.11) return "SingleUp";
        if (s >= 0.055) return "FortyFiveUp";
        if (s >= -0.055) return "Flat";
        if (s >= -0.11) return "FortyFiveDown";
        if (s >= -0.17) return "SingleDown";
        return "DoubleDown";
    }

    static String trendOf(double s) {
        if (Double.isNaN(s)) return "unknown";
        return s >= TREND - 1e-9 ? "rising" : s <= -TREND + 1e-9 ? "falling" : "flat";
    }

    /** Rounded to 5 minutes, at least 5. */
    static int inMin(double m) {
        return Math.max(5, (int) (m / 5.0 + 0.5) * 5);
    }

    static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** readings {ms, mmol/L} oldest first; iob units on board, NaN when unknown. */
    static Result compute(List<double[]> readings, long now, double iob) {
        return compute(readings, now, iob, 0);
    }

    /** mealAt: when the last meal or carbs were logged (not a hypo treatment), 0 when none known. */
    static Result compute(List<double[]> readings, long now, double iob, long mealAt) {
        Result r = new Result();
        int n = readings.size();
        while (n > 0 && readings.get(n - 1)[0] > now + MIN) n--;
        List<double[]> pts = readings.subList(0, n);
        if (n == 0 || now - pts.get(n - 1)[0] > STALE_MIN * MIN) return done(r, NONE, NONE, "No data");
        double g = pts.get(n - 1)[1];
        double s = fit(pts, now, FIT_MIN, FIT_SPAN_MIN);
        r.value = round1(g);
        r.ageMin = (int) Math.max(0, (now - (long) pts.get(n - 1)[0]) / MIN);
        r.slope = s;
        r.trend = trendOf(s);
        r.arrow = arrowOf(s);
        if (!Double.isNaN(s)) r.forecast20 = round1(Math.min(22.2, Math.max(2.2, g + s * 20)));
        if (g < SIGNIFICANT) return done(r, URGENT, "low", "Significant low");
        if (g < LOW) return done(r, URGENT, "low", "Low");
        boolean falling = !Double.isNaN(s) && s <= -TREND + 1e-9;
        double lowIn = falling ? (g - LOW) / -s : Double.NaN;
        r.lowInMin = falling ? (int) (lowIn + 0.5) : -1;
        double s10 = fit(pts, now, FAST_WINDOW_MIN, FAST_WINDOW_MIN - 1);
        if (!Double.isNaN(s10) && s10 < -FAST_RATE) return done(r, ACT, "low_soon", "Falling fast");
        if (falling && r.lowInMin <= SOON_MIN && g < SOON_BELOW) {
            return done(r, ACT, "low_soon", "Low in ~" + inMin(lowIn) + " min");
        }
        if (!Double.isNaN(s) && g < FLOOR_BELOW && s <= -FLOOR_RATE + 1e-9) return done(r, ACT, "low_soon", "Low soon");
        if (g < LOW_SIDE) return done(r, WATCH, "low_side", falling ? "Low side, falling" : "Low side");
        boolean meal = mealAt > 0 && now >= mealAt && now - mealAt <= MEAL_RECENT_MIN * MIN;
        if (!Double.isNaN(iob) && iob >= IOB_ACTIVE && falling && r.lowInMin <= (meal ? MEAL_SOON_MIN : IOB_SOON_MIN)
                && g < SOON_BELOW) {
            return done(r, WATCH, "low_side", "Falling, may go low");
        }
        String suffix = "rising".equals(r.trend) ? ", rising" : falling ? ", easing" : "";
        if (g > VERY_HIGH) return done(r, WATCH, "very_high", "Very high" + suffix);
        if (g > HIGH) return done(r, WATCH, "high", "High" + suffix);
        if ("rising".equals(r.trend) && r.value >= HIGH_FROM && (HIGH - g) / s <= HIGH_SOON_MIN && climbing(pts)) {
            return done(r, WATCH, "high", "High in ~" + inMin((HIGH - g) / s) + " min");
        }
        String word = "rising".equals(r.trend) ? (s >= RISING_WORD - 1e-9 ? "Rising" : "Steady") : falling ? "Easing down" : "flat".equals(r.trend) ? "Steady" : "In range";
        return done(r, OK, OK, word);
    }

    private static Result done(Result r, String level, String key, String label) {
        r.level = level;
        r.key = key;
        r.label = label;
        return r;
    }

    /** "5.2 falling, Low in ~20 min" for the log. */
    static String describe(Result r) {
        return String.format(Locale.US, "%s (%s, %s)", r.label, r.level, r.trend);
    }
}
