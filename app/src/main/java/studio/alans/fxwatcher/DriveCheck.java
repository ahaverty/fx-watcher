package studio.alans.fxwatcher;

import java.util.List;
import java.util.Locale;

/**
 * Is glucose fit for driving? The rules only, pure Java so they are unit tested (DriveWatch runs them).
 *
 * From the Irish licence service's "Diabetes and Driving" leaflet: check before driving and every two hours;
 * 5.0 or less, have a snack; under 4.0, don't drive; after a low, wait until 45 min after glucose is back to
 * normal. "Back to normal" is taken as the first reading above 5.0. Silent when all is well.
 */
final class DriveCheck {

    private DriveCheck() { }

    static final long MIN = 60_000L;
    static final double LOW = 4.0, SNACK = 5.0;
    static final long WAIT = 45 * MIN, STALE = 15 * MIN, EVERY = 120 * MIN;
    /** Above 5.0 but on a line that gets there within this long counts as heading there. */
    static final int AHEAD_MIN = 15;
    /** Coming back within this long of a check (a fuel stop, a dropped cable) doesn't repeat the same message. */
    static final long SAME_TRIP = 15 * MIN;
    /** One message per low. */
    static final long LOW_AGAIN = 30 * MIN;

    enum Kind { OK, SNACK, WAIT, LOW, NO_DATA }

    static final class Result {
        Kind kind = Kind.OK;
        double glucose = -1;
        boolean falling;
        long okFrom;            // WAIT: when 45 min is up, 0 while glucose is not back above 5.0 yet
    }

    /** readings: {time ms, mmol/L}, oldest first. */
    static Result decide(List<double[]> readings, long now) {
        Result r = new Result();
        double[] last = readings.isEmpty() ? null : readings.get(readings.size() - 1);
        if (last == null || now - last[0] > STALE) {
            r.kind = Kind.NO_DATA;
            return r;
        }
        r.glucose = last[1];
        double slope = GlanceStatus.fit(readings, now, 15, 9);
        r.falling = slope <= -0.02;                                    // false when NaN
        // As shown, to one decimal: a 3.96 reads as 4.0 everywhere else.
        double g = Math.round(last[1] * 10) / 10.0;
        if (g < LOW) {
            r.kind = Kind.LOW;
            return r;
        }
        long low = 0, back = 0;
        for (double[] p : readings) {
            double v = Math.round(p[1] * 10) / 10.0;
            if (v < LOW) {
                low = (long) p[0];
                back = 0;
            } else if (low > 0 && back == 0 && v > SNACK) {
                back = (long) p[0];
            }
        }
        if (low > 0 && (back == 0 || now < back + WAIT)) {
            r.kind = Kind.WAIT;
            r.okFrom = back == 0 ? 0 : back + WAIT;
            return r;
        }
        if (g <= SNACK || (r.falling && last[1] + slope * AHEAD_MIN <= SNACK)) r.kind = Kind.SNACK;
        return r;
    }

    static String title(Result r) {
        switch (r.kind) {
            case NO_DATA: return "No glucose reading";
            case WAIT: return "Recent low";
            default: return String.format(Locale.US, "Glucose %.1f", r.glucose) + (r.falling ? " and falling" : "");
        }
    }

    /** moving: this is a check during the drive, not at the start of it. */
    static String text(Result r, boolean moving) {
        switch (r.kind) {
            case NO_DATA: return moving ? "Stop when it's safe and check." : "Check before you drive.";
            case LOW: return moving ? "Stop when it's safe and treat the low." : "Don't drive yet. Treat the low first.";
            case WAIT: return wait(r) + ".";
            case SNACK: return moving ? "Have a snack." : "Have a snack before you drive.";
            default: return "";
        }
    }

    private static String wait(Result r) {
        return r.okFrom > 0 ? "OK to drive from " + Store.hm(r.okFrom) : "Wait until 45 min after you're back above 5";
    }

    /** For the glucose row on the car screen: only a low or the wait after one, else "". */
    static String row(Result r) {
        return r.kind == Kind.LOW ? "Low: don't drive" : r.kind == Kind.WAIT ? wait(r) : "";
    }

    /** What the phone remembers between checks. */
    static final class State {
        boolean connected;
        long since, checkedAt, lowAt;
        Kind said = Kind.OK;

        String save() {
            return (connected ? 1 : 0) + "," + since + "," + checkedAt + "," + lowAt + "," + said;
        }

        static State load(String s) {
            State st = new State();
            try {
                String[] a = s.split(",");
                State n = new State();
                n.connected = "1".equals(a[0]);
                n.since = Long.parseLong(a[1]);
                n.checkedAt = Long.parseLong(a[2]);
                n.lowAt = Long.parseLong(a[3]);
                n.said = Kind.valueOf(a[4]);
                return n;
            } catch (RuntimeException e) {
                return st;                       // nothing saved yet, or not readable: start again
            }
        }
    }

    static final class Say {
        final Result result;
        final boolean moving;

        Say(Result result, boolean moving) {
            this.result = result;
            this.moving = moving;
        }
    }

    /** Called on connecting, on every reading and by the watchdog. Changes st; null means say nothing. */
    static Say step(State st, boolean connected, Result r, long now) {
        if (!connected) {
            st.connected = false;
            return null;
        }
        boolean start = !st.connected;
        if (start) {
            st.connected = true;
            st.since = now;
        }
        boolean sameTrip = st.checkedAt > 0 && now - st.checkedAt < SAME_TRIP;
        boolean check = start ? !(sameTrip && r.kind == st.said)
                : now - st.checkedAt >= EVERY || (st.said == Kind.NO_DATA && r.kind != Kind.NO_DATA);
        boolean newLow = r.kind == Kind.LOW && now - st.lowAt >= LOW_AGAIN;
        if (!check && !newLow) return null;
        // A low between checks does not move the two-hour clock.
        if (check) {
            st.checkedAt = now;
            st.said = r.kind;
        }
        if (r.kind == Kind.OK) return null;
        if (r.kind == Kind.LOW) {
            if (!newLow && !start) return null;
            st.lowAt = now;
        }
        return new Say(r, !start && now - st.since > 5 * MIN);
    }
}
