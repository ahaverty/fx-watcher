package studio.alans.fxwatcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.media.MediaBrowserService;

import java.util.ArrayList;
import java.util.List;

/**
 * FX Watcher's screen in Android Auto: glucose, "Took 15 g glucose" and mute rows to tap (CarRows has the rules).
 *
 * Android Auto only shows apps from outside the Play Store if they are media or messaging apps, so this is a
 * media browser that never plays anything. It never asks for audio focus and never says it is playing, so
 * music carries on. Rows act only on a tap (onPlayFromMediaId), never on being loaded: Android Auto loads
 * lists ahead of time. Play, and Android Auto's resume when it connects, do nothing.
 *
 * Only Android Auto itself may connect. Any other app asking gets nothing: this is glucose and alarm mutes.
 */
public class CarScreen extends MediaBrowserService {

    private static final String ROOT = "root", TAB = "tab";
    private static final String ANDROID_AUTO = "com.google.android.projection.gearhead";
    private static final long TICK = 60_000L;
    private static final long CONFIRM_FOR = 20_000L;

    private static final String RANGE = "graph_range";
    private static volatile CarScreen live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSession session;
    private String shown = "";
    private String confirm = "";
    private long confirmUntil;
    private boolean connected;
    private int minutes = CarGraph.CARD_MIN;      // in memory only, so each drive starts on the usual one

    /** Something changed (a reading, a mute, an alarm). Cheap when no car is connected; any thread. */
    static void changed() {
        CarScreen s = live;
        if (s != null) s.main.post(s::update);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "FX Watcher");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onCustomAction(String action, Bundle extras) {
                if (!ANDROID_AUTO.equals(session.getCurrentControllerInfo().getPackageName())) return;
                if (CarRows.UNDO.equals(action)) tapped(action);
                if (RANGE.equals(action)) {
                    minutes = CarGraph.nextRange(minutes);
                    update();
                }
            }

            @Override
            public void onSkipToQueueItem(long id) {
                if (!ANDROID_AUTO.equals(session.getCurrentControllerInfo().getPackageName())) return;
                // Only what is on offer right now: the list may have been drawn before something changed.
                for (CarRows.Row r : CarRows.actions(input(CarScreen.this))) {
                    if (r.id.hashCode() == id) {
                        tapped(r.id);
                        return;
                    }
                }
            }

            @Override
            public void onPlayFromMediaId(String id, Bundle extras) {
                if (!ANDROID_AUTO.equals(session.getCurrentControllerInfo().getPackageName())) return;
                tapped(id);
            }
        }, main);
        state(false, false);
        setSessionToken(session.getSessionToken());
        live = this;
        session.setQueueTitle("Actions");
        main.post(tick);
    }

    /** Always paused. The buttons on the player card: how far back the graph goes, and Undo just after "Took 15 g". */
    private void state(boolean undo, boolean graph) {
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)
                .setState(PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 0f);
        if (undo) b.addCustomAction(new PlaybackState.CustomAction.Builder(CarRows.UNDO, "Undo 15 g", R.drawable.ic_undo).build());
        if (graph) {
            b.addCustomAction(new PlaybackState.CustomAction.Builder(RANGE,
                    "Show " + CarGraph.nextRange(minutes) + " min", R.drawable.ic_range).build());
        }
        session.setPlaybackState(b.build());
    }

    @Override
    public void onDestroy() {
        live = null;
        main.removeCallbacksAndMessages(null);
        session.release();
        super.onDestroy();
    }

    /** So "No glucose" appears on time even if readings, and so changed(), have stopped. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            CarTreat.flush(CarScreen.this, System.currentTimeMillis());
            update();
            main.postDelayed(this, TICK);
        }
    };

    @Override
    public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        if (!allowed(pkg, uid)) return null;
        if (!connected) Store.log(this, "Android Auto opened the car screen");
        connected = true;
        Bundle b = new Bundle();
        b.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        b.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1);     // a list, not a grid
        return new BrowserRoot(ROOT, b);
    }

    /** Android Auto, as it came with the phone (or its update): the name must belong to the caller and be a system app. */
    private boolean allowed(String pkg, int uid) {
        if (!ANDROID_AUTO.equals(pkg)) return false;
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            return ai.uid == uid && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public void onLoadChildren(String parent, Result<List<MediaBrowser.MediaItem>> result) {
        List<MediaBrowser.MediaItem> out = new ArrayList<>();
        if (ROOT.equals(parent)) {
            // Android Auto only accepts folders at the top.
            out.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(TAB).setTitle("Glucose").build(),
                    MediaBrowser.MediaItem.FLAG_BROWSABLE));
        } else if (TAB.equals(parent)) {
            for (CarRows.Row r : CarRows.rows(input(this))) {
                out.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(r.id).setTitle(r.title)
                        .setSubtitle(r.text).setIconBitmap(badge(r, 96)).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
            }
        }
        result.sendResult(out);
    }

    private void tapped(String id) {
        if (id == null) return;
        double hours = CarRows.hours(id);
        long now = System.currentTimeMillis();
        if (hours > 0) {
            Store.log(this, "Car screen: mute " + (int) hours + " h");
            Monitor.snooze(this, hours);
        } else if (CarRows.UNMUTE.equals(id)) {
            Store.log(this, "Car screen: cancel mute");
            Monitor.unsnooze(this);
        } else if (CarRows.TOOK.equals(id)) {
            CarTreat.took(this, now);
        } else if (CarRows.UNDO.equals(id)) {
            if (!CarTreat.undo(this, now)) {
                show("Too late to undo", CONFIRM_FOR);
                return;
            }
        } else if (CarRows.SILENCE.equals(id)) {
            // Checked again at the tap: the row may have been drawn before a low took over.
            CarRows.Input in = input(this);
            if (in.alarming && !in.lowAlarm) {
                Store.log(this, "Car screen: silence");
                Monitor.silence(this);
            }
        }
        // The card stays on "15 g logged" for as long as Undo works.
        show(CarRows.confirmation(id, input(this)), CarRows.TOOK.equals(id) ? CarTreat.UNDO_FOR : CONFIRM_FOR);
    }

    private void show(String text, long forMs) {
        confirm = text;
        confirmUntil = System.currentTimeMillis() + forMs;
        main.postDelayed(this::update, forMs + 500);
        update();
    }

    /** Refreshes the list and the player card, only when what they say has changed. */
    private void update() {
        CarRows.Input in = input(this);
        StringBuilder key = new StringBuilder();
        for (CarRows.Row r : CarRows.rows(in)) key.append(r.id).append(r.title).append(r.text).append(r.colour).append('|');
        key.append(minutes).append('|').append(in.glucoseAt);                // a new reading moves the graph even when no word changes
        String note = in.now < confirmUntil ? confirm : "";
        key.append(note);
        if (key.toString().equals(shown)) return;
        shown = key.toString();
        CarRows.Row g = CarRows.glucose(in);
        Bitmap graph = in.stale || in.glucose < 0 ? null
                : CarGraph.card(readings(this), in.now, g.colour, g.title, minutes, 480);
        CarRows.Row full = CarRows.card(in, graph != null);
        state(in.undoable, graph != null);
        // Android Auto's "up next" list, opened by its own button on the graph page: here it holds the actions.
        List<MediaSession.QueueItem> queue = new ArrayList<>();
        for (CarRows.Row r : CarRows.actions(in)) {
            queue.add(new MediaSession.QueueItem(new MediaDescription.Builder().setMediaId(r.id).setTitle(r.title)
                    .setSubtitle(r.text).setIconBitmap(badge(r, 96)).build(), r.id.hashCode()));
        }
        session.setQueue(queue);
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, note.isEmpty() ? full.title : note)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, note.isEmpty() || in.stale ? full.text : graph != null ? in.word : g.title + "  " + in.word)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, graph != null ? graph : badge(g, 320)).build());
        notifyChildrenChanged(TAB);
    }

    static List<double[]> readings(Context c) {
        return NudgeRules.GlucoseLog.load(Store.p(c).getString(Store.NUDGE_GLUCOSE, "")).items;
    }

    static String colour(Context c) {
        return CarRows.glucose(input(c)).colour;
    }

    private static CarRows.Input input(Context c) {
        SharedPreferences p = Store.p(c);
        long now = System.currentTimeMillis();
        CalmState.Input ci = Calm.input(c, now);
        CalmState.Result r = CalmState.compute(ci);
        CarRows.Input in = new CarRows.Input();
        in.now = now;
        in.glucose = ci.glucose;
        in.glucoseAt = ci.glucoseAt;
        in.stale = r.stale;
        in.trend = CalmState.trend(r);
        in.word = r.word;
        in.colour = r.color;
        in.iob = ci.iob;
        in.iobEstimated = NudgeRules.iob(NudgeRules.BolusLog.load(p.getString(Store.NUDGE_BOLUSES, "")),
                p.getFloat(Store.NUDGE_IOB, -1), p.getLong(Store.NUDGE_IOB_AT, 0), now).estimated;
        in.snoozeUntil = p.getLong(Store.SNOOZE_UNTIL, 0);
        in.alarming = p.getInt(Store.LEVEL, Monitor.NONE) == Monitor.ALARM;
        String code = p.getString(Store.PROBLEM, "");
        in.lowAlarm = "LOW".equals(code) || "TREAT".equals(code);
        in.problem = p.getString(Store.PROBLEM_TITLE, "");
        in.drive = DriveCheck.row(DriveWatch.result(p, now));
        in.tookAt = p.getLong(Store.HYPO_AT, 0);
        in.tookGrams = p.getFloat(Store.HYPO_G, 0);
        in.undoable = CarTreat.undoable(CarTreat.pending(p), in.tookAt, now);
        return in;
    }

    /** A coloured disc, with a couple of letters on the mute rows. */
    private static Bitmap badge(CarRows.Row r, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.parseColor(r.colour));
        cv.drawCircle(size / 2f, size / 2f, size * 0.42f, paint);
        if (!r.badge.isEmpty()) {
            paint.setColor(Color.BLACK);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            paint.setTextSize(size * 0.42f);
            cv.drawText(r.badge, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2f, paint);
        }
        return b;
    }
}
