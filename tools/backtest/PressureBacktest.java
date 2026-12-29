package studio.alans.fxwatcher;

import java.io.BufferedReader;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Replays past nights (23:00 to 08:00) through Pressure.suspect and the glance, as the phone does it.
 * Usage: PressureBacktest sgv.csv bolus.csv fromMs libreFromMs   (bolus.csv: ms,units; times on this PC's clock zone)
 */
public class PressureBacktest {
    static final long MIN = 60_000L;

    static boolean night(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        int h = c.get(Calendar.HOUR_OF_DAY);
        return h >= 23 || h < 8;
    }

    static List<double[]> read(String f, double div) throws Exception {
        List<double[]> out = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = br.readLine()) != null) {
                String[] a = l.trim().split(",");
                if (a.length >= 2) out.add(new double[]{Long.parseLong(a[0]), Double.parseDouble(a[1]) / div});
            }
        }
        return out;
    }

    public static void main(String[] a) throws Exception {
        List<double[]> raw = read(a[0], 18.0182), bolus = read(a[1], 1);
        long from = Long.parseLong(a[2]), libre = Long.parseLong(a[3]);
        SimpleDateFormat f = new SimpleDateFormat("dd MMM HH:mm", Locale.US);
        for (boolean gate : new boolean[]{false, true}) {
            System.out.println(gate ? "\n== as shipped (not within 2.5 h of a bolus)" : "== shape alone");
            NudgeRules.GlucoseLog log = new NudgeRules.GlucoseLog();
            long suspectAt = 0, episode = 0;
            int[] cliffs = new int[2], said = new int[2];
            Set<String> nights = new HashSet<>(), nightsL = new HashSet<>();
            boolean told = false;
            for (int i = 0; i < raw.size(); i++) {
                long t = (long) raw.get(i)[0];
                log.add(t, Math.round(raw.get(i)[1] * 10) / 10.0);
                if (t < from || !night(t)) continue;
                int k = t >= libre ? 1 : 0;
                (k == 1 ? nightsL : nights).add(new SimpleDateFormat("yyyyMMdd").format(new Date(t - 12 * 60 * MIN)));
                long lb = 0;
                for (double[] b : bolus) if (b[0] <= t) lb = Math.max(lb, (long) b[0]);
                double g = raw.get(i)[1];
                if (Pressure.suspect(log.items, t, true, gate ? lb : 0)) {
                    if (t - episode > 60 * MIN) {
                        cliffs[k]++;
                        episode = t;
                        told = false;
                        double lo = g, after = 0;
                        int j = i;
                        long loAt = t;
                        for (; j < raw.size() && raw.get(j)[0] <= t + 30 * MIN; j++) if (raw.get(j)[1] < lo) { lo = raw.get(j)[1]; loAt = (long) raw.get(j)[0]; }
                        for (j = i; j < raw.size() && raw.get(j)[0] <= loAt + 30 * MIN; j++) if (raw.get(j)[0] >= loAt) after = Math.max(after, raw.get(j)[1]);
                        System.out.printf(Locale.US, "%s %s at %.1f, lowest %.1f, up to %.1f within 30 min, last bolus %d min before%n",
                                k == 1 ? "Libre " : "Dexcom", f.format(new Date(t)), g, lo, after, lb == 0 ? -1 : (t - lb) / MIN);
                    }
                    suspectAt = t;
                }
                if (Pressure.active(suspectAt, t) && !told && Pressure.wanted(GlanceStatus.compute(log.items, t, Double.NaN))) {
                    told = true;
                    said[k]++;
                    System.out.println("        note at " + f.format(new Date(t)));
                }
            }
            System.out.printf("Dexcom: %d nights, %d cliffs, %d notes. Libre: %d nights, %d cliffs, %d notes.%n",
                    nights.size(), cliffs[0], said[0], nightsL.size(), cliffs[1], said[1]);
        }
    }
}
