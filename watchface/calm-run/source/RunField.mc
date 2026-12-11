import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// The run screen field: "6.4" and an arrow in the band colour, and under it the phone's warning
// ("Falling, may go low") while it is fresh, else how old the reading is. Grey "--" after 15 minutes.

class RunField extends WatchUi.DataField {

    const LOW = 3.9;
    const RED = 0xE8506E;
    const LOWSIDE = 0xC29000;
    const GREEN = 0x1FA47F;
    const ORANGE = 0xE47426;
    const PURPLE = 0xA378F0;
    const GREY = 0x888888;

    function initialize() {
        DataField.initialize();
    }

    function compute(info) {
        return null;
    }

    function colour(v) {
        if (v < LOW) { return RED; }
        if (v < 5.0) { return LOWSIDE; }
        if (v > 13.9) { return PURPLE; }
        if (v > 10.0) { return ORANGE; }
        return GREEN;
    }

    // [glucose, trend, minutes old, label or null, label colour] or null.
    function reading() {
        var s = Application.Storage.getValue("state") as Dictionary?;
        var fetched = Application.Storage.getValue("fetched");
        if (s == null || fetched == null) { return null; }
        var g = s["glucose"];
        var age = s["age_min"];
        if (g == null || age == null || age < 0) { return null; }
        var minutes = age + (Time.now().value() - fetched) / 60;
        var label = null;
        var lc = null;
        var l = s["label"];
        var c = s["label_colour"];
        if (minutes <= 7 && l instanceof Lang.String && c instanceof Lang.String && c.length() == 7) {
            lc = c.substring(1, 7).toNumberWithBase(16);
            if (lc != null) { label = l; }
        }
        return [g.toFloat(), s["trend"], minutes, label, lc];
    }

    // The biggest number font that fits the box.
    function fontFor(dc, text, w, h) {
        var fonts = [Graphics.FONT_NUMBER_THAI_HOT, Graphics.FONT_NUMBER_HOT, Graphics.FONT_NUMBER_MEDIUM,
                     Graphics.FONT_NUMBER_MILD, Graphics.FONT_LARGE, Graphics.FONT_MEDIUM, Graphics.FONT_SMALL];
        for (var i = 0; i < fonts.size(); i++) {
            var d = dc.getTextDimensions(text, fonts[i]);
            if (d[0] <= w && d[1] <= h) { return fonts[i]; }
        }
        return Graphics.FONT_TINY;
    }

    // Up, down or a sideways arrow, as a filled triangle of size s centred on x, y.
    function arrow(dc, trend, x, y, s) {
        if (trend == null) { return; }
        var h = s / 2;
        if (trend.equals("rising")) {
            dc.fillPolygon([[x - h, y + h], [x + h, y + h], [x, y - h]]);
        } else if (trend.equals("falling")) {
            dc.fillPolygon([[x - h, y - h], [x + h, y - h], [x, y + h]]);
        } else if (trend.equals("flat")) {
            dc.fillPolygon([[x - h, y - h], [x - h, y + h], [x + h, y]]);
        }
    }

    function onUpdate(dc) {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var bg = getBackgroundColor();
        var fg = bg == Graphics.COLOR_BLACK ? Graphics.COLOR_WHITE : Graphics.COLOR_BLACK;
        dc.setColor(fg, bg);
        dc.clear();

        var r = reading();
        var small = Graphics.FONT_XTINY;
        var sh = dc.getFontHeight(small);
        var top = 0;
        if (h >= sh * 4) {
            dc.setColor(GREY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, 2, small, "Glucose", Graphics.TEXT_JUSTIFY_CENTER);
            top = sh;
        }
        var bottom = h >= sh * 3 ? sh : 0;

        if (r == null || r[2] > 15) {
            dc.setColor(GREY, Graphics.COLOR_TRANSPARENT);
            var f = fontFor(dc, "--", w - 8, h - top - bottom);
            dc.drawText(w / 2, top + (h - top - bottom) / 2, f, "--",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
            if (bottom > 0) {
                dc.drawText(w / 2, h - sh - 1, small, "no data", Graphics.TEXT_JUSTIFY_CENTER);
            }
            return;
        }

        var text = r[0].format("%.1f");
        var col = colour(r[0]);
        var box = h - top - bottom;
        var aw = box / 2 > 30 ? 30 : box / 2;
        var f = fontFor(dc, text, w - aw - 12, box);
        var tw = dc.getTextWidthInPixels(text, f);
        var x0 = (w - tw - aw - 6) / 2;
        var cy = top + box / 2;
        dc.setColor(col, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x0, cy, f, text, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        arrow(dc, r[1], x0 + tw + 6 + aw / 2, cy, aw * 0.7);

        if (bottom > 0) {
            var line = null;
            var lcol = GREY;
            if (r[3] != null) {
                line = r[3];
                lcol = r[4];
            } else if (r[2] >= 6) {
                line = r[2].toNumber() + " min old";
            }
            if (line != null) {
                dc.setColor(lcol, Graphics.COLOR_TRANSPARENT);
                dc.drawText(w / 2, h - sh - 1, small, line, Graphics.TEXT_JUSTIFY_CENTER);
            }
        }
    }
}
