package studio.alans.fxwatcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.Locale;

/**
 * "Took 15 g glucose" on the car screen. It keeps the treatment the way FX Watcher keeps one it can't type into
 * CamAPS (TreatEarly.logOnly): its own record at once, and a "#hypo 15 g" note in Nightscout. CamAPS itself is not
 * touched: that needs the phone unlocked and its screen in use, which is not for a car.
 *
 * A tap in a car can be a mistake, and a logged treatment holds the Treat early note for 15 min, so Undo is
 * offered for two minutes and the Nightscout note waits until that is over (it is dated from the tap). It never
 * silences an alarm.
 */
final class CarTreat {

    private CarTreat() { }

    static final int GRAMS = 15;
    static final long UNDO_FOR = 2 * 60_000L, REPEAT = 60_000L;

    /** The tap waiting for its undo time to pass, and what was logged before it. */
    static final class Pending {
        long at, prevAt;
        float prevGrams, prevMmol;

        String save() {
            return at + "," + prevAt + "," + prevGrams + "," + prevMmol;
        }

        static Pending load(String s) {
            if (s == null || s.isEmpty()) return null;
            try {
                String[] a = s.split(",");
                Pending q = new Pending();
                q.at = Long.parseLong(a[0]);
                q.prevAt = Long.parseLong(a[1]);
                q.prevGrams = Float.parseFloat(a[2]);
                q.prevMmol = Float.parseFloat(a[3]);
                return q;
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    static boolean undoable(Pending q, long hypoAt, long now) {
        return q != null && q.at == hypoAt && now >= q.at && now - q.at < UNDO_FOR;
    }

    /** A second tap this soon is the same 15 g. */
    static boolean repeat(Pending q, long now) {
        return q != null && now >= q.at && now - q.at < REPEAT;
    }

    static Pending pending(SharedPreferences p) {
        return Pending.load(p.getString(Store.CAR_TREAT, ""));
    }

    static synchronized void took(Context c, long now) {
        SharedPreferences p = Store.p(c);
        Pending old = pending(p);
        if (repeat(old, now)) return;
        if (old != null) send(c, old);
        Pending q = new Pending();
        q.at = now;
        q.prevAt = p.getLong(Store.HYPO_AT, 0);
        q.prevGrams = p.getFloat(Store.HYPO_G, 0);
        q.prevMmol = p.getFloat(Store.HYPO_MMOL, -1f);
        p.edit().putString(Store.CAR_TREAT, q.save()).putLong(Store.HYPO_AT, now).putFloat(Store.HYPO_G, GRAMS)
                .putFloat(Store.HYPO_MMOL, p.getFloat(Store.MMOL, -1f)).commit();
        Store.log(c, "Car screen: took " + GRAMS + " g");
        TreatEarly.dismiss(c);
        LowWarnings.dismiss(c);
        DriveWatch.dismiss(c);
        Calm.refresh(c);
    }

    /** False when there is nothing left to undo. */
    static synchronized boolean undo(Context c, long now) {
        SharedPreferences p = Store.p(c);
        Pending q = pending(p);
        if (!undoable(q, p.getLong(Store.HYPO_AT, 0), now)) return false;
        p.edit().remove(Store.CAR_TREAT).putLong(Store.HYPO_AT, q.prevAt).putFloat(Store.HYPO_G, q.prevGrams)
                .putFloat(Store.HYPO_MMOL, q.prevMmol).commit();
        Store.log(c, "Car screen: undid " + GRAMS + " g");
        Calm.refresh(c);
        return true;
    }

    /** Sends the note once undo is over. Called from the car screen's timer and from every Monitor.evaluate. */
    static synchronized void flush(Context c, long now) {
        SharedPreferences p = Store.p(c);
        Pending q = pending(p);
        if (q == null || (now >= q.at && now - q.at < UNDO_FOR)) return;
        send(c, q);
    }

    private static void send(Context c, Pending q) {
        Store.p(c).edit().remove(Store.CAR_TREAT).commit();
        if (!Nightscout.configured(c)) return;
        try {
            JSONObject t = Nightscout.treatment("Note", q.at, "fx-watcher-car");
            t.put("notes", String.format(Locale.US, "#hypo %d g (car screen, not entered in CamAPS)", GRAMS));
            Nightscout.postTreatment(c, t);
        } catch (Exception ignored) { }
    }
}
