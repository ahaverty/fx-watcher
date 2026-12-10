package studio.alans.fxwatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * The shared glance vectors (identical to the nightscout repo's mcp/glance_vectors.json, which glance.py runs too).
 * Readings are [minutes before now, mmol/L].
 */
public class GlanceStatusTest {

    static final long NOW = 1_796_850_000_000L;

    static List<double[]> readings(List<Object> rows) {
        List<double[]> out = new ArrayList<>();
        for (Object o : rows) {
            List<?> r = (List<?>) o;
            out.add(new double[]{NOW + ((Number) r.get(0)).doubleValue() * GlanceStatus.MIN, ((Number) r.get(1)).doubleValue()});
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    @Test
    public void sharedVectors() throws Exception {
        String text;
        try (InputStream in = GlanceStatusTest.class.getResourceAsStream("/glance_vectors.json")) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            in.transferTo(b);
            text = b.toString(StandardCharsets.UTF_8);
        }
        Map<String, Object> root = (Map<String, Object>) new Json(text).value();
        List<Object> cases = (List<Object>) root.get("cases");
        assertTrue(cases.size() >= 19);
        List<String> bad = new ArrayList<>();
        for (Object o : cases) {
            Map<String, Object> c = (Map<String, Object>) o;
            Object iob = c.get("iob");
            Object meal = c.get("meal_min");
            GlanceStatus.Result r = GlanceStatus.compute(readings((List<Object>) c.get("readings")), NOW,
                    iob == null ? Double.NaN : ((Number) iob).doubleValue(),
                    meal == null ? 0 : NOW - (long) (((Number) meal).doubleValue() * GlanceStatus.MIN));
            for (Map.Entry<String, Object> e : ((Map<String, Object>) c.get("expect")).entrySet()) {
                Object got = field(r, e.getKey());
                Object want = e.getValue();
                boolean same = want == null ? got == null
                        : want instanceof Number ? got instanceof Number && Math.abs(((Number) got).doubleValue() - ((Number) want).doubleValue()) < 1e-9
                        : want.equals(got);
                if (!same) bad.add(c.get("name") + ": " + e.getKey() + " = " + got + ", want " + want);
            }
        }
        assertEquals(String.join("\n", bad), 0, bad.size());
    }

    static Object field(GlanceStatus.Result r, String k) {
        switch (k) {
            case "level": return r.level;
            case "key": return r.key;
            case "label": return r.label;
            case "trend": return r.trend;
            case "arrow": return r.arrow;
            case "low_in_min": return r.lowInMin < 0 ? null : (Object) r.lowInMin;
            case "forecast_20": return Double.isNaN(r.forecast20) ? null : (Object) r.forecast20;
            case "slope5": return Double.isNaN(r.slope) ? null : (Object) (Math.round(r.slope * 5 * 100) / 100.0);
            case "colour": return r.colour();
            case "colour_dark": return r.colourDark();
            default: throw new IllegalArgumentException("no field " + k);
        }
    }

    /** Tonight (9 Dec 2026): 6.0, falling 0.5 a reading, 3 U active, a "low in 20 min" note: never Steady. */
    @Test
    public void tonightIsNotSteady() {
        List<double[]> r = new ArrayList<>();
        for (int i = 0; i < 4; i++) r.add(new double[]{NOW - (3 - i) * 5 * GlanceStatus.MIN, 7.5 - 0.5 * i});
        GlanceStatus.Result g = GlanceStatus.compute(r, NOW, 3.0);
        assertEquals(GlanceStatus.ACT, g.level);
        assertNotEquals("Steady", g.label);
        assertEquals("Low in ~20 min", g.label);
    }

    /** A tiny JSON reader for the vectors (Android's org.json is a stub in unit tests). */
    static final class Json {
        final String s;
        int i;

        Json(String s) {
            this.s = s;
        }

        Object value() {
            ws();
            char c = s.charAt(i);
            if (c == '{') {
                Map<String, Object> m = new LinkedHashMap<>();
                i++;
                ws();
                if (s.charAt(i) == '}') { i++; return m; }
                while (true) {
                    ws();
                    String k = (String) value();
                    ws();
                    i++;                                   // ':'
                    m.put(k, value());
                    ws();
                    if (s.charAt(i++) == '}') return m;
                }
            }
            if (c == '[') {
                List<Object> l = new ArrayList<>();
                i++;
                ws();
                if (s.charAt(i) == ']') { i++; return l; }
                while (true) {
                    l.add(value());
                    ws();
                    if (s.charAt(i++) == ']') return l;
                }
            }
            if (c == '"') {
                StringBuilder b = new StringBuilder();
                i++;
                while (s.charAt(i) != '"') {
                    if (s.charAt(i) == '\\') i++;
                    b.append(s.charAt(i++));
                }
                i++;
                return b.toString();
            }
            if (s.startsWith("null", i)) { i += 4; return null; }
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String num = s.substring(st, i);
            return num.contains(".") ? (Object) Double.parseDouble(num) : (Object) Long.parseLong(num);
        }

        void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }
    }
}
