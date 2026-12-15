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
 *   chart -> if the latest time isn't in view it swipes towards now, if zoomed out too far it zooms in
 *            (each at most twice), then taps "Rotate screen" again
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
    static final long TICK_MS = 600;
    static final long STEP_GAP_MS = 900;
    static final long UNKNOWN_MS = 6_000;
    static final long CHART_WAIT_MS = 9_000;
    static final long DRAWER_SETTLE_MS = 1_200;
    static final int MAX_GESTURES = 2;
    static final int MAX_SAME = 3;

    enum Screen { HOME, CHART, DRAWER, HELP, BLOCKED, UNKNOWN }

    enum Phase { OPEN, CHART, LEAVE, MENU }

    /** What the chart reader made of the last look during this run. */
    enum Read { NONE, LATEST, OLD, ZOOMED_OUT, FAILED }

    enum Act { WAIT, TAP_ROTATE, OPEN_MENU, CLOSE_MENU, DISMISS_HELP, SWIPE, ZOOM, DONE, ABORT }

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
            if (l.equals("cgm data by dexcom")) dexcom = true;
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

    /** The chart reader's verdict as a Read. right: last usable time on the chart (ms), now: capture time. */
    static Read readOf(long right, long now) {
        return right >= now - 6 * 60_000L ? Read.LATEST : Read.OLD;
    }

    static Read failOf(String why) {
        return why != null && why.startsWith("zoomed out") ? Read.ZOOMED_OUT : Read.FAILED;
    }

    /**
     * The one next step. chartWaited: ms on the chart in this run without a verdict; drawerFor: ms the side menu
     * has been open; menuDone: the side menu was opened and closed in this run.
     */
    static Act decide(Screen s, Phase ph, Read rd, int swipes, int zooms, long chartWaited, long drawerFor, boolean menuDone) {
        switch (s) {
            case BLOCKED: return Act.ABORT;
            case HELP: return Act.DISMISS_HELP;
            case UNKNOWN: return Act.WAIT;
            case CHART:
                if (ph == Phase.LEAVE || ph == Phase.MENU) return Act.TAP_ROTATE;
                switch (rd) {
                    case LATEST: return Act.TAP_ROTATE;
                    case OLD: return swipes < MAX_GESTURES ? Act.SWIPE : Act.TAP_ROTATE;
                    case ZOOMED_OUT: return zooms < MAX_GESTURES ? Act.ZOOM : Act.TAP_ROTATE;
                    case FAILED: return Act.TAP_ROTATE;
                    default: return chartWaited > CHART_WAIT_MS ? Act.TAP_ROTATE : Act.WAIT;
                }
            case HOME:
                if (ph == Phase.OPEN) return Act.TAP_ROTATE;
                if (menuDone) return Act.DONE;
                return Act.OPEN_MENU;
            case DRAWER:
                if (ph == Phase.OPEN || ph == Phase.CHART) return Act.CLOSE_MENU;   // left open from before: close it first
                return drawerFor >= DRAWER_SETTLE_MS ? Act.CLOSE_MENU : Act.WAIT;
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
        Phase phase = Phase.OPEN, shown = Phase.OPEN;
        volatile Read read = Read.NONE;
        int swipes, zooms, same, steps;
        Act last;
        long lastAt, chartSince, drawerSince, unknownSince, shotAsked;
        boolean menuDone, finished;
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
        WorkingOverlay.working(app, label(r.phase));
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
            if (s == Screen.CHART && r.phase == Phase.OPEN) r.phase = Phase.CHART;
            if (s == Screen.CHART && r.phase == Phase.CHART && r.read == Read.NONE && now - r.shotAsked > 6_000) {
                r.shotAsked = now;
                svc.requestChartShot();
            }
            if (r.phase != r.shown) {
                r.shown = r.phase;
                WorkingOverlay.working(c, label(r.phase));
            }
            if (now - r.lastAt < STEP_GAP_MS) return;
            Act a = decide(s, r.phase, r.read, r.swipes, r.zooms,
                    r.chartSince == 0 ? 0 : now - r.chartSince, r.drawerSince == 0 ? 0 : now - r.drawerSince, r.menuDone);
            if (a == Act.WAIT) return;
            if (a == Act.ABORT) {
                finish(c, r, false, "CamAPS showed " + summary(texts) + ", so I stopped without touching it", root);
                return;
            }
            if (a == Act.DONE) {
                finish(c, r, true, null, null);
                return;
            }
            if (a == r.last && ++r.same >= MAX_SAME) {
                finish(c, r, false, "the same step (" + a + ") didn't work " + MAX_SAME + " times", root);
                return;
            }
            if (a != r.last) { r.last = a; r.same = 1; }
            r.steps++;
            r.lastAt = now;
            boolean ok;
            switch (a) {
                case TAP_ROTATE:
                    ok = CamapsNav.tapLabel(root, "Rotate screen");
                    if (ok && s == Screen.CHART) r.phase = Phase.LEAVE;
                    break;
                case OPEN_MENU:
                    ok = CamapsNav.openMenu(root);
                    if (ok) r.phase = Phase.MENU;
                    break;
                case CLOSE_MENU:
                    ok = CamapsNav.tapLabel(root, "Close options");
                    if (ok && (r.phase == Phase.MENU || r.phase == Phase.LEAVE)) r.menuDone = true;
                    break;
                case DISMISS_HELP:
                    ok = CamapsNav.tapLabel(root, "Acknowledge and dismiss");
                    break;
                case SWIPE: {
                    Rect chart = svc.chartRect();
                    ok = CamapsNav.swipeTowardsNow(svc, chart);
                    r.swipes++;
                    r.read = Read.NONE;
                    r.chartSince = now;
                    r.shotAsked = now;
                    svc.requestChartShot();
                    break;
                }
                case ZOOM: {
                    Rect chart = svc.chartRect();
                    ok = CamapsNav.zoomIn(svc, chart);
                    r.zooms++;
                    r.read = Read.NONE;
                    r.chartSince = now;
                    r.shotAsked = now;
                    svc.requestChartShot();
                    break;
                }
                default:
                    ok = false;
            }
            Store.logCam(c, "Chart refresh: step " + r.steps + ": " + s + " -> " + a + (ok ? "" : " (didn't work)"));
        } catch (RuntimeException ex) {
            finish(c, r, false, "error " + ex.getClass().getSimpleName(), null);
            return;
        } finally {
            if (!r.finished) main().postDelayed(() -> tick(c), TICK_MS);
        }
    }

    /** From the chart reader, while the chart is on screen. */
    static void chartRead(long right, long capturedAt) {
        Run r = run;
        if (r == null || r.finished) return;
        r.read = readOf(right, capturedAt);
    }

    static void chartFailed(String why) {
        Run r = run;
        if (r == null || r.finished) return;
        r.read = failOf(why);
    }

    private static void finish(Context c, Run r, boolean ok, String problem, AccessibilityNodeInfo root) {
        r.finished = true;
        if (run == r) run = null;
        long took = (System.currentTimeMillis() - r.started) / 1000;
        if (!ok && root != null) Store.logCam(c, "Chart refresh: the screen was:" + CarbFill.dump(root));
        Store.logCam(c, ok ? "Chart refresh: done in " + took + " s (chart " + r.read + ")"
                : "Chart refresh: stopped after " + took + " s, " + problem);
        boolean all = ok && r.read == Read.LATEST;
        WorkingOverlay.finished(c, all, all ? "Got it · back to your plan" : "Couldn't read it all · plan carries on");
        Intent back = c.getPackageManager().getLaunchIntentForPackage(MEAL_LOG);
        if (back != null) {
            back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            try {
                c.startActivity(back);
            } catch (Exception ignored) { }
        }
        reply(c, ok && r.read == Read.LATEST, true, ok ? (r.read == Read.LATEST ? null : "chart: " + r.read) : problem);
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
