package studio.alans.fxwatcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.LongFunction;

/**
 * Duplicate bolus guard (pure Java, unit tested; DupGuards runs it on the phone).
 *
 * 6 Dec 2026, Riga: 46 g (6.6 U) went in through the bolus calculator at 15:56. CamAPS's graph
 * and history didn't show it yet, so at 15:58 the same 46 g was entered again and both were
 * delivered. FX Watcher had seen the first one. So, BEFORE the next Deliver or Confirm tap:
 *
 *   GUARD (a card over CamAPS): the calculator, or Add meal's final "Meal" box, shows 15 g or more,
 *       and FX Watcher saw an entry of the same kind in the last 15 min with similar carbs (within
 *       25% or 5 g). "Seen" means Deliver tapped (the countdown was on screen, delivered or not
 *       yet) or delivered, or Add meal confirmed. Hypo treatments are never guarded or counted.
 *   SOFT (one line, not touchable): a bolus opened within 10 min of any bolus (any size), or a
 *       similar entry 15 to 30 min ago.
 *
 * Tuned on 9 Oct to 8 Dec 2026 (Glooko + phone, 583 non-hypo carb entries, 258 pairs within 30 min):
 * same-kind pairs of 15 g or more within 25% or 5 g: 5 within 15 min (the Riga duplicate, two 15 g
 * pairs 4 and 6 min apart with no note, two logged second courses at 5 and 13 min) and 3 more at
 * 16 to 24 min (a repeat pint, a planned second course, and a 17 g slowly absorbed meal added
 * twice), which only get the soft line. Hypo treatment pairs (often 15 g twice) are left out. A bolus
 * followed by a slowly absorbed meal of the same size is the normal split, so kinds never mix.
 *
 * A screen is one "session" from the first read until another CamAPS screen (or 2 min without a
 * read). Entries made during the session (the calculator is still on screen just after Deliver)
 * never count against it, and the card shows once per session.
 */
final class DupGuard {

    static final long MIN = 60_000L;
    static final long GUARD_WINDOW = 15 * MIN, SOFT_WINDOW = 30 * MIN, RECENT_BOLUS = 10 * MIN, KEEP = 35 * MIN;
    static final double MIN_CARBS = 15, SIMILAR_FRACTION = 0.25, SIMILAR_GRAMS = 5;
    /** Countdown reads this close together, same carbs, are one Deliver tap. */
    static final long SAME_TAP = 90_000L;
    /** A delivery this soon after a Deliver tap is that tap's bolus. */
    static final long DELIVERY_MATCH = 5 * MIN;
    static final long SESSION_GAP = 2 * MIN;

    /** CALC: bolus calculator. MEAL: Add meal, Meal or snack. SLOW: Add meal, Slowly absorbed meal. */
    enum Kind { CALC, MEAL, SLOW }

    static final class Entry {
        long at;
        Kind kind;
        double carbs;        // NaN: not seen (a correction, or a delivery with no calculator seen)
        double units;        // NaN: not known yet
        boolean delivered;   // CALC: the delivery was seen (false: Deliver tapped, waiting)
        long deliveredAt;
        boolean sim;         // made by the adb test hook

        Entry(long at, Kind kind, double carbs, double units, boolean delivered, long deliveredAt, boolean sim) {
            this.at = at;
            this.kind = kind;
            this.carbs = carbs;
            this.units = units;
            this.delivered = delivered;
            this.deliveredAt = deliveredAt;
            this.sim = sim;
        }
    }

    enum Action { NONE, SHOW, HIDE, SOFT }

    static final class Decision {
        final Action action;
        final Entry match;
        final String message;

        Decision(Action action, Entry match, String message) {
            this.action = action;
            this.match = match;
            this.message = message;
        }
    }

    static final Decision NONE = new Decision(Action.NONE, null, null);
    static final Decision HIDE = new Decision(Action.HIDE, null, null);

    final List<Entry> entries = new ArrayList<>();

    // The screen on now (not saved: a restart starts a new session, which is the safe way round)
    Kind sessKind;
    long sessStart, sessLast;
    boolean shown, answered, softShown;
    double sessCarbs = Double.NaN;

    // ── Matching ─────────────────────────────────────────────────────────────────

    static boolean similar(double a, double b) {
        if (Double.isNaN(a) || Double.isNaN(b) || a < MIN_CARBS || b < MIN_CARBS) return false;
        double d = Math.abs(a - b);
        return d <= SIMILAR_GRAMS + 1e-9 || d <= SIMILAR_FRACTION * Math.max(a, b) + 1e-9;
    }

    /** The latest entry of this kind, before the session, within the window, with similar carbs. */
    Entry match(Kind k, double carbs, long before, long now, long window) {
        Entry best = null;
        for (Entry e : entries) {
            if (e.kind != k || e.at >= before || now - e.at > window) continue;
            if (!similar(e.carbs, carbs)) continue;
            if (best == null || e.at > best.at) best = e;
        }
        return best;
    }

    /** The latest bolus (delivered or Deliver tapped) before the session and within 10 min. */
    Entry recentBolus(long before, long now) {
        Entry best = null;
        for (Entry e : entries) {
            if (e.kind != Kind.CALC || e.at >= before || now - e.at > RECENT_BOLUS) continue;
            if (best == null || e.at > best.at) best = e;
        }
        return best;
    }

    private void prune(long now) {
        entries.removeIf(e -> e.at < now - KEEP || e.at > now + 10 * MIN);
    }

    // ── What FX Watcher saw ──────────────────────────────────────────────────────

    /** Deliver tapped (CamAPS's countdown on screen). Returns the entry, or null if this tap is already in. */
    Entry deliverTapped(double carbs, double units, long now, boolean sim) {
        prune(now);
        for (Entry e : entries) {
            if (e.kind == Kind.CALC && !e.delivered && now - e.at >= 0 && now - e.at <= SAME_TAP
                    && sameCarbs(e.carbs, carbs)) return null;
        }
        Entry e = new Entry(now, Kind.CALC, carbs, units, false, 0, sim);
        entries.add(e);
        return e;
    }

    /** Add meal confirmed (not a hypo treatment). */
    Entry mealConfirmed(Kind k, double carbs, long now, boolean sim) {
        prune(now);
        Entry e = new Entry(now, k, carbs, Double.NaN, true, now, sim);
        entries.add(e);
        return e;
    }

    /**
     * A delivered bolus (BolusTracker NEW), or carbs added to one (UPDATE: same at). Joins the Deliver
     * tap it belongs to, else it is a new entry (a bolus whose countdown wasn't seen).
     */
    Entry delivered(long at, double units, double carbs, long now) {
        prune(now);
        for (Entry e : entries) {
            if (e.kind == Kind.CALC && e.delivered && e.deliveredAt == at) {
                if (!Double.isNaN(carbs)) e.carbs = carbs;
                return e;
            }
        }
        Entry best = null;
        for (Entry e : entries) {
            if (e.kind != Kind.CALC || e.delivered || at < e.at - MIN || at - e.at > DELIVERY_MATCH) continue;
            if (!Double.isNaN(carbs) && !Double.isNaN(e.carbs) && !sameCarbs(e.carbs, carbs)) continue;
            if (best == null || e.at < best.at) best = e;
        }
        if (best != null) {
            best.delivered = true;
            best.deliveredAt = at;
            best.units = units;
            if (!Double.isNaN(carbs)) best.carbs = carbs;
            return best;
        }
        Entry e = new Entry(at, Kind.CALC, carbs, units, true, at, false);
        entries.add(e);
        return e;
    }

    private static boolean sameCarbs(double a, double b) {
        return Double.isNaN(a) || Double.isNaN(b) || Math.abs(a - b) < 0.05;
    }

    // ── The screen ───────────────────────────────────────────────────────────────

    /**
     * Every CamAPS screen read. kind: the calculator or Add meal's final box, else null. carbs: what
     * it shows (NaN for none). busy: a delivery is on screen ("Delivering", the countdown).
     * iob / iobFresh: active insulin, and whether it is CamAPS's own recent figure.
     */
    Decision screen(Kind kind, double carbs, boolean busy, long now, double iob, boolean iobFresh, LongFunction<String> hm) {
        if (busy) return shown && !answered ? HIDE : NONE;
        if (kind == null) {
            boolean wasUp = shown && !answered;
            sessKind = null;
            shown = false;
            return wasUp ? HIDE : NONE;
        }
        if (sessKind != kind || now - sessLast > SESSION_GAP) {
            sessKind = kind;
            sessStart = now;
            shown = answered = softShown = false;
        }
        sessLast = now;
        sessCarbs = carbs;
        if (answered) return NONE;
        prune(now);
        Entry m = match(kind, carbs, sessStart, now, GUARD_WINDOW);
        if (m != null) {
            if (shown) return NONE;
            shown = true;
            return new Decision(Action.SHOW, m, guardMessage(m, hm));
        }
        if (shown) {
            // the carbs were changed to something new: let it through
            shown = false;
            return HIDE;
        }
        if (softShown) return NONE;
        Entry older = match(kind, carbs, sessStart, now, SOFT_WINDOW);
        if (older != null) {
            softShown = true;
            return new Decision(Action.SOFT, older, (kind == Kind.CALC ? "You entered " : "You added ")
                    + NudgeRules.num(older.carbs) + " g " + mins(now - older.at) + " ago.");
        }
        if (kind == Kind.CALC) {
            Entry b = recentBolus(sessStart, now);
            if (b != null) {
                softShown = true;
                return new Decision(Action.SOFT, b, softMessage(b, now, iob, iobFresh));
            }
        }
        return NONE;
    }

    /** Cancel or It's new food: the card stays down for the rest of this screen. */
    void answer() {
        answered = true;
    }

    static String guardMessage(Entry m, LongFunction<String> hm) {
        String what;
        if (m.kind == Kind.CALC) {
            what = "You already entered " + NudgeRules.num(m.carbs) + " g at " + hm.apply(m.at) + " ("
                    + (m.delivered && !Double.isNaN(m.units) ? num1(m.units) + " U delivered"
                    : m.delivered ? "delivered" : "Deliver tapped, not confirmed yet") + ").";
        } else {
            what = "You already added " + NudgeRules.num(m.carbs) + " g at " + hm.apply(m.at) + " ("
                    + (m.kind == Kind.SLOW ? "slowly absorbed meal" : "meal or snack") + ").";
        }
        return what + " CamAPS can take a few minutes to show it. Only continue if this is new food.";
    }

    static String softMessage(Entry b, long now, double iob, boolean iobFresh) {
        String ago = mins(now - b.at) + " ago";
        if (!b.delivered) return "Deliver tapped " + ago + ", not confirmed yet.";
        if (iobFresh && iob >= 0) return "Last bolus " + ago + ", " + num1(iob) + " U still on board.";
        return "Last bolus " + ago + (Double.isNaN(b.units) ? "." : " (" + num1(b.units) + " U).");
    }

    static String mins(long ms) {
        long m = Math.max(0, ms / MIN);
        return m < 1 ? "under a minute" : m == 1 ? "1 min" : m + " min";
    }

    static String num1(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    // ── Saved between processes (entries only) ───────────────────────────────────

    String save() {
        StringBuilder sb = new StringBuilder();
        for (Entry e : entries) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.at).append(',').append(e.kind.name()).append(',')
                    .append(Double.isNaN(e.carbs) ? "" : String.valueOf(e.carbs)).append(',')
                    .append(Double.isNaN(e.units) ? "" : String.valueOf(e.units)).append(',')
                    .append(e.delivered ? 1 : 0).append(',').append(e.deliveredAt).append(',').append(e.sim ? 1 : 0);
        }
        return sb.toString();
    }

    /** Loads the entries into this guard (the session is kept). */
    void loadEntries(String s) {
        entries.clear();
        if (s == null || s.isEmpty()) return;
        try {
            for (String x : s.split(";")) {
                String[] a = x.split(",", -1);
                entries.add(new Entry(Long.parseLong(a[0]), Kind.valueOf(a[1]),
                        a[2].isEmpty() ? Double.NaN : Double.parseDouble(a[2]),
                        a[3].isEmpty() ? Double.NaN : Double.parseDouble(a[3]),
                        a[4].equals("1"), Long.parseLong(a[5]), a[6].equals("1")));
            }
        } catch (Exception e) {
            entries.clear();
        }
    }
}
