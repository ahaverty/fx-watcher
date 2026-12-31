package studio.alans.fxwatcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.provider.Settings;

import java.util.List;

/**
 * Decides whether something is wrong with CamAPS and how loudly to say so.
 *
 * Problems, most serious first:
 *  MISSING  the CamAPS ongoing notification is gone (app killed or crashed)
 *  STALE    FX Watcher has not been able to confirm CamAPS for a while (lost notification access?)
 *  LOW      urgent low glucose (not snoozable)
 *  SIGNAL   auto mode is not "On", or no glucose is shown (sensor or pump signal loss)
 *  PUMP     the pump's Bluetooth link has been off for a long time (short gaps are normal)
 *  BATTERY  at night, the phone is low and not charging
 *
 * Each problem first raises a warning (normal notification, reaches the watch and the car),
 * then a full alarm (alarm-stream sound at full volume, vibration, full-screen alert).
 */
final class Monitor {

    private Monitor() { }

    static final int NONE = 0, WARN = 1, ACKED = 2, ALARM = 3;

    static final class Problem {
        String code;
        String title;
        String detail;
        long since;
        long warnAt;
        long alarmAt;
        boolean snoozable = true;
        boolean launch;
    }

    /** CamAPS's screen shows a sensor warming up, with this many minutes left. */
    static synchronized void warmup(Context c, int minsLeft) {
        warmupUntil(c, System.currentTimeMillis() + minsLeft * 60_000L, "seen on CamAPS's screen");
    }

    /** A new sensor started (SensorWatch). Nothing to do if its warm-up is already over. */
    static synchronized void sensorStarted(Context c, long at, String name) {
        long until = SensorWarmup.until(at, name);
        if (until > System.currentTimeMillis()) warmupUntil(c, until, "new sensor");
    }

    /** The sensor was stopped or failed: whatever warm-up it was in is over, the usual timers apply. */
    static synchronized void sensorStopped(Context c) {
        SharedPreferences p = Store.p(c);
        if (p.getLong(Store.WARMUP_UNTIL, 0) == 0) return;
        p.edit().putLong(Store.WARMUP_UNTIL, 0).apply();
        evaluate(c);
    }

    private static void warmupUntil(Context c, long until, String why) {
        SharedPreferences p = Store.p(c);
        if (Math.abs(p.getLong(Store.WARMUP_UNTIL, 0) - until) < 2 * 60_000L) return;
        long now = System.currentTimeMillis();
        p.edit().putLong(Store.WARMUP_UNTIL, until)
                .putLong(Store.WARMUP_OLD_VALUE, p.getFloat(Store.MMOL, -1f) >= 0 ? now : 0).apply();
        Store.log(c, "Sensor warming up (" + why + "), " + Math.round((until - now) / 60_000.0)
                + " min left: no-glucose alarm waits until " + Store.hm(SensorWarmup.alarmFloor(until)));
        evaluate(c);
    }

    /** New CamAPS state from the notification listener (or a simulation). */
    static synchronized void onCamaps(Context c, boolean present, String status, String glucose,
                                      List<String> texts, String pkg, boolean simulated) {
        SharedPreferences p = Store.p(c);
        long now = System.currentTimeMillis();
        if (!simulated && p.getLong(Store.SIM_UNTIL, 0) > now) { // a test is holding the state
            if (present) p.edit().putLong(Store.LAST_SEEN, now).apply();
            evaluate(c);
            return;
        }

        boolean wasPresent = p.getBoolean(Store.PRESENT, false);
        String oldStatus = p.getString(Store.STATUS, "");
        String oldTexts = p.getString(Store.TEXTS, "");
        SharedPreferences.Editor e = p.edit();

        if (present) {
            double mmol = toMmol(glucose, pkg);
            // "Unknown" means the auto mode label wasn't found (e.g. CamAPS in another language):
            // then only a missing glucose reading counts, so it never alarms just for that.
            boolean bad = (!"On".equalsIgnoreCase(status) && !"Unknown".equals(status)) || mmol < 0;
            float lowThr = p.getFloat(Store.LOW_MMOL, Store.DEF_LOW_MMOL);
            boolean low = lowThr > 0 && mmol >= 0 && mmol <= lowThr;
            String joined = String.join(" | ", texts);

            e.putBoolean(Store.PRESENT, true)
                    .putLong(Store.LAST_SEEN, now)
                    .putLong(Store.MISSING_SINCE, 0)
                    .putString(Store.STATUS, status)
                    .putString(Store.GLUCOSE, glucose == null ? "" : glucose)
                    .putFloat(Store.MMOL, (float) mmol)
                    .putString(Store.TEXTS, joined)
                    .putString(Store.PKG, pkg)
                    .putString(Store.LAST, Store.hm(now) + "  " + status + "  " + texts);
            if (!bad) e.putLong(Store.BAD_SINCE, 0);
            else if (p.getLong(Store.BAD_SINCE, 0) == 0) e.putLong(Store.BAD_SINCE, now);
            if (!low) e.putLong(Store.LOW_SINCE, 0);
            else if (p.getLong(Store.LOW_SINCE, 0) == 0) e.putLong(Store.LOW_SINCE, now);
            if (mmol < 0) {
                e.putLong(Store.WARMUP_OLD_VALUE, 0);   // the old value has gone: the next one is new
            } else if (p.getLong(Store.WARMUP_UNTIL, 0) > 0
                    && SensorWarmup.readingEnds(p.getLong(Store.WARMUP_OLD_VALUE, 0), now)) {
                // Readings are back: the usual timers start from now, not from the start of the warm-up
                e.putLong(Store.WARMUP_UNTIL, 0);
                if (bad) e.putLong(Store.BAD_SINCE, now);
            }
            e.apply();

            if (!wasPresent) Store.log(c, "CamAPS notification present: " + joined);
            else if (!status.equals(oldStatus)) Store.log(c, "Auto mode " + oldStatus + " -> " + status);
            // Nightscout gets changes of the REAL status only, compared with the last real one:
            // an adb simulation overwrites STATUS, and must not show up as an auto mode change.
            String lastReal = p.getString(Store.NS_AUTO_MODE, "");
            if (!simulated && !status.equals(lastReal)) {
                p.edit().putString(Store.NS_AUTO_MODE, status).apply();
                if (!lastReal.isEmpty() && Nightscout.configured(c)) {
                    try {
                        org.json.JSONObject t = Nightscout.treatment("CamAPS Auto mode", now, "camaps-notification");
                        t.put("status", status);
                        t.put("previous", lastReal);
                        t.put("notes", "Auto mode " + lastReal + " -> " + status);
                        Nightscout.postTreatment(c, t);
                    } catch (Exception ignored) {
                        // logged locally above; Nightscout is best effort
                    }
                }
            }
            if (!simulated && mmol >= 0) {
                try {
                    Nudges.reading(c, mmol, glucose, now);
                } catch (Exception ex) {
                    android.util.Log.w("FXWatcher", "nudge", ex);   // never let a nudge stop the alarms
                }
            }
            if (!simulated && (!joined.equals(oldTexts) || !wasPresent)) {
                Double g = mmol < 0 || glucose == null ? null : parse(glucose);
                CamapsListener.forward(c, status, g, texts, pkg);
            }
        } else {
            if (wasPresent || p.getLong(Store.MISSING_SINCE, 0) == 0) {
                e.putBoolean(Store.PRESENT, false);
                if (p.getLong(Store.MISSING_SINCE, 0) == 0) e.putLong(Store.MISSING_SINCE, now);
                e.putString(Store.LAST, Store.hm(now) + "  No CamAPS notification");
                e.apply();
                if (wasPresent) {
                    Store.log(c, "CamAPS notification is gone");
                    if (!simulated) CamapsListener.forward(c, "No notification", null, texts, null);
                }
            }
        }
        if (!simulated) Nightscout.flush(c);   // retry queued CamAPS events every ~5 min
        evaluate(c);
    }

    private static Double parse(String s) {
        try { return Double.parseDouble(s.replace(',', '.')); } catch (Exception e) { return null; }
    }

    /** Glucose in mmol/L, -1 if none. LOW/HIGH are the sensor's out-of-range readings. */
    static double toMmol(String glucose, String pkg) {
        if (glucose == null || glucose.isEmpty()) return -1;
        if (glucose.equalsIgnoreCase("LOW")) return 2.1;
        if (glucose.equalsIgnoreCase("HIGH")) return 22.3;
        Double g = parse(glucose);
        if (g == null) return -1;
        return pkg != null && pkg.endsWith("mgdl") ? g / 18.0 : g;
    }

    /** The current problem, or null if all is well. */
    static Problem problem(Context c, long now) {
        SharedPreferences p = Store.p(c);
        long lastSeen = p.getLong(Store.LAST_SEEN, 0);
        boolean present = p.getBoolean(Store.PRESENT, false);
        long missingSince = p.getLong(Store.MISSING_SINCE, 0);
        long staleMs = Store.minutes(c, Store.STALE_MIN, Store.DEF_STALE_MIN);
        long testUntil = p.getLong(Store.TEST_UNTIL, 0);

        if (testUntil > now) {
            Problem t = new Problem();
            t.code = "TEST";
            t.title = "Test alarm";
            t.detail = "This is what a CamAPS signal-loss alarm looks and sounds like.";
            t.since = t.warnAt = t.alarmAt = testUntil - 120_000L;
            return t;
        }

        if (!present && missingSince > 0) {
            Problem m = new Problem();
            m.code = "MISSING";
            m.title = "CamAPS FX isn't running";
            m.detail = "Its notification disappeared at " + Store.hm(missingSince)
                    + ". FX Watcher will try to restart it; open CamAPS and check the pump and sensor.";
            m.since = missingSince;
            m.warnAt = missingSince;
            m.alarmAt = missingSince + Store.minutes(c, Store.MISSING_MIN, Store.DEF_MISSING_MIN);
            m.launch = true;
            return m;
        }

        if (lastSeen > 0 && now - lastSeen > staleMs) {
            Problem s = new Problem();
            s.code = "STALE";
            s.title = "Can't see CamAPS";
            s.detail = "No CamAPS update since " + Store.hm(lastSeen)
                    + ". FX Watcher may have lost notification access. Open FX Watcher to check.";
            s.since = lastSeen;
            s.warnAt = s.alarmAt = lastSeen + staleMs;
            s.launch = true;
            return s;
        }

        Problem treat = treatingEnded(p, now);
        if (treat != null) return treat;

        Problem cam = present ? camapsProblem(c, p, now) : null;
        if (cam != null) return cam;

        // The pump link drops between CamAPS's exchanges with the pump, so a gap is "quiet" at first.
        Problem pump = null;
        long downSince = p.getLong(Store.PUMP_DOWN_SINCE, 0);
        int pumpMin = p.getInt(Store.PUMP_MIN, Store.DEF_PUMP_MIN);
        if (pumpMin > 0 && downSince > 0 && p.getInt(Store.PUMP_STATE, Phone.UNKNOWN) == Phone.DOWN) {
            pump = new Problem();
            pump.code = "PUMP";
            pump.since = downSince;
            pump.warnAt = downSince + pumpMin * 60_000L;
            pump.alarmAt = pump.warnAt + 10 * 60_000L;
            String mins = Store.ago(downSince, now).replace(" ago", "");
            pump.title = now < pump.warnAt ? "Pump link quiet (" + mins + ")" : "Pump link off for " + mins;
            pump.detail = "The pump's Bluetooth link has been off since " + Store.hm(downSince)
                    + ". CamAPS may not be controlling insulin. Check the pump is near the phone and open CamAPS.";
            pump.launch = true;
            if (now >= pump.warnAt) return pump;
        }

        long battSince = p.getLong(Store.BATT_LOW_SINCE, 0);
        if (battSince > 0) {
            int pct = Phone.battery(c);
            Problem b = new Problem();
            b.code = "BATTERY";
            b.title = "Phone battery " + pct + "%, not charging";
            b.detail = "Put the phone on charge: FX Watcher can only wake you overnight while it has power.";
            b.since = battSince;
            // A snooze holds both; the gap after the last alert holds only the warning, never the alarm.
            long snoozed = p.getLong(Store.BATT_SNOOZE_UNTIL, 0);
            long alerted = p.getLong(Store.BATT_ALERTED, 0);
            long gap = alerted < battSince ? alerted + Store.minutes(c, Store.BATT_GAP_MIN, Store.DEF_BATT_GAP_MIN) : 0;
            b.warnAt = Math.max(battSince, Math.max(snoozed, gap));
            b.alarmAt = pct >= 0 && pct < p.getInt(Store.BATT_ALARM, Store.DEF_BATT_ALARM)
                    ? Math.max(battSince, snoozed) : Long.MAX_VALUE;
            return b;
        }
        return pump;
    }

    /**
     * Treating mode ended early (glucose under 2.5, not rising, or no reading): FX Watcher's alarm
     * rings at full volume until a reading is back at 3.9 or higher (or 30 min pass, or it is silenced).
     */
    private static Problem treatingEnded(SharedPreferences p, long now) {
        long at = p.getLong(Store.TREAT_ESCALATE_AT, 0);
        if (at == 0) return null;
        float mmol = p.getFloat(Store.MMOL, -1f);
        boolean fresh = now - p.getLong(Store.LAST_SEEN, 0) <= 12 * 60_000L;
        if (now - at > 30 * 60_000L || (fresh && mmol >= 3.9f && p.getLong(Store.LAST_SEEN, 0) > at)) {
            p.edit().putLong(Store.TREAT_ESCALATE_AT, 0).apply();
            return null;
        }
        Problem t = new Problem();
        t.code = "TREAT";
        t.title = "Still low: treating isn't enough";
        t.detail = "Treating mode ended at " + Store.hm(at) + " because glucose was very low or not rising. "
                + "Take more fast carbs and check CamAPS.";
        t.since = t.warnAt = t.alarmAt = at;
        t.snoozable = false;
        return t;
    }

    /** Problems read from the CamAPS notification itself: urgent low, auto mode off, no glucose. */
    private static Problem camapsProblem(Context c, SharedPreferences p, long now) {
        String status = p.getString(Store.STATUS, "");
        String glucose = p.getString(Store.GLUCOSE, "");
        String texts = p.getString(Store.TEXTS, "");

        long lowSince = p.getLong(Store.LOW_SINCE, 0);
        if (lowSince > 0) {
            Problem l = new Problem();
            l.code = "LOW";
            l.title = "Urgent low: " + glucose;
            l.detail = "Glucose " + glucose + " at " + Store.hm(p.getLong(Store.LAST_SEEN, now)) + ". Treat now.";
            l.since = l.warnAt = l.alarmAt = lowSince;
            l.snoozable = false;
            return l;
        }

        long badSince = p.getLong(Store.BAD_SINCE, 0);
        if (badSince > 0) {
            long signalMs = Store.minutes(c, Store.SIGNAL_MIN, Store.DEF_SIGNAL_MIN);
            Problem s = new Problem();
            s.code = "SIGNAL";
            boolean on = "On".equalsIgnoreCase(status);
            s.title = on ? "No glucose reading" : "Auto mode: " + status;
            s.detail = "Since " + Store.hm(badSince) + " (" + Store.ago(badSince, now).replace(" ago", "")
                    + "). CamAPS shows: " + texts;
            s.since = badSince;
            s.warnAt = badSince + signalMs / 2;
            s.alarmAt = badSince + signalMs;
            long floor = SensorWarmup.alarmFloor(p.getLong(Store.WARMUP_UNTIL, 0));
            if (floor > now) {
                s.title = "Sensor warming up";
                s.warnAt = Math.max(s.warnAt, floor);
                s.alarmAt = Math.max(s.alarmAt, floor);
            }
            s.launch = true;
            return s;
        }
        return null;
    }

    /** Works out what should be happening right now and makes it so. Safe to call any time. */
    static synchronized void evaluate(Context c) {
        SharedPreferences p = Store.p(c);
        long now = System.currentTimeMillis();
        if (p.getLong(Store.SIM_UNTIL, 0) <= now) Phone.refreshPump(c, Phone.UNKNOWN);
        refreshBattery(c, now);
        Problem pr = problem(c, now);
        Calm.refresh(c);
        int prevLevel = p.getInt(Store.LEVEL, NONE);
        String prevCode = p.getString(Store.PROBLEM, "");
        String prevTitle = p.getString(Store.PROBLEM_TITLE, "");
        long snoozeUntil = p.getLong(Store.SNOOZE_UNTIL, 0);
        long ackUntil = p.getLong(Store.ACK_UNTIL, 0);
        boolean snoozed = pr != null && pr.snoozable && snoozeUntil > now;

        int level = NONE;
        if (pr != null && !snoozed) {
            if (now >= pr.alarmAt) level = ALARM;
            else if (now >= pr.warnAt) level = WARN;
            if (level == ALARM && ackUntil > now) level = ACKED;
        }

        SharedPreferences.Editor e = p.edit();
        if (pr == null) {
            e.putLong(Store.ACK_UNTIL, 0).putString(Store.PROBLEM, "").putString(Store.PROBLEM_TITLE, "");
        } else {
            e.putString(Store.PROBLEM, pr.code).putString(Store.PROBLEM_TITLE, pr.title);
        }
        if (pr != null && "BATTERY".equals(pr.code) && level != NONE && (prevLevel == NONE || !pr.code.equals(prevCode))) {
            e.putLong(Store.BATT_ALERTED, now);
        }
        e.putInt(Store.LEVEL, level).apply();

        if (level == ALARM) {
            boolean fresh = prevLevel != ALARM || !pr.code.equals(prevCode);
            Alerts.alarm(c, pr, fresh);
            if (fresh) DriveWatch.alert(c, pr);
        } else {
            Alerts.stopSound(c);
            if (level == WARN || level == ACKED) {
                boolean fresh = prevLevel != level || !pr.code.equals(prevCode);
                Alerts.problem(c, pr, level, fresh);
                if (fresh && level == WARN) DriveWatch.alert(c, pr);
            } else {
                Alerts.cancelProblem(c);
                DriveWatch.alertOver(c);
                if (prevLevel != NONE && pr == null && !"TEST".equals(prevCode)) {
                    Alerts.resolved(c, prevTitle);
                }
            }
        }
        if (prevLevel != level || (pr != null && !pr.code.equals(prevCode))) {
            Store.log(c, (pr == null ? "All clear" : pr.code + " " + pr.title)
                    + " -> " + new String[]{"none", "warning", "silenced", "ALARM"}[level]
                    + (snoozed ? " (snoozed until " + Store.hm(snoozeUntil) + ")" : ""));
        }

        // Try to fix it: relaunching CamAPS restarts it if it was killed and nudges its Bluetooth.
        if (pr != null && pr.launch && now >= pr.warnAt && p.getBoolean(Store.AUTO_LAUNCH, true)
                && !(snoozed && ("SIGNAL".equals(pr.code) || "PUMP".equals(pr.code)))
                && now - p.getLong(Store.LAST_LAUNCH, 0) > 10 * 60_000L) {
            p.edit().putLong(Store.LAST_LAUNCH, now).apply();
            launchCamaps(c, "auto");
        }

        nudgePump(c, now);
        Alerts.status(c, pr, level, snoozed);
        schedule(c, pr, level, now);
        report(c, pr, level, snoozed, now);
        CarTreat.flush(c, now);
        DriveWatch.tick(c);
        CarScreen.changed();
    }

    static final long NUDGE_EVERY = 8 * 60_000L;

    /** When the next screen wake for a quiet pump link is due, or 0 if none is. */
    private static long nextNudge(Context c) {
        SharedPreferences p = Store.p(c);
        int after = p.getInt(Store.PUMP_NUDGE, Store.DEF_PUMP_NUDGE);
        long down = p.getLong(Store.PUMP_DOWN_SINCE, 0);
        if (after <= 0 || down == 0 || p.getInt(Store.PUMP_STATE, Phone.UNKNOWN) != Phone.DOWN) return 0;
        return Math.max(down + after * 60_000L, p.getLong(Store.LAST_NUDGE, 0) + NUDGE_EVERY);
    }

    /**
     * The link has come back soon after CamAPS was opened, so reopen it quietly (screen off only,
     * so it never jumps in front of what you're doing). The log records whether the link returned.
     */
    private static void nudgePump(Context c, long now) {
        long due = nextNudge(c);
        SharedPreferences p = Store.p(c);
        if (due == 0 || now < due || p.getLong(Store.SIM_UNTIL, 0) > now) return;
        if (c.getSystemService(PowerManager.class).isInteractive()) return; // you're using the phone
        p.edit().putLong(Store.LAST_NUDGE, now).putLong(Store.LAST_LAUNCH, now).apply();
        launchCamaps(c, "pump link off "
                + Store.ago(p.getLong(Store.PUMP_DOWN_SINCE, now), now).replace(" ago", ""));
    }

    /** At night, a phone under the nag level and not charging is a problem (it has to last till morning). */
    private static void refreshBattery(Context c, long now) {
        SharedPreferences p = Store.p(c);
        int pct = Phone.battery(c);
        boolean low = pct >= 0 && !Phone.charging(c) && Phone.night(c, now)
                && pct < p.getInt(Store.BATT_NAG, Store.DEF_BATT_NAG);
        long since = p.getLong(Store.BATT_LOW_SINCE, 0);
        if (low && since == 0) {
            p.edit().putLong(Store.BATT_LOW_SINCE, now).apply();
            Store.log(c, "Battery " + pct + "% and not charging at night");
        } else if (!low && since > 0) {
            p.edit().putLong(Store.BATT_LOW_SINCE, 0).apply();
        }
    }

    static final String[] LEVELS = {"NONE", "WARN", "ACKED", "ALARM"};

    /**
     * Tells Home Assistant what FX Watcher is doing: at once when it changes, otherwise every
     * 9 minutes as a heartbeat. HA stays quiet while FX Watcher is alive and handling things,
     * and steps in if the heartbeat stops or an alarm goes unanswered.
     */
    private static void report(Context c, Problem pr, int level, boolean snoozed, long now) {
        SharedPreferences p = Store.p(c);
        String code = pr == null ? "" : pr.code;
        String what = LEVELS[level] + "|" + code + "|" + snoozed;
        if (what.equals(p.getString(Store.REPORTED, "")) && now - p.getLong(Store.LAST_REPORT, 0) < 9 * 60_000L) {
            return;
        }
        p.edit().putString(Store.REPORTED, what).putLong(Store.LAST_REPORT, now).apply();
        int pump = p.getInt(Store.PUMP_STATE, Phone.UNKNOWN);
        CamapsListener.forwardState(c, LEVELS[level], code, pr == null ? "OK" : pr.title, snoozed,
                pump == Phone.UP ? "on" : pump == Phone.DOWN ? "off" : "unknown",
                Phone.battery(c), Phone.charging(c));
        Nudges.forwardInsulin(c);
    }

    /** Next watchdog wake-up: the next deadline, the end of a snooze or silence, or 10 minutes. */
    private static void schedule(Context c, Problem pr, int level, long now) {
        SharedPreferences p = Store.p(c);
        long next = now + 10 * 60_000L;
        if (level == ALARM) next = now + 2 * 60_000L; // re-buzz the watch and car
        if (pr != null) {
            if (pr.warnAt > now) next = Math.min(next, pr.warnAt);
            if (pr.alarmAt > now) next = Math.min(next, pr.alarmAt);
        }
        long ack = p.getLong(Store.ACK_UNTIL, 0);
        if (ack > now) next = Math.min(next, ack);
        long snooze = p.getLong(Store.SNOOZE_UNTIL, 0);
        if (snooze > now) next = Math.min(next, snooze);
        long lastSeen = p.getLong(Store.LAST_SEEN, 0);
        long staleAt = lastSeen + Store.minutes(c, Store.STALE_MIN, Store.DEF_STALE_MIN);
        if (lastSeen > 0 && staleAt > now) next = Math.min(next, staleAt + 1000);
        long test = p.getLong(Store.TEST_UNTIL, 0);
        if (test > now) next = Math.min(next, test);
        long treat = Treating.nextCheck(c);
        if (treat > now) next = Math.min(next, treat);
        long nudge = nextNudge(c);
        if (nudge > now) next = Math.min(next, nudge);
        long pumpDown = p.getLong(Store.PUMP_DOWN_SINCE, 0);
        if (pumpDown > 0) {
            long pumpWarn = pumpDown + p.getInt(Store.PUMP_MIN, Store.DEF_PUMP_MIN) * 60_000L;
            if (pumpWarn > now) next = Math.min(next, pumpWarn);
            else if (pumpWarn + 10 * 60_000L > now) next = Math.min(next, pumpWarn + 10 * 60_000L);
        }
        next = Math.max(next, now + 30_000L);

        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1,
                new Intent(c, ActionReceiver.class).setAction(ActionReceiver.CHECK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        } catch (SecurityException se) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        }
    }

    /** Called by the watchdog timer: confirm CamAPS is still there, then re-evaluate. */
    static void check(Context c) {
        Quiet.tick(c);
        Treating.tick(c);
        SensorWatch.checkBonds(c);
        if (!CamapsListener.poll(c)) {
            Store.log(c, "Watchdog: notification listener not bound");
            evaluate(c);
        }
        // poll() re-reads CamAPS, which calls evaluate() itself.
    }

    static void snooze(Context c, double hours) {
        setSnooze(c, System.currentTimeMillis() + (long) (hours * 3_600_000L), false);
    }

    static void unsnooze(Context c) {
        setSnooze(c, 0, false);
    }

    /**
     * Snoozes signal alarms until the given time (0 = cancel). Snoozes made on the phone are sent to
     * Home Assistant so its alarms snooze too; snoozes that came from Home Assistant are not echoed back.
     */
    static void setSnooze(Context c, long until, boolean fromHa) {
        long now = System.currentTimeMillis();
        if (until <= now) until = 0;
        SharedPreferences p = Store.p(c);
        long old = p.getLong(Store.SNOOZE_UNTIL, 0);
        if (old <= now) old = 0;
        if (fromHa && Math.abs(old - until) < 60_000L) return; // the echo of our own snooze
        p.edit().putLong(Store.SNOOZE_UNTIL, until).apply();
        String from = fromHa ? " (from Home Assistant)" : "";
        Store.log(c, until == 0 ? "Snooze cancelled" + from : "Snoozed until " + Store.hm(until) + from);
        if (!fromHa) CamapsListener.forwardSnooze(c, until);
        evaluate(c);
    }

    /** Quiets the phone battery alert only (CamAPS alarms carry on) for the battery snooze length. */
    static void snoozeBattery(Context c) {
        SharedPreferences p = Store.p(c);
        long until = System.currentTimeMillis() + Store.minutes(c, Store.BATT_SNOOZE_MIN, Store.DEF_BATT_SNOOZE_MIN);
        p.edit().putLong(Store.BATT_SNOOZE_UNTIL, until).apply();
        Store.log(c, "Battery alert snoozed until " + Store.hm(until));
        evaluate(c);
    }

    /** Silences the current alarm; it comes back after the re-alarm time if the problem is still there. */
    static void silence(Context c) {
        SharedPreferences p = Store.p(c);
        long until = System.currentTimeMillis() + Store.minutes(c, Store.REALARM_MIN, Store.DEF_REALARM_MIN);
        p.edit().putLong(Store.ACK_UNTIL, until).putLong(Store.TEST_UNTIL, 0).apply();
        Store.log(c, "Alarm silenced until " + Store.hm(until));
        evaluate(c);
    }

    static void test(Context c) {
        Store.p(c).edit().putLong(Store.TEST_UNTIL, System.currentTimeMillis() + 120_000L)
                .putLong(Store.ACK_UNTIL, 0).apply();
        Store.log(c, "Test alarm");
        evaluate(c);
    }

    static boolean launchCamaps(Context c, String why) {
        PackageManager pm = c.getPackageManager();
        String last = Store.p(c).getString(Store.PKG, null);
        String[] pkgs = {last, "com.camdiab.fx_alert.mmoll", "com.camdiab.fx_alert.mgdl",
                "com.camdiab.fx_alert.hx.mmoll", "com.camdiab.fx_alert.hx.mgdl"};
        for (String pkg : pkgs) {
            if (pkg == null) continue;
            Intent i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) continue;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(i);
                Store.log(c, "Opened CamAPS (" + why + ")"
                        + (Settings.canDrawOverlays(c) ? "" : "; may be blocked: 'Display over other apps' is off"));
                return true;
            } catch (Exception ex) {
                Store.log(c, "Could not open CamAPS: " + ex.getClass().getSimpleName());
                return false;
            }
        }
        Store.log(c, "CamAPS FX is not installed?");
        return false;
    }
}
