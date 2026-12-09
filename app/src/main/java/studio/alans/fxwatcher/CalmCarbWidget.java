package studio.alans.fxwatcher;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.RemoteViews;

import java.util.List;

/**
 * One slim row: the calm state's dot and word, your three common carb amounts and a three-dots menu. Where the
 * widget is tall enough (a normal home screen row) the word sits on its own line above the amounts, so the
 * longest glance words always fit; a shorter widget keeps the single row with a shrinking, wrapping word.
 * A tap on an amount starts the bolus-calculator fill for it (a plan from Meal Log comes first, in teal);
 * CamAPS still asks you before anything is delivered. When glucose is under 5.0 or heading low, the bolus
 * amounts under 20 g go away and the last slot becomes a purple "15 hypo". A hypo treatment is recorded by
 * CamAPS the moment it is confirmed, so that tap only arms it: the row turns into Confirm (far left) and
 * Cancel (where the hypo chip was) for six seconds, so a double tap can't log it. Purple is only ever the
 * low state: the frame stays plain while low.
 */
public class CalmCarbWidget extends AppWidgetProvider {

    private static final int[] CHIPS = {R.id.cc_c1, R.id.cc_c2, R.id.cc_c3};
    static final String ACTION_ARM = "studio.alans.fxwatcher.action.WIDGET_ARM", EXTRA_KEY = "key";
    private static final String ARMED_KEY = "widget_armed_key", ARMED_AT = "widget_armed_at";

    /** A tap on an unarmed hypo button lands here: arm it, redraw, and put it back after ARM_MS. */
    @Override
    public void onReceive(Context c, Intent i) {
        if (!ACTION_ARM.equals(i.getAction())) {
            super.onReceive(c, i);
            return;
        }
        String key = i.getStringExtra(EXTRA_KEY);
        Store.p(c).edit().putString(ARMED_KEY, key).putLong(ARMED_AT, System.currentTimeMillis()).apply();
        update(c);
        final PendingResult pr = goAsync();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            try {
                update(c);
            } finally {
                pr.finish();
            }
        }, WidgetConfirm.ARM_MS + 200);
    }

    /** The frame: purple is kept for the low buttons and the word, so the frame never wraps bolus amounts in it. */
    static int frame(CalmState.Result r) {
        if (!r.stale && (CalmState.LOW_SOON.equals(r.state) || CalmState.TREATING.equals(r.state))) return R.drawable.card_plain;
        return CalmWidget.card(r);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        push(c, mgr, ids, CalmState.compute(Calm.input(c, System.currentTimeMillis())));
    }

    /** After the armed button was used: back to unarmed straight away. */
    static void disarm(Context c) {
        Store.p(c).edit().remove(ARMED_KEY).remove(ARMED_AT).apply();
        update(c);
    }

    static void update(Context c) {
        update(c, CalmState.compute(Calm.input(c, System.currentTimeMillis())));
    }

    static void update(Context c, CalmState.Result r) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(c);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(c, CalmCarbWidget.class));
            if (ids != null && ids.length > 0) push(c, mgr, ids, r);
        } catch (Exception e) {
            android.util.Log.w("FXWatcher", "calm carb widget", e);
        }
    }

    private static CharSequence face(String top, String num) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append(num);
        sb.setSpan(new RelativeSizeSpan(1.1f), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (top != null) {
            int a = sb.length();
            sb.append(" ").append(top);
            sb.setSpan(new RelativeSizeSpan(0.7f), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    /** Tall enough (dp) for the status word on its own line above the amounts. A home screen row is about 58. */
    static final float TALL_MIN_HEIGHT_DP = 50f, NARROWEST_DP = 120f;

    private static void push(Context c, AppWidgetManager mgr, int[] ids, CalmState.Result r) {
        RemoteViews row = views(c, R.layout.widget_calm_carbs, r);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            // The launcher picks the layout for each widget's own size: the word gets its own line whenever the
            // widget is tall enough, so "Easing down" or "Falling, may go low" is never cut to "Easin..." (9 Dec 2026).
            java.util.Map<android.util.SizeF, RemoteViews> m = new java.util.HashMap<>();
            m.put(new android.util.SizeF(NARROWEST_DP, 1f), row);
            m.put(new android.util.SizeF(NARROWEST_DP, TALL_MIN_HEIGHT_DP), views(c, R.layout.widget_calm_carbs_tall, r));
            mgr.updateAppWidget(ids, new RemoteViews(m));
        } else {
            mgr.updateAppWidget(ids, row);
        }
    }

    private static RemoteViews views(Context c, int layout, CalmState.Result r) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        long now = System.currentTimeMillis();
        String colour = r.stale ? CalmState.GREY : r.color;
        v.setInt(R.id.cc_dot, "setColorFilter", Color.parseColor(colour));
        v.setTextViewText(R.id.cc_word, r.stale ? "No data" : r.word);
        v.setTextColor(R.id.cc_word, Color.parseColor(colour));
        v.setInt(R.id.cc_root, "setBackgroundResource", frame(r));
        v.setOnClickPendingIntent(R.id.cc_status, Calm.open(c));

        CalmState.Input in = Calm.input(c, now);
        boolean low = CarbFill.enabled(c) && CarbOptions.lowOffered(in.glucose, in.glucoseAt, r.state, now);
        android.content.SharedPreferences p = Store.p(c);
        int g = CarbOptions.LOW_DEFAULT_G;
        String key = WidgetConfirm.lowKey(g);
        boolean armed = low && WidgetConfirm.armed(key, p.getString(ARMED_KEY, null), p.getLong(ARMED_AT, 0L), now);
        if (armed) {
            // Confirm sits on the far left, Cancel where the Hypo chip was, so a double tap can't log it.
            v.setTextViewText(R.id.cc_word, "Log " + g + " g hypo?");
            v.setTextColor(R.id.cc_word, Color.parseColor("#FF9B7BE0"));
            v.setViewVisibility(CHIPS[0], View.VISIBLE);
            v.setTextViewText(CHIPS[0], "Confirm");
            v.setInt(CHIPS[0], "setBackgroundResource", R.drawable.chip_low_armed);
            v.setOnClickPendingIntent(CHIPS[0], treat(c, g));
            v.setViewVisibility(CHIPS[1], View.INVISIBLE);
            v.setViewVisibility(CHIPS[2], View.VISIBLE);
            v.setTextViewText(CHIPS[2], "Cancel");
            v.setInt(CHIPS[2], "setBackgroundResource", R.drawable.chip_small);
            v.setOnClickPendingIntent(CHIPS[2], arm(c, "", 9));
        } else {
            List<CarbOptions.Option> opts = CarbWidget.options(c);
            if (low) opts = CarbOptions.whileLow(opts);
            int slots = low ? CHIPS.length - 1 : CHIPS.length;
            for (int s = 0; s < CHIPS.length; s++) {
                if (low && s == CHIPS.length - 1) {
                    v.setViewVisibility(CHIPS[s], View.VISIBLE);
                    v.setTextViewText(CHIPS[s], face("hypo", String.valueOf(g)));
                    v.setInt(CHIPS[s], "setBackgroundResource", R.drawable.chip_low);
                    v.setOnClickPendingIntent(CHIPS[s], arm(c, key, s));
                } else if (s < slots && s < opts.size()) {
                    CarbOptions.Option o = opts.get(s);
                    v.setViewVisibility(CHIPS[s], View.VISIBLE);
                    v.setTextViewText(CHIPS[s], face(o.plan ? "plan" : "bolus", String.valueOf(o.grams)));
                    v.setInt(CHIPS[s], "setBackgroundResource", o.plan ? R.drawable.chip_plan : R.drawable.chip_small);
                    v.setOnClickPendingIntent(CHIPS[s], CarbWidget.tap(c, o, 30 + s));
                } else {
                    v.setViewVisibility(CHIPS[s], View.GONE);
                }
            }
        }
        v.setOnClickPendingIntent(R.id.cc_more, PendingIntent.getActivity(c, 951,
                new Intent(c, CarbMenuActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return v;
    }

    /** First tap on a hypo button: only arms it. */
    private static PendingIntent arm(Context c, String key, int slot) {
        Intent i = new Intent(c, CalmCarbWidget.class).setAction(ACTION_ARM).putExtra(EXTRA_KEY, key);
        return PendingIntent.getBroadcast(c, 960 + slot, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Second tap on the armed button: the low treatment, through the same no-screen activity as every widget tap. */
    private static PendingIntent treat(Context c, int grams) {
        Intent i = new Intent(c, CarbFillActivity.class)
                .putExtra(CarbFillActivity.EXTRA_GRAMS, grams)
                .putExtra(CarbFillActivity.EXTRA_LABEL, "widget hypo")
                .putExtra(CarbFillActivity.EXTRA_LOW, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(c, 970, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
