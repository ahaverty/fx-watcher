package studio.alans.fxwatcher;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;
import java.util.Locale;

/**
 * Fresh insulin data for a meal plan (opt-in: Settings > Connections, "Read CamAPS's chart when Meal Log plans
 * a meal", off by default).
 *
 * Meal Log sends {@link #ACTION} when a plan starts. If the chart basal and active insulin FX Watcher last read
 * are older than max_age_min (default 12), FX Watcher opens CamAPS and, with navigation only:
 *   home  -> taps "Rotate screen" (the landscape chart); the chart reader reads the basal line and posts it
 *   chart -> "Rotate screen" again. CamAPS opens the chart at now every time but keeps the zoom, and closes it
 *            by itself after 2-3 s when the phone is upright (15 Dec 2026). So a chart left scrolled back is
 *            closed and opened again, and one zoomed too far out or in is pinched to about {@link #GOOD_PX_H},
 *            closed and opened again (at most {@link #MAX_OPENS} openings, {@link #MAX_ZOOMS} pinches)
 *   home  -> opens the side menu (it shows Active insulin, which the reader posts), then "Close options"
 * and goes back to Meal Log, which gets {@link #DONE} with what was read.
 *
 * It never types, never confirms, never touches the calculator or Add meal. On the calculator, any box with
 * Confirm, a delivery, an alert or a screen it doesn't know it stops at once without touching anything and
 * goes back to Meal Log. It doesn't start with the screen off or locked, or while Carbs for CamAPS is
 * running. The whole run is capped at {@link #TTL_MS}. Every step is logged.
 *
 * Contract (sender holds the bolus permission):
 *   studio.alans.fxwatcher.action.REFRESH_CHART  extras: max_age_min (int, default 12), reason (String, log)
 *   -> studio.alans.fxwatcher.action.CHART_REFRESHED to studio.alans.meallog, extras: ok (boolean),
 *      ran (boolean: CamAPS was opened), problem (String or absent), chart_through (long ms, 0 = never),
 *      iob (double, NaN if never), iob_at (long ms, 0 = never)
 */
public final class ChartRefresh extends BroadcastReceiver {

    static final String ACTION = "studio.alans.fxwatcher.action.REFRESH_CHART";
    static final String DONE = "studio.alans.fxwatcher.action.CHART_REFRESHED";
    static final String MEAL_LOG = "studio.alans.meallog";
    static final long TTL_MS = 25_000;
    static final long TICK_MS = 300;
    static final long STEP_GAP_MS = 900;
    static final long UNKNOWN_MS = 6_000;
    static final long CHART_WAIT_MS = 9_000;
    static final long DRAWER_SETTLE_MS = 1_200;
    static final int MAX_ZOOMS = 2;
    static final int MAX_OPENS = 5;
    /** After tapping for the chart: how long home may still show before it counts as "didn't open" or "closed again". */
    static final long OPEN_WAIT_MS = 1_800;
    /** CamAPS can take over a second to leave a screen: the same tap isn't repeated sooner than this. */
    static final long REPEAT_MS = 2_500;
    /** The side menu slides shut: no tap on what is behind it until then. */
    static final long MENU_SHUT_MS = 1_500;
    /** The chart width this aims for (about 6 h in view) and the widest it accepts (under 3.5 h in view). */
    static final double GOOD_PX_H = 480, MAX_PX_H = 740;
    /** CamAPS's closest zoom: about an hour in view, so the reader can't find two hour labels. */
    static final double CLOSEST_PX_H = 2_235;
    static final int MAX_FAILS = 2;
    static final int MAX_SAME = 3;

    enum Screen { HOME, CHART, DRAWER, HELP, BLOCKED, UNKNOWN }

    enum Phase { OPEN, CHART, LEAVE, MENU }

    /** What the chart reader made of the last look during this run. */
    enum Read { NONE, LATEST, OLD, ZOOMED_OUT, NARROW, ZOOMED_IN, FAILED }

    enum Act { WAIT, OPEN_CHART, CLOSE_CHART, OPEN_MENU, CLOSE_MENU, MENU_TOP, DISMISS_HELP, ZOOM, DONE, ABORT }

    // ---- pure ----

    /**
     * Which CamAPS screen this is, from everything visible. BLOCKED wins over everything. Home also has "Rotate
     * screen" and the Dexcom logo (15 Dec 2026: home was taken for the chart), so home is told by what only it has.
     */
    static Screen classify(List<String> texts) {
        boolean chartBtn = false, dexcom = false, home = false, closeOpts = false, addMeal = false, alerts = false;
        boolean settings = false, activeIns = false, sinceRefill = false, help = false, ack = false;
        for (String raw : texts) {
            String l = raw.trim().toLowerCase(Locale.UK);
            if (l.equals("confirm") || l.equals("deliver") || l.equals("total units") || l.equals("g cho")
                    || l.equals("meal size") || l.equals("carbohydrates") || l.equals("continue") || l.equals("next")
                    || l.equals("alert") || l.equals("information")
                    || l.startsWith("delivery") || l.startsWith("delivered") || l.startsWith("delivering")
                    || l.endsWith(" duration") || l.endsWith(" start")) return Screen.BLOCKED;
            if (l.equals("rotate screen")) chartBtn = true;
            if (isCgmLogo(l)) dexcom = true;
            if (l.equals("auto mode") || l.equals("bolus calculator") || l.equals("ease-off") || l.equals("open options")) home = true;
            if (l.equals("close options")) closeOpts = true;
            if (l.equals("add meal")) addMeal = true;
            if (l.equals("alerts")) alerts = true;
            if (l.equals("settings")) settings = true;
            if (l.equals("active insulin")) activeIns = true;
            if (l.equals("since refill")) sinceRefill = true;
            if (l.equals("help")) help = true;
            if (l.equals("acknowledge and dismiss")) ack = true;
        }
        if (help && ack) return Screen.HELP;
        if (ack) return Screen.BLOCKED;          // some other popup: not ours to dismiss
        if (closeOpts || (addMeal && alerts) || (alerts && settings) || (activeIns && sinceRefill)) return Screen.DRAWER;
        if (home) return Screen.HOME;
        if (chartBtn && dexcom) return Screen.CHART;
        return Screen.UNKNOWN;
    }

    /** The sensor maker's logo under the chart: "CGM data by Dexcom", "CGM by FreeStyle Libre 3". */
    static boolean isCgmLogo(String text) {
        return text != null && text.trim().toLowerCase(Locale.UK).matches("cgm( data)? by .+");
    }

    /** The chart reader's verdict as a Read. right: last usable time on the chart (ms), now: capture time. */
    static Read readOf(long right, long now, double pxPerHour) {
        if (right < now - 6 * 60_000L) return Read.OLD;
        return pxPerHour > MAX_PX_H ? Read.NARROW : Read.LATEST;
    }

    static Read failOf(String why) {
        if (why == null) return Read.FAILED;
        if (why.startsWith("zoomed out")) return Read.ZOOMED_OUT;
        return why.startsWith("fewer than 2 time labels") ? Read.ZOOMED_IN : Read.FAILED;
    }

    private static final java.util.regex.Pattern TEN_MIN = java.util.regex.Pattern.compile("10 min step is ([0-9.]+) px");

    /** px per hour from the reader's reason for not reading it, 0 if it doesn't say. */
    static double pxOf(String why) {
        if (failOf(why) == Read.ZOOMED_IN) return CLOSEST_PX_H;
        java.util.regex.Matcher m = TEN_MIN.matcher(why == null ? "" : why);
        return m.find() ? Double.parseDouble(m.group(1)) * 6 : 0;
    }

    /** How much to spread (over 1) or pinch (under 1) to get from this scale to about GOOD_PX_H. */
    static double zoomFactor(double pxPerHour) {
        if (pxPerHour <= 0) return 1;
        return Math.max(0.12, Math.min(9, GOOD_PX_H / pxPerHour));
    }

    /** Too soon after the last step for this one: the screen may still be changing. */
    static boolean tooSoon(Act last, Act next, long sinceLast) {
        if (last == null) return false;
        if (last == next) return sinceLast < (next == Act.OPEN_CHART ? OPEN_WAIT_MS : REPEAT_MS);
        return sinceLast < (last == Act.CLOSE_MENU ? MENU_SHUT_MS : STEP_GAP_MS);
    }

    /** What a step is decided from, besides the screen. */
    static final class State {
        Phase phase = Phase.OPEN;
        Read read = Read.NONE;       // the verdict on this run's latest readable look
        int opens, zooms, fails;     // charts this run opened, pinches made, FAILED verdicts
        boolean fresh;               // the chart the verdict is about was opened by this run (so it started at now)
        boolean zoomedHere;          // pinched since the chart was last opened: close it, the pinch moved it off now
        boolean seen;                // the chart has shown since it was last asked for
        boolean menuDone;            // the side menu was opened and closed in this run
        boolean iobShown = true;     // the side menu shows Active insulin
        boolean menuTopped;
        boolean sideways;            // closed, and CamAPS opened it again: the phone is held sideways, home can't be reached
        long sinceOpen, chartWaited, drawerFor;
    }

    /** The verdict calls for a pinch, and one is left. */
    static boolean wantsZoom(State st) {
        return st.zooms < MAX_ZOOMS && (st.read == Read.ZOOMED_OUT || st.read == Read.NARROW || st.read == Read.ZOOMED_IN);
    }

    /** Nothing more to get from the chart. */
    static boolean chartDone(State st) {
        if (st.read == Read.LATEST) return true;
        if (wantsZoom(st)) return false;
        if (st.read == Read.NARROW) return true;             // read up to now, just a short stretch
        if (st.read == Read.OLD && st.fresh) return true;    // opened at now and still old: CamAPS has nothing newer
        if (st.read == Read.FAILED && st.fails >= MAX_FAILS) return true;   // something covers it, say: no use trying on
        return st.opens >= MAX_OPENS;
    }

    /** The one next step. */
    static Act decide(Screen s, State st) {
        switch (s) {
            case BLOCKED: return Act.ABORT;
            case HELP: return Act.DISMISS_HELP;
            case UNKNOWN: return Act.WAIT;
            case CHART:
                if (st.sideways && chartDone(st)) return Act.DONE;
                if (st.phase == Phase.LEAVE || st.phase == Phase.MENU || st.zoomedHere) return Act.CLOSE_CHART;
                if (wantsZoom(st)) return Act.ZOOM;
                if (st.read != Read.NONE) return Act.CLOSE_CHART;
                return st.chartWaited > CHART_WAIT_MS ? Act.CLOSE_CHART : Act.WAIT;
            case HOME:
                if (st.phase == Phase.MENU) return st.menuDone ? Act.DONE : Act.OPEN_MENU;
                if (st.opens > 0 && !st.seen && st.sinceOpen < OPEN_WAIT_MS) return Act.WAIT;   // still opening
                if (!chartDone(st) && st.opens < MAX_OPENS) return Act.OPEN_CHART;
                return st.menuDone ? Act.DONE : Act.OPEN_MENU;
            case DRAWER:
                if (st.phase == Phase.OPEN || st.phase == Phase.CHART) return Act.CLOSE_MENU;   // left open from before: close it first
                if (!st.iobShown && !st.menuTopped) return Act.MENU_TOP;                        // its list was left scrolled
                return st.drawerFor >= DRAWER_SETTLE_MS ? Act.CLOSE_MENU : Act.WAIT;
            default: return Act.WAIT;
        }
    }

    /** The short label on the coloured line while a run is on. */
    static String label(Phase ph) {
        switch (ph) {
            case OPEN: return "Opening CamAPS's chart · hands off";
            case CHART: return "Reading the chart · hands off";
            default: return "Reading active insulin · hands off";
        }
    }

    /** Both the chart basal and active insulin were read within maxAgeMs. */
    static boolean fresh(long chartThrough, long iobAt, long now, long maxAgeMs) {
        return chartThrough > 0 && iobAt > 0 && now - chartThrough <= maxAgeMs && now - iobAt <= maxAgeMs;
    }

    /** "1.2@1734200000000" style tail of Store.RD_IOB -> time, 0 if none. */
    static long iobAt(String stored) {
        if (stored == null) return 0;
        int at = stored.lastIndexOf('@');
        try { return at > 0 ? Long.parseLong(stored.substring(at + 1)) : 0; } catch (NumberFormatException e) { return 0; }
    }

    static double iobValue(String stored) {
        if (stored == null) return Double.NaN;
        int bar = stored.indexOf('|');
        int at = stored.lastIndexOf('@');
        int end = bar > 0 ? bar : at;
        try { return end > 0 ? Double.parseDouble(stored.substring(0, end)) : Double.NaN; } catch (NumberFormatException e) { return Double.NaN; }
    }

    // ---- the run ----

    private static final class Run {
        final long started = System.currentTimeMillis();
        final String reason;
        final State st = new State();
        Phase shown = Phase.OPEN;
        int same, steps, misses, chartWindow;
        boolean closeTapped;
        Act last;
        long lastAt, openedAt, chartSince, drawerSince, unknownSince, shotAsked;
        double pxPerHour;
        boolean finished;
        Run(String reason) { this.reason = reason; }
    }

    private static volatile Run run;
    private static Handler handler;

    private static synchronized Handler main() {
        if (handler == null) handler = new Handler(Looper.getMainLooper());
        return handler;
    }

    static boolean enabled(Context c) {
        return Store.p(c).getBoolean(Store.CHART_REFRESH, false);
    }

    static boolean active() {
        Run r = run;
        return r != null && !r.finished;
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (!ACTION.equals(i.getAction())) return;
        start(c, i.getIntExtra("max_age_min", 12), i.getStringExtra("reason"));
    }

    /** A request (Meal Log's broadcast, or adb's DebugReceiver test). Same checks either way. */
    static void start(Context c, int maxAgeMin, String reason) {
        Context app = c.getApplicationContext();
        long now = System.currentTimeMillis();
        int maxAge = Math.max(0, Math.min(120, maxAgeMin));
        android.content.SharedPreferences p = Store.p(app);
        long chartThrough = p.getLong(Store.CHART_THROUGH, 0);
        long iobAt = iobAt(p.getString(Store.RD_IOB, ""));
        if (maxAge > 0 && fresh(chartThrough, iobAt, now, maxAge * 60_000L)) {
            reply(app, true, false, null);
            return;
        }
        String no = refusal(app);
        if (no != null) {
            Store.logCam(app, "Chart refresh asked" + (reason == null ? "" : " (" + reason + ")") + ": not run, " + no);
            reply(app, false, false, no);
            return;
        }
        Intent cam = Calm.camapsLaunch(app);
        cam.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Run r = new Run(reason);
        run = r;
        Store.logCam(app, "Chart refresh: opening CamAPS" + (reason == null ? "" : " (" + reason + ")")
                + "; chart read " + (chartThrough > 0 ? Store.ago(chartThrough, now) : "never")
                + ", active insulin " + (iobAt > 0 ? Store.ago(iobAt, now) : "never"));
        WorkingOverlay.working(app, label(r.st.phase));
        try {
            app.startActivity(cam);
        } catch (Exception e) {
            run = null;
            WorkingOverlay.hide();
            reply(app, false, false, "couldn't open CamAPS");
            return;
        }
        main().postDelayed(() -> tick(app), 1_000);
    }

    /** Why it can't run now, or null. */
    private static String refusal(Context c) {
        if (!enabled(c)) return "off in Settings";
        if (active()) return "already running";
        if (CarbFill.active()) return "Carbs for CamAPS is running";
        if (!Phone.readerOn(c)) return "the CamAPS screen reader is off";
        if (DupGuards.service == null) return "the CamAPS screen reader isn't connected";
        if (Calm.camapsLaunch(c) == null) return "CamAPS isn't installed";
        PowerManager pm = c.getSystemService(PowerManager.class);
        if (pm != null && !pm.isInteractive()) return "the screen is off";
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        if (km != null && km.isKeyguardLocked()) return "the phone is locked";
        return null;
    }

    /** Every TICK_MS while a run is live: look at CamAPS and maybe take one step. */
    private static void tick(Context c) {
        Run r = run;
        if (r == null || r.finished) return;
        long now = System.currentTimeMillis();
        try {
            if (now - r.started > TTL_MS) {
                finish(c, r, false, "it took longer than " + TTL_MS / 1000 + " s", null);
                return;
            }
            CamapsReader svc = CamapsReader.instance;
            AccessibilityNodeInfo root = svc == null ? null : svc.camapsWindow();
            if (svc == null) {
                finish(c, r, false, "the screen reader went away", null);
                return;
            }
            if (root == null) {
                // CamAPS not in front (yet)
                if (r.unknownSince == 0) r.unknownSince = now;
                else if (now - r.unknownSince > UNKNOWN_MS) {
                    finish(c, r, false, "CamAPS didn't come to the front", null);
                    return;
                }
                return;
            }
            List<String> texts = CarbFill.visibleTexts(root);
            Screen s = classify(texts);
            if (s == Screen.UNKNOWN) {
                if (r.unknownSince == 0) r.unknownSince = now;
                else if (now - r.unknownSince > UNKNOWN_MS) {
                    finish(c, r, false, "CamAPS showed a screen I don't know, so I left it alone", root);
                    return;
                }
            } else {
                r.unknownSince = 0;
            }
            if (s == Screen.CHART && r.chartSince == 0) r.chartSince = now;
            if (s != Screen.CHART) r.chartSince = 0;
            if (s == Screen.DRAWER && r.drawerSince == 0) r.drawerSince = now;
            if (s != Screen.DRAWER) r.drawerSince = 0;
            State st = r.st;
            if (s == Screen.CHART) {
                int w = root.getWindowId();
                if (st.seen && r.closeTapped && r.chartWindow != 0 && w != r.chartWindow) {
                    // a new chart nobody asked for after we closed the last one (15 Dec 2026): held sideways, home turns
                    // straight back into the chart. It starts at now like any other opening.
                    Store.logCam(c, "Chart refresh: the chart came back by itself (phone held sideways)");
                    st.sideways = true;
                    st.opens++;
                    st.zoomedHere = false;
                    r.openedAt = now;
                    r.shotAsked = now;
                    if (st.read != Read.LATEST && !wantsZoom(st)) st.read = Read.NONE;
                    r.last = null;
                    r.same = 0;
                    r.closeTapped = false;
                }
                r.chartWindow = w;
                st.seen = true;
            }
            if (s == Screen.CHART && st.phase == Phase.OPEN) st.phase = Phase.CHART;
            if (s == Screen.CHART && st.phase == Phase.CHART && st.read == Read.NONE && now - r.shotAsked > 4_000) {
                r.shotAsked = now;
                svc.requestChartShot();
            }
            if (st.phase != r.shown) {
                r.shown = st.phase;
                WorkingOverlay.working(c, label(st.phase));
            }
            if (s == Screen.DRAWER) {
                st.iobShown = false;
                for (String t : texts) if (t.equalsIgnoreCase("Active insulin")) st.iobShown = true;
            }
            // active insulin already read in this run (the menu was left open, say): no need to open the menu for it
            if (!st.menuDone && s != Screen.DRAWER && iobAt(Store.p(c).getString(Store.RD_IOB, "")) >= r.started) st.menuDone = true;
            st.sinceOpen = now - r.openedAt;
            st.chartWaited = r.chartSince == 0 ? 0 : now - r.chartSince;
            st.drawerFor = r.drawerSince == 0 ? 0 : now - r.drawerSince;
            Act a = decide(s, st);
            if (a == Act.WAIT) return;
            if (a != Act.ABORT && tooSoon(r.last, a, now - r.lastAt)) return;
            if (a == Act.ABORT) {
                finish(c, r, false, "CamAPS showed " + summary(texts) + ", so I stopped without touching it", root);
                return;
            }
            if (a == Act.DONE) {
                finish(c, r, true, null, null);
                return;
            }
            if (a == r.last && a != Act.OPEN_CHART && ++r.same >= MAX_SAME) {    // openings have their own limit
                finish(c, r, false, "the same step (" + a + ") didn't work " + MAX_SAME + " times", root);
                return;
            }
            if (a != r.last) { r.last = a; r.same = 1; }
            r.steps++;
            r.lastAt = now;
            Read had = st.read;
            boolean ok;
            switch (a) {
                case OPEN_CHART:
                    ok = CamapsNav.tapLabel(root, "Rotate screen");
                    st.opens++;
                    st.seen = false;
                    r.closeTapped = false;
                    st.zoomedHere = false;
                    r.openedAt = now;
                    r.shotAsked = now;                       // the reader looks by itself 1.5 s after the chart shows
                    if (!wantsZoom(st)) st.read = Read.NONE; // else the old verdict stands: pinch first
                    break;
                case CLOSE_CHART:
                    ok = CamapsNav.tapLabel(root, "Rotate screen");
                    if (ok && chartDone(st)) st.phase = Phase.LEAVE;
                    if (ok) r.closeTapped = true;
                    break;
                case OPEN_MENU:
                    ok = CamapsNav.openMenu(root);
                    if (ok) st.phase = Phase.MENU;
                    break;
                case CLOSE_MENU:
                    ok = CamapsNav.tapLabel(root, "Close options");
                    if (ok && (st.phase == Phase.MENU || st.phase == Phase.LEAVE)) st.menuDone = true;
                    break;
                case MENU_TOP:
                    ok = CamapsNav.scrollMenuTop(root) > 0;
                    st.menuTopped = true;
                    r.drawerSince = now;
                    break;
                case DISMISS_HELP:
                    ok = CamapsNav.tapLabel(root, "Acknowledge and dismiss");
                    break;
                case ZOOM: {
                    double f = zoomFactor(r.pxPerHour);
                    ok = CamapsNav.zoom(svc, svc.chartRect(), f);
                    st.zooms++;
                    st.zoomedHere = true;                    // the pinch moves the chart off now: the next opening is the one to read
                    st.read = Read.NONE;
                    Store.logCam(c, String.format(Locale.US, "Chart refresh: zoom x%.2f from %.0f px/h", f, r.pxPerHour));
                    break;
                }
                default:
                    ok = false;
            }
            if (!ok && a != Act.ZOOM && ++r.misses <= 8) {     // nothing was tapped (CamAPS was mid-change): again at the next look
                if (a == Act.OPEN_CHART) st.opens--;
                r.last = null;
                r.same = 0;
                r.steps--;
                return;
            }
            Store.logCam(c, "Chart refresh: step " + r.steps + ": " + s + " -> " + a + (had == Read.NONE ? "" : " (chart " + had + ")")
                    + (ok ? "" : " (didn't work)"));
        } catch (RuntimeException ex) {
            finish(c, r, false, "error " + ex.getClass().getSimpleName(), null);
            return;
        } finally {
            if (!r.finished) main().postDelayed(() -> tick(c), TICK_MS);
        }
    }

    /** From the chart reader, while the chart is on screen (its own thread). */
    static void chartRead(long right, long capturedAt, double pxPerHour) {
        verdict(readOf(right, capturedAt, pxPerHour), capturedAt, pxPerHour);
    }

    static void chartFailed(String why, long capturedAt) {
        verdict(failOf(why), capturedAt, pxOf(why));
    }

    private static void verdict(Read rd, long capturedAt, double pxPerHour) {
        main().post(() -> {
            Run r = run;
            // a look from before this opening, or at a chart this run just pinched, says nothing
            if (r == null || r.finished || capturedAt < Math.max(r.started, r.openedAt) || r.st.zoomedHere || r.st.read == Read.LATEST) return;
            r.st.read = rd;
            r.st.fresh = r.st.opens > 0;
            if (rd == Read.FAILED) r.st.fails++;
            r.pxPerHour = pxPerHour;
        });
    }

    private static void finish(Context c, Run r, boolean ok, String problem, AccessibilityNodeInfo root) {
        r.finished = true;
        if (run == r) run = null;
        long took = (System.currentTimeMillis() - r.started) / 1000;
        if (!ok && root != null) Store.logCam(c, "Chart refresh: the screen was:" + CarbFill.dump(root));
        Store.logCam(c, ok ? "Chart refresh: done in " + took + " s (chart " + r.st.read + ", " + r.st.opens + " openings, " + r.st.zooms + " zooms)"
                : "Chart refresh: stopped after " + took + " s, " + problem);
        boolean got = r.st.read == Read.LATEST || r.st.read == Read.NARROW;
        boolean all = ok && got;
        boolean noIob = all && r.st.sideways && !r.st.menuDone;
        WorkingOverlay.finished(c, all, noIob ? "Got the chart · phone's sideways, so no active insulin" : all ? "Got it · back to your plan" : "Couldn't read it all · plan carries on");
        Intent back = c.getPackageManager().getLaunchIntentForPackage(MEAL_LOG);
        if (back != null) {
            back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            try {
                c.startActivity(back);
            } catch (Exception ignored) { }
        }
        reply(c, all, true, ok ? (noIob ? "active insulin not read, the phone is sideways" : got ? null : "chart: " + r.st.read) : problem);
    }

    private static void reply(Context c, boolean ok, boolean ran, String problem) {
        android.content.SharedPreferences p = Store.p(c);
        String iob = p.getString(Store.RD_IOB, "");
        Intent d = new Intent(DONE).setPackage(MEAL_LOG)
                .putExtra("ok", ok)
                .putExtra("ran", ran)
                .putExtra("chart_through", p.getLong(Store.CHART_THROUGH, 0))
                .putExtra("iob", iobValue(iob))
                .putExtra("iob_at", iobAt(iob));
        if (problem != null) d.putExtra("problem", problem);
        c.sendBroadcast(d, BolusBroadcast.PERMISSION);
    }

    private static String summary(List<String> texts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < texts.size() && i < 3; i++) {
            String t = texts.get(i);
            sb.append(sb.length() > 0 ? " | " : "").append(t.length() > 25 ? t.substring(0, 25) : t);
        }
        return "\"" + sb + "\"";
    }
}
