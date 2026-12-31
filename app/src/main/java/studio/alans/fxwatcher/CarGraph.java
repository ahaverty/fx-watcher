package studio.alans.fxwatcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;

/**
 * Where glucose has been lately, as a picture: 30 minutes on the car screen's card (or 60 or 15, by its button), 15 in the small round picture on
 * car messages. Android Auto takes only pictures and short text from an app like this, so it is drawn here.
 *
 * Android Auto also picks the size of its own text, so the card has the number and arrow drawn large above the line.
 *
 * The background is the state's own colour (the one the plain disc had) and the line is white, so the colour is
 * what you see first and the shape second. The line goes through every reading without inventing a peak or a dip, a
 * gap in the readings stays a gap, and there is no picture at all when the newest reading is old. The scale has a
 * least height, so a wobble looks like a wobble.
 */
final class CarGraph {

    private CarGraph() { }

    static final long MIN = 60_000L, MINI = 15 * MIN, GAP = 12 * MIN;
    static final int CARD_MIN = 30;
    static final double LOW = 3.9;

    /** 30, 60, 15 and round again. */
    static int nextRange(int minutes) {
        return minutes == 30 ? 60 : minutes == 60 ? 15 : 30;
    }

    /** Readings in the span; a few minutes before it are kept, so the line comes in from the left edge. */
    static List<double[]> window(List<double[]> readings, long now, long span) {
        List<double[]> out = new ArrayList<>();
        for (double[] r : readings) if (r[0] >= now - span - 5 * MIN && r[0] <= now + MIN) out.add(r);
        return out;
    }

    static boolean drawable(List<double[]> window, long now) {
        return window.size() >= 2 && now - window.get(window.size() - 1)[0] <= DriveCheck.STALE;
    }

    /** {bottom, top} in mmol/L, at least `least` apart. With showLow the low line is in view once anything is under 6. */
    static double[] scale(List<double[]> window, double least, boolean showLow) {
        double lo = 99, hi = 0;
        for (double[] r : window) {
            lo = Math.min(lo, r[1]);
            hi = Math.max(hi, r[1]);
        }
        double bottom = lo - 0.5, top = hi + 0.5;
        if (showLow && lo < 6) bottom = Math.min(bottom, 3.2);
        if (top - bottom < least) {
            double more = (least - (top - bottom)) / 2;
            bottom -= more;
            top += more;
        }
        return new double[]{bottom, top};
    }

    /** Slopes for a curve through every point that never goes above or below the readings on either side. */
    static double[] slopes(List<double[]> w) {
        int n = w.size();
        double[] m = new double[n];
        for (int i = 1; i < n - 1; i++) {
            double a = slope(w.get(i - 1), w.get(i)), b = slope(w.get(i), w.get(i + 1));
            m[i] = a * b <= 0 ? 0 : 2 * a * b / (a + b);
        }
        if (n > 1) {
            m[0] = slope(w.get(0), w.get(1));
            m[n - 1] = slope(w.get(n - 2), w.get(n - 1));
        }
        return m;
    }

    private static double slope(double[] a, double[] b) {
        return b[0] > a[0] ? (b[1] - a[1]) / (b[0] - a[0]) : 0;
    }

    /** The card's picture; null when there is nothing honest to draw. */
    static Bitmap card(List<double[]> readings, long now, String colour, String number, int minutes, int size) {
        return draw(readings, now, colour, number, minutes * MIN, size, false);
    }

    static Bitmap mini(List<double[]> readings, long now, String colour, int size) {
        return draw(readings, now, colour, "", MINI, size, true);
    }

    /** Just the colour. */
    static Bitmap plain(String colour, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.parseColor(colour));
        return b;
    }

    private static Bitmap draw(List<double[]> readings, long now, String colour, String number, long span, int size, boolean mini) {
        List<double[]> w = window(readings, now, span);
        if (!drawable(w, now)) return null;
        double[] s = scale(w, mini ? 3 : 4, !mini);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        float u = size / 100f;
        int base = Color.parseColor(colour);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, size, mix(base, Color.WHITE, 0.10f), mix(base, Color.BLACK, 0.16f),
                Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, size, size, p);

        // The mini one is cropped to a circle, with the app's badge over its bottom right.
        RectF box = mini ? new RectF(4 * u, 26 * u, 70 * u, 60 * u) : new RectF(0, 56 * u, 88 * u, 86 * u);
        if (!mini && s[0] < LOW) {
            float y = y(LOW, s, box);
            p.setShader(null);
            p.setColor(Color.BLACK);
            p.setAlpha(28);
            cv.drawRect(0, y, size, size, p);
            p.setColor(Color.WHITE);
            p.setAlpha(170);
            p.setTextSize(7.5f * u);
            p.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("under 3.9", 94 * u, 94 * u, p);      // in the corner, clear of the newest reading
        }

        if (!mini) {
            p.setShader(null);
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            // The number as big as the width allows, the arrow after it a little smaller.
            int gap = number.indexOf(' ');
            String value = gap < 0 ? number : number.substring(0, gap), arrow = gap < 0 ? "" : number.substring(gap + 1);
            float big = 50 * u;
            p.setTextSize(big);
            float digits = p.measureText(value);
            p.setTextSize(big * 0.6f);
            float all = digits + (arrow.isEmpty() ? 0 : 3 * u + p.measureText(arrow));
            float fit = Math.min(1, 91 * u / all);
            p.setTextSize(big * 0.6f * fit);
            cv.drawText(arrow, 5 * u + (digits + 3 * u) * fit, 41 * u, p);
            p.setTextSize(big * fit);
            cv.drawText(value, 5 * u, 45 * u, p);
            p.setTypeface(null);
        }

        double[] m = slopes(w);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeWidth((mini ? 8 : 3.4f) * u);
        line.setShader(new LinearGradient(0, 0, box.right, 0, 0x73FFFFFF, Color.WHITE, Shader.TileMode.CLAMP));
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setShader(new LinearGradient(0, box.top, 0, size, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        for (int from = 0; from < w.size(); ) {
            int to = from;
            while (to + 1 < w.size() && w.get(to + 1)[0] - w.get(to)[0] <= GAP) to++;
            if (to > from) {
                Path path = new Path();
                path.moveTo(x(w.get(from)[0], now, span, box), y(w.get(from)[1], s, box));
                for (int i = from + 1; i <= to; i++) {
                    double[] a = w.get(i - 1), z = w.get(i);
                    double third = (z[0] - a[0]) / 3;
                    path.cubicTo(x(a[0] + third, now, span, box), y(a[1] + m[i - 1] * third, s, box),
                            x(z[0] - third, now, span, box), y(z[1] - m[i] * third, s, box),
                            x(z[0], now, span, box), y(z[1], s, box));
                }
                if (!mini) {
                    Path under = new Path(path);
                    under.lineTo(x(w.get(to)[0], now, span, box), size);
                    under.lineTo(x(w.get(from)[0], now, span, box), size);
                    under.close();
                    cv.drawPath(under, fill);
                }
                cv.drawPath(path, line);
            }
            from = to + 1;
        }

        double[] last = w.get(w.size() - 1);
        float cx = x(last[0], now, span, box), cy = y(last[1], s, box);
        p.setShader(null);
        p.setColor(Color.WHITE);
        if (!mini) {
            p.setAlpha(60);
            cv.drawCircle(cx, cy, 8.5f * u, p);
            p.setAlpha(255);
        }
        cv.drawCircle(cx, cy, (mini ? 10 : 4.6f) * u, p);
        if (!mini) {
            p.setAlpha(170);
            p.setTextSize(7.5f * u);
            p.setTextAlign(Paint.Align.LEFT);
            p.setTextSize(8 * u);
            cv.drawText(span / MIN + " min", 6 * u, 94 * u, p);
        }
        return b;
    }

    private static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    private static float x(double at, long now, long span, RectF box) {
        return (float) (box.left + Math.min(1, 1 - (now - at) / span) * box.width());
    }

    private static float y(double mmol, double[] s, RectF box) {
        return (float) (box.bottom - (mmol - s[0]) / (s[1] - s[0]) * box.height());
    }
}
