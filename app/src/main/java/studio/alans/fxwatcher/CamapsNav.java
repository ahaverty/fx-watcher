package studio.alans.fxwatcher;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Navigation only, never values. The acting calls for two opt-in features live here and nowhere else:
 *
 *  - {@link ChartRefresh} (Settings > Connections, off by default): taps "Rotate screen" to open and close
 *    the landscape chart, taps the toolbar's menu button and "Close options" to open and close the side menu
 *    (it shows Active insulin), dismisses CamAPS's "Help" tip, and on the chart canvas only swipes towards
 *    now or spreads two fingers to zoom in, so the chart reader can see the latest basal.
 *  - {@link CarbFill}'s Add meal step: scrolls the side menu back to the top when Add meal has scrolled out
 *    of view.
 *
 * It never types, never long-presses, never taps anything but the labels in {@link #TAPPABLE} and the menu
 * button, and gestures stay inside the chart's bounds. CI checks the number of acting calls in this file.
 */
final class CamapsNav {

    private CamapsNav() { }

    /** The only labels (text or description) this file may tap. */
    static final String[] TAPPABLE = {"Rotate screen", "Close options", "Acknowledge and dismiss"};

    /** A visible node with one of the tappable labels (or its clickable parent), or null. */
    static AccessibilityNodeInfo find(AccessibilityNodeInfo root, String label) {
        boolean allowed = false;
        for (String t : TAPPABLE) if (t.equals(label)) allowed = true;
        if (!allowed || root == null) return null;
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText() != null && n.getText().length() > 0 ? n.getText() : n.getContentDescription();
            if (n.isVisibleToUser() && t != null && t.toString().trim().equalsIgnoreCase(label)) return clickableUp(n);
        }
        return null;
    }

    /** Taps the node with this label. False if there is none or the tap was refused. */
    static boolean tapLabel(AccessibilityNodeInfo root, String label) {
        AccessibilityNodeInfo n = find(root, label);
        return n != null && click(n);
    }

    /** Opens the side menu with the toolbar's menu button (top-left). */
    static boolean openMenu(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo n = CarbFill.menuButton(root);
        return n != null && click(n);
    }

    /** The one click in this file. */
    private static boolean click(AccessibilityNodeInfo n) {
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    /** Side-menu entries that sit in the menu's scrolling list (to find the list from). */
    private static final String[] DRAWER_ITEMS = {"Add meal", "Alerts", "Share", "Statistics", "Active insulin",
            "Since refill", "Since insertion", "Sensor expires", "Info", "Settings", "About"};

    /**
     * Scrolls the side menu's list back to the top (repeats until it stops moving, at most 8 times). Returns how
     * many scrolls moved it; -1 if no scrolling list holds a menu entry.
     */
    static int scrollMenuTop(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo list = drawerList(root);
        if (list == null) return -1;
        int moved = 0;
        for (int i = 0; i < 8; i++) {
            if (!scrollUp(list)) break;
            moved++;
        }
        return moved;
    }

    /** The one scroll in this file: backward (towards the top), on the menu's list only. */
    private static boolean scrollUp(AccessibilityNodeInfo list) {
        return list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private static AccessibilityNodeInfo drawerList(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        flatten(root, all, 0);
        for (AccessibilityNodeInfo n : all) {
            CharSequence t = n.getText() != null && n.getText().length() > 0 ? n.getText() : n.getContentDescription();
            if (t == null || !n.isVisibleToUser()) continue;
            String s = t.toString().trim();
            boolean item = false;
            for (String d : DRAWER_ITEMS) if (d.equalsIgnoreCase(s)) item = true;
            if (!item) continue;
            for (AccessibilityNodeInfo up = n.getParent(); up != null; up = up.getParent()) {
                if (up.isScrollable()) return up;
            }
        }
        return null;
    }

    // ---- gestures: the chart canvas only ----

    /** Drags the chart from right to left (later times come into view). */
    static boolean swipeTowardsNow(AccessibilityService svc, Rect chart) {
        if (chart == null || chart.width() < 200) return false;
        int y = chart.centerY();
        Path p = new Path();
        p.moveTo(chart.left + chart.width() * 0.80f, y);
        p.lineTo(chart.left + chart.width() * 0.20f, y);
        return gesture(svc, new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 350)).build());
    }

    /** Two fingers apart from the middle of the chart, sideways (zooms the time axis in). */
    static boolean zoomIn(AccessibilityService svc, Rect chart) {
        if (chart == null || chart.width() < 200) return false;
        float cx = chart.exactCenterX(), y = chart.exactCenterY(), w = chart.width();
        Path a = new Path(), b = new Path();
        a.moveTo(cx - w * 0.06f, y);
        a.lineTo(cx - w * 0.30f, y);
        b.moveTo(cx + w * 0.06f, y);
        b.lineTo(cx + w * 0.30f, y);
        return gesture(svc, new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(a, 0, 400))
                .addStroke(new GestureDescription.StrokeDescription(b, 0, 400)).build());
    }

    /** The one gesture call in this file. */
    private static boolean gesture(AccessibilityService svc, GestureDescription g) {
        return svc.dispatchGesture(g, null, null);
    }

    private static AccessibilityNodeInfo clickableUp(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = n;
        for (int up = 0; t != null && !t.isClickable() && up < 3; up++) t = t.getParent();
        return t != null && t.isClickable() ? t : null;
    }

    private static void flatten(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> out, int depth) {
        if (n == null || depth > 40 || out.size() > 600) return;
        out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) flatten(n.getChild(i), out, depth + 1);
    }
}
