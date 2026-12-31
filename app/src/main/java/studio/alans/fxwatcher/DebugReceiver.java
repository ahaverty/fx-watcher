package studio.alans.fxwatcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Arrays;

/**
 * Test hooks, reachable only from adb (protected by the DUMP permission). Never touches CamAPS.
 *
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es status Attempting --es glucose 5.5 --ei hold 30
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ez absent true --ei hold 30
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ei backdate 25   (pretend it started 25 min ago)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es pump off --ei hold 60   (pump link off)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es status clear (back to the real CamAPS state)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd test|check|silence|snooze|unsnooze
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es url https://...   (webhook)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es url_local http://...   (home network webhook, tried first)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ei pump_min 25   (pump link warning, minutes)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es ns_url https://... --es ns_token ...   (Nightscout)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd ns_flush   (send queued events now)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ez reader_dump true|false   (full CamAPS screen text to logcat)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ez bed_on true --ei bed_level 67   (bedtime media volume)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd bed_tick   (re-check bedtime volume now)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es calc 46,7.1   (bolus calculator showing 46 g / 7.1 U)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es delivered 4.6   (a delivery, for the missed bolus check)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd bolus_check   (missed bolus deadline check now)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es info "Sensor expires in less than 24 hours." --el at <ms>   (sensor expiry)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es title Alert --es info "9.8 U of insulin left in reservoir."   (reservoir, HA only)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ez treat_early_test true   (what the Treat early heads-up looks like; nothing saved or sent)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ez pressure_test true   (what the Might be pressure note looks like; nothing saved or sent)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es sensor_sim "Pairing code|8538"   (what SensorSwap makes of these texts, app log only, nothing saved or sent)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --ei quiet 30   (quiet event for 30 min; --es cmd quiet_end ends it)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd chart_refresh   (a chart refresh now, as Meal Log asks, ignoring freshness; only if turned on in Settings)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd menu_check   (side menu open: can the Add meal step find Add meal, scrolling up if it must; taps nothing)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd log_dump  (the app's event log to logcat, tag FXWatcherLog)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es overlay working|done|stopped|off   (Carbs for CamAPS edge line, look only)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es dup_sim 46,6.6 --ei ago 2   (duplicate guard: a test bolus 2 min ago; open CamAPS's calculator, type 46 g, never Deliver)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es cmd dup_clear   (drop the guard's test entries)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es dup_preview card|soft   (the guard's card or line, look only)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es drive_test "5.4,5.1,4.8"   (what the driving check says for readings 5 min apart; look only)
 *   adb shell am broadcast -n studio.alans.fxwatcher/.DebugReceiver --es graph_test "#1fa47f,8.1,8.0,7.8"   (car graph for readings a minute apart, saved as graph-card.png and graph-mini.png in the app's external files; look only)
 */
public class DebugReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String url = i.getStringExtra("url");
        if (url != null) {
            Store.p(c).edit().putString(Store.URL, url.trim()).apply();
            Store.log(c, "Webhook URL set over adb");
        }
        String urlLocal = i.getStringExtra("url_local");
        if (urlLocal != null) {
            Store.p(c).edit().putString(Store.URL_LOCAL, urlLocal.trim()).apply();
            Store.log(c, "Local webhook URL set over adb");
        }
        String nsUrl = i.getStringExtra("ns_url"), nsToken = i.getStringExtra("ns_token");
        if (nsUrl != null || nsToken != null) {
            android.content.SharedPreferences.Editor e = Store.p(c).edit().remove(Store.NS_JWT);
            if (nsUrl != null) e.putString(Store.NS_URL, nsUrl.trim());
            if (nsToken != null) e.putString(Store.NS_TOKEN, nsToken.trim());
            e.apply();
            Store.log(c, "Nightscout set over adb (" + Store.p(c).getString(Store.NS_URL, "") + ")");
            Nightscout.flush(c);
        }
        if (i.hasExtra("bed_on") || i.hasExtra("bed_level")) {
            android.content.SharedPreferences.Editor e = Store.p(c).edit();
            if (i.hasExtra("bed_on")) e.putBoolean(Store.BED_ON, i.getBooleanExtra("bed_on", false));
            if (i.hasExtra("bed_level")) e.putInt(Store.BED_LEVEL_PCT, i.getIntExtra("bed_level", Store.DEF_BED_LEVEL_PCT));
            e.apply();
            Store.log(c, "Bedtime volume set over adb: " + (Bedtime.on(c) ? "on, " : "off, ")
                    + Store.p(c).getInt(Store.BED_LEVEL_PCT, Store.DEF_BED_LEVEL_PCT) + "%");
            Bedtime.tick(c);
        }
        if (i.hasExtra("reader_dump")) {
            boolean on = i.getBooleanExtra("reader_dump", false);
            Store.p(c).edit().putBoolean(Store.RD_DUMP, on).apply();
            Store.log(c, "CamAPS screen text dumps " + (on ? "ON (logcat; turn off after)" : "off"));
        }
        int pumpMin = i.getIntExtra("pump_min", 0);
        if (pumpMin > 0) {
            Store.p(c).edit().putInt(Store.PUMP_MIN, pumpMin).apply();
            Store.log(c, "Pump link warning set to " + pumpMin + " min over adb");
            Monitor.check(c);
        }
        String calc = i.getStringExtra("calc");
        if (calc != null) {
            String[] gu = calc.split(",");
            Store.log(c, "Simulating bolus calculator " + calc);
            BolusWatch.calculator(c, Double.parseDouble(gu[0]), Double.parseDouble(gu[1]), System.currentTimeMillis());
        }
        String delivered = i.getStringExtra("delivered");
        if (delivered != null) {
            Store.log(c, "Simulating delivery of " + delivered + " U");
            BolusWatch.delivered(c, Double.parseDouble(delivered), System.currentTimeMillis());
        }
        String info = i.getStringExtra("info");
        if (info != null) {
            Store.log(c, "Simulating CamAPS info: " + info);
            long at = i.getLongExtra("at", System.currentTimeMillis());
            CamapsListener.sensorExpiry(c, info, at);
            // Reservoir and alert go to Home Assistant; Nightscout is left alone ("sim" source).
            String title = i.getStringExtra("title");
            CamapsAlert a = CamapsAlert.parse(title, info);
            if (a.reservoir() && !Double.isNaN(a.units)) CamapsListener.reservoir(c, a.units, at, "sim");
            if (!CamapsAlert.DELIVERED.equals(a.kind)) CamapsListener.forwardAlert(c, a, title == null ? "" : title, info, at);
        }
        String sensorSim = i.getStringExtra("sensor_sim");
        if (sensorSim != null) {
            SensorSwap w = SensorSwap.load(Store.p(c).getString(Store.SENSOR_SWAP, ""));
            long now = System.currentTimeMillis();
            SensorSwap.Kind k = w.texts(Arrays.asList(sensorSim.split("\\|")), now);
            Store.log(c, "Sensor sim (dry run): " + k + ", code on screen "
                    + (SensorSwap.pairingCode(Arrays.asList(sensorSim.split("\\|"))) != null));
        }
        if (i.getBooleanExtra("treat_early_test", false)) TreatEarly.test(c);
        String drive = i.getStringExtra("drive_test");
        if (drive != null) {
            java.util.List<double[]> g = new java.util.ArrayList<>();
            String[] v = drive.split(",");
            long now = System.currentTimeMillis();
            for (int k = 0; k < v.length; k++) g.add(new double[]{now - (v.length - 1 - k) * 300_000L, Double.parseDouble(v[k])});
            DriveCheck.Result r = DriveCheck.decide(g, now);
            Store.log(c, "Driving check test: " + r.kind);
            if (r.kind != DriveCheck.Kind.OK) DriveWatch.mirror(c, CarText.drive(r, false));
        }
        if (i.hasExtra("art_test")) {
            CarScreen.artTest = i.getIntExtra("art_test", 0);
            CarScreen.changed();
        }
        String graph = i.getStringExtra("graph_test");
        if (graph != null) {
            java.util.List<double[]> g = new java.util.ArrayList<>();
            String[] v = graph.split(",");
            long now = System.currentTimeMillis();
            for (int k = 1; k < v.length; k++) g.add(new double[]{now - (v.length - 1 - k) * 60_000L, Double.parseDouble(v[k])});
            save(c, "graph-card.png", CarGraph.card(g, now, v[0], v[v.length - 1] + " \u2198", CarGraph.CARD_MIN, 480));
            save(c, "graph-mini.png", CarGraph.mini(g, now, v[0], 192));
        }
        if (i.getBooleanExtra("pressure_test", false)) Pressure.show(c);
        String overlay = i.getStringExtra("overlay");
        if ("working".equals(overlay)) WorkingOverlay.preview(c);
        else if ("done".equals(overlay)) WorkingOverlay.finished(c, true, "Your turn · check, then Next and Deliver");
        else if ("stopped".equals(overlay)) WorkingOverlay.finished(c, false, "Stopped · your turn");
        else if ("off".equals(overlay)) WorkingOverlay.hide();
        String dupSim = i.getStringExtra("dup_sim");
        if (dupSim != null) {
            String[] gu = dupSim.split(",");
            DupGuards.simulate(c, Double.parseDouble(gu[0]), Double.parseDouble(gu[1]), i.getIntExtra("ago", 2));
        }
        String dupPreview = i.getStringExtra("dup_preview");
        if (dupPreview != null) DupGuards.preview(c, dupPreview);
        if (i.hasExtra("quiet")) Quiet.start(c, System.currentTimeMillis() + i.getIntExtra("quiet", 30) * 60_000L);
        String cmd = i.getStringExtra("cmd");
        if (cmd != null) {
            switch (cmd) {
                case "test": Monitor.test(c); break;
                case "check": Monitor.check(c); break;
                case "silence": Monitor.silence(c); break;
                case "snooze": Monitor.snooze(c, i.getDoubleExtra("hours", 2)); break;
                case "unsnooze": Monitor.unsnooze(c); break;
                case "ns_flush": Nightscout.flush(c); break;
                case "bed_tick": Bedtime.tick(c); break;
                case "bolus_check": BolusWatch.check(c); break;
                case "quiet_end": Quiet.end(c, "over adb"); break;
                case "dup_clear": DupGuards.clearTests(c); break;
                case "chart_refresh": ChartRefresh.start(c, 0, "adb test"); break;
                case "menu_check": CarbFill.menuCheck(c); break;
                case "log_dump":
                    for (String l : Store.p(c).getString(Store.LOG, "").split("\n")) android.util.Log.i("FXWatcherLog", l);
                    break;
                default: break;
            }
            return;
        }

        String status = i.getStringExtra("status");
        boolean absent = i.getBooleanExtra("absent", false);
        int backdate = i.getIntExtra("backdate", 0);
        if ("clear".equals(status)) {
            Store.p(c).edit().putLong(Store.SIM_UNTIL, 0).putLong(Store.BAD_SINCE, 0)
                    .putLong(Store.LOW_SINCE, 0).putLong(Store.MISSING_SINCE, 0)
                    .putLong(Store.PUMP_DOWN_SINCE, 0).remove(Store.PUMP_STATE).apply();
            Store.log(c, "Simulation cleared");
            Monitor.check(c);
            return;
        }
        if ("off".equals(i.getStringExtra("pump"))) {
            long hold = i.getIntExtra("hold", 30) * 60_000L;
            long now = System.currentTimeMillis();
            Store.p(c).edit().putLong(Store.SIM_UNTIL, now + hold).putInt(Store.PUMP_STATE, Phone.DOWN)
                    .putLong(Store.PUMP_DOWN_SINCE, now).apply();
            Store.log(c, "Simulating pump link off");
            Monitor.evaluate(c);
        }
        if (status != null || absent) {
            long hold = i.getIntExtra("hold", 30) * 60_000L;
            Store.p(c).edit().putLong(Store.SIM_UNTIL, System.currentTimeMillis() + hold).apply();
            Store.log(c, "Simulating " + (absent ? "CamAPS gone" : status + " " + i.getStringExtra("glucose")));
            String g = i.getStringExtra("glucose");
            ArrayList<String> texts = absent ? new ArrayList<>()
                    : new ArrayList<>(Arrays.asList("CamAPS FX", "Auto mode", status, g == null ? "---" : g, "mmol/L"));
            Monitor.onCamaps(c, !absent, status, g, texts, Store.p(c).getString(Store.PKG, null), true);
        }
        if (backdate > 0) {
            long shift = backdate * 60_000L;
            android.content.SharedPreferences p = Store.p(c);
            android.content.SharedPreferences.Editor e = p.edit();
            for (String k : new String[]{Store.BAD_SINCE, Store.LOW_SINCE, Store.MISSING_SINCE, Store.PUMP_DOWN_SINCE}) {
                long v = p.getLong(k, 0);
                if (v > 0) e.putLong(k, v - shift);
            }
            if (i.getBooleanExtra("stale", false)) e.putLong(Store.LAST_SEEN, p.getLong(Store.LAST_SEEN, 0) - shift);
            e.apply();
            Store.log(c, "Backdated by " + backdate + " min");
            Monitor.evaluate(c);
        }
    }

    private static void save(Context c, String name, android.graphics.Bitmap b) {
        if (b == null) return;
        try (java.io.OutputStream o = new java.io.FileOutputStream(new java.io.File(c.getExternalFilesDir(null), name))) {
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o);
        } catch (java.io.IOException e) {
            Store.log(c, "Graph preview not saved: " + e.getMessage());
        }
    }
}
