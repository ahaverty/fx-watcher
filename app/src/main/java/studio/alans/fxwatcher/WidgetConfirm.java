package studio.alans.fxwatcher;

/**
 * The home-screen widget's two-tap rule for things CamAPS records the moment they are confirmed (a low
 * treatment). The first tap only arms it; Confirm then shows somewhere else on the row, and only a tap on
 * that within ARM_MS starts it. Cancel, or waiting, puts it back.
 */
final class WidgetConfirm {

    private WidgetConfirm() { }

    static final long ARM_MS = 6_000L;
    /** Whether the button called key is armed: it was the last one tapped, within ARM_MS. */
    static boolean armed(String key, String armedKey, long armedAt, long now) {
        if (key == null || !key.equals(armedKey)) return false;
        long age = now - armedAt;
        return age >= 0 && age < ARM_MS;
    }

    static String lowKey(int grams) {
        return "low:" + grams;
    }
}
