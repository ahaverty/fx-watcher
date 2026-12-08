package studio.alans.fxwatcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Runs the duplicate bolus guard (DupGuard decides) on the phone. On unless turned off in Settings >
 * Nudges; needs the screen reader.
 *
 * The card covers the whole screen, CamAPS's Deliver / Confirm included, so the second tap is a
 * choice: "Cancel" or "It's new food". Both only close the card. It never taps anything in CamAPS,
 * never changes a value, and closes by itself when CamAPS leaves that screen or after 5 min. Back
 * still goes to CamAPS (the card never takes focus). It is drawn as the screen reader's own
 * accessibility overlay, so it needs no extra permission (Display over other apps is the fallback).
 *
 * The soft line is a strip at the top that can't be touched and goes after 8 s.
 *
 * Each card (shown, cancelled, continued, closed) goes to the CamAPS log, Nightscout (a #nudge
 * #dupguard note) and the Home Assistant webhook ({type: dup_guard}). The adb test hook's entries
 * are marked test and skip Nightscout.
 */
final class DupGuards {

    private DupGuards() { }

    private static final String TAG = "FXWatcher";
    static final long CARD_MAX_MS = 5 * 60_000L, SOFT_MS = 8_000L;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final DupGuard guard = new DupGuard();
    private static boolean loaded;
    /** The screen reader, while it runs: its window manager draws the card above CamAPS. */
    static volatile Context service;

    private static View card, soft;
    private static DupGuard.Entry cardMatch;
    private static double cardCarbs;
    private static final Runnable cardTimeout = () -> close("closed", "no answer in 5 min");
    private static final Runnable softTimeout = DupGuards::removeSoft;

    static boolean on(Context c) {
        return Store.p(c).getBoolean(Store.DUP_GUARD, true);
    }

    private static DupGuard g(Context c) {
        if (!loaded) {
            guard.loadEntries(Store.p(c).getString(Store.DUP_GUARD_ENTRIES, ""));
            loaded = true;
        }
        return guard;
    }

    private static void save(Context c) {
        Store.p(c).edit().putString(Store.DUP_GUARD_ENTRIES, guard.save()).apply();
    }

    // ── What FX Watcher saw (kept whether the guard is on or not) ──

    /** "Delivery will start in" on screen: Deliver was tapped for the calculator's carbs and units. */
    static synchronized void deliverTapped(Context c, double carbs, double units, long now) {
        if (g(c).deliverTapped(carbs, units, now, false) != null) save(c);
    }

    /** Add meal confirmed. type: meal | slow | hypo (hypo treatments are left out). */
    static synchronized void mealConfirmed(Context c, String type, double carbs, long now) {
        if ("hypo".equals(type)) return;
        g(c).mealConfirmed("slow".equals(type) ? DupGuard.Kind.SLOW : DupGuard.Kind.MEAL, carbs, now, false);
        save(c);
    }

    /** A delivery BolusTracker counted, or the carbs added to it. */
    static synchronized void delivered(Context c, long at, double units, double carbs) {
        g(c).delivered(at, units, carbs, System.currentTimeMillis());
        save(c);
    }

    /** adb test hook: pretend a bolus of carbs / units was delivered minutes ago. */
    static synchronized void simulate(Context c, double carbs, double units, int minutesAgo) {
        long at = System.currentTimeMillis() - minutesAgo * 60_000L;
        DupGuard.Entry e = g(c).deliverTapped(carbs, units, at, true);
        if (e != null) {
            e.delivered = true;
            e.deliveredAt = at;
        }
        save(c);
        Store.logCam(c, "Duplicate guard test: a " + NudgeRules.num(carbs) + " g / " + DupGuard.num1(units)
                + " U bolus at " + Store.hm(at) + " (test only, open the calculator to see the card)");
    }

    /** adb: drop the test entries. */
    static synchronized void clearTests(Context c) {
        g(c).entries.removeIf(e -> e.sim);
        save(c);
        Store.log(c, "Duplicate guard: test entries cleared");
    }

    // ── The screen ──

    /** Every CamAPS screen read (CamapsReader). kind null: not the calculator or the Meal box. */
    static synchronized void screen(Context c, DupGuard.Kind kind, double carbs, boolean busy, long now) {
        if (!on(c)) return;
        SharedPreferences p = Store.p(c);
        NudgeRules.Iob iob = NudgeRules.iob(NudgeRules.BolusLog.load(p.getString(Store.NUDGE_BOLUSES, "")),
                p.getFloat(Store.NUDGE_IOB, -1), p.getLong(Store.NUDGE_IOB_AT, 0), now);
        DupGuard.Decision d = g(c).screen(kind, carbs, busy, now, iob.units, !iob.estimated, Store::hm);
        switch (d.action) {
            case SHOW:
                Context app = c.getApplicationContext();
                double shownCarbs = carbs;
                main.post(() -> showCard(app, d.match, shownCarbs, d.message));
                break;
            case HIDE:
                main.post(() -> close("closed", "CamAPS left that screen"));
                break;
            case SOFT:
                Store.logCam(c, "Duplicate guard note: " + d.message);
                Context a = c.getApplicationContext();
                main.post(() -> showSoft(a, d.message));
                break;
            default:
                break;
        }
    }

    // ── Logging ──

    private static void event(Context c, String state, DupGuard.Entry m, double carbs, String detail) {
        String line = "Duplicate guard " + state + ": " + NudgeRules.num(carbs) + " g now, "
                + NudgeRules.num(m.carbs) + " g at " + Store.hm(m.at) + (detail == null ? "" : " (" + detail + ")");
        Store.logCam(c, (m.sim ? "[test] " : "") + line);
        CamapsListener.forwardDupGuard(c, state, carbs, m.carbs, m.at, m.sim);
        if (m.sim || !Nightscout.configured(c)) return;
        try {
            JSONObject t = Nightscout.treatment("Note", System.currentTimeMillis(), "fx-watcher-dup-guard");
            t.put("notes", line + " #nudge #dupguard");
            Nightscout.postTreatment(c, t);
        } catch (Exception e) {
            Log.w(TAG, "dup guard note", e);
        }
    }

    // ── The card (main thread) ──

    private static WindowManager wm(Context app) {
        Context s = service;
        return (s != null ? s : app).getSystemService(WindowManager.class);
    }

    private static int type(Context app) {
        if (service != null) return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
        return Settings.canDrawOverlays(app) ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : -1;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static void showCard(Context app, DupGuard.Entry m, double carbs, String message) {
        if (card != null) return;
        int type = type(app);
        cardMatch = m;
        cardCarbs = carbs;
        if (type < 0) {
            event(app, "not shown", m, carbs, "no screen reader window and no overlay permission");
            return;
        }
        Context ctx = service != null ? service : app;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.BOTTOM);
        root.setBackgroundColor(0xD9000000);
        root.setClickable(true);          // taps anywhere outside the buttons go nowhere
        root.setPadding(dp(ctx, 16), dp(ctx, 16), dp(ctx, 16), dp(ctx, 48));

        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1E1E1E);
        bg.setCornerRadius(dp(ctx, 18));
        bg.setStroke(dp(ctx, 3), 0xFFFFA000);
        box.setBackground(bg);
        box.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));

        TextView title = new TextView(ctx);
        title.setText("Already entered?");
        title.setTextColor(0xFFFFC107);
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView body = new TextView(ctx);
        body.setText(message);
        body.setTextColor(Color.WHITE);
        body.setTextSize(19);
        body.setPadding(0, dp(ctx, 10), 0, dp(ctx, 18));
        box.addView(body);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(ctx, "Cancel", 0xFF2E7D32, v -> answer(app, "cancelled")), weight());
        View gap = new View(ctx);
        row.addView(gap, new LinearLayout.LayoutParams(dp(ctx, 12), 1));
        row.addView(button(ctx, "It's new food", 0xFF424242, v -> answer(app, "continued")), weight());
        box.addView(row);

        TextView foot = new TextView(ctx);
        foot.setText("Cancel only closes this card: then tap Cancel or Back in CamAPS yourself. FX Watcher never taps CamAPS here.");
        foot.setTextColor(0xFFBDBDBD);
        foot.setTextSize(13);
        foot.setPadding(0, dp(ctx, 12), 0, 0);
        box.addView(foot);

        root.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.FILL;
        try {
            wm(app).addView(root, lp);
            card = root;
            main.removeCallbacks(cardTimeout);
            main.postDelayed(cardTimeout, CARD_MAX_MS);
            removeSoft();
            event(app, "shown", m, carbs, null);
        } catch (Exception e) {
            card = null;
            event(app, "not shown", m, carbs, "window refused: " + e.getClass().getSimpleName());
        }
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static TextView button(Context ctx, String text, int colour, View.OnClickListener l) {
        TextView b = new TextView(ctx);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(19);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(ctx, 8), dp(ctx, 16), dp(ctx, 8), dp(ctx, 16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(colour);
        bg.setCornerRadius(dp(ctx, 12));
        b.setBackground(bg);
        b.setOnClickListener(l);
        return b;
    }

    private static void answer(Context app, String state) {
        synchronized (DupGuards.class) {
            guard.answer();
        }
        close(state, null);
    }

    /** Takes the card down and logs why (main thread). */
    private static void close(String state, String detail) {
        main.removeCallbacks(cardTimeout);
        View v = card;
        card = null;
        if (v == null) return;
        Context app = v.getContext().getApplicationContext();
        try {
            wm(app).removeView(v);
        } catch (Exception ignored) {
            // already gone
        }
        if ("closed".equals(state)) {
            synchronized (DupGuards.class) {
                guard.answer();
            }
        }
        if (cardMatch != null) event(app, state, cardMatch, cardCarbs, detail);
        cardMatch = null;
    }

    // ── The soft line (main thread) ──

    private static void showSoft(Context app, String message) {
        if (card != null) return;
        removeSoft();
        int type = type(app);
        if (type < 0) return;
        Context ctx = service != null ? service : app;
        TextView t = new TextView(ctx);
        t.setText(message);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF37474F);
        bg.setCornerRadius(dp(ctx, 20));
        t.setBackground(bg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(ctx, 56);
        lp.alpha = 0.8f;   // the most Android 12+ lets touches pass through
        try {
            wm(app).addView(t, lp);
            soft = t;
            main.postDelayed(softTimeout, SOFT_MS);
        } catch (Exception e) {
            soft = null;
        }
    }

    private static void removeSoft() {
        main.removeCallbacks(softTimeout);
        View v = soft;
        soft = null;
        if (v == null) return;
        try {
            v.getContext().getSystemService(WindowManager.class).removeView(v);
        } catch (Exception ignored) {
            // already gone
        }
    }

    /** adb: show the card or the line as they look, with no CamAPS screen behind (nothing logged to Nightscout). */
    static void preview(Context c, String what) {
        Context app = c.getApplicationContext();
        long now = System.currentTimeMillis();
        DupGuard.Entry m = new DupGuard.Entry(now - 2 * 60_000L, DupGuard.Kind.CALC, 46, 6.6, true, now - 2 * 60_000L, true);
        if ("soft".equals(what)) main.post(() -> showSoft(app, DupGuard.softMessage(m, now, 3.2, true)));
        else main.post(() -> showCard(app, m, 46, DupGuard.guardMessage(m, Store::hm)));
    }
}
