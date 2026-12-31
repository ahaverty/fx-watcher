package studio.alans.fxwatcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;

/**
 * The last 45 minutes as a picture, for the car screen's card and, tiny, for the round picture on car messages.
 * Android Auto takes only pictures and short text from an app like this, so it is drawn here.
 *
 * It must read at a glance: the readings as dots on a line, the newest one big, the low zone red. A gap in the
 * readings is left as a gap, and there is no picture at all when the newest reading is old. The scale never zooms
 * in under 5 mmol/L from top to bottom, so a wobble looks like a wobble.
 */
final class CarGraph {

    private CarGraph() { }

    static final long MIN = 60_000L, SPAN = 45 * MIN, GAP = 12 * MIN;
    static final double LOW = 3.9, HIGH = 10.0, LEAST = 5.0;
    private static final int BACK = 0xFF182124, LINE = 0xFFECF0F1;

    /** Readings in the last 45 min; one from just before is kept so the line starts at the left edge. */
    static List<double[]> window(List<double[]> readings, long now) {
        List<double[]> out = new ArrayList<>();
        for (double[] r : readings) if (r[0] >= now - SPAN - 3 * MIN && r[0] <= now + MIN) out.add(r);
        return out;
    }

    static boolean drawable(List<double[]> window, long now) {
        return window.size() >= 2 && now - window.get(window.size() - 1)[0] <= DriveCheck.STALE;
    }

    /** {bottom, top} in mmol/L. The low line is always in view once anything is under 7. */
    static double[] scale(List<double[]> window) {
        double lo = 99, hi = 0;
        for (double[] r : window) {
            lo = Math.min(lo, r[1]);
            hi = Math.max(hi, r[1]);
        }
        double bottom = lo - 0.7, top = hi + 0.7;
        if (lo < 7) bottom = Math.min(bottom, 3.0);
        if (top - bottom < LEAST) {
            double more = (LEAST - (top - bottom)) / 2;
            bottom -= more;
            top += more;
            double floor = Math.min(2, lo - 0.7);      // no empty space under 2, but never cut off a very low one
            if (bottom < floor) {
                top += floor - bottom;
                bottom = floor;
            }
        }
        return new double[]{bottom, top};
    }

    static String colour(double mmol) {
        return mmol < LOW ? CalmState.RED : mmol > HIGH ? CalmState.ORANGE : CalmState.GREEN;
    }

    /** The card's picture; null when there is nothing honest to draw. */
    static Bitmap card(List<double[]> readings, long now, int size) {
        return draw(readings, now, size, false);
    }

    /** For a round picture about a centimetre wide: line, newest dot and low zone only. */
    static Bitmap mini(List<double[]> readings, long now, int size) {
        return draw(readings, now, size, true);
    }

    private static Bitmap draw(List<double[]> readings, long now, int size, boolean mini) {
        List<double[]> w = window(readings, now);
        if (!drawable(w, now)) return null;
        double[] s = scale(w);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(BACK);
        float u = size / 100f;
        // The mini one is cropped to a circle, with the app's badge over its bottom right.
        RectF box = mini ? new RectF(13 * u, 24 * u, 70 * u, 60 * u) : new RectF(5 * u, 7 * u, 91 * u, 86 * u);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        if (s[0] < LOW) {
            float y = y(LOW, s, box);
            p.setColor(Color.parseColor(CalmState.RED));
            p.setAlpha(70);
            cv.drawRect(0, y, size, size, p);
            if (!mini) level(cv, p, y, "3.9", u, size);
        }
        if (s[1] > HIGH && !mini) level(cv, p, y(HIGH, s, box), "10", u, size);

        p.reset();
        p.setAntiAlias(true);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(LINE);
        p.setStrokeWidth((mini ? 7 : 2.2f) * u);
        for (int i = 1; i < w.size(); i++) {
            double[] a = w.get(i - 1), z = w.get(i);
            if (z[0] - a[0] <= GAP) cv.drawLine(x(a[0], now, box), y(a[1], s, box), x(z[0], now, box), y(z[1], s, box), p);
        }
        for (int i = mini ? w.size() - 1 : 0; i < w.size(); i++) {
            double[] r = w.get(i);
            boolean last = i == w.size() - 1;
            float cx = x(r[0], now, box), cy = y(r[1], s, box);
            if (last) {
                p.setColor(LINE);
                cv.drawCircle(cx, cy, (mini ? 13 : 6.5f) * u, p);
            }
            p.setColor(Color.parseColor(colour(r[1])));
            cv.drawCircle(cx, cy, (last ? mini ? 9.5f : 5 : 2.6f) * u, p);
        }
        if (!mini) {
            p.setColor(LINE);
            p.setAlpha(190);
            p.setTextSize(9 * u);
            cv.drawText("45 min", 5 * u, 96 * u, p);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("now", 95 * u, 96 * u, p);
        }
        return b;
    }

    private static void level(Canvas cv, Paint p, float y, String label, float u, int size) {
        p.setColor(LINE);
        p.setAlpha(150);
        p.setStrokeWidth(0.8f * u);
        p.setPathEffect(new DashPathEffect(new float[]{3 * u, 3 * u}, 0));
        cv.drawLine(0, y, size, y, p);
        p.setPathEffect(null);
        p.setTextSize(9 * u);
        cv.drawText(label, 3 * u, y - 2 * u, p);
    }

    private static float x(double at, long now, RectF box) {
        double f = Math.max(0, Math.min(1, 1 - (now - at) / SPAN));
        return (float) (box.left + f * box.width());
    }

    private static float y(double mmol, double[] s, RectF box) {
        return (float) (box.bottom - (mmol - s[0]) / (s[1] - s[0]) * box.height());
    }
}
