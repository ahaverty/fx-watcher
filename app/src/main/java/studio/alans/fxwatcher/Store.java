package studio.alans.fxwatcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Settings and monitor state, all in one SharedPreferences file so they survive the process dying. */
final class Store {

    private Store() { }

    static final String PREFS = "cfg";

    // Settings
    static final String URL = "url";                    // optional Home Assistant webhook
    static final String URL_LOCAL = "url_local";        // optional same webhook on the home network, tried first
    static final String SIGNAL_MIN = "signal_min";      // auto mode not On / no glucose -> alarm after
    static final String MISSING_MIN = "missing_min";    // CamAPS notification gone -> alarm after
    static final String STALE_MIN = "stale_min";        // FX Watcher can't confirm CamAPS -> alarm after
    static final String REALARM_MIN = "realarm_min";    // silenced alarm comes back after
    static final String LOW_MMOL = "low_mmol";          // urgent low threshold, 0 = off
    static final String AUTO_LAUNCH = "auto_launch";
    static final String MAX_VOLUME = "max_volume";
    static final String SOUND = "sound";                // alarm tone URI, "" = system alarm sound
    static final String STATUS_NOTIF = "status_notif";
    static final String PUMP_NAME = "pump_name";        // paired Bluetooth name (part of it) or address
    static final String PUMP_MIN = "pump_min";          // pump link off -> warn + reopen CamAPS after; alarm 10 min later
    static final String PUMP_NUDGE = "pump_nudge";      // pump link off -> wake the screen after this many min (0 = off)
    static final String BATT_NAG = "batt_nag";         // at night, warn below this % when not charging
    static final String BATT_ALARM = "batt_alarm";      // at night, alarm below this % when not charging
    static final String BATT_GAP_MIN = "batt_gap_min";  // after a battery alert, a new one waits this long (0 = off)
    static final String BATT_SNOOZE_MIN = "batt_snooze_min"; // the battery alert's Snooze button lasts this long
    static final String NIGHT_FROM = "night_from";      // hour
    static final String NIGHT_TO = "night_to";          // hour
    // Bedtime media volume (Bedtime.java)
    static final String BED_ON = "bed_on";
    static final String BED_LEVEL_PCT = "bed_level_pct";      // target media volume, % of max
    static final String BED_EARLIEST = "bed_earliest";        // "HH:MM": sleep signals count from here
    static final String BED_FALLBACK = "bed_fallback";        // "HH:MM": arm anyway at this time
    static final String BED_FALLBACK_DAYS = "bed_fallback_days"; // optional "Mon,..,Sun" times or "off"
    static final String BED_IDLE_MIN = "bed_idle_min";        // screen off this long, nothing playing
    static final String BED_USE_MODE = "bed_use_mode";        // sleep / DND mode arms it
    static final String BED_USE_GOOGLE = "bed_use_google";    // Google sleep detection arms it
    static final String BED_GOOGLE_CONF = "bed_google_conf";  // confidence needed (0-100)
    static final String BED_RESTORE = "bed_restore";          // put it back in the morning
    static final String BED_MORNING = "bed_morning";          // "HH:MM": restore on first unlock after
    static final int DEF_BED_LEVEL_PCT = 60;
    static final String DEF_BED_EARLIEST = "21:00";
    static final String DEF_BED_FALLBACK = "00:00";
    static final int DEF_BED_IDLE_MIN = 10;
    static final int DEF_BED_GOOGLE_CONF = 80;
    static final String DEF_BED_MORNING = "07:00";
    static final String NS_URL = "ns_url";             // optional Nightscout to send CamAPS events to
    static final String NS_TOKEN = "ns_token";          // its access token (subject with treatments create/read)
    static final String MISSED_BOLUS_MIN = "missed_bolus_min"; // calculator bolus not delivered -> alert after (0 = off)
    static final int DEF_MISSED_BOLUS_MIN = 5;
    static final String DELIVERY_FAST_SEC = "delivery_fast_sec"; // Deliver tapped, nothing delivered -> alert after (+10 s per U; 0 = off)
    static final int DEF_DELIVERY_FAST_SEC = 60;
    // Nudges (Nudges.java), each off until turned on
    static final String NUDGE_DUPLICATE = "nudge_duplicate";  // possible duplicate bolus
    static final String LOWWARN_MODE = "lowwarn_mode";          // off / calm / balanced / early
    static final String LOWWARN_TRACKER = "lowwarn_tracker";    // LowWarning.Tracker state
    static final String LOWWARN_JOURNAL = "lowwarn_journal";    // every warning and what came of it
    static final String CARB_STEP = "carb_step";                // the combined widget's stepper amount
    static final String CARB_CORRECTION = "carbfill_correction";   // also confirm CamAPS's glucose so it adds a correction (default OFF)
    static final String CARB_RUNS = "carbfill_runs";             // which plans ran in CamAPS (PlanRuns)
    static final String CARB_FILL = "carbfill_on";              // fill carbs into CamAPS's calculator when tapped (default OFF)
    static final String CARB_PRESETS = "carb_presets";          // "10,15,20,30,45,60"
    static final String CARB_SNACKS = "carb_snacks";            // bolus amounts in the three-dots menu, "10,15"
    static final String CARB_PLAN = "carb_plan";                // plan amounts an app sent (CarbOptions.Plan)
    static final String GARMIN_PUSH = "garmin_push";            // push the calm state to the watch face (default on)
    static final String NIGHT_WATCH = "lowwarn_night";          // at night also watch slow falls (default off)
    static final String SERVER_ON = "server_on";                // 127.0.0.1 state.json for the watch (default on)
    static final String SERVER_PORT = "server_port";
    static final String CALM_ON = "calm_on";                    // calm status notification (default on)
    static final String CALM_JSON = "calm_json";                // last state.json
    static final String CALM_KEY = "calm_key";                  // state|nudge, to log changes
    static final String HYPO_AT = "hypo_at", HYPO_G = "hypo_g", HYPO_MMOL = "hypo_mmol";   // the last hypo treatment logged in CamAPS: when, grams, glucose then
    static final String CALM_YES_UNTIL = "calm_yes_until";
    static final String SERVER_GLANCE = "server_glance";        // the co-pilot's glance from HA_GLANCE: "level|label|at ms"      // "Did you bolus?" answered yes until then
    static final String TREAT_EARLY = "treat_early_on";            // Treat early heads-up (default on)
    static final String TREAT_EARLY_STATE = "treat_early_state";   // TreatEarly.State
    static final String PRESSURE_AT = "pressure_at";               // Pressure: when a sudden night drop was last seen
    static final String PRESSURE_SAID = "pressure_said";           // Pressure: when it was last said
    static final String MEAL_AT = "meal_at";                       // the last meal or carbs logged (not a hypo treatment)
    static final String TREAT_UNTIL = "treat_until";            // Treating mode end time (0 = not treating)
    static final String TREAT_AT = "treat_at";                  // when it was armed
    static final String TREAT_BASE = "treat_base";              // glucose when armed (NaN until the first reading)
    static final String TREAT_MEDIA_PREV = "treat_media_prev";  // media volume before, to put back
    static final String TREAT_MEDIA_SET = "treat_media_set";    // what we set it to (-1 = we did not change it)
    static final String TREAT_ESCALATE_AT = "treat_escalate";   // ended early: FX Watcher rings until glucose is back up
    static final String TREAT_MIN = "treat_min";                // length, 10 to 30
    static final String CAM_ALERT_AT = "cam_alert_at";          // when CamAPS last posted a one-off alert
    static final String NUDGE_BOOST = "nudge_boost";          // Boost after a slow meal
    static final String NUDGE_BEDTIME = "nudge_bedtime";      // Ease-off at bedtime with insulin on board
    static final String SHARE_BOLUS = "share_bolus";          // BolusBroadcast to other apps, off until turned on
    static final String TAP_BOLUS_TAB = "tap_bolus_tab";      // BolusTab: the one tap in CamAPS, off until turned on

    static final int DEF_SIGNAL_MIN = 20;
    static final String DEF_PUMP_NAME = "YpsoPump";
    static final int DEF_PUMP_MIN = 25;
    static final int DEF_PUMP_NUDGE = 12;
    static final int DEF_BATT_NAG = 30;
    static final int DEF_BATT_ALARM = 15;
    static final int DEF_BATT_GAP_MIN = 60;
    static final int DEF_BATT_SNOOZE_MIN = 60;
    static final int DEF_NIGHT_FROM = 23;
    static final int DEF_NIGHT_TO = 8;
    static final int DEF_MISSING_MIN = 5;
    static final int DEF_STALE_MIN = 15;
    static final int DEF_REALARM_MIN = 15;
    static final float DEF_LOW_MMOL = 3.0f;

    // State
    static final String LAST = "last";                  // human-readable last reading, for the app screen
    static final String LAST_SEEN = "last_seen";        // last time the CamAPS notification was confirmed present
    static final String PRESENT = "present";
    static final String STATUS = "status";
    static final String GLUCOSE = "glucose";            // as shown by CamAPS, "" when none
    static final String MMOL = "mmol";                  // glucose in mmol/L, -1 when none
    static final String TEXTS = "texts";
    static final String PKG = "pkg";
    static final String BAD_SINCE = "bad_since";
    static final String MISSING_SINCE = "missing_since";
    static final String LOW_SINCE = "low_since";
    static final String DRIVE_ON = "drive_on";                     // driving check in Android Auto (default on)
    static final String DRIVE_STATE = "drive_state";               // DriveCheck.State
    static final String CAR_TREAT = "car_treat";                   // CarTreat.Pending: 15 g from the car screen, still undoable
    static final String SNOOZE_UNTIL = "snooze_until";
    static final String ACK_UNTIL = "ack_until";
    static final String LEVEL = "level";
    static final String PROBLEM = "problem";
    static final String PROBLEM_TITLE = "problem_title";
    static final String LAST_LAUNCH = "last_launch";
    static final String SIM_UNTIL = "sim_until";
    static final String TEST_UNTIL = "test_until";
    static final String SAVED_VOLUME = "saved_volume";
    static final String PUMP_STATE = "pump_state";      // Phone.UP / DOWN / UNKNOWN
    static final String PUMP_DOWN_SINCE = "pump_down_since";
    static final String PUMP_UP_AT = "pump_up_at";
    static final String LAST_NUDGE = "last_nudge";
    static final String BATT_LOW_SINCE = "batt_low_since";
    static final String BATT_ALERTED = "batt_alerted";      // last time a battery alert went off
    static final String BATT_SNOOZE_UNTIL = "batt_snooze_until"; // battery alerts only, not CamAPS ones
    static final String LAST_REPORT = "last_report";    // last state report to Home Assistant
    static final String REPORTED = "reported";          // what it said, to report changes at once
    static final String LOG = "log";
    static final String ACCEPTED = "accepted";          // first-run disclaimer accepted
    static final String NS_JWT = "ns_jwt";              // Nightscout bearer token from the access token
    static final String NS_JWT_EXP = "ns_jwt_exp";
    static final String NS_LAST_SENT = "ns_last_sent";
    static final String NS_AUTO_MODE = "ns_auto_mode";  // last REAL auto mode sent (not simulations)
    static final String BOLUS_TRACKER = "bolus_tracker";   // BolusTracker state (bolus dedupe)
    static final String MISSED_BOLUS = "missed_bolus";     // MissedBolus state (missed bolus check)
    static final String LAST_INFO = "last_info";       // last CamAPS info notification handled (dedupe)
    static final String WARMUP_UNTIL = "warmup_until";     // sensor warm-up end seen on screen (SensorWarmup)
    static final String WARMUP_OLD_VALUE = "warmup_old_value"; // when it was noticed with the old glucose still showing, or 0
    static final String SENSOR_EXPIRY = "sensor_expiry";   // CGM sensor expiry + grace end (SensorExpiry)
    static final String SENSOR_SWAP = "sensor_swap";       // sensor stop/start state (SensorSwap)
    static final String SENSOR_BONDS = "sensor_bonds";     // addresses of bonded DXCM devices seen so far
    static final String RESERVOIR = "reservoir";           // insulin left in the pump (CamapsAlert.Reservoir)
    static final String BOOST_TRACKER = "boost_tracker";   // BoostTracker state
    static final String NUDGE_BOLUSES = "nudge_boluses";   // recent boluses (NudgeRules.BolusLog)
    static final String NUDGE_GLUCOSE = "nudge_glucose";   // last 3 h of readings (NudgeRules.GlucoseLog)
    static final String NUDGE_MEALS = "nudge_meals";       // recent slow meals (NudgeRules.SlowMeals)
    static final String NUDGE_BED_NIGHT = "nudge_bed_night"; // the night the bedtime nudge last went out
    static final String NUDGE_IOB = "nudge_iob";           // active insulin last read from CamAPS
    static final String NUDGE_IOB_AT = "nudge_iob_at";
    static final String DUP_GUARD = "dup_guard";           // duplicate bolus guard over CamAPS (on unless turned off)
    static final String DUP_GUARD_ENTRIES = "dup_guard_entries"; // recent Deliver taps, deliveries, Add meals (DupGuard)
    static final String RD_ACTIVE = "rd_active";        // Boost/Ease-off running, as JSON (CamapsReader)
    static final String RD_PENDING = "rd_pending";      // Boost/Ease-off duration just confirmed, as JSON
    static final String RD_CALC = "rd_calc";            // last bolus calculator values seen, as JSON
    static final String BED_NIGHT = "bed_night";              // which evening BED_STATE is for
    static final String BED_STATE = "bed_state";
    static final String BED_SCREEN_OFF = "bed_screen_off";    // when the screen went off, 0 = on
    static final String BED_PREV = "bed_prev";                // media volume before, -1 = untouched
    static final String BED_SET = "bed_set";                  // what it was set to
    static final String RD_DUMP = "rd_dump";           // log full text of unknown CamAPS screens (debug, adb only)
    static final String RD_IOB = "rd_iob";             // last active insulin sent, as "value@time"
    static final String CHART_SENT = "chart_sent";     // chart basal bins sent (ChartBasal.Ledger)
    static final String CHART_MEALS = "chart_meals";   // chart slow meals sent (ChartBasal.MealLedger)
    static final String CHART_LAST = "chart_last";     // last chart outcome logged (no repeats)
    static final String CHART_THROUGH = "chart_through"; // last time (ms) the chart showed when it was last read
    static final String CHART_REFRESH = "chart_refresh"; // ChartRefresh: read CamAPS's chart when Meal Log plans (off until turned on)
    // Quiet event (Quiet.java): end time, and the media volume / ringer mode before and as set
    static final String QUIET_UNTIL = "quiet_until";
    static final String QUIET_MEDIA_PREV = "quiet_media_prev";
    static final String QUIET_MEDIA_SET = "quiet_media_set";
    static final String QUIET_RINGER_PREV = "quiet_ringer_prev";
    static final String QUIET_RINGER_SET = "quiet_ringer_set";
    static final String QUIET_BUZZ = "quiet_buzz";      // last time a muted alarm buzzed

    static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static long minutes(Context c, String key, int def) {
        return p(c).getInt(key, def) * 60_000L;
    }

    static String hm(long t) {
        return new SimpleDateFormat("HH:mm", Locale.UK).format(new Date(t));
    }

    static String dayHm(long t) {
        return new SimpleDateFormat("EEE d MMM HH:mm", Locale.UK).format(new Date(t));
    }

    static String ago(long t, long now) {
        long m = Math.max(0, (now - t) / 60_000L);
        if (m < 1) return "just now";
        if (m < 120) return m + " min ago";
        return (m / 60) + " h ago";
    }

    /**
     * Keeps the last 1500 events, newest first, for the log on the app screen: about two days,
     * so a whole night can be looked back on (the pump link alone logs ~400 lines a day; 80
     * lines lost the evening's bedtime-volume events by 05:00).
     */
    /** What FX Watcher saw CamAPS do (notifications, bolus calculator, countdown, deliveries), newest first. */
    static final String CAMLOG = "cam_log";
    /** How CamAPS alerts sound (AlertAudio): player usage, volumes, notification actions. */
    static final String AUDIOLOG = "audio_log";

    /** Writes to the CamAPS log only; a line identical to the newest one is skipped. */
    static synchronized void camLog(Context c, String msg) {
        SharedPreferences p = p(c);
        String old = p.getString(CAMLOG, "");
        int nl = old.indexOf('\n');
        String newest = nl < 0 ? old : old.substring(0, nl);
        if (newest.length() > 16 && newest.substring(16).equals(msg)) return;
        String line = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.UK).format(new Date()) + "  " + msg;
        StringBuilder sb = new StringBuilder(line);
        int lines = 1;
        for (String l : old.split("\n")) {
            if (l.isEmpty()) continue;
            if (++lines > 1500) break;
            sb.append('\n').append(l);
        }
        p.edit().putString(CAMLOG, sb.toString()).apply();
    }

    /** A line for both logs: the main log and the CamAPS log. */
    static void logCam(Context c, String msg) {
        log(c, msg);
        camLog(c, msg);
    }

    static synchronized void log(Context c, String msg) {
        String line = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.UK).format(new Date()) + "  " + msg;
        android.util.Log.i("FXWatcher", msg);
        SharedPreferences p = p(c);
        String old = p.getString(LOG, "");
        StringBuilder sb = new StringBuilder(line);
        int lines = 1;
        for (String l : old.split("\n")) {
            if (l.isEmpty()) continue;
            if (++lines > 1500) break;
            sb.append('\n').append(l);
        }
        p.edit().putString(LOG, sb.toString()).apply();
    }
}
