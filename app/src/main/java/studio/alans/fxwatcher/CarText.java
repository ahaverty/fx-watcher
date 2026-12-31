package studio.alans.fxwatcher;

import java.util.Locale;

/**
 * Short wording for the car. Android Auto shows one line of about 55 characters and cuts the rest, so each
 * message fits in MAX and says what to do first where it can. The full text stays on the phone. Pure Java.
 */
final class CarText {

    private CarText() { }

    static final int MAX = 50;

    static final String GLUCOSE = "Glucose";

    /** The bold line of an alarm's copy: what it is about, not the app's name. */
    static String about(String code) {
        switch (code) {
            case "LOW": case "TREAT": return GLUCOSE;
            case "PUMP": return "Pump";
            case "BATTERY": return "Phone";
            default: return "CamAPS";
        }
    }

    static String treatEarly(double glucose, int grams) {
        return String.format(Locale.US, "Take %d g now. %.1f and falling.", grams, glucose);
    }

    static String lowComing(boolean again) {
        return again ? "Still heading low. Take 10 g if you haven't." : "Low coming. Take 10 g now.";
    }

    /** An alarm or warning: its title, and what to do when there is something. */
    static String alert(String code, String title) {
        String todo;
        switch (code) {
            case "LOW": todo = "Treat now."; break;
            case "TREAT": return "Still low. Take more fast carbs.";
            case "BATTERY": return title.replace(", not charging", "") + ". Plug it in.";
            default: todo = "Check CamAPS."; break;
        }
        String all = title + ". " + todo;
        return all.length() <= MAX ? all : cut(title);
    }

    private static String cut(String s) {
        return s.length() <= MAX ? s : s.substring(0, MAX - 1) + "\u2026";
    }

    /** moving: this is a check during the drive, not at the start of it. */
    static String drive(DriveCheck.Result r, boolean moving) {
        String g = String.format(Locale.US, "%.1f", r.glucose);
        switch (r.kind) {
            case NO_DATA: return "No glucose reading. " + (moving ? "Stop when safe and check." : "Check before driving.");
            case LOW: return "Low, " + g + ". " + (moving ? "Stop when it's safe and treat it." : "Don't drive yet. Treat it first.");
            case WAIT: return "Recent low. " + DriveCheck.wait(r) + ".";
            case SNACK: return g + (r.falling ? " and falling. " : ". ") + (moving ? "Have a snack." : "Have a snack before driving.");
            default: return "";
        }
    }
}
