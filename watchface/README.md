# Calm Garmin watch face (Forerunner 165)

Two small Connect IQ projects. They replace the closed-source xDrip face, which has no source to change.

* `calm-face/` the watch face: time, date, a coloured ring and one state word. **No glucose number, no graph.**
* `calm-glance/` a widget with a glance, for when you deliberately want the number: glucose, trend, and how old it is.

**Status: written, not built.** The Connect IQ SDK is not installed on this PC and installing it needs your OK,
so none of this has been compiled or run on a watch. Expect a first build to need a small fix or two.

## How it gets its data

FX Watcher on the phone serves `http://127.0.0.1:17590/state.json`, read only, on the phone itself (not reachable
from the network). The Garmin Connect app on the phone makes the request for the watch (it is the same trick
xDrip+'s own watch faces use with its local web server). Open that address in the phone's browser to check it.

```json
{"state":"steady","word":"Steady","colour":"#1FA89A","text":"","glucose":6.2,"trend":"flat","age_min":3,"updated":1795471429}
```

**Push (v1.1.0):** FX Watcher also pushes the state to the face the moment CamAPS has a reading, through Garmin Connect's
phone SDK (needs Garmin Connect on the phone; switch in FX Watcher Settings, Calm view). So the face is usually within a
minute of the phone. The face still asks every 5 minutes, the fastest a watch face may, as a fallback if a push is missed. **Urgent things do not come through this**: they
arrive as notifications (the Low coming buzz, Treating, CamAPS alerts) through Garmin Connect as before.

| State | Ring | Word |
|---|---|---|
| steady | the glance colour: in range green `#1FA47F`, low side amber `#C29000`, high orange `#E47426`, very high purple `#A378F0` | the glance word: Steady, Easing down, Low side, Falling, may go low, High |
| handled | orange `#E47426` (or the glance colour) | handled |
| check | orange `#E47426` | check |
| low_soon, treating | red `#E8506E` | Low in ~20 min, Falling fast, Low, Treating |
| no reading for 15 min, or the phone is out of reach | grey | No data |

Since FX Watcher 3.17.0 / Calm face and Calm number 1.2.0 (9 Dec 2026) the word and colour come from one shared
glance status (`GlanceStatus.java`, a port of the glucose co-pilot's `glance.py`, with shared test vectors): it never
says steady while a low is forecast within 30 min, and the colours are the glucose band palette Meal Log and the
walks page use. The Calm number shows the phone's `label` in its `label_colour` while it is under 7 min old.

Calm face 1.2.1 (FX Watcher 3.17.1) shows the word as the phone writes it, capitalised like the widget ("Easing down",
not "easing down"), drops to a smaller font when a long word would touch the ring, and ignores a background fetch
older than the last push. Each state.json request also redraws the phone widgets from the same result.

## Build and sideload (needs your OK to install the SDK)

1. Install the Connect IQ SDK Manager from developer.garmin.com/connect-iq/sdk, download the latest SDK and the
   **Forerunner 165** (and 165 Music) device files. Install the "Monkey C" extension in VS Code.
2. Make a developer key (VS Code command palette: "Monkey C: Generate a Developer Key"). Keep it out of git.
3. Build each project (VS Code: "Monkey C: Build for Device", choose `fr165`), or from a terminal in the project folder:
   ```
   monkeyc -f monkey.jungle -d fr165 -o bin/CalmFace.prg -y developer_key.der -w
   ```
   `calm-glance` the same way, output `bin/CalmNumber.prg`. To run in the simulator first:
   `connectiq` then `monkeydo bin/CalmFace.prg fr165`. The simulator can fetch the phone's address only if the
   phone is reachable at 127.0.0.1, so test the real thing on the watch.
4. Plug the watch in by USB. Copy each `.prg` to the watch's `GARMIN/APPS` folder. Eject, unplug.
5. On the watch: hold the watch face, pick the face **Calm**. For the number: the widget list, **Calm number**.
6. In FX Watcher on the phone: "Serve the calm state to the Garmin watch" is on by default. In Garmin Connect, make
   sure the watch is connected and the app is allowed to run in the background (no battery restriction).

If the face says "no data": open `http://127.0.0.1:17590/state.json` in the phone browser. If that works, the
phone side is fine and it is the Garmin Connect link (Bluetooth, background restriction). If not, check that FX
Watcher has notification access and the server switch is on.

## When it works

Keep the old xDrip face for a day or two. When you are happy, switch faces. Do not touch xDrip+'s collection or
upload: only the old face used its broadcast, and nothing else needs that.

## Notes for later

* The face draws a thinner dimmed ring and no word while the screen is in low power mode (AMOLED).
* To change the port, edit `URL` in `calm-face/source/CalmService.mc` and `calm-glance/source/GlanceApp.mc`
  and the port in FX Watcher's settings. They must match.
* Settings a user can change on the phone (port, stale time) are left out to keep the first build small.

## Calm glucose (run data field)

`calm-run/` is a data field for the run screen: glucose and a trend arrow in the band colours, and under it the
phone's warning line ("Falling, may go low") while it is under 7 min old, otherwise how old the reading is after
6 min. Grey "--" and "no data" after 15 min. It gets the same state as the face: FX Watcher pushes each reading to
it (`GarminPush.RUN_APP_ID`, from FX Watcher 3.22.0) and its background service also fetches state.json every 5 min.
Add it to the Run activity's data screens on the watch (Run > settings > Data screens > a field > Connect IQ > Calm glucose).
