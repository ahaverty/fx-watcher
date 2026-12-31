package studio.alans.fxwatcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The driving check on the phone: knows when Android Auto is connected, runs DriveCheck, and shows what it says
 * in the car. While connected it also repeats FX Watcher's alarms, warnings, Low coming and Treat early in the car.
 *
 * Android Auto only shows message-style notifications whose reply and mark-as-read actions are marked as not opening
 * a screen (SHOWS_UI; without it, it assumes they do and drops the message: seen in its log, 31 Dec 2026). The
 * phone's own alarm notification has never carried that, and is left alone on purpose: its mark-as-read is "Silence
 * 15m", so Android Auto reading an urgent low aloud would have silenced it. These copies' actions only clear the copy.
 * Nothing here is a snoozable alarm, so a mute
 * does not hide it, and it changes no other alert.
 */
final class DriveWatch {

    private DriveWatch() { }

    static final String CH = "driving";
    private static final int ID = 43, ID_ALERT = 44;
    private static final String SHOWS_UI = "android.support.action.showsUserInterface";
    // How Google's car library asks Android Auto whether it is connected.
    private static final Uri CONNECTION = Uri.parse("content://androidx.car.app.connection");
    private static final String UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED";
    private static final String COLUMN = "CarConnectionState";
    private static final int ANDROID_AUTO = 2;

    private static final ExecutorService work = Executors.newSingleThreadExecutor();
    private static boolean registered;

    static boolean enabled(SharedPreferences p) {
        return p.getBoolean(Store.DRIVE_ON, true);
    }

    /** Listen for Android Auto connecting. The broadcast is only a hint to go and look, so anyone may send it. */
    static synchronized void start(Context c) {
        Context app = c.getApplicationContext();
        if (!registered) {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context x, Intent i) {
                    tick(app);
                }
            };
            IntentFilter f = new IntentFilter(UPDATED);
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            else app.registerReceiver(r, f);
            registered = true;
        }
        tick(app);
    }

    /** Looks again. Cheap; any thread. */
    static void tick(Context c) {
        Context app = c.getApplicationContext();
        work.execute(() -> look(app));
    }

    private static void look(Context c) {
        SharedPreferences p = Store.p(c);
        long now = System.currentTimeMillis();
        boolean connected = connected(c);
        DriveCheck.State st = DriveCheck.State.load(p.getString(Store.DRIVE_STATE, ""));
        boolean was = st.connected;
        if (!connected && !was) return;
        DriveCheck.Result r = result(p, now);
        DriveCheck.Say say = DriveCheck.step(st, connected, r, now);
        p.edit().putString(Store.DRIVE_STATE, st.save()).apply();
        if (connected != was) Store.log(c, connected ? "Android Auto connected: driving check " + r.kind : "Android Auto disconnected");
        if (!connected) {
            dismiss(c);
            alertOver(c);
        } else if (say != null && enabled(p)) {
            CarText t = CarText.drive(say.result, say.moving);
            Store.log(c, "Driving check: " + t.title + ". " + t.text);
            show(c, ID, t);
        }
    }

    static DriveCheck.Result result(SharedPreferences p, long now) {
        return DriveCheck.decide(NudgeRules.GlucoseLog.load(p.getString(Store.NUDGE_GLUCOSE, "")).items, now);
    }

    private static boolean connected(Context c) {
        try (Cursor q = c.getContentResolver().query(CONNECTION, new String[]{COLUMN}, null, null, null)) {
            if (q == null || !q.moveToNext()) return false;
            int col = q.getColumnIndex(COLUMN);
            return col >= 0 && q.getInt(col) == ANDROID_AUTO;
        } catch (RuntimeException e) {
            return false;                        // no Android Auto on this phone
        }
    }

    /** Low coming and Treat early, repeated in the car. Not tied to the driving check's own switch. */
    static void mirror(Context c, CarText t) {
        if (inCar(c)) show(c, ID, t);
    }

    /** An alarm or warning from Monitor, repeated in the car. Its own id, so a battery warning can't replace a low note. */
    static void alert(Context c, Monitor.Problem pr) {
        if (inCar(c)) show(c, ID_ALERT, CarText.alert(pr.code, pr.title));
    }

    static void alertOver(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID_ALERT);
    }

    private static boolean inCar(Context c) {
        return DriveCheck.State.load(Store.p(c).getString(Store.DRIVE_STATE, "")).connected;
    }

    /** A copy was read or answered in the car: only the copy goes. */
    static void done(Context c, int id) {
        if (id == ID || id == ID_ALERT) c.getSystemService(NotificationManager.class).cancel(id);
    }

    static void dismiss(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID);
    }

    private static PendingIntent dismissed(Context c, int id, int req, int mutability) {
        return PendingIntent.getBroadcast(c, id * 10 + req, new Intent(c, ActionReceiver.class)
                        .setAction(ActionReceiver.CAR_NOTE_DONE).putExtra("id", id),
                mutability | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A message, which is what Android Auto needs, with the reply and mark-as-read actions it insists on. */
    static void show(Context c, int id, CarText t) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH, "In the car", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Driving check, and low warnings repeated on the car screen. Only while Android Auto is connected.");
        ch.setSound(null, null);                 // Android Auto makes its own sound in the car
        ch.enableVibration(false);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        Bundle noUi = new Bundle();
        noUi.putBoolean(SHOWS_UI, false);
        Icon icon = Icon.createWithResource(c, R.drawable.ic_stat);
        Bitmap graph = CarGraph.mini(CarScreen.readings(c), System.currentTimeMillis(), CarScreen.colour(c), 192);
        Person me = new Person.Builder().setName("You").build();
        Person bot = new Person.Builder().setName(t.title)
                .setIcon(graph != null ? Icon.createWithBitmap(graph) : Icon.createWithResource(c, R.drawable.ic_launcher)).build();
        Notification.Action reply = new Notification.Action.Builder(icon, "Reply", dismissed(c, id, 1, PendingIntent.FLAG_MUTABLE))
                .addRemoteInput(new RemoteInput.Builder(Alerts.KEY_REPLY).setLabel("OK").build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).addExtras(noUi).build();
        Notification.Action ok = new Notification.Action.Builder(icon, "OK", dismissed(c, id, 2, PendingIntent.FLAG_IMMUTABLE))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).addExtras(noUi).build();
        nm.cancel(id);                           // so a second message is announced, not folded into the first
        nm.notify(id, new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setStyle(new Notification.MessagingStyle(me).addMessage(t.text, System.currentTimeMillis(), bot))
                .setContentTitle(t.title)
                .setContentText(t.text)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setTimeoutAfter(30 * 60_000L)
                .addAction(ok)
                .addAction(reply)
                .build());
    }
}
