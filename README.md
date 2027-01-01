# FX Watcher

An extra, phone-local alarm for people who use **CamAPS FX** on Android: it wakes you up when
CamAPS loses signal, drops out of auto mode, or stops running, as long as the phone has power.
No server, no account, no internet needed.

## ⬇️ Download

**[Download the latest FX Watcher (fx-watcher.apk)](https://github.com/ahaverty/fx-watcher/releases/latest/download/fx-watcher.apk)**
· [What's new in each version](https://github.com/ahaverty/fx-watcher/releases)

[![Latest version](https://img.shields.io/github/v/release/ahaverty/fx-watcher?label=latest%20version&cacheSeconds=300)](https://github.com/ahaverty/fx-watcher/releases/latest/download/fx-watcher.apk)

Open that link on your Android phone, then follow **[Install](#install)** and
**[Keep it running](#keep-it-running)** below. To update later, download and open it again:
your settings are kept. From v3.8.0 the app checks for updates itself (quiet notification, or **Check for update** on its main screen). The app's version is shown in Android's Settings > Apps > FX Watcher.

> **Unofficial and not a medical device.** FX Watcher is not made by or affiliated with CamDiab
> or Ypsomed. It can fail (phone off, battery dead, a CamAPS update changing its notification).
> Keep CamAPS FX's own alerts on. FX Watcher only *reads* CamAPS (its notification, and its
> screen if you turn on the optional screen reader) and may reopen the app; it never changes
> CamAPS settings and never touches insulin delivery. What it can do in CamAPS is opt-in and off by
> default: [opening the Bolus tab](#open-the-bolus-tab-opt-in) when another app asks, Carbs for
> CamAPS, and [reading the chart before a meal plan](#read-the-chart-before-a-meal-plan-opt-in)
> (navigation only).

## What it alarms on

| Problem | Default |
|---|---|
| Auto mode not **On**, or no glucose shown | warning at 10 min, alarm at 20 min |
| CamAPS FX not running (its notification is gone) | alarm after 5 min |
| FX Watcher can't see CamAPS (lost notification access) | alarm after 15 min |
| Urgent low (3.0 mmol/L / 54 mg/dL) | alarm at once, can't be snoozed |
| Pump Bluetooth link off (YpsoPump by default; short gaps are normal) | warning at 25 min, alarm at 35 min |
| Phone battery at night (23:00-08:00) and not charging | warning below 30 %, alarm below 15 % |

All times and thresholds can be changed in the app.

- The alarm plays on the **alarm** volume at full level, so media volume and silent mode don't matter,
  vibrates, and shows full screen over the lock screen. It comes back 15 min after you silence it
  if the problem is still there.
- The night battery warning has its own **Snooze 60 min** button that quiets only the battery alert
  (CamAPS alarms carry on), and after one battery warning a new one waits 60 min (the 15 % alarm
  doesn't wait). Both lengths are in Settings > Night and battery; a gap of 0 turns it off.
- While it rings and the phone is unlocked, a big **Silence** card shows over whatever app is open.
  Swiping the alarm notification away (phone or watch) also silences it.
- **Snooze** 1-8 hours for sport or when you're away from the phone (urgent lows still alarm).
- **Quiet event** for the cinema or a ceremony: pick an end time and it turns media volume to 0
  (that silences CamAPS alerts except Urgent Low), puts the phone on vibrate and makes FX Watcher's
  alarms buzz instead of ring, then puts it all back. It first lists what still makes sound
  (Urgent Low, the pump's own alarms) and what still buzzes on your watch.
- Alerts are message-style notifications, so they show on smartwatches with Silence / Snooze buttons
  (or reply "snooze 2" / "ok"). With Android Auto connected a copy shows on the car screen; reading or
  clearing the copy does not silence the alarm.
- **Android Auto screen:** an FX Watcher icon in the car shows glucose, trend, the time of the reading and
  active insulin, with rows to tap: Mute 1 hour, Mute 2 hours, Cancel mute, and Silence while an alarm
  rings. Same snooze as the phone: urgent lows still alarm, and a low can't be silenced from this screen.
  CamAPS's own alerts are not muted. To see it, open Android Auto's settings, tap **Version and permission
  info** 10 times, then in the menu's **Developer settings** turn on **Unknown sources**, and tick FX Watcher
  under **Customise launcher**. Android Auto treats it as a media app, but it plays nothing.
  Tap the glucose row for a graph of the last 30 minutes (buttons there: 15 g when low or heading low, mute, and 60 or 15 minutes). **Took 15 g glucose** logs a low treatment in FX Watcher and as a `#hypo` note in Nightscout, not in CamAPS;
  Undo works for 2 minutes.
- **Driving check** (Android Auto connected, on by default): when you set off and every 2 hours, a message only
  if glucose is 5.0 or less or heading there, under 4.0, missing, or back above 5.0 for less than 45 minutes
  after a low. Under 4.0 on the way also says so. Low coming and Treat early are repeated in the car. The limits
  come from the Irish NDLS "Diabetes and Driving" leaflet. It does not replace a fingerstick or your own judgement.
- When something's wrong it reopens CamAPS FX to help it recover.

## Install

1. [Download fx-watcher.apk](https://github.com/ahaverty/fx-watcher/releases/latest/download/fx-watcher.apk)
   on your phone and open it (allow installing from your browser when asked).
2. Open FX Watcher, accept the notice, and tap **Fix** on each line under **Setup**:
   notification access, notifications, full-screen alarms, display over other apps,
   battery unrestricted, and Bluetooth (for the pump link).
3. Tap **Test alarm in 20 s**, lock the phone, and check it wakes you.

4. Do every step in **Keep it running** below. Skipping them is the most likely way for FX Watcher
   to fail silently.

Needs Android 10 or later. CamAPS FX must be set to **English** for the auto mode check
(otherwise FX Watcher still alarms on missing glucose and CamAPS stopping, and tells you so).

## Keep it running

Android shuts down background apps to save battery. If it shuts down FX Watcher, **nothing alarms
and nothing tells you**. Do all of these for **both FX Watcher and CamAPS FX**. CamAPS needs them
just as much, and many signal losses start with CamAPS being put to sleep.

Samsung (One UI; names differ a little between versions):

1. **Settings > Apps > (app) > Battery > Unrestricted.** FX Watcher's Setup list covers this
   for FX Watcher. Do it by hand for CamAPS FX.
2. **Settings > Battery (or Device care > Battery) > Background usage limits:**
   - turn **off** "Put unused apps to sleep"
   - add both apps to **Never sleeping apps** (also called "Never auto sleeping apps")
   - make sure neither app is in "Sleeping apps" or "Deep sleeping apps"
3. **Settings > Apps > (app):** turn **off** "Pause app activity if unused" (or "Remove
   permissions if app is unused").
4. **Recent apps screen:** tap the app's icon at the top of its card and choose **Keep open**.
   "Close all" then leaves it alone.
5. **Notifications:** don't turn off or silence FX Watcher's notifications, including its
   status notification. Do Not Disturb, Sleep mode and Bedtime mode must still allow
   **Alarms**.
6. **After the phone restarts** (including Samsung's "Auto restart"/"Auto optimise"), unlock it
   once. Android only lets FX Watcher read notifications again after the first unlock.

Other brands (Xiaomi, OnePlus, Huawei, Oppo, Pixel...): see
[dontkillmyapp.com](https://dontkillmyapp.com) for your phone's equivalent steps, then do the
same for both apps.

**Check it works:** tap **Test alarm in 20 s**, lock the phone and put it down. Repeat after a
night where the phone sat locked for hours. If the status notification "FX Watcher is watching"
ever disappears, open the app and go through the Setup list again.

## Optional extras

All of these are **off until you turn them on** in the app. Without them FX Watcher is just the
alarm described above.

### Bedtime media volume

CamAPS FX plays most of its alerts (everything except Urgent Low) on the **media** volume. If
you turn media down in the evening, those alerts are silent all night. With this on, FX Watcher
raises media volume when you go to bed and puts it back in the morning.

- **When it starts:** whichever comes first: your phone's Sleep / Bedtime / Do not disturb mode
  turning on (counted from 21:00), Google's sleep detection (optional), or a set time (midnight).
- **It waits until you've put the phone down:** screen off for 10 minutes and nothing playing,
  so it never blasts a video or podcast you're listening to in bed. A quiet notification says
  it's waiting, with **Not tonight** and **Set it now** buttons.
- **It only ever raises the volume**, never lowers it.
- **Turned it down in the night?** If you turn media down again before morning (a video in bed),
  it's raised again each time you put the phone down for 10 minutes with nothing playing.
- **In the morning**, the first time you unlock after 07:00, it puts the volume back where it
  was before bedtime (unless you changed it after it was last raised).

Everything is adjustable under **Settings > Bedtime media volume**: the level, which signals
start it, the times, the idle minutes, the morning restore, and (Advanced) a different start
time for each day of the week, or "off" for nights you don't want it.
Google sleep detection asks for the *Physical activity* permission, only if you turn it on.

### CamAPS screen reader

CamAPS's notification doesn't show Boost, Ease-off, meals or active insulin. The screen reader
reads them from the CamAPS screen **while you use CamAPS**, to send them to Nightscout (below).
Turn it on in **Settings > Accessibility > Installed apps > FX Watcher: CamAPS screen reader**
(the app's Setup list links there).

- It only listens to CamAPS FX and only **reads**: it can't type or change anything, and every
  build is checked automatically for code that could. The single exception is the opt-in
  [Bolus tab tap](#open-the-bolus-tab-opt-in), off unless you turn it on.
- It records: Boost and Ease-off (start, length, planned, cancelled), Add meal entries (meal,
  hypo treatment, slowly absorbed), carbs from the bolus calculator, bolus deliveries, and
  active insulin, infusion rate, reservoir and pump battery from CamAPS's info panels.
- **Basal from the chart.** When you turn the phone sideways to CamAPS's chart, it reads the
  blue "insulin infusion" line: every auto-mode rate step on screen, with its time. It takes a
  screenshot of the chart (Android 11+) once you stop scrolling, reads it in memory and drops
  it: nothing is saved to your gallery or storage. Everything it reads is checked (the time and
  rate labels, the date, the "now" line against the clock) and a view it can't verify is
  skipped, never guessed. Zoom so about 9 hours or less fill the screen: further out the line
  is too crowded to read reliably, and it is skipped. One look backfills the whole view, so
  scrolling back over a day fills that day in.
- **Slowly absorbed meals from the chart.** A slow meal's carb box on the chart stretches to
  when CamAPS expects it absorbed. It reads when you entered it, the slow amount and that end
  time (matched Glooko's slow-meal portions to the minute in tests).
- **Missed bolus check.** If the bolus calculator shows carbs or units and no "Delivered"
  follows within 5 minutes (Settings, 0 = off), an alarm-style notification asks "Bolus not
  delivered?" with Open CamAPS and "I didn't bolus (dismiss)". Any delivery clears it, whatever
  the amount, so retyping the calculator is fine. One alert per bolus. With Nightscout it also
  posts an `Announcement`; with Home Assistant, a `{type: missed_bolus}` webhook post.
- **Faster check once Deliver is tapped.** CamAPS's "Delivery will start in" countdown only exists
  after Deliver is tapped. If it was seen and nothing is delivered within 60 s plus 10 s per unit
  (Settings, 0 = off), the alert comes then rather than after the full 5 minutes.
- **Sensor expiry.** When CamAPS says "Sensor expires in less than 24 hours", FX Watcher works out
  the expiry (the notification's time plus 24 h, within about 5 min) and the end of the 12 h grace
  period, and shows both under the status. With Home Assistant, a `{type: sensor_expiry}` webhook
  post, e.g. to put them in a calendar.
- **Insulin left in the pump.** From CamAPS's "low level of insulin in reservoir" alert, or the
  home screen's (i) panel whenever you open it, shown under the status (orange below 20 U). With
  Nightscout it is sent as device status (Nightscout's pump pill shows it); with Home Assistant,
  a `{type: reservoir}` webhook post. Every CamAPS message is also posted to Home Assistant as
  `{type: camaps_alert}`.
- **Logs.** Settings has two logs, FX Watcher's own and "What FX Watcher saw in CamAPS". Both can
  be copied (last hours, last 24 h or all, with the app version on top) or shared, e.g. to paste
  into a chat. CamAPS's own internal log is private to CamAPS and cannot be read.
- Nothing it reads leaves the phone unless you set up Nightscout. It does not keep or send your
  account details or other CamAPS screens.
- Turning it off in Accessibility settings stops it at once.

### Nightscout

If you use [Nightscout](https://nightscout.github.io/), FX Watcher can send what it sees to it
within a minute, long before the same data reaches Glooko or other clouds:

| Sent as | From |
|---|---|
| `Bolus` treatment (insulin, plus carbs if the bolus calculator was used) | CamAPS's "Delivered X U" message |
| `Announcement` "Bolus not delivered? ..." | missed bolus check (screen reader) |
| `Carbs` treatment with `meal_type` meal / hypo / slow | Add meal (screen reader) |
| `CamAPS Boost` / `CamAPS Ease-off` treatment with `duration` | screen reader |
| `CamAPS Auto mode` treatment (On, Off, Attempting...) | notification |
| device status with active insulin (`pump.iob`), reservoir, battery | screen reader |
| `Temp Basal` treatment per 5 min (`absolute` U/h, `duration` 5, `source: camaps-chart`) | the landscape chart (screen reader) |
| `CamAPS Slow meal` treatment (`slow_carbs_g`, `duration` until absorbed, `absorbed_by`) | the landscape chart (screen reader); no `carbs` field, so it never counts the carbs twice |

Set **Nightscout address** and **access token** under Settings. Make a Nightscout subject whose
role can only `api:treatments:create`, `api:treatments:read`, `api:devicestatus:create` and
`api:devicestatus:read`, and use its token. Events wait on the phone and are retried if
Nightscout can't be reached. Every event has `enteredBy: fx-watcher`.

### Nudges

Optional reminders, each with its own switch in **Settings > Nudges**, all off until you turn them
on. Only ever a notification: FX Watcher never changes anything in CamAPS or the pump, and a nudge
never suggests a dose. Tapping one opens CamAPS. Each one that fires is noted in Nightscout, tagged
`#nudge`.

| Nudge | When |
|---|---|
| Possible duplicate bolus (needs the screen reader) | A second bolus within 10 min of another, with similar carbs (within 20%) or the same units |
| Boost after a slow meal (needs Nightscout) | 60 to 90 min after a Slowly absorbed meal, over 10 mmol/L and rising, Boost off. Not after an `#alcohol` note in the last 6 h, a reading under 4 in the last 3 h, or with Ease-off on. Once per meal |
| Bedtime | 22:30 to 00:30, over 2 U on board and under 6 mmol/L (or under 7 and falling), Ease-off off. Once a night |

CamAPS only shows active insulin when its calculator or (i) panel is open, so a reading from the
last 15 min is used if there is one, and otherwise an estimate from the boluses the phone saw
(shown as "About 2.5 U"). It is an estimate, not CamAPS's figure.

In the night hours (Settings > Night and battery) the duplicate and Boost nudges make no sound; the
bedtime one is meant for that time and does. Home Assistant can add its own nudges, shown and
logged the same way: see [docs/home-assistant.md](docs/home-assistant.md#8-nudges-from-home-assistant).

Nudges clear themselves from the notification shade so an old one can't confuse you later: the
walking and Boost ones after 30 min, the bedtime and late home ones after 2 h. A new nudge of the
same kind replaces the one before it, and switching Ease-off on clears the walking, late home and
bedtime ones. The duplicate bolus nudge stays until you swipe it.

**Duplicate bolus guard** (on by default, needs the screen reader; switch in Settings > Nudges).
CamAPS can take a few minutes to show a bolus in its graph and history, so the same meal can go in
twice (6 Dec 2026: 46 g at 15:56 and again at 15:58). When the bolus calculator, or Add meal's final
Meal box, shows 15 g or more and FX Watcher saw the same kind of entry in the last 15 min with
similar carbs (within 25% or 5 g), a card covers the screen, Deliver and Confirm included, before the
tap: "You already entered 46 g at 15:56 (6.6 U delivered)." **Cancel** or **It's new food** only close
the card; it never taps or changes anything in CamAPS. Back still works, and the card goes when CamAPS
leaves that screen. A Deliver tap counts even before CamAPS confirms the delivery. Hypo treatments are
never guarded, and a bolus followed by a Slowly absorbed meal of the same size is not a duplicate. A
softer one-line note, which can't be touched, shows when the calculator opens within 10 min of any
bolus ("Last bolus 8 min ago, 3.2 U still on board." with CamAPS's own recent figure, otherwise the
units delivered) or with a similar entry 15 to 30 min ago. Each card (shown, cancelled, continued,
closed) goes to the CamAPS log, Nightscout (`#nudge #dupguard`) and the Home Assistant webhook
(`{type: dup_guard, state, carbs, earlier_carbs, earlier_at}`).

### Early low warning

A buzz and a notification, with no sound, when glucose is on course to go under 3.9: "Low coming. Take
10 g of fast carbs now." It fits a line through the last 15 to 20 minutes of CamAPS readings and projects
20 to 25 minutes ahead. It also warns when glucose is under 5.5 and falling 0.1 mmol/L per minute or
faster. It ignores Ease-off, Boost and suspension on purpose: the low can still come. One re-buzz after
10 minutes, only if the projection got worse. The watch buzzes because it mirrors the phone
notification (leave the watch's own Do Not Disturb off). Quiet event does not mute it, because it never
plays a sound. Treating mode does, because you are already handling it.

Three levels, chosen from your own Nightscout history (`docs/early-low-backtest.md`): **Calm** (about 2 in
3 lows caught 15+ minutes ahead), **Balanced** (3 in 4, the default) and **Early** (4 in 5). The price of
catching more is more warnings that turn out not to be needed, about 1.7, 2 and 3 a day. The 80% caught
with at most 2 false a day target is not reachable from CGM readings alone on this history. Every warning
and whether glucose then went under 3.9 within 45 minutes is kept in the app (Early low warning section)
and in the CamAPS log, so the level can be retuned from real use.

### Treating mode

For when you are already handling a low and CamAPS keeps nagging. **You** arm it: the app button, the
"I'm treating" button on the Low coming notification (it shows on the watch), or a Home Assistant
broadcast (`studio.alans.fxwatcher.HA_TREAT`, same key as the snooze one). Nothing in the app starts it
by itself, and a test checks that.

What it does: media volume to 0 (CamAPS plays its alerts on the media stream), then sets it back to 0 if
CamAPS lifts it for an Urgent low while glucose is under 3.5 or a CamAPS alert has just posted. FX Watcher's
own urgent low buzzes instead of ringing. It counts down in the status notification.

* 20 minutes by default, 10 to 30 in the settings.
* **Ends early and rings FX Watcher's alarm at full volume** if glucose goes under 2.5, or if it is not
  higher than when you armed it 15 minutes in (or there is no reading by then).
* The volume is put back at the end. The end is an exact alarm, the watchdog and the boot receiver, and
  the state is stored, so it also comes back if the app is killed or the phone restarts.
* **What still rings:** pump alarms (blockage, empty cartridge or battery, no delivery, they come from the
  pump), Dexcom G7 app alarms, clock alarms, calls.
* **CamAPS Urgent low is not guaranteed silent.** CamAPS lifts the media volume to half and plays a clip;
  FX Watcher sets it back to 0 right after, which is a race. A short sound may get through and it may not
  work at all. The findings are in `camaps-re/findings.md`, "Urgent low audio".
* It changes the media volume and nothing else: not the ringer, Do Not Disturb, CamAPS or the pump.

### How CamAPS alerts sound (debug log)

A log of how each CamAPS alert makes its sound: the notification's channel and actions, the audio players
playing at 0, 0.4, 1.2, 3 and 7 seconds, and every volume change in the first 15 seconds. It changes
nothing. It exists to settle, on the next real Urgent low, whether CamAPS lifts the media volume and how
fast. Copy it from the bottom of the app.

### Calm view

One word for how things are, with no glucose number: **steady** (teal), **handled** (amber), **check** (coral),
**low soon** and **treating** (purple). *Handled* means above 10 but Boost is on, or a bolus or correction was
delivered in the last 2 hours and glucose is flat or falling: no alerts, and the text says so ("Handled: Boost
and correction working, back in range by about 22:00"). *Check* is one of three nudges that say what to do:
"Did you bolus?" (rising like a meal with no bolus seen; buttons Yes done and Open CamAPS), "Check the site?"
(above 12 for 90+ minutes after a correction) and "CamAPS isn't looping" (auto mode not On for 15+ minutes).

The status notification is silent and low importance, never shows a number, and is not shown at all while
steady. The home-screen widget (long press, Widgets, FX Watcher) is a state dot and one word; tap opens CamAPS.
The calm carbs widget adds your three quick amounts ("15 g": a tap fills that many grams of carbs into CamAPS's
bolus calculator, and CamAPS asks before anything is delivered). Tap the word or the background to open CamAPS.
It looks best at full width and two rows high; one row works too, with the word on its own line above the amounts.
Setup notes, including which xDrip+ display and alert settings to switch off without touching collection or
the Nightscout upload: `docs/calm-setup.md`.

### Night watch, and the buzz on a silent phone

Settings, Early low warning: **At night also warn on slow falls** (off by default, Fast lows level only) adds a gentle
slow-fall projection during your night hours, without the insulin gate. More warnings, which is why it is off.
If the phone's ringer is set to silent, Android also mutes a notification's buzz, so "Low coming" adds its own
alarm-type buzz in that case.

### Watch face (Garmin Forerunner 165)

FX Watcher serves `http://127.0.0.1:17590/state.json` (state, word, colour, glucose, trend, age_min, updated),
read only and on the phone itself, so the Garmin Connect app can fetch it for a watch face. Turn it off in
Settings (Calm view) if you do not want any app on the phone to be able to read it. The watch face (ring
and one word, no number) and a glance for when you want the number are in `watchface/`. They are not built
yet: see `watchface/README.md`.

## Bolus broadcast

Optional, for people who build their own apps. With **Settings > Connections > Share boluses with
other apps** on, FX Watcher sends each bolus it records to apps on the phone that hold its bolus
permission. Nothing is sent while it is off.

```xml
<uses-permission android:name="studio.alans.fxwatcher.permission.RECEIVE_BOLUS" />
<receiver android:name=".BolusReceiver" android:exported="true">
    <intent-filter>
        <action android:name="studio.alans.fxwatcher.action.BOLUS" />
    </intent-filter>
</receiver>
```

Extras: `kind` ("new", or "update" when the carbs show up after the bolus), `units` (double),
`carbs` (double, grams; absent if none were entered), `at` (long, ms since the epoch), `source`,
and `meal_size` when CamAPS showed one. Install FX Watcher before your app, so Android knows the
permission when your app is installed.

Since v3.13.0 the same apps also get `studio.alans.fxwatcher.action.CARBS` for an **Add meal** entry
(`carbs` double, `meal_type` "hypo" / "meal" / "slow", `at`) and `studio.alans.fxwatcher.action.BOOST`
when Boost or Ease-off is confirmed (`kind` "Boost" / "Ease-off", `start`, `minutes` or -1, `at`).
Both need the screen reader on, since only CamAPS's screens show them.

### Open the Bolus tab (opt-in)

Off by default. With **Settings > Connections > Open the Bolus tab when an app asks** on (and the
screen reader on), an app holding the bolus permission can send
`studio.alans.fxwatcher.action.OPEN_BOLUS_TAB` (to package `studio.alans.fxwatcher`) just before it
opens CamAPS. Within 20 seconds, on CamAPS's home screen, FX Watcher taps the **Bolus** tab once so
the calculator is open. That is the only tap it ever makes in CamAPS: never a number, never
Deliver, not on any other screen, and not at all if the calculator is already showing. Requests
while it is off are logged and ignored. Every build checks that this is the only acting code.

### Read the chart before a meal plan (opt-in)

Off by default. With **Settings > Connections > Read CamAPS's chart when Meal Log plans a meal** on
(and the screen reader on), Meal Log sends `studio.alans.fxwatcher.action.REFRESH_CHART` (extras
`max_age_min`, default 12, and `reason`) when a plan starts. If the chart basal and active insulin
FX Watcher last read are older than that, it opens CamAPS and, by navigation only: taps **Rotate
screen** (the landscape chart, which the screen reader reads as usual), swipes the chart towards now
or zooms it in if the latest time isn't readable (each at most twice, on the chart only), taps
**Rotate screen** again, opens the side menu for **Active insulin** and closes it with **Close
options**, then goes back to Meal Log. It answers with
`studio.alans.fxwatcher.action.CHART_REFRESHED` (to Meal Log, bolus permission): `ok`, `ran`,
`problem`, `chart_through`, `iob`, `iob_at`.

It never types, never confirms, and stops at once without touching anything on the calculator,
Add meal, any box with Confirm, a delivery, an Alert or Information popup, or a screen it doesn't
know (it only dismisses CamAPS's **Help** tips). Not with the screen off or locked, not while Carbs
for CamAPS runs, 25 s at most, every step logged. The acting calls live in `CamapsNav.java` and CI
counts them.

The same file lets Carbs for CamAPS scroll the side menu back to the top when **Add meal** has
scrolled out of view, instead of giving up.

### Carbs for CamAPS and Run a plan (opt-in)

Off by default (**Settings > Carbs for CamAPS**). After your tap (the carbs sheet, the widget, or
**Run** on the "Run in CamAPS?" screen that Meal Log opens) it fills CamAPS in for you: the bolus
calculator's carbs (you tap Next and Deliver), Add meal entries, and Boost or Ease-off. A Boost or
Ease-off starts now, or, if the plan gives a start time (`BOOST:120@20:30`, 5 minutes to 8 hours
ahead), is planned in CamAPS with **Later**: FX Watcher turns the time wheel one place per tap,
reads it back, confirms only at the planned time (within 8 minutes), then checks CamAPS shows it as
planned. It never plans one over a running Boost or Ease-off and stops on anything it doesn't
expect. The acting calls live in `CarbFill.java` and CI counts them.

## Home Assistant (optional, advanced)

**Step-by-step guide with copy-paste YAML: [docs/home-assistant.md](docs/home-assistant.md)**
(dashboard, escalating to lights and speakers, a backup alarm, and snooze both ways).

Leave the webhook empty and nothing leaves the phone. If you set a Home Assistant webhook URL,
FX Watcher POSTs to it:

- each CamAPS reading: `{status, glucose, texts, package, ts}`
- its own state, on every change and every 9 min as a heartbeat:
  `{type: "state", level: NONE|WARN|ACKED|ALARM, problem, title, snoozed, pump, battery, charging, ts}`
- snoozes set on the phone: `{type: "snooze", until: <epoch ms, 0 = cancelled>}`
- the CGM sensor's expiry, once CamAPS warns about it:
  `{type: "sensor_expiry", expires: <epoch ms>, grace_end: <epoch ms>, text, ts}`
- a CGM sensor change: `{type: "sensor_change", event: "stop"|"start", at: <epoch ms>, name?, ts}`
- insulin left in the pump, when it changes: `{type: "reservoir", units, at, source: alert|panel, ts}`
- each CamAPS message other than "Delivered": `{type: "camaps_alert", kind, alert, title, text, at, units?, ts}`,
  kind `reservoir_low`, `reservoir_very_low`, `pump_connect`, `sensor_expiry`, `sensor_expired` or `other`

Home Assistant can snooze the phone back through the companion app's `command_broadcast_intent`:
action `studio.alans.fxwatcher.HA_SNOOZE`, extras `until:<epoch ms>:long,key:<your webhook id>`
(the key must match the end of the webhook URL).

## Building

GitHub Actions builds every push (artifact `fx-watcher-apk`); pushing a `v*` tag publishes a release.
Release signing uses the `FX_KEYSTORE_B64` / `FX_KEYSTORE_PASSWORD` repository secrets; without them
the build is signed with a debug key. adb test hooks are documented in `DebugReceiver.java`.
