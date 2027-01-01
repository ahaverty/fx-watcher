package studio.alans.fxwatcher;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Fills things into CamAPS after YOU tap them (the carbs sheet, the widget, or the plan runner). Off by
 * default (Settings > Carbs for CamAPS). Kinds, never mixed:
 *
 *  MEAL: gets to the bolus calculator, opens the Carbs entry, types the grams into the box titled
 *        "Carbohydrates" and taps that box's Confirm, then reads the calculator's Carbs value back. If a
 *        correction was asked for, it then opens the Glucose box, types CamAPS's own displayed glucose if
 *        the box is empty (or checks it if filled), and taps that box's Confirm. It stops on the
 *        calculator: Next and Deliver are yours.
 *  SLOW / LOW / ADD: the Add meal route, no bolus. Selects "Slowly absorbed meal", "Hypoglycaemia
 *        treatment" or "Meal or snack", types the
 *        grams into Amount, reads both back, taps Continue, and on the final box (which must show the same
 *        grams) taps Confirm.
 *  BOOST / EASE: taps Boost or Ease-off on the home card (first cancelling one that is already running, by
 *        its X and the "Off" box), types the duration into the Hrs and Mins fields, reads it back, taps
 *        Next, picks Now and taps Confirm. Then checks the running banner shows that mode and duration.
 *        A plan's Boost or Ease-off can start later instead ("BOOST:120@20:30"): then it picks Later, turns the
 *        time wheel one visible value at a time (tapping the value just above or below the selected one),
 *        reads the time back after every tap, taps Confirm only when it shows the planned start (within
 *        8 minutes: CamAPS may not offer every minute), and checks CamAPS then shows it as planned, not running.
 *        With a Boost or Ease-off already running it doesn't plan one over it: it stops and says so.
 *
 * What it never does: tap Deliver or Cancel; tap Next on the bolus calculator; tap Confirm, Continue or
 * Next anywhere but on the one box of the step it is on, after that box has been read back; type into any
 * box that is not the one for that step; type anything but whole numbers in range; go on for more than
 * 60 seconds or 12 actions per step; act without a tap from you in the last 60 seconds; act on a request
 * twice. From the side menu, other pages, or a half-entered box it presses Back (at most 6 times in all);
 * an alert, a warning or a delivery on screen it leaves alone and stops. If it can't tell where it is it
 * gives up and says so. A plan runs its steps in a fixed order (low, slow, boost or ease-off, meal) and
 * stops at the first one that fails.
 *
 * The only actions in this file are tap() (one click call), type() (one text-set call) and one Back,
 * and CI counts them. What tap() may be pointed at is limited to the finders listed in the test.
 */
final class CarbFill {

    private CarbFill() { }

    static final long TTL_MS = 60_000L, STEP_GAP_MS = 700L, SETTLE_MS = 3_000L;
    /** After each action, look at the screen again on our own at these delays (ms): CamAPS may send no event once it settles. */
    static final long[] RECHECK_MS = {900L, 2_200L, 3_600L};
    static final int MAX_ACTIONS = 12, MAX_BACKS = 6, MAX_WAITS = 10;
    /**
     * CamAPS shows a spinner while it connects to the pump (5 to 7 s or more), and while it does the screen has none
     * of the words FX Watcher knows. That is waited out, never answered with Back: Back on CamAPS's main page closes
     * CamAPS, which threw you back to the app you came from (24 Nov 2026). Before any action there is a shorter wait,
     * after one a longer wait, then it stops and says so.
     */
    static final long START_WAIT_MS = 12_000L, LOADING_WAIT_MS = 30_000L;

    /** Whether an unrecognised CamAPS screen should still be waited on. acted: a step has already been taken. */
    static boolean keepWaiting(boolean acted, long sinceMs) {
        return sinceMs < (acted ? LOADING_WAIT_MS : START_WAIT_MS);
    }

    /**
     * MEAL: the bolus calculator. LOW, SLOW and ADD (Meal or snack): the Add meal page. BOOST and EASE: the home
     * card's modes.
     */
    enum Kind { MEAL, LOW, SLOW, ADD, BOOST, EASE }

    static boolean isMode(Kind k) {
        return k == Kind.BOOST || k == Kind.EASE;
    }

    static final String OPT_MEAL = "Meal or snack", OPT_LOW = "Hypoglycaemia treatment", OPT_SLOW = "Slowly absorbed meal";

    static String optionOf(Kind k) {
        return k == Kind.LOW ? OPT_LOW : k == Kind.SLOW ? OPT_SLOW : OPT_MEAL;
    }

    static String modeName(Kind k) {
        return k == Kind.BOOST ? "Boost" : "Ease-off";
    }

    // ---- pure: what screen is this, and what is the one next step (unit tested) ----

    /**
     * DRAWER: the side menu. ADD_MEAL: the Add meal pages. ADD_CONFIRM: the final "Meal / g CHO" box after
     * Continue. MODE_DURATION / MODE_START / MODE_OFF: the Boost and Ease-off boxes. ENTRY_DIALOG: a
     * half-entered Glucose box (Back cancels it). OTHER_DIALOG: any other box (an alert, a warning): not touched.
     * UNKNOWN: any other page (Statistics, Info, Settings...), left with Back.
     */
    enum Screen { HOME, CALCULATOR, CARBS_DIALOG, GLUCOSE_DIALOG, ENTRY_DIALOG, OTHER_DIALOG, DRAWER, ADD_MEAL, ADD_CONFIRM,
        MODE_DURATION, MODE_START, MODE_OFF, INFO_POPUP, BUSY, UNKNOWN }

    /**
     * INFO_POPUP: CamAPS's "Information" popup that says how long ago insulin was delivered ("1.9 U delivered 8 min
     * ago."). It shows over the calculator, Back does not close it, and it is only a note, so its X is tapped.
     * Any other Information popup (a pump problem, say) is OTHER_DIALOG and left alone.
     *
     * "Delivered 1.9 U of insulin." in an Information box with "Acknowledge and dismiss" is INFO_POPUP too: the bolus is
     * over. CamAPS keeps it on screen until it is dismissed, so hours later the next run found it and stopped. It is
     * closed like the one above (the insulin is already recorded). Anything else about a delivery ("Delivering",
     * "Delivery will start") is still BUSY.
     */
    private static final Pattern DELIVERED_DONE = Pattern.compile("^delivered\\s+\\d+([.,]\\d+)?\\s*u\\s+of\\s+insulin\\.?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DELIVERED_AGO = Pattern.compile("^\\d+([.,]\\d+)?\\s*u\\s+delivered\\b.*\\bago\\.?$", Pattern.CASE_INSENSITIVE);
    /** "Sensor expires in less than 2 hours." with its grace-period note: a reminder with nothing to act on, so its X is tapped too. */
    private static final Pattern SENSOR_EXPIRES = Pattern.compile("^sensor expires in\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIMER = Pattern.compile("^\\d{1,2}:\\d{2}:\\d{2}$");

    enum Step {
        OPEN_TAB, OPEN_CARBS, TYPE,
        OPEN_MENU, OPEN_ADD_MEAL, PICK_HYPO, TYPE_LOW, DISMISS_INFO,
        CONFIRM_CARBS, OPEN_GLUCOSE, TYPE_GLUCOSE, CONFIRM_GLUCOSE, FINISH,
        CONTINUE_ADD, CONFIRM_ADD,
        OPEN_MODE, OPEN_CANCEL, CONFIRM_OFF, TYPE_DURATION, NEXT_DURATION, PICK_NOW, CONFIRM_START,
        PICK_LATER, SET_TIME,
        WAIT, BACK, ABORT_BUSY, ABORT_OTHER_DIALOG, ABORT_LOST, ABORT_NO_FIELD, ABORT_MISMATCH, ABORT_RUNNING
    }

    /**
     * Where a request is. Meal: carbs typed, carbs confirmed, glucose box opened, typed, confirmed.
     * Add meal: amount typed, Continue tapped, final box confirmed.
     * Mode: running one cancelled (X tapped, Off confirmed), duration typed, Next tapped, Now picked, Confirm tapped.
     */
    enum Phase { START, TYPED, CARBS_CONFIRMED, GLUCOSE_OPENED, GLUCOSE_TYPED, GLUCOSE_CONFIRMED,
        CONTINUED, ADD_CONFIRMED,
        CANCELLING, OFF_CONFIRMED, DURATION_TYPED, DURATION_NEXT, NOW_PICKED, LATER_PICKED, START_CONFIRMED }

    /** What the Glucose box holds when it opens: nothing (a hint), the glucose the calculator shows, or something else. */
    enum GlucoseBox { EMPTY, MATCH, WRONG }

    static Screen classify(List<String> texts, boolean hasEditable) {
        return classify(texts, hasEditable, false);
    }

    /** hasGlucoseField: an editable field sits inside the box titled Glucose. */
    static Screen classify(List<String> texts, boolean hasEditable, boolean hasGlucoseField) {
        boolean confirm = false, carbsTitle = false, glucoseTitle = false, calc = false, home = false;
        boolean addMeal = false, alerts = false, settings = false, amount = false, cont = false, durationBox = false;
        boolean closeOptions = false, activeInsulin = false, sinceRefill = false;
        boolean busy = false, deliveredDone = false;
        boolean infoTitle = false, deliveredAgo = false, benignInfo = false, startBox = false, off = false, modeWord = false, gcho = false;
        for (String raw : texts) {
            String l = raw.trim().toLowerCase(Locale.UK);
            if (DELIVERED_DONE.matcher(raw.trim()).matches()) deliveredDone = true;
            else if (l.startsWith("delivery") || l.startsWith("delivered") || l.startsWith("delivering")) busy = true;
            if (l.equals("information")) infoTitle = true;
            if (DELIVERED_AGO.matcher(raw.trim()).matches()) deliveredAgo = true;
            if (SENSOR_EXPIRES.matcher(raw.trim()).matches()) benignInfo = true;
            if (l.equals("confirm")) confirm = true;
            if (l.equals("carbohydrates") || l.equals("carbohydrate")) carbsTitle = true;
            if (l.equals("glucose")) glucoseTitle = true;
            if (l.equals("total units") || l.equals("meal size")) calc = true;
            if (l.equals("g cho")) {
                calc = true;
                gcho = true;
            }
            if (l.equals("auto mode")) home = true;
            if (l.equals("add meal")) addMeal = true;
            if (l.equals("alerts")) alerts = true;
            if (l.equals("settings")) settings = true;
            if (l.equals("close options")) closeOptions = true;
            if (l.equals("active insulin")) activeInsulin = true;
            if (l.equals("since refill")) sinceRefill = true;
            if (l.equals("amount")) amount = true;
            if (l.equals("continue")) cont = true;
            if (l.equals("boost duration") || l.equals("ease-off duration")) durationBox = true;
            if (l.equals("boost start") || l.equals("ease-off start")) startBox = true;
            if (l.equals("off")) off = true;
            if (l.equals("boost") || l.equals("ease-off")) modeWord = true;
        }
        if (busy || (deliveredDone && !infoTitle)) return Screen.BUSY;
        if (infoTitle && (deliveredAgo || benignInfo || deliveredDone)) return Screen.INFO_POPUP;
        if (infoTitle) return Screen.OTHER_DIALOG;
        // The side menu, even when its list is scrolled so Add meal (or Settings) is out of view: "Close options" is
        // its header's close button, and the pump / sensor rows only show there.
        if (!amount && !cont && (closeOptions || (addMeal && alerts) || (alerts && settings) || (activeInsulin && sinceRefill)))
            return Screen.DRAWER;
        if (startBox && confirm) return Screen.MODE_START;
        if (durationBox) return Screen.MODE_DURATION;
        if (confirm && off && modeWord && !carbsTitle && !glucoseTitle) return Screen.MODE_OFF;
        if (confirm) {
            if (carbsTitle && hasEditable) return Screen.CARBS_DIALOG;
            if (!carbsTitle && glucoseTitle && hasGlucoseField) return Screen.GLUCOSE_DIALOG;
            if (!carbsTitle && glucoseTitle) return Screen.ENTRY_DIALOG;
            if (!carbsTitle && !glucoseTitle && gcho) return Screen.ADD_CONFIRM;
            return Screen.OTHER_DIALOG;
        }
        if (addMeal && (amount || cont)) return Screen.ADD_MEAL;
        if (calc) return Screen.CALCULATOR;
        if (home) return Screen.HOME;
        return Screen.UNKNOWN;
    }

    /** Meal: the one step from this screen. */
    static Step decide(Screen s, int backs) {
        return decide(s, backs, Kind.MEAL, false, false);
    }

    /**
     * The one step from this screen for this kind of request, at the start. hypoSelected: the Add meal page has
     * this kind's option selected (and the others not). hasAmount: it has its Amount field.
     */
    static Step decide(Screen s, int backs, Kind kind, boolean hypoSelected, boolean hasAmount) {
        if (kind == Kind.MEAL) return decideMeal(s, backs, Phase.START, false, GlucoseBox.EMPTY, false);
        if (isMode(kind)) return decideMode(s, backs, Phase.START, false, true, false, false);
        return decideAdd(s, backs, Phase.START, hypoSelected, hasAmount, false, false);
    }

    /**
     * The meal request's next step. phase: how far it has got. correction: also confirm the glucose.
     * glucoseBox: what the Glucose box holds (only used when that box is open). carbsOnCalc: the calculator's
     * Carbs value reads back as the grams asked for.
     */
    static Step decideMeal(Screen s, int backs, Phase phase, boolean correction, GlucoseBox glucoseBox, boolean carbsOnCalc) {
        if (s == Screen.BUSY) return Step.ABORT_BUSY;
        if (s == Screen.OTHER_DIALOG) return Step.ABORT_OTHER_DIALOG;
        if (s == Screen.INFO_POPUP) return Step.DISMISS_INFO;
        switch (phase) {
            case START:
                switch (s) {
                    case HOME: return Step.OPEN_TAB;
                    case CALCULATOR: return Step.OPEN_CARBS;
                    case CARBS_DIALOG: return Step.TYPE;
                    default: return backs < MAX_BACKS ? Step.BACK : Step.ABORT_LOST;   // DRAWER, ADD_MEAL, other boxes, other pages
                }
            case TYPED:
                if (s == Screen.CARBS_DIALOG) return Step.CONFIRM_CARBS;
                return backs < MAX_BACKS && s != Screen.CALCULATOR ? Step.BACK : Step.ABORT_LOST;
            case CARBS_CONFIRMED:
            case GLUCOSE_OPENED:
                if (s == Screen.CALCULATOR) {
                    if (!carbsOnCalc) return Step.ABORT_MISMATCH;
                    return correction ? Step.OPEN_GLUCOSE : Step.FINISH;
                }
                if (s == Screen.GLUCOSE_DIALOG && phase == Phase.GLUCOSE_OPENED) {
                    return glucoseBox == GlucoseBox.EMPTY ? Step.TYPE_GLUCOSE
                            : glucoseBox == GlucoseBox.MATCH ? Step.CONFIRM_GLUCOSE : Step.ABORT_MISMATCH;
                }
                return backs < MAX_BACKS ? Step.BACK : Step.ABORT_LOST;
            case GLUCOSE_TYPED:
                if (s == Screen.GLUCOSE_DIALOG) return Step.CONFIRM_GLUCOSE;
                return Step.ABORT_LOST;
            default:    // GLUCOSE_CONFIRMED
                if (s == Screen.CALCULATOR) return carbsOnCalc ? Step.FINISH : Step.ABORT_MISMATCH;
                return backs < MAX_BACKS ? Step.BACK : Step.ABORT_LOST;
        }
    }

    /**
     * Slow meal, low treatment or a meal or snack through Add meal. selected: this kind's option is on (and the others off).
     * hasAmount: the Amount field exists. amountOk: it reads back as the grams. confirmOk: the final box shows the
     * same grams. settled: the final box has been gone for a moment.
     */
    static Step decideAdd(Screen s, int backs, Phase phase, boolean selected, boolean hasAmount, boolean amountOk, boolean confirmOk) {
        return decideAdd(s, backs, phase, selected, hasAmount, amountOk, confirmOk, false);
    }

    static Step decideAdd(Screen s, int backs, Phase phase, boolean selected, boolean hasAmount, boolean amountOk, boolean confirmOk, boolean settled) {
        if (s == Screen.BUSY) return Step.ABORT_BUSY;
        if (s == Screen.OTHER_DIALOG) return Step.ABORT_OTHER_DIALOG;
        if (s == Screen.INFO_POPUP) return Step.DISMISS_INFO;
        switch (phase) {
            case START:
                switch (s) {
                    case HOME:
                    case CALCULATOR: return Step.OPEN_MENU;
                    case DRAWER: return Step.OPEN_ADD_MEAL;
                    case ADD_MEAL: return !selected ? Step.PICK_HYPO : hasAmount ? Step.TYPE_LOW : Step.ABORT_NO_FIELD;
                    default: return backs < MAX_BACKS ? Step.BACK : Step.ABORT_LOST;   // the bolus box, entry boxes, other pages
                }
            case TYPED:
                if (s == Screen.ADD_MEAL) return selected && amountOk ? Step.CONTINUE_ADD : Step.ABORT_MISMATCH;
                return Step.ABORT_LOST;
            case CONTINUED:
                if (s == Screen.ADD_CONFIRM) return confirmOk ? Step.CONFIRM_ADD : Step.ABORT_MISMATCH;
                return s == Screen.ADD_MEAL || s == Screen.UNKNOWN ? Step.WAIT : Step.ABORT_LOST;
            default:    // ADD_CONFIRMED
                if (s == Screen.ADD_CONFIRM) return Step.WAIT;
                return settled ? Step.FINISH : Step.WAIT;
        }
    }

    /**
     * Boost or Ease-off. modeRunning: a mode timer is on the home card. dialogMatches: the Duration or Start
     * box's title is this mode's (not the other one's). durationOk: the Hrs and Mins read back as asked.
     * bannerOk: the running banner shows this mode with about this duration left.
     */
    static Step decideMode(Screen s, int backs, Phase phase, boolean modeRunning, boolean dialogMatches, boolean durationOk, boolean bannerOk) {
        return decideMode(s, backs, phase, modeRunning, dialogMatches, durationOk, bannerOk, Later.NOW);
    }

    /**
     * What the Start box's time wheel says, for a mode planned for later. NOW: the step starts now (no wheel).
     * NO_WHEEL: no time wheel readable yet. MOVE: the wheel isn't at the planned time and a tap moves it closer.
     * STUCK: not at the planned time and no tap gets closer. AT_TIME: it shows the planned start.
     * For the home screen after Confirm: PLANNED when CamAPS shows the mode as planned.
     */
    enum Later { NOW, NO_WHEEL, MOVE, STUCK, AT_TIME, PLANNED }

    static Step decideMode(Screen s, int backs, Phase phase, boolean modeRunning, boolean dialogMatches, boolean durationOk, boolean bannerOk, Later later) {
        boolean isLater = later != Later.NOW;
        if (s == Screen.BUSY) return Step.ABORT_BUSY;
        if (s == Screen.OTHER_DIALOG) return Step.ABORT_OTHER_DIALOG;
        if (s == Screen.INFO_POPUP) return Step.DISMISS_INFO;
        if ((s == Screen.MODE_DURATION || s == Screen.MODE_START) && !dialogMatches) return Step.ABORT_MISMATCH;
        switch (s) {
            case HOME:
                switch (phase) {
                    // a later one is never planned over one that is running: that is for you to decide
                    case START: return modeRunning ? (isLater ? Step.ABORT_RUNNING : Step.OPEN_CANCEL) : Step.OPEN_MODE;
                    case CANCELLING: return Step.WAIT;                          // the Off box is on its way
                    case OFF_CONFIRMED: return modeRunning ? Step.WAIT : Step.OPEN_MODE;
                    case START_CONFIRMED:
                        if (!isLater) return bannerOk ? Step.FINISH : Step.WAIT;
                        if (later == Later.PLANNED) return Step.FINISH;
                        return bannerOk ? Step.ABORT_MISMATCH : Step.WAIT;      // it started now instead: stop and say so
                    default: return Step.ABORT_LOST;                            // a box we filled in has gone
                }
            case MODE_OFF:
                return phase == Phase.CANCELLING ? Step.CONFIRM_OFF : phase == Phase.OFF_CONFIRMED ? Step.WAIT : Step.BACK;
            case MODE_DURATION:
                if (phase == Phase.START || phase == Phase.OFF_CONFIRMED) return Step.TYPE_DURATION;
                if (phase == Phase.DURATION_TYPED) return durationOk ? Step.NEXT_DURATION : Step.ABORT_MISMATCH;
                return phase == Phase.DURATION_NEXT ? Step.WAIT : Step.ABORT_LOST;
            case MODE_START:
                if (phase == Phase.DURATION_NEXT) return isLater ? Step.PICK_LATER : Step.PICK_NOW;
                if (phase == Phase.NOW_PICKED) return isLater ? Step.ABORT_LOST : Step.CONFIRM_START;
                if (phase == Phase.LATER_PICKED) {
                    switch (later) {
                        case AT_TIME: return Step.CONFIRM_START;            // only after the wheel read back as planned
                        case MOVE: return Step.SET_TIME;
                        case NO_WHEEL: return Step.WAIT;
                        default: return Step.ABORT_MISMATCH;
                    }
                }
                return phase == Phase.START_CONFIRMED ? Step.WAIT : Step.ABORT_LOST;
            default:
                if (phase == Phase.START || phase == Phase.OFF_CONFIRMED) return backs < MAX_BACKS ? Step.BACK : Step.ABORT_LOST;
                return Step.WAIT;
        }
    }

    /** The glucose the box holds is the one the calculator shows, to a tenth. */
    static boolean glucoseMatches(String shown, double expected) {
        if (shown == null || Double.isNaN(expected)) return false;
        String s = shown.trim().replace(',', '.');
        if (!s.matches("\\d{1,2}(\\.\\d)?")) return false;
        return Math.abs(Double.parseDouble(s) - expected) <= 0.05;
    }

    /** The calculator's glucose agrees with the last reading FX Watcher saw (within 0.3), so it is the real current one. */
    static boolean glucoseSane(double onScreen, double lastReading) {
        return onScreen > 0 && lastReading > 0 && Math.abs(onScreen - lastReading) <= 0.3;
    }

    /** The box shows exactly the amount: "30", "30.0" or "30 " but not "3", "300" or "". */
    static boolean verified(String shown, int grams) {
        if (shown == null) return false;
        String s = shown.trim().replace(',', '.');
        if (!s.matches("\\d{1,3}(\\.0+)?")) return false;
        return (int) Math.round(Double.parseDouble(s)) == grams;
    }

    /** "02:00:00" is 120, "01:59:56" is 119; null or anything else is -1. */
    static int timerMinutes(String t) {
        if (t == null || !TIMER.matcher(t.trim()).matches()) return -1;
        String[] p = t.trim().split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    /** Hrs and Mins as typed ("2", "00", "30") to minutes, or -1 if either is not a plain number. */
    static int durationMinutes(String hrs, String mins) {
        if (hrs == null || mins == null) return -1;
        String h = hrs.trim(), m = mins.trim();
        if (!h.matches("\\d{1,2}") || !m.matches("\\d{1,2}")) return -1;
        int mm = Integer.parseInt(m);
        if (mm > 59) return -1;
        return Integer.parseInt(h) * 60 + mm;
    }

    /** The running banner shows this mode and about this long left (a few minutes under, never over). */
    static boolean bannerMatches(List<String> texts, Kind kind, int minutes) {
        boolean name = false;
        int left = -1;
        for (String t : texts) {
            if (t.trim().equalsIgnoreCase(modeName(kind))) name = true;
            int m = timerMinutes(t);
            if (m >= 0) left = m;
        }
        return name && left >= 0 && left <= minutes && left >= minutes - 6;
    }

    /** The mode box on screen belongs to this kind: its title says Boost (or Ease-off) duration/start. */
    static boolean dialogMatches(List<String> texts, Kind kind) {
        String mine = modeName(kind).toLowerCase(Locale.UK), other = modeName(kind == Kind.BOOST ? Kind.EASE : Kind.BOOST).toLowerCase(Locale.UK);
        boolean ours = false;
        for (String t : texts) {
            String l = t.trim().toLowerCase(Locale.UK);
            if (l.equals(mine + " duration") || l.equals(mine + " start")) ours = true;
            if (l.equals(other + " duration") || l.equals(other + " start")) return false;
        }
        return ours;
    }

    /** True when a mode timer is on the home card (a Boost or Ease-off is running). */
    static boolean modeRunning(List<String> texts) {
        for (String t : texts) if (timerMinutes(t) >= 0) return true;
        return false;
    }

    // ---- a plan: the steps in a fixed, safe order ----

    static final class Item {
        final Kind kind;
        final int amount;       // grams, or minutes for BOOST and EASE
        final String label;
        final long startAt;     // BOOST and EASE only: when it is planned to start (ms), 0 = now

        Item(Kind kind, int amount, String label) {
            this(kind, amount, label, 0L);
        }

        Item(Kind kind, int amount, String label, long startAt) {
            this.kind = kind;
            this.amount = amount;
            this.label = label;
            this.startAt = startAt;
        }

        boolean later() {
            return startAt > 0;
        }
    }

    /** A planned start must be at least this far ahead (else it is a Boost now) and at most this far. */
    static final long LATER_MIN_MS = 5 * 60_000L, LATER_MAX_MS = 8 * 3_600_000L;
    /** The wheel may show a time this far from the planned one (CamAPS may not offer every minute). */
    static final long LATER_TOLERANCE_MS = 8 * 60_000L;
    /** At most this many taps on the time wheel in one step. */
    static final int MAX_WHEEL_TAPS = 24;

    static String clock(long at) {
        return new java.text.SimpleDateFormat("HH:mm", Locale.UK).format(new java.util.Date(at));
    }

    /** Minute of the day (0..1439) to the next time it comes round, from 2 minutes ago on. */
    static long atOrAfter(long now, int minuteOfDay) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(now);
        c.set(java.util.Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        c.set(java.util.Calendar.MINUTE, minuteOfDay % 60);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() < now - 120_000L) c.add(java.util.Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    static int minuteOfDay(long at) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(at);
        return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
    }

    // ---- the Start box's time wheel (pure, so it is tested) ----

    /** One visible number (or the ":") on the Start box, with the centre of its bounds. */
    static final class Cell {
        final String text;
        final int x, y;

        Cell(String text, int x, int y) {
            this.text = text == null ? "" : text.trim();
            this.x = x;
            this.y = y;
        }

        int value() {
            return Integer.parseInt(text);
        }
    }

    private static final Pattern WHEEL_NUM = Pattern.compile("^\\d{1,2}$");

    /** The hours and minutes columns either side of the ":", each top to bottom; null if there is no such wheel. */
    static List<List<Cell>> wheelColumns(List<Cell> cells) {
        Cell colon = null;
        for (Cell c : cells) if (c.text.equals(":")) colon = c;
        if (colon == null) return null;
        Cell nearL = null, nearR = null;
        for (Cell c : cells) {
            if (!WHEEL_NUM.matcher(c.text).matches()) continue;
            if (c.x < colon.x && (nearL == null || colon.x - c.x < colon.x - nearL.x)) nearL = c;
            if (c.x > colon.x && (nearR == null || c.x - colon.x < nearR.x - colon.x)) nearR = c;
        }
        if (nearL == null || nearR == null) return null;
        List<Cell> h = new ArrayList<>(), m = new ArrayList<>();
        int slack = Math.max(12, Math.abs(colon.x - nearL.x) / 3);
        for (Cell c : cells) {
            if (!WHEEL_NUM.matcher(c.text).matches()) continue;
            if (Math.abs(c.x - nearL.x) <= slack) h.add(c);
            else if (Math.abs(c.x - nearR.x) <= slack) m.add(c);
        }
        java.util.Comparator<Cell> byY = (a, b) -> Integer.compare(a.y, b.y);
        java.util.Collections.sort(h, byY);
        java.util.Collections.sort(m, byY);
        List<List<Cell>> out = new ArrayList<>();
        out.add(h);
        out.add(m);
        return out;
    }

    /** The selected value of a column: the one level with the ":". */
    private static Cell selected(List<Cell> col, int y) {
        Cell best = null;
        for (Cell c : col) if (best == null || Math.abs(c.y - y) < Math.abs(best.y - y)) best = c;
        return best;
    }

    private static int colonY(List<Cell> cells) {
        for (Cell c : cells) if (c.text.equals(":")) return c.y;
        return 0;
    }

    /** The time the wheel shows, as a minute of the day, or -1 if it can't be read. */
    static int wheelShows(List<Cell> cells) {
        List<List<Cell>> cols = wheelColumns(cells);
        if (cols == null) return -1;
        int y = colonY(cells);
        int h = selected(cols.get(0), y).value(), m = selected(cols.get(1), y).value();
        return h > 23 || m > 59 ? -1 : h * 60 + m;
    }

    private static int circ(int d, int mod) {
        d = ((d % mod) + mod) % mod;
        return Math.min(d, mod - d);
    }

    /**
     * Which visible value to tap to bring the wheel closer to the planned start, or null when no tap gets closer.
     * The minutes first (to the one nearest the planned minute), then the hour that makes the closest time. Only the
     * values just above and below the selected one are candidates: each tap moves the wheel one place.
     */
    static Cell wheelTap(List<Cell> cells, long target) {
        List<List<Cell>> cols = wheelColumns(cells);
        if (cols == null) return null;
        int y = colonY(cells), t = minuteOfDay(target);
        List<Cell> hours = cols.get(0), mins = cols.get(1);
        Cell hSel = selected(hours, y), mSel = selected(mins, y);
        Cell bestM = mSel;
        for (Cell c : mins) {
            if (c != mSel && circ(c.value() - t % 60, 60) < circ(bestM.value() - t % 60, 60)) bestM = c;
        }
        if (bestM != mSel) return bestM;
        int m = mSel.value(), wantH = t / 60, bestD = Integer.MAX_VALUE;
        for (int d = -1; d <= 1; d++) {
            int hh = ((t / 60 + d) % 24 + 24) % 24, dist = circ(hh * 60 + m - t, 1440);
            if (dist < bestD) {
                bestD = dist;
                wantH = hh;
            }
        }
        Cell bestH = hSel;
        for (Cell c : hours) {
            if (c != hSel && circ(c.value() - wantH, 24) < circ(bestH.value() - wantH, 24)) bestH = c;
        }
        return bestH != hSel ? bestH : null;
    }

    /** What the Start box says for a planned start: AT_TIME, MOVE, STUCK or NO_WHEEL. */
    static Later wheelState(List<Cell> cells, long now, long target) {
        int shown = wheelShows(cells);
        if (shown < 0) return Later.NO_WHEEL;
        if (Math.abs(atOrAfter(now, shown) - target) <= LATER_TOLERANCE_MS) return Later.AT_TIME;
        return wheelTap(cells, target) != null ? Later.MOVE : Later.STUCK;
    }

    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)([01]?\\d|2[0-3]):([0-5]\\d)(?!\\d)");

    /**
     * CamAPS's home screen shows this mode as planned for about this time: the mode's name, and either the word
     * "planned" or a clock within the tolerance of the planned start. Never while its timer runs (it started now).
     */
    static boolean plannedShown(List<String> texts, Kind kind, long now, long target) {
        boolean name = false, word = false, time = false;
        String mode = modeName(kind).toLowerCase(Locale.UK);
        for (String s : texts) {
            if (s == null) continue;
            String l = s.trim().toLowerCase(Locale.UK);
            if (timerMinutes(l) >= 0) return false;
            if (l.contains(mode)) name = true;
            if (l.contains("planned")) word = true;
            java.util.regex.Matcher m = CLOCK.matcher(l);
            while (m.find()) {
                long at = atOrAfter(now, Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2)));
                if (Math.abs(at - target) <= LATER_TOLERANCE_MS) time = true;
            }
        }
        return name && (word || time);
    }

    static int rank(Kind k) {
        return k == Kind.LOW ? 0 : k == Kind.SLOW || k == Kind.ADD ? 1 : isMode(k) ? 2 : 3;
    }

    /** Why this list of steps can't run as a plan, or null. At most one of each; low only alone; the meal last. */
    static String validatePlan(List<Item> items) {
        return validatePlan(items, System.currentTimeMillis());
    }

    static String validatePlan(List<Item> items, long now) {
        if (items == null || items.isEmpty()) return "Nothing to do.";
        if (items.size() > 4) return "Too many steps.";
        int prev = -1;
        boolean boost = false, ease = false;
        java.util.EnumSet<Kind> seen = java.util.EnumSet.noneOf(Kind.class);
        for (Item it : items) {
            if (!seen.add(it.kind)) return "Each step can only appear once.";
            if (rank(it.kind) < prev) return "The steps must go: slow meal, then Boost or Ease-off, then the meal.";
            prev = rank(it.kind);
            if (it.kind == Kind.BOOST) boost = true;
            if (it.kind == Kind.EASE) ease = true;
            if (!CarbOptions.validFor(it.kind, it.amount)) return "That amount isn't allowed for " + describe(it) + ".";
            if (it.later() && !isMode(it.kind)) return "Only Boost and Ease-off can be planned for later.";
            if (it.later() && it.startAt < now + LATER_MIN_MS) return "The planned start of " + modeName(it.kind) + " (" + clock(it.startAt) + ") is too close or has passed. Plan it again.";
            if (it.later() && it.startAt > now + LATER_MAX_MS) return modeName(it.kind) + " can only be planned up to " + LATER_MAX_MS / 3_600_000L + " hours ahead.";
        }
        if (boost && ease) return "Boost and Ease-off can't both be started.";
        if (seen.contains(Kind.LOW) && items.size() > 1) return "A low treatment runs on its own.";
        return null;
    }

    /**
     * "SLOW:15;BOOST:120;MEAL:45" to steps (BOOST and EASE in minutes, the rest in grams), or null if any part is
     * not a known step with a whole number. A Boost or Ease-off may carry its planned start as a local clock time,
     * "BOOST:120@20:30": the next 20:30 from now. Order, ranges and the start window are checked by validatePlan.
     */
    static List<Item> parseSteps(String s, String label) {
        return parseSteps(s, label, System.currentTimeMillis());
    }

    static List<Item> parseSteps(String s, String label, long now) {
        if (s == null || s.trim().isEmpty()) return null;
        List<Item> out = new ArrayList<>();
        for (String part : s.split(";")) {
            String p = part.trim();
            long startAt = 0;
            int at = p.indexOf('@');
            if (at >= 0) {
                java.util.regex.Matcher cm = Pattern.compile("^([01]?\\d|2[0-3]):([0-5]\\d)$").matcher(p.substring(at + 1).trim());
                if (!cm.matches()) return null;
                startAt = atOrAfter(now, Integer.parseInt(cm.group(1)) * 60 + Integer.parseInt(cm.group(2)));
                p = p.substring(0, at);
            }
            String[] kv = p.split(":");
            if (kv.length != 2) return null;
            Kind k;
            try {
                k = Kind.valueOf(kv[0].trim().toUpperCase(Locale.UK));
            } catch (IllegalArgumentException e) {
                return null;
            }
            if (!kv[1].trim().matches("\\d{1,3}")) return null;
            if (startAt > 0 && !isMode(k)) return null;
            out.add(new Item(k, Integer.parseInt(kv[1].trim()), label, startAt));
        }
        return out;
    }

    /**
     * The step in CamAPS's own words, so it can't be mistaken for something else: the meal kind is the BOLUS
     * CALCULATOR's carbs (only filled in, nothing is recorded or delivered until you tap Next and Deliver), never
     * Add meal. The Add meal entries and Boost / Ease-off are recorded by CamAPS as soon as they are confirmed.
     */
    static String describe(Item it) {
        switch (it.kind) {
            case LOW: return "Add meal \u203a Hypoglycaemia treatment, " + it.amount + " g";
            case SLOW: return "Add meal \u203a Slowly absorbed meal, " + it.amount + " g";
            case ADD: return "Add meal \u203a Meal or snack, " + it.amount + " g";
            case BOOST: case EASE:
                return modeName(it.kind) + ", " + minutesText(it.amount) + (it.later()
                        ? ", planned in CamAPS for " + clock(it.startAt) + " to " + clock(it.startAt + it.amount * 60_000L)
                        : ", starting now");
            default: return "Bolus calculator, carbs " + it.amount + " g";
        }
    }

    /** What CamAPS does with the step once it is confirmed. */
    static String effect(Item it) {
        return it.kind == Kind.MEAL ? "only filled in, nothing is recorded"
                : isMode(it.kind) ? (it.later() ? "CamAPS starts it by itself at " + clock(it.startAt) + ", nothing more to tap"
                        : "starts as soon as it is confirmed") : "recorded by CamAPS as soon as it is confirmed";
    }

    static String minutesText(int m) {
        return m % 60 == 0 ? (m / 60) + " h" : m < 60 ? m + " min" : (m / 60) + " h " + (m % 60) + " min";
    }

    static String why(Step s) {
        switch (s) {
            case ABORT_BUSY: return "a delivery is on screen";
            case ABORT_OTHER_DIALOG: return "a different box is open (not one I fill in)";
            case ABORT_NO_FIELD: return "the Add meal page has no Amount field";
            case ABORT_MISMATCH: return "what CamAPS shows is not what I entered";
            case ABORT_RUNNING: return "a Boost or Ease-off is running now, so I didn't plan another one over it";
            default: return "I couldn't tell which CamAPS screen this is";
        }
    }

    // ---- the request ----

    private static final class Req {
        final int grams;            // grams, or minutes for a mode
        final String label;
        final Kind kind;
        final long deadline;
        final boolean correction;
        final long startAt;         // a mode planned for later: its start (ms), else 0
        int actions, backs, waits, menuScrolls, wheelTaps;
        int wheelBefore = -1;       // what the time wheel showed when it was last tapped
        boolean wheelLogged;
        boolean waitingLogged;
        long lastAt;
        Step lastStep;
        int sameStep;
        boolean finished;
        Phase phase = Phase.START;
        double calcGlucose = Double.NaN;      // the glucose the calculator showed before the Glucose box opened

        Req(int grams, String label, Kind kind, boolean correction, long deadline) {
            this(grams, label, kind, correction, deadline, 0L);
        }

        Req(Item it, boolean correction, long now) {
            // turning the time wheel takes a tap per place, so a later start gets longer
            this(it.amount, it.label, it.kind, correction, now + TTL_MS + (it.later() ? 40_000L : 0L), it.later() ? it.startAt : 0L);
        }

        Req(int grams, String label, Kind kind, boolean correction, long deadline, long startAt) {
            this.startAt = startAt;
            this.grams = grams;
            this.label = label;
            this.kind = kind;
            this.correction = correction && kind == Kind.MEAL;
            this.deadline = deadline;
        }
    }

    private static final class Plan {
        final List<Item> items;
        final boolean correction;
        String key;
        int idx;
        final List<String> done = new ArrayList<>();

        Plan(List<Item> items, boolean correction) {
            this.items = items;
            this.correction = correction;
        }
    }

    private static volatile Req req;
    private static volatile Plan plan;

    /**
     * After a run, CamAPS's "Delivered X U of insulin." box (it appears about a second after the pump reports) is closed
     * too, so it is not left waiting for the next run hours later. Only that box, only its "Acknowledge and dismiss" (or X),
     * only until sweepUntil: 15 s after any run, 10 min after a calculator fill (you still tap Next and Deliver).
     */
    static final long SWEEP_MS = 15_000L, SWEEP_MEAL_MS = 10 * 60_000L;
    static final long[] SWEEP_LOOKS_MS = {1_000L, 2_000L, 4_000L, 8_000L, 14_000L};
    private static volatile long sweepUntil, sweptAt;

    /** The screen is CamAPS's finished-bolus box and nothing else that matters. Pure, so it is tested. */
    static boolean deliveredBox(List<String> texts) {
        if (classify(texts, false, false) != Screen.INFO_POPUP) return false;
        for (String t : texts) if (t != null && DELIVERED_DONE.matcher(t.trim()).matches()) return true;
        return false;
    }

    private static void sweep(Context c, AccessibilityNodeInfo root, List<String> texts) {
        long now = System.currentTimeMillis();
        if (now > sweepUntil || now - sweptAt < 1_500L || !deliveredBox(texts)) return;
        AccessibilityNodeInfo close = dismissButton(root);
        if (close == null) return;
        sweptAt = now;
        sweepUntil = Math.min(sweepUntil, now + 3_000L);
        tap(close);
        Store.logCam(c, "Carbs for CamAPS: closed CamAPS's Delivered box after the run");
    }

    private static void startSweep(Context c, boolean meal) {
        long now = System.currentTimeMillis();
        sweepUntil = now + (meal ? SWEEP_MEAL_MS : SWEEP_MS);
        AccessibilityService svc = svcRef;
        if (svc == null) return;
        for (long delay : SWEEP_LOOKS_MS) {
            main().postDelayed(() -> {
                if (active()) return;
                try {
                    AccessibilityNodeInfo root = camapsRoot(svc);
                    if (root != null) sweep(c, root, visibleTexts(root));
                } catch (RuntimeException ignored) { }
            }, delay);
        }
    }
    private static AccessibilityService svcRef;

    static boolean enabled(Context c) {
        return Store.p(c).getBoolean(Store.CARB_FILL, false);
    }

    /** Why a tap can't start now, or null if it can. */
    static String refusal(Context c, int grams, Kind kind) {
        if (!enabled(c)) return "Carbs for CamAPS is off. Turn it on in FX Watcher Settings.";
        if (!CarbOptions.validFor(kind, grams)) {
            return kind == Kind.LOW
                    ? "A low treatment is whole grams from " + CarbOptions.LOW_MIN_G + " to " + CarbOptions.LOW_MAX_G + "."
                    : kind == Kind.SLOW
                    ? "A slowly absorbed meal is whole grams from " + CarbOptions.STEP_MIN + " to " + CarbOptions.STEP_MAX + "."
                    : kind == Kind.ADD
                    ? "An added meal is whole grams from " + CarbOptions.STEP_MIN + " to " + CarbOptions.STEP_MAX + "."
                    : isMode(kind)
                    ? "Boost and Ease-off run from " + CarbOptions.MODE_MIN + " minutes to " + CarbOptions.MODE_MAX / 60 + " hours."
                    : "Only whole grams from " + CarbOptions.MIN_G + " to " + CarbOptions.MAX_G + ".";
        }
        if (!Phone.readerOn(c)) return "Turn on FX Watcher's CamAPS screen reader first.";
        if (Calm.camapsLaunch(c) == null) return "CamAPS isn't installed.";
        return null;
    }

    /**
     * A person tapped an amount. Opens CamAPS, and the screen reader does the rest. Call it from a
     * foreground activity. Returns a reason it did not start, or null.
     */
    static String request(Context c, int grams, String label, Kind kind) {
        return request(c, grams, label, kind, Store.p(c).getBoolean(Store.CARB_CORRECTION, false));
    }

    /** correction: for a meal, also confirm the glucose so CamAPS adds a correction. Ignored for the other kinds. */
    static String request(Context c, int grams, String label, Kind kind, boolean correction) {
        return runPlan(c, java.util.Collections.singletonList(new Item(kind, grams, label)), correction);
    }

    /**
     * A person approved a plan (the plan screen's Run button). The steps run in order in CamAPS, the last
     * one a meal if there is one, and stop at the first that fails. Returns a reason it did not start, or null.
     */
    static String runPlan(Context c, List<Item> items, boolean correction) {
        return runPlan(c, items, correction, null);
    }

    /** key: the sender's idempotency key. A fresh run of it is recorded, and each finished step is added to that record. */
    static String runPlan(Context c, List<Item> items, boolean correction, String key) {
        String bad = validatePlan(items);
        if (bad != null) return bad;
        for (Item it : items) {
            String no = refusal(c, it.amount, it.kind);
            if (no != null) return no;
        }
        long now = System.currentTimeMillis();
        plan = new Plan(new ArrayList<>(items), correction);
        if (PlanRuns.validKey(key)) {
            plan.key = key;
            Store.p(c).edit().putString(Store.CARB_RUNS, PlanRuns.start(Store.p(c).getString(Store.CARB_RUNS, ""), key, now)).apply();
        }
        Item first = items.get(0);
        req = new Req(first, correction, now);
        StringBuilder sb = new StringBuilder();
        for (Item it : items) sb.append(sb.length() == 0 ? "" : ", ").append(describe(it));
        Store.logCam(c, "Carbs for CamAPS: asked for " + sb + (correction && items.get(items.size() - 1).kind == Kind.MEAL ? " WITH CORRECTION" : ""));
        Intent i = Calm.camapsLaunch(c);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Exception e) {
            req = null;
            plan = null;
            return "Couldn't open CamAPS.";
        }
        progress(c, "FX Watcher working · hands off",
                "Opening CamAPS and filling in " + sb + ". It can take 10 to 20 seconds while CamAPS connects to the pump. "
                + "Please don't tap anything until you get a notification saying it's done.");
        return null;
    }

    static boolean active() {
        Req r = req;
        return r != null && !r.finished && System.currentTimeMillis() <= r.deadline;
    }

    /** From the screen reader, for each CamAPS screen. Does nothing unless a request is live. */
    static void maybeAct(Context c, AccessibilityService svc, AccessibilityNodeInfo root, List<String> texts) {
        Req r = req;
        if (r == null || r.finished) {
            sweep(c, root, texts);
            return;
        }
        svcRef = svc;
        long now = System.currentTimeMillis();
        if (now > r.deadline) {
            finish(c, r, false, "it took too long, so I stopped", root);
            return;
        }
        if (now - r.lastAt < STEP_GAP_MS) return;
        if (r.actions - r.wheelTaps >= MAX_ACTIONS || r.wheelTaps > MAX_WHEEL_TAPS) {
            finish(c, r, false, "too many steps, so I stopped", root);
            return;
        }
        AccessibilityNodeInfo boxField = dialogField(root, "Carbohydrates");
        AccessibilityNodeInfo glucoseBox = dialogField(root, "Glucose");
        Screen screen = classify(texts, boxField != null, glucoseBox != null);
        String carbsShown = screen == Screen.CALCULATOR ? valueText(root, "Carbs") : null;
        boolean carbsOnCalc = carbsShown != null && verified(carbsShown, r.grams);
        GlucoseBox gb = GlucoseBox.EMPTY;
        if (screen == Screen.GLUCOSE_DIALOG) {
            String held = glucoseBox.getText() == null ? "" : glucoseBox.getText().toString();
            gb = glucoseMatches(held, r.calcGlucose) ? GlucoseBox.MATCH : held.trim().matches(".*\\d.*") ? GlucoseBox.WRONG : GlucoseBox.EMPTY;
        }
        AccessibilityNodeInfo amountBox = screen == Screen.ADD_MEAL ? amountField(root) : null;
        boolean selected = screen == Screen.ADD_MEAL && optionKind(r.kind) && optionSelected(root, r.kind);
        boolean amountOk = amountBox != null && amountBox.getText() != null && verified(amountBox.getText().toString(), r.grams);
        boolean addConfirmOk = screen == Screen.ADD_CONFIRM && addConfirmMatches(root, texts, r.grams);
        boolean settled = now - r.lastAt >= 1_500L;
        int durationRead = screen == Screen.MODE_DURATION ? readDuration(root) : -1;
        boolean durationOk = durationRead == r.grams;
        boolean running = modeRunning(texts);
        boolean bannerOk = isMode(r.kind) && bannerMatches(texts, r.kind, r.grams);
        Later later = Later.NOW;
        List<Cell> wheel = null;
        if (isMode(r.kind) && r.startAt > 0) {
            if (r.lastStep == Step.SET_TIME && now - r.lastAt < 1_200L) return;     // the wheel is still turning
            if (screen == Screen.MODE_START) {
                wheel = wheelCells(root);
                later = wheelState(wheel, now, r.startAt);
                if (r.phase == Phase.LATER_PICKED && later != Later.NO_WHEEL && !r.wheelLogged) {
                    r.wheelLogged = true;      // what the wheel looks like, for the log
                    Store.logCam(c, "Carbs for CamAPS: the Start box after Later (planned " + clock(r.startAt) + "):" + dump(root));
                }
            } else {
                later = screen == Screen.HOME && plannedShown(texts, r.kind, now, r.startAt) ? Later.PLANNED : Later.NO_WHEEL;
            }
        }
        if (screen == Screen.UNKNOWN) {
            boolean acted = r.lastStep != null;
            long since = acted ? now - r.lastAt : now - (r.deadline - TTL_MS);
            if (keepWaiting(acted, since)) {
                if (!r.waitingLogged) {
                    r.waitingLogged = true;
                    Store.logCam(c, "Carbs for CamAPS: waiting, CamAPS shows a screen I don't know (probably connecting to the pump)" + dump(root));
                    progress(c, "Waiting for the pump · hands off",
                            "Waiting for CamAPS to finish connecting to the pump. Please don't tap anything, I'll carry on by myself.");
                }
                return;
            }
            if (acted) {
                finish(c, r, false, "CamAPS was still showing a screen I don't know after " + (LOADING_WAIT_MS / 1000) + " seconds (usually it is still connecting to the pump). "
                        + "I stopped without pressing anything", root);
                return;
            }
        }
        if (screen == Screen.HOME && isMode(r.kind) && (r.lastStep == Step.OPEN_MODE || r.lastStep == Step.OPEN_CANCEL)
                && now - r.lastAt < SETTLE_MS) return;       // the box is still opening: don't tap the button twice
        Step step = r.kind == Kind.MEAL
                ? decideMeal(screen, r.backs, r.phase, r.correction, gb, carbsOnCalc)
                : isMode(r.kind)
                ? decideMode(screen, r.backs, r.phase, running, dialogMatches(texts, r.kind), durationOk, bannerOk, later)
                : decideAdd(screen, r.backs, r.phase, selected, amountBox != null, amountOk, addConfirmOk, settled);
        if (step == Step.WAIT) {
            if (++r.waits > MAX_WAITS) finish(c, r, false, r.startAt > 0 && r.phase == Phase.START_CONFIRMED
                    ? "I confirmed the planned " + modeName(r.kind) + " for " + clock(r.startAt) + " but couldn't see it on CamAPS's home screen. Check CamAPS shows it"
                    : "CamAPS didn't move on after the last tap (" + screen + ")", root);
            return;
        }
        Store.logCam(c, "Carbs for CamAPS: step " + (r.actions + 1) + ": " + screen + " -> " + step);
        if (step == r.lastStep && step != Step.SET_TIME) {
            if (++r.sameStep > 2) {
                finish(c, r, false, "the same step didn't work three times (" + screen + ")", root);
                return;
            }
        } else {
            r.lastStep = step;
            r.sameStep = 1;
        }
        long actionsBefore = r.actions;
        switch (step) {
            case OPEN_TAB:
                r.actions++;
                r.lastAt = now;
                if (!BolusTab.openTab(root)) finish(c, r, false, "I couldn't find the Bolus tab", root);
                break;
            case OPEN_CARBS: {
                AccessibilityNodeInfo field = carbsField(root);
                if (field == null) {
                    finish(c, r, false, "I couldn't find the Carbs field", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(field);
                break;
            }
            case DISMISS_INFO: {
                AccessibilityNodeInfo close = dismissButton(root);
                if (close == null) {
                    finish(c, r, false, "I couldn't find the close button on CamAPS's information popup", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(close);
                break;
            }
            case OPEN_MENU: {
                AccessibilityNodeInfo menu = menuButton(root);
                if (menu == null) {
                    finish(c, r, false, "I couldn't find CamAPS's menu button", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(menu);
                break;
            }
            case OPEN_ADD_MEAL: {
                AccessibilityNodeInfo item = addMealItem(root);
                if (item == null && r.menuScrolls < 1) {
                    // the menu's list is scrolled down a little: back to the top, then look again
                    r.menuScrolls++;
                    r.actions++;
                    r.lastAt = now;
                    int moved = CamapsNav.scrollMenuTop(root);
                    Store.logCam(c, "Carbs for CamAPS: Add meal not in view, scrolled the menu to the top (" + moved + ")");
                    recheck(c, svc);
                    return;
                }
                if (item == null) {
                    finish(c, r, false, "I couldn't find Add meal in the menu", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(item);
                break;
            }
            case PICK_HYPO: {
                AccessibilityNodeInfo radio = optionNode(root, r.kind);
                if (radio == null) {
                    finish(c, r, false, "I couldn't find the " + optionOf(r.kind) + " option", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(radio);
                break;
            }
            case TYPE: {
                AccessibilityNodeInfo box = boxField;
                if (box == null) {
                    finish(c, r, false, "the Carbohydrates box has no field", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                String shown = type(box, String.valueOf(r.grams));
                if (verified(shown, r.grams)) {
                    r.phase = Phase.TYPED;
                    recheck(c, svc);
                } else {
                    finish(c, r, false, "the box shows \"" + shown + "\" instead of " + r.grams + ". Fix it before you confirm", root);
                }
                break;
            }
            case CONFIRM_CARBS: {
                // only here, only with the Carbohydrates box open and its number read back as asked
                String held = boxField == null || boxField.getText() == null ? "" : boxField.getText().toString();
                AccessibilityNodeInfo ok = boxField == null || !verified(held, r.grams) ? null : confirmButton(root);
                if (ok == null) {
                    finish(c, r, false, "the Carbohydrates box no longer shows " + r.grams + " or has no Confirm", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(ok);
                r.phase = Phase.CARBS_CONFIRMED;
                break;
            }
            case OPEN_GLUCOSE: {
                double shown = parseGlucose(valueText(root, "Glucose"));
                double last = Store.p(c).getFloat(Store.MMOL, -1f);
                if (!glucoseSane(shown, last)) {
                    finish(c, r, false, "the glucose on the calculator (" + valueText(root, "Glucose") + ") doesn't match the last reading (" + last + ")", root);
                    return;
                }
                AccessibilityNodeInfo glucose = glucoseField(root);
                if (glucose == null) {
                    finish(c, r, false, "I couldn't find the Glucose field", root);
                    return;
                }
                r.calcGlucose = shown;
                r.actions++;
                r.lastAt = now;
                tap(glucose);
                r.phase = Phase.GLUCOSE_OPENED;
                break;
            }
            case TYPE_GLUCOSE: {
                if (glucoseBox == null || Double.isNaN(r.calcGlucose)) {
                    finish(c, r, false, "the Glucose box has no field", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                String wanted = String.format(Locale.US, "%.1f", r.calcGlucose);
                String shown = type(glucoseBox, wanted);
                if (glucoseMatches(shown, r.calcGlucose)) {
                    r.phase = Phase.GLUCOSE_TYPED;
                    recheck(c, svc);
                } else {
                    finish(c, r, false, "the Glucose box shows \"" + shown + "\" instead of " + wanted, root);
                }
                break;
            }
            case CONFIRM_GLUCOSE: {
                String held = glucoseBox == null || glucoseBox.getText() == null ? "" : glucoseBox.getText().toString();
                AccessibilityNodeInfo ok = glucoseBox == null || !glucoseMatches(held, r.calcGlucose) ? null : confirmButton(root);
                if (ok == null) {
                    finish(c, r, false, "the Glucose box no longer shows the calculator's glucose or has no Confirm", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(ok);
                r.phase = Phase.GLUCOSE_CONFIRMED;
                break;
            }
            case FINISH:
                finish(c, r, true, null, null);
                return;
            case TYPE_LOW: {
                r.actions++;
                r.lastAt = now;
                String shown = type(amountBox, String.valueOf(r.grams));
                boolean stillRight = optionSelected(root, r.kind);
                if (verified(shown, r.grams) && stillRight) {
                    r.phase = Phase.TYPED;
                    recheck(c, svc);
                } else {
                    finish(c, r, false, "the Amount shows \"" + shown + "\" and " + optionOf(r.kind) + " is "
                            + (stillRight ? "selected" : "NOT selected") + ". Check both before you continue", root);
                }
                break;
            }
            case CONTINUE_ADD: {
                // only on the Add meal page, with this kind's option on and the amount read back
                AccessibilityNodeInfo cont = continueButton(root);
                if (cont == null) {
                    finish(c, r, false, "I couldn't find Continue on the Add meal page", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(cont);
                r.phase = Phase.CONTINUED;
                break;
            }
            case CONFIRM_ADD: {
                AccessibilityNodeInfo ok = addConfirmOk ? confirmButton(root) : null;
                if (ok == null) {
                    finish(c, r, false, "the final box doesn't show " + r.grams + " g as " + optionOf(r.kind).toLowerCase(Locale.UK), root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(ok);
                r.phase = Phase.ADD_CONFIRMED;
                break;
            }
            case OPEN_MODE: {
                AccessibilityNodeInfo modeBtn = modeButton(root, r.kind);
                if (modeBtn == null) {
                    finish(c, r, false, "I couldn't find the " + modeName(r.kind) + " button", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(modeBtn);
                break;
            }
            case OPEN_CANCEL: {
                // a Boost or Ease-off is already running: its X on the home card, then its Off box
                AccessibilityNodeInfo cancelBtn = modeCancelButton(root);
                if (cancelBtn == null) {
                    finish(c, r, false, "a mode is running and I couldn't find its X", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(cancelBtn);
                r.phase = Phase.CANCELLING;
                break;
            }
            case CONFIRM_OFF: {
                AccessibilityNodeInfo ok = confirmButton(root);
                if (ok == null) {
                    finish(c, r, false, "I couldn't find Confirm on the Off box", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(ok);
                r.phase = Phase.OFF_CONFIRMED;
                break;
            }
            case TYPE_DURATION: {
                List<AccessibilityNodeInfo> fields = durationFields(root);
                if (fields.size() != 2) {
                    finish(c, r, false, "I expected an Hrs and a Mins field and found " + fields.size(), root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                type(fields.get(0), String.valueOf(r.grams / 60));
                type(fields.get(1), String.valueOf(r.grams % 60));
                int got = readDuration(root);
                if (got == r.grams) {
                    r.phase = Phase.DURATION_TYPED;
                    recheck(c, svc);
                } else {
                    finish(c, r, false, "the duration reads back as " + (got < 0 ? "something I can't read" : minutesText(got)) + " instead of " + minutesText(r.grams), root);
                }
                break;
            }
            case NEXT_DURATION: {
                // only on the Boost or Ease-off Duration box, after Hrs and Mins read back as asked
                AccessibilityNodeInfo next = durationOk ? nextButton(root) : null;
                if (next == null) {
                    finish(c, r, false, "the duration isn't " + minutesText(r.grams) + " or there is no Next", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(next);
                r.phase = Phase.DURATION_NEXT;
                break;
            }
            case PICK_NOW: {
                AccessibilityNodeInfo now_ = nowChip(root);
                if (now_ == null) {
                    finish(c, r, false, "I couldn't find Now on the Start box", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(now_);
                r.phase = Phase.NOW_PICKED;
                break;
            }
            case PICK_LATER: {
                AccessibilityNodeInfo later_ = laterChip(root);
                if (later_ == null) {
                    finish(c, r, false, "I couldn't find Later on the Start box", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                tap(later_);
                r.phase = Phase.LATER_PICKED;
                break;
            }
            case SET_TIME: {
                int shown = wheelShows(wheel);
                if (r.wheelTaps > 0 && shown == r.wheelBefore) {
                    finish(c, r, false, "CamAPS's time wheel didn't move when I tapped it (it shows " + clockOf(shown) + ", planned "
                            + clock(r.startAt) + "). Nothing was confirmed", root);
                    return;
                }
                AccessibilityNodeInfo wheelBtn = wheelButton(root, wheel, r.startAt);
                if (wheelBtn == null) {
                    finish(c, r, false, "I couldn't turn CamAPS's time wheel to " + clock(r.startAt) + ". Nothing was confirmed", root);
                    return;
                }
                r.actions++;
                r.wheelTaps++;
                r.wheelBefore = shown;
                r.lastAt = now;
                tap(wheelBtn);
                break;
            }
            case CONFIRM_START: {
                // a later start: only with the wheel read back at the planned time just now
                AccessibilityNodeInfo ok = r.startAt > 0 && later != Later.AT_TIME ? null : confirmButton(root);
                if (ok == null) {
                    finish(c, r, false, "I couldn't find Confirm on the Start box", root);
                    return;
                }
                r.actions++;
                r.lastAt = now;
                if (r.startAt > 0) Store.logCam(c, "Carbs for CamAPS: the wheel shows " + clockOf(wheelShows(wheel)) + " for "
                        + clock(r.startAt) + ", confirming the planned " + modeName(r.kind));
                tap(ok);
                r.phase = Phase.START_CONFIRMED;
                break;
            }
            case BACK:
                r.actions++;
                r.backs++;
                r.lastAt = now;
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                break;
            default:
                finish(c, r, false, why(step), root);
        }
        if (r.actions > actionsBefore && !r.finished) recheck(c, svc);
    }

    private static boolean optionKind(Kind k) {
        return k == Kind.LOW || k == Kind.SLOW || k == Kind.ADD;
    }

    // ---- looking again without waiting for an event ----

    private static Handler mainHandler;

    private static synchronized Handler main() {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        return mainHandler;
    }

    /** Three more looks at CamAPS's screen after an action, in case no further event comes. Does nothing once the request is over. */
    private static void recheck(Context c, AccessibilityService svc) {
        for (long delay : RECHECK_MS) {
            main().postDelayed(() -> {
                if (!active()) return;
                try {
                    AccessibilityNodeInfo root = camapsRoot(svc);
                    if (root != null) maybeAct(c, svc, root, visibleTexts(root));
                } catch (RuntimeException ignored) { }
            }, delay);
        }
    }

    /** CamAPS's window: the active one, or (the keyboard may be active) the CamAPS window in the list. */
    private static AccessibilityNodeInfo camapsRoot(AccessibilityService svc) {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root != null && root.getPackageName() != null && root.getPackageName().toString().startsWith("com.camdiab.")) return root;
        List<AccessibilityWindowInfo> windows = svc.getWindows();
        if (windows == null) return null;
        for (AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo r = w.getRoot();
            if (r != null && r.getPackageName() != null && r.getPackageName().toString().startsWith("com.camdiab.")) return r;
        }
        return null;
    }

    /** The text or description of everything visible, in tree order (what the reader hands maybeAct). */
    static List<String> visibleTexts(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        List<String> out = new ArrayList<>();
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser()) continue;
            CharSequence t = n.getText() != null && n.getText().length() > 0 ? n.getText() : n.getContentDescription();
            if (t != null && t.length() > 0) out.add(t.toString().trim());
        }
        return out;
    }

    /** The only click in this file. */
    private static boolean tap(AccessibilityNodeInfo n) {
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    /** The only text entry in this file: sets the text (grams, or the calculator's own glucose), then reads the field back. */
    private static String type(AccessibilityNodeInfo box, String text) {
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean ok = box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        box.refresh();
        String shown = box.getText() == null ? "" : box.getText().toString();
        return ok ? shown : "(not set) " + shown;
    }

    private static void finish(Context c, Req r, boolean ok, String problem, AccessibilityNodeInfo root) {
        r.finished = true;
        req = null;
        Plan p = plan;
        if (!ok && root != null) Store.logCam(c, "Carbs for CamAPS: the screen was:" + dump(root));
        Store.logCam(c, ok ? "Carbs for CamAPS: " + describe(new Item(r.kind, r.grams, r.label, r.startAt)) + " done" + (r.correction ? ", with glucose" : "")
                : "Carbs for CamAPS: stopped, " + problem);
        if (ok && p != null && p.key != null) {
            Store.p(c).edit().putString(Store.CARB_RUNS, PlanRuns.stepDone(Store.p(c).getString(Store.CARB_RUNS, ""), p.key,
                    System.currentTimeMillis(), r.kind.name(), p.idx + 1 >= p.items.size())).apply();
        }
        if (ok && p != null && p.idx + 1 < p.items.size()) {
            // the next step of the plan carries on in the same CamAPS window
            p.done.add(describe(new Item(r.kind, r.grams, r.label, r.startAt)));
            p.idx++;
            Item nx = p.items.get(p.idx);
            req = new Req(nx, p.correction, System.currentTimeMillis());
            if (svcRef != null) recheck(c, svcRef);
            return;
        }
        plan = null;
        startSweep(c, ok && r.kind == Kind.MEAL);
        notifyResult(c, p, r, ok, problem);
    }

    // ---- finding things ----

    /**
     * The one field that may be typed into for a meal: an editable field that sits between the
     * "Carbohydrates" title and the Confirm button of the box that is open. Fields behind the box
     * are never chosen.
     */
    static AccessibilityNodeInfo dialogField(AccessibilityNodeInfo root, String titleText) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo title = null, confirm = null;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (!n.isVisibleToUser() || t == null) continue;
            String s = t.toString().trim();
            if (title == null && s.equalsIgnoreCase(titleText)) title = n;
            if (confirm == null && s.equalsIgnoreCase("Confirm")) confirm = n;
        }
        if (title == null || confirm == null) return null;
        Rect tb = new Rect(), cb = new Rect(), b = new Rect();
        title.getBoundsInScreen(tb);
        confirm.getBoundsInScreen(cb);
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || !n.isEditable()) continue;
            n.getBoundsInScreen(b);
            if (b.centerY() > tb.bottom - 4 && b.centerY() < cb.top + 4) return n;
        }
        return null;
    }

    /** The Add meal page's Amount field: the first visible editable field on that page. */
    static AccessibilityNodeInfo amountField(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        for (AccessibilityNodeInfo n : all) {
            if (n.isVisibleToUser() && n.isEditable()) return n;
        }
        return null;
    }

    private static AccessibilityNodeInfo byText(List<AccessibilityNodeInfo> all, String text) {
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
            if (n.isVisibleToUser() && t != null && t.toString().trim().equalsIgnoreCase(text)) return n;
        }
        return null;
    }

    private static boolean checked(AccessibilityNodeInfo n) {
        for (int up = 0; n != null && up < 3; up++, n = n.getParent()) {
            if (n.isChecked() || (n.isCheckable() && n.isSelected())) return true;
        }
        return false;
    }

    /** This kind's option is selected on the Add meal page and the other two are not. */
    static boolean optionSelected(AccessibilityNodeInfo root, Kind kind) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        String want = optionOf(kind);
        AccessibilityNodeInfo mine = null;
        for (String opt : new String[]{OPT_MEAL, OPT_LOW, OPT_SLOW}) {
            AccessibilityNodeInfo n = byText(all, opt);
            if (opt.equals(want)) mine = n;
            else if (n != null && checked(n)) return false;
        }
        return mine != null && checked(mine);
    }

    /** This kind's option on the Add meal page (or its clickable parent). */
    static AccessibilityNodeInfo optionNode(AccessibilityNodeInfo root, Kind kind) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, optionOf(kind)));
    }

    /** The Add meal entry in the side menu (or its clickable parent). */
    static AccessibilityNodeInfo addMealItem(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Add meal"));
    }

    /** adb test: with the side menu open, what the Add meal step would find, before and after its scroll. Taps nothing. */
    static void menuCheck(Context c) {
        CamapsReader svc = CamapsReader.instance;
        AccessibilityNodeInfo root = svc == null ? null : svc.camapsWindow();
        if (root == null || active()) {
            Store.logCam(c, "Menu check: CamAPS isn't in front");
            return;
        }
        boolean before = addMealItem(root) != null;
        int moved = before ? 0 : CamapsNav.scrollMenuTop(root);
        Screen s = classify(visibleTexts(root), false);
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            AccessibilityNodeInfo later = svc.camapsWindow();
            Store.logCam(c, "Menu check: screen " + s + ", Add meal " + (before ? "in view" : "out of view, " + moved + " scrolls, now "
                    + (later != null && addMealItem(later) != null ? "in view" : "STILL OUT OF VIEW")));
        }, 700);
    }

    /** The toolbar's menu button: the leftmost clickable node in the top-left corner of CamAPS's window. */
    static AccessibilityNodeInfo menuButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        Rect r = new Rect(), b = new Rect();
        root.getBoundsInScreen(r);
        AccessibilityNodeInfo best = null;
        int bestX = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || !n.isClickable()) continue;
            n.getBoundsInScreen(b);
            if (b.centerX() < r.left + r.width() * 0.22 && b.centerY() < r.top + r.height() * 0.14 && b.centerX() < bestX) {
                best = n;
                bestX = b.centerX();
            }
        }
        return best;
    }

    /** How the Information popup is closed: its "Acknowledge and dismiss" button if it has one, else its X. */
    static AccessibilityNodeInfo dismissButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo ack = clickableUp(byText(all, "Acknowledge and dismiss"));
        return ack != null ? ack : closeButton(root);
    }

    /** The X of the "Information" popup: the rightmost clickable node on the title's row. */
    static AccessibilityNodeInfo closeButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo title = byText(all, "Information");
        if (title == null) return null;
        Rect tb = new Rect(), b = new Rect();
        title.getBoundsInScreen(tb);
        AccessibilityNodeInfo best = null;
        int bestX = Integer.MIN_VALUE;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || !n.isClickable()) continue;
            n.getBoundsInScreen(b);
            if (Math.abs(b.centerY() - tb.centerY()) <= tb.height() && b.centerX() > tb.centerX() && b.centerX() > bestX) {
                best = n;
                bestX = b.centerX();
            }
        }
        return best;
    }

    /** The Boost or Ease-off button on the home card (or its clickable parent). Only called on the home page. */
    static AccessibilityNodeInfo modeButton(AccessibilityNodeInfo root, Kind kind) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, modeName(kind)));
    }

    /** The X of the running mode's banner: the rightmost clickable node on the timer's row. */
    static AccessibilityNodeInfo modeCancelButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo timer = null;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (n.isVisibleToUser() && t != null && timerMinutes(t.toString()) >= 0) {
                timer = n;
                break;
            }
        }
        if (timer == null) return null;
        Rect tb = new Rect(), b = new Rect();
        timer.getBoundsInScreen(tb);
        AccessibilityNodeInfo best = null;
        int bestX = Integer.MIN_VALUE;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || !n.isClickable()) continue;
            n.getBoundsInScreen(b);
            if (Math.abs(b.centerY() - tb.centerY()) <= tb.height() * 1.5 && b.centerX() > tb.centerX() && b.centerX() > bestX) {
                best = n;
                bestX = b.centerX();
            }
        }
        return best;
    }

    /** The Next button of the Boost or Ease-off Duration box. Only called with that box open and read back. */
    static AccessibilityNodeInfo nextButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Next"));
    }

    /** The Continue button on the Add meal page. Only called after the option and amount read back. */
    static AccessibilityNodeInfo continueButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Continue"));
    }

    /** The Later chip on the Boost or Ease-off Start box. */
    static AccessibilityNodeInfo laterChip(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Later"));
    }

    private static String clockOf(int minuteOfDay) {
        return minuteOfDay < 0 ? "nothing I can read" : String.format(Locale.UK, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60);
    }

    /** The Start box's numbers and its ":" (the time wheel), as cells. */
    private static List<Cell> wheelCells(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> nodes = wheelNodes(root);
        List<Cell> out = new ArrayList<>();
        Rect b = new Rect();
        for (AccessibilityNodeInfo n : nodes) {
            n.getBoundsInScreen(b);
            out.add(new Cell(n.getText().toString(), b.centerX(), b.centerY()));
        }
        return out;
    }

    private static List<AccessibilityNodeInfo> wheelNodes(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>(), out = new ArrayList<>();
        flatten(root, all, 0);
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (!n.isVisibleToUser() || t == null) continue;
            String s = t.toString().trim();
            if (s.equals(":") || WHEEL_NUM.matcher(s).matches()) out.add(n);
        }
        return out;
    }

    /**
     * The wheel value to tap next (see wheelTap): the node itself, and only if it is clickable. Never its parent or
     * anything else on the box.
     */
    static AccessibilityNodeInfo wheelButton(AccessibilityNodeInfo root, List<Cell> cells, long target) {
        if (cells == null) return null;
        Cell want = wheelTap(cells, target);
        if (want == null) return null;
        List<AccessibilityNodeInfo> nodes = wheelNodes(root);
        Rect b = new Rect();
        for (AccessibilityNodeInfo n : nodes) {
            n.getBoundsInScreen(b);
            if (b.centerX() == want.x && b.centerY() == want.y && want.text.equals(n.getText().toString().trim())) {
                return n.isClickable() ? n : null;
            }
        }
        return null;
    }

    /** The Now chip on the Boost or Ease-off Start box. */
    static AccessibilityNodeInfo nowChip(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Now"));
    }

    /** The Hrs and Mins fields of the Duration box: editable nodes between its title and its Next, left to right. */
    static List<AccessibilityNodeInfo> durationFields(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo title = null, next = null;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (!n.isVisibleToUser() || t == null) continue;
            String l = t.toString().trim().toLowerCase(Locale.UK);
            if (title == null && (l.equals("boost duration") || l.equals("ease-off duration"))) title = n;
            if (next == null && l.equals("next")) next = n;
        }
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        if (title == null || next == null) return out;
        Rect tb = new Rect(), nb = new Rect(), b = new Rect();
        title.getBoundsInScreen(tb);
        next.getBoundsInScreen(nb);
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser() || !n.isEditable()) continue;
            n.getBoundsInScreen(b);
            if (b.centerY() > tb.bottom - 4 && b.centerY() < nb.top + 4) out.add(n);
        }
        java.util.Collections.sort(out, (x, y) -> {
            Rect bx = new Rect(), by = new Rect();
            x.getBoundsInScreen(bx);
            y.getBoundsInScreen(by);
            return Integer.compare(bx.centerX(), by.centerX());
        });
        return out;
    }

    /** What the Hrs and Mins fields hold, in minutes, or -1 if they aren't two plain numbers. */
    static int readDuration(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> f = durationFields(root);
        if (f.size() != 2) return -1;
        for (AccessibilityNodeInfo n : f) n.refresh();
        return durationMinutes(f.get(0).getText() == null ? null : f.get(0).getText().toString(),
                f.get(1).getText() == null ? null : f.get(1).getText().toString());
    }

    /**
     * The final box after Continue: it shows the same whole grams as asked.
     */
    static boolean addConfirmMatches(AccessibilityNodeInfo root, List<String> texts, int grams) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo unit = null;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (n.isVisibleToUser() && t != null && t.toString().trim().equalsIgnoreCase("g CHO")) unit = n;
        }
        if (unit == null) return false;
        Rect ub = new Rect(), b = new Rect();
        unit.getBoundsInScreen(ub);
        String best = null;
        int bestDy = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (n == unit || !n.isVisibleToUser() || t == null || !t.toString().trim().matches("\\d{1,3}")) continue;
            n.getBoundsInScreen(b);
            int dy = ub.top - b.bottom;
            if (dy < -10 || Math.abs(b.centerX() - ub.centerX()) > ub.width()) continue;
            if (dy < bestDy) {
                bestDy = dy;
                best = t.toString().trim();
            }
        }
        // CamAPS titles this box "Meal" for every kind, so the title can't tell them apart: the option and amount
        // were read back on the Add meal page just before Continue, and the grams are checked again here.
        return best != null && verified(best, grams);
    }

    private static AccessibilityNodeInfo clickableUp(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = n;
        for (int up = 0; t != null && !t.isClickable() && up < 3; up++) t = t.getParent();
        return t != null && t.isClickable() ? t : null;
    }

    private static final Pattern AMOUNT = Pattern.compile("^(---|\\d{1,3}([.,]\\d)?)$");

    /** The Carbs value on the calculator, or its clickable parent. */
    static AccessibilityNodeInfo carbsField(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo v = valueNode(root, "Carbs");
        return v == null ? null : clickableUp(v);
    }

    /** The Glucose value on the calculator, or its clickable parent. */
    static AccessibilityNodeInfo glucoseField(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo v = valueNode(root, "Glucose");
        return v == null ? null : clickableUp(v);
    }

    /** The text of the value on a calculator row ("20", "---", "5.9"), or null. */
    static String valueText(AccessibilityNodeInfo root, String label) {
        AccessibilityNodeInfo v = valueNode(root, label);
        return v == null || v.getText() == null ? null : v.getText().toString().trim();
    }

    static double parseGlucose(String s) {
        if (s == null) return Double.NaN;
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** The Confirm button of the box that is open (or its clickable parent). Only called with the Carbohydrates or Glucose box open. */
    static AccessibilityNodeInfo confirmButton(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        return clickableUp(byText(all, "Confirm"));
    }

    /**
     * The value on the row of a calculator label: a number or "---" on the same row as the label,
     * nearest to it.
     */
    private static AccessibilityNodeInfo valueNode(AccessibilityNodeInfo root, String labelText) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        AccessibilityNodeInfo label = null;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (n.isVisibleToUser() && t != null && t.toString().trim().equalsIgnoreCase(labelText)) {
                label = n;
                break;
            }
        }
        if (label == null) return null;
        Rect lb = new Rect(), b = new Rect();
        label.getBoundsInScreen(lb);
        AccessibilityNodeInfo best = null;
        int bestDist = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText();
            if (n == label || !n.isVisibleToUser() || t == null || !AMOUNT.matcher(t.toString().trim()).matches()) continue;
            n.getBoundsInScreen(b);
            int dy = Math.abs(b.centerY() - lb.centerY());
            if (dy > Math.max(lb.height(), b.height()) * 1.2) continue;     // not on the label's row
            int dx = Math.abs(b.centerX() - lb.centerX());
            if (dx < bestDist) {
                bestDist = dx;
                best = n;
            }
        }
        return best;
    }

    private static void flatten(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> out, int depth) {
        if (n == null || depth > 40 || out.size() > 600) return;
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) flatten(n.getChild(i), out, depth + 1);
    }

    /** For the log when the layout is not what was expected: class, text, id, clickable, editable, bounds. */
    static String dump(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        StringBuilder sb = new StringBuilder();
        Rect b = new Rect();
        int shown = 0;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isVisibleToUser()) continue;
            CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
            if (t == null && !n.isClickable() && !n.isEditable()) continue;
            n.getBoundsInScreen(b);
            String cls = String.valueOf(n.getClassName());
            sb.append("\n  ").append(cls.substring(cls.lastIndexOf('.') + 1))
                    .append(t == null ? "" : " \"" + t + "\"")
                    .append(n.isClickable() ? " [click]" : "").append(n.isEditable() ? " [edit]" : "")
                    .append(n.isChecked() ? " [checked]" : "")
                    .append(n.getViewIdResourceName() == null ? "" : " #" + n.getViewIdResourceName())
                    .append(" ").append(b.toShortString());
            if (++shown >= 60) break;
        }
        return sb.toString();
    }

    // ---- telling you ----

    static final String CH = "carbfill";
    static final int ID = 7;

    static final String PROGRESS_CH = "carbfill_progress";
    static final int PROGRESS_ID = 8;

    /**
     * While a run is in progress: the red line at the top and bottom of the screen (WorkingOverlay) with a
     * short label. Only if "Display over other apps" is off, a quiet ongoing notification with the long text.
     */
    static void progress(Context c, String label, String text) {
        if (WorkingOverlay.working(c, label)) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(PROGRESS_CH, "Carbs for CamAPS, in progress", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(c, PROGRESS_CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Filling in CamAPS")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setTimeoutAfter(2 * 60_000L)
                .build();
        nm.notify(PROGRESS_ID, n);
    }

    static void clearProgress(Context c) {
        c.getSystemService(NotificationManager.class).cancel(PROGRESS_ID);
    }

    static void notifyResult(Context c, Plan p, Req last, boolean ok, String problem) {
        clearProgress(c);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Carbs for CamAPS", NotificationManager.IMPORTANCE_DEFAULT));
        String lastDesc = describe(new Item(last.kind, last.grams, last.label, last.startAt));
        StringBuilder done = new StringBuilder();
        if (p != null) for (String d : p.done) done.append(done.length() == 0 ? "" : ", ").append(d);
        String title, text;
        if (ok) {
            boolean meal = last.kind == Kind.MEAL;
            title = meal ? "Bolus calculator ready in CamAPS" : "Done in CamAPS";
            text = (done.length() > 0 ? "Done: " + done + ". Then " : "")
                    + (done.length() > 0 ? lastDesc : lastDesc.substring(0, 1).toUpperCase(Locale.UK) + lastDesc.substring(1)) + ". "
                    + (meal ? (last.correction ? "Glucose is confirmed too, so CamAPS adds a correction. " : "")
                    + "Review it, then tap Next and Deliver yourself." : "");
        } else {
            title = "Not finished in CamAPS";
            text = "Couldn't finish " + lastDesc + ": " + problem + ". "
                    + (done.length() > 0 ? "Done before that: " + done + ". " : "")
                    + "Nothing was delivered. Open CamAPS and check what is on screen, then run it again from the plan.";
        }
        // the line turns green (your turn) or amber (stopped); a success needs no notification on top of that
        String turn = ok ? (last.kind == Kind.MEAL ? "Your turn · check, then Next and Deliver" : "Done · your turn")
                : "Stopped · your turn";
        if (WorkingOverlay.finished(c, ok, turn) && ok) return;
        Notification n = new Notification.Builder(c, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60_000L)
                .build();
        nm.notify(ID, n);
    }
}
