import Toybox.Application;
import Toybox.Background;
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// Calm glucose: a data field for runs. Glucose, a trend arrow and the phone's warning line, in the
// glucose band colours. Fed like the Calm face: FX Watcher pushes the state through Garmin Connect the
// moment CamAPS has a reading (a data field gets that push in its background service), and the
// background service also asks the phone's state.json every 5 minutes as a fallback.

(:background)
class RunApp extends Application.AppBase {

    function initialize() {
        AppBase.initialize();
    }

    function onStart(state as Dictionary?) as Void {
        try {
            Background.registerForTemporalEvent(new Time.Duration(5 * 60));
        } catch (ex) { }
        try {
            Background.registerForPhoneAppMessageEvent();
        } catch (ex) { }
    }

    function getInitialView() {
        return [new RunField()];
    }

    function getServiceDelegate() {
        return [new RunService()];
    }

    // The phone's "updated" (seconds) of this state is before the one kept already.
    function older(d as Dictionary) as Boolean {
        try {
            var s = Application.Storage.getValue("state") as Dictionary?;
            if (s == null) {
                return false;
            }
            var a = d["updated"];
            var b = s["updated"];
            if (a != null && b != null) {
                return a.toLong() < b.toLong();
            }
        } catch (ex) {
            return false;
        }
        return false;
    }

    // A push or a fetch arrived from the background service: keep it (unless a newer one is kept), and when.
    function onBackgroundData(data) {
        try {
            if (data instanceof Lang.Dictionary && data.hasKey("state")) {
                if (!older(data)) {
                    Application.Storage.setValue("state", data);
                    Application.Storage.setValue("fetched", Time.now().value());
                }
            }
            WatchUi.requestUpdate();
        } catch (ex) {
            // keep the last state
        }
    }
}
