import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.WatchUi;

class CalmView extends WatchUi.WatchFace {

    const STALE_MIN = 15;
    const GREY = 0x9AA0A6;

    var asleep = false;

    function initialize() {
        WatchFace.initialize();
    }

    function onShow() {
        try {
            (Application.getApp() as CalmApp).register();
        } catch (ex) {
            // tried again at the next update
        }
    }

    function onEnterSleep() {
        asleep = true;
        WatchUi.requestUpdate();
    }

    function onExitSleep() {
        asleep = false;
        WatchUi.requestUpdate();
    }

    // The ring colour and the word. Never a number. Any surprise in the stored state is "No data".
    function look() {
        try {
            return lookAt();
        } catch (ex) {
            return [GREY, "No data"];
        }
    }

    function lookAt() {
        var s = Application.Storage.getValue("state") as Dictionary?;
        var fetched = Application.Storage.getValue("fetched");
        if (s == null || fetched == null) {
            return [GREY, "No data"];
        }
        var age = s["age_min"];
        if (age == null || age < 0) {
            return [GREY, "No data"];
        }
        var minutes = age + (Time.now().value() - fetched) / 60;
        if (minutes > STALE_MIN) {
            return [GREY, "No data"];
        }
        var colour = colourOf(s["state"], s["colour"]);
        var word = s["word"];
        if (word == null) {
            word = "";
        }
        // As the phone writes it, capitalised like the widget ("Easing down"), since 1.2.1
        return [colour, word];
    }

    // Use the phone's colour if it parses, else the colour for the state.
    function colourOf(state, hex) {
        if (hex != null && hex.length() == 7) {
            var n = hex.substring(1, 7).toNumberWithBase(16);
            if (n != null) {
                return n;
            }
        }
        if (state != null) {
            // the glucose band palette, dark (9 Dec 2026): high orange, low red, in range green
            if (state.equals("handled")) { return 0xE47426; }
            if (state.equals("check")) { return 0xE47426; }
            if (state.equals("low_soon") || state.equals("treating")) { return 0xE8506E; }
        }
        return 0x1FA47F;
    }

    function onUpdate(dc) {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var cx = w / 2;
        var cy = h / 2;

        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        try {
            (Application.getApp() as CalmApp).register();
        } catch (ex) {
            // not registered yet; the next update tries again
        }
        var l = look();
        var colour = l[0];
        var word = l[1];

        // The ring. Thinner and dimmer when the watch is asleep (AMOLED).
        dc.setColor(asleep ? dim(colour) : colour, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(asleep ? 4 : 14);
        dc.drawCircle(cx, cy, cx - 9);

        // Time
        var clock = System.getClockTime();
        var hour = clock.hour;
        if (!System.getDeviceSettings().is24Hour) {
            hour = hour % 12;
            if (hour == 0) { hour = 12; }
        }
        var time = hour.format("%02d") + ":" + clock.min.format("%02d");
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, cy - (h * 0.08), Graphics.FONT_NUMBER_HOT, time,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // Date, small, above the time
        var now = Gregorian.info(Time.now(), Time.FORMAT_MEDIUM);
        var date = now.day_of_week + " " + now.day + " " + now.month;
        dc.setColor(0xB0B4B8, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, cy - (h * 0.30), Graphics.FONT_XTINY, date,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // The one word, in the ring's colour, below the time (hidden asleep to save the screen)
        if (!asleep) {
            var y = cy + (h * 0.22);
            dc.setColor(colour, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, y, fontFor(dc, word, cx, y - cy), word,
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    // The biggest of small, tiny and xtiny that fits inside the ring at that height, so the longest glance words
    // ("Falling, may go low", "Very high, rising") are never clipped by the ring.
    function fontFor(dc, text, r, dy) {
        var inner = r - 9 - 7 - 6;
        var half2 = inner * inner - dy * dy;
        var room = half2 > 0 ? 2 * Math.sqrt(half2) : r;
        var fonts = [Graphics.FONT_SMALL, Graphics.FONT_TINY, Graphics.FONT_XTINY];
        for (var i = 0; i < fonts.size(); i++) {
            if (dc.getTextWidthInPixels(text, fonts[i]) <= room) {
                return fonts[i];
            }
        }
        return Graphics.FONT_XTINY;
    }

    // Half brightness, for the always-on screen.
    function dim(c) {
        var r = ((c >> 16) & 0xFF) / 2;
        var g = ((c >> 8) & 0xFF) / 2;
        var b = (c & 0xFF) / 2;
        return (r << 16) | (g << 8) | b;
    }
}
