import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;

// Background: a push from FX Watcher, or every 5 minutes a fetch of the phone's state.json.
// A failed fetch keeps the last state, which the field greys out after 15 minutes.

(:background)
class RunService extends System.ServiceDelegate {

    const URL = "http://127.0.0.1:17590/state.json";

    function initialize() {
        ServiceDelegate.initialize();
    }

    function onPhoneAppMessage(msg as Communications.PhoneAppMessage) as Void {
        var d = msg.data;
        if (d instanceof Lang.Dictionary && d.hasKey("state")) {
            Background.exit(d);
        } else {
            Background.exit(null);
        }
    }

    function onTemporalEvent() as Void {
        var options = {
            :method => Communications.HTTP_REQUEST_METHOD_GET,
            :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
        };
        Communications.makeWebRequest(URL, {}, options, method(:onReceive));
    }

    function onReceive(code as Number, data as Dictionary or String or Null) as Void {
        if (code == 200 && data instanceof Lang.Dictionary) {
            Background.exit(data);
        } else {
            Background.exit(null);
        }
    }
}
