package studio.alans.fxwatcher;

import java.util.Locale;

/**
 * Short wording for the car: a bold title with what is happening and one line with what to do. Android Auto cuts
 * long lines, so both have a limit. The full text stays on the phone. Pure Java.
 */
final class CarText {

    static final int MAX_TITLE = 32, MAX_TEXT = 50;

    final String title, text;

    private CarText(String title, String text) {
        this.title = title.length() <= MAX_TITLE ? title : title.substring(0, MAX_TITLE - 1) + "\u2026";
        this.text = text;
    }

    private static String falling(double glucose) {
        return String.format(Locale.US, "%.1f and falling", glucose);
    }

    static CarText treatEarly(double glucose, int grams) {
        return new CarText(falling(glucose), "Take " + grams + " g now.");
    }

    static CarText lowComing(boolean again) {
        return again ? new CarText("Still heading low", "Take 10 g if you haven't.") : new CarText("Low coming", "Take 10 g now.");
    }

    /** An alarm or warning: its own title, and what to do. */
    static CarText alert(String code, String title) {
        switch (code) {
            case "LOW": return new CarText(title, "Treat now.");
            case "TREAT": return new CarText("Still low", "Take more fast carbs.");
            case "BATTERY": return new CarText(title.replace(", not charging", ""), "Plug it in.");
            default: return new CarText(title, "Check CamAPS.");
        }
    }

    /** moving: this is a check during the drive, not at the start of it. Null when all is well. */
    static CarText drive(DriveCheck.Result r, boolean moving) {
        switch (r.kind) {
            case NO_DATA:
                return new CarText("No glucose reading", moving ? "Stop when it's safe and check." : "Check before driving.");
            case LOW:
                return new CarText(String.format(Locale.US, "Low: %.1f", r.glucose),
                        moving ? "Stop when it's safe and treat it." : "Don't drive yet. Treat it first.");
            case WAIT:
                return new CarText("Recent low", DriveCheck.wait(r) + ".");
            case SNACK:
                return new CarText(r.falling ? falling(r.glucose) : String.format(Locale.US, "Glucose %.1f", r.glucose),
                        moving ? "Have a snack." : "Have a snack before driving.");
            default:
                return null;
        }
    }
}
