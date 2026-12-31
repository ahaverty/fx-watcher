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
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The driving check on the phone: knows when Android Auto is connected, runs DriveCheck, and shows what it says
 * in the car. While connected it also repeats the Low coming and Treat early notes in the car, because Android
 * Auto only shows message-style notifications and those two are not. Nothing here is a snoozable alarm, so a mute
 * does not hide it, and it changes no other alert.
 */
final class DriveWatch {

    private DriveWatch() { }

    static final String CH = "driving";
    private static final int ID = 43;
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
        } else if (say != null && enabled(p)) {
            Store.log(c, "Driving check: " + DriveCheck.title(say.result) + ". " + DriveCheck.text(say.result, say.moving));
            show(c, DriveCheck.title(say.result), DriveCheck.text(say.result, say.moving));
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
    static void mirror(Context c, String title, String text) {
        if (DriveCheck.State.load(Store.p(c).getString(Store.DRIVE_STATE, "")).connected) show(c, title, text);
    }

    static void dismiss(Context c) {
        c.getSystemService(NotificationManager.class).cancel(ID);
    }

    private static PendingIntent dismissed(Context c, int req, int mutability) {
        return PendingIntent.getBroadcast(c, req, new Intent(c, ActionReceiver.class).setAction(ActionReceiver.CAR_NOTE_DONE),
                mutability | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A message, which is what Android Auto needs, with the reply and mark-as-read actions it insists on. */
    static void show(Context c, String title, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH, "In the car", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Driving check, and low warnings repeated on the car screen. Only while Android Auto is connected.");
        ch.setSound(null, null);                 // Android Auto makes its own sound in the car
        ch.enableVibration(false);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        Icon icon = Icon.createWithResource(c, R.drawable.ic_stat);
        Person me = new Person.Builder().setName("You").build();
        Person bot = new Person.Builder().setName("FX Watcher")
                .setIcon(Icon.createWithResource(c, R.drawable.ic_launcher)).build();
        Notification.Action reply = new Notification.Action.Builder(icon, "Reply", dismissed(c, 431, PendingIntent.FLAG_MUTABLE))
                .addRemoteInput(new RemoteInput.Builder(Alerts.KEY_REPLY).setLabel("OK").build())
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build();
        Notification.Action ok = new Notification.Action.Builder(icon, "OK", dismissed(c, 432, PendingIntent.FLAG_IMMUTABLE))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build();
        nm.cancel(ID);                           // so a second message is announced, not folded into the first
        nm.notify(ID, new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setStyle(new Notification.MessagingStyle(me).addMessage(title + ". " + text, System.currentTimeMillis(), bot))
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setTimeoutAfter(30 * 60_000L)
                .addAction(ok)
                .addAction(reply)
                .build());
    }
}
