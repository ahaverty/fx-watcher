> ⚠️ **Read the whole [README](https://github.com/ahaverty/fx-watcher#readme) before relying on this
> app overnight.** Installing it is not enough. Android will quietly shut it down to save battery
> unless you follow the **Keep it running** steps, and if that happens **it won't alarm and won't
> tell you**.

1. Download **fx-watcher.apk** below on your Android phone and open it to install.
2. Open FX Watcher, accept the notice, and fix every line in its **Setup** list.
3. Follow **every** step in [Keep it running](https://github.com/ahaverty/fx-watcher#keep-it-running),
   for both FX Watcher **and CamAPS FX**.
4. Tap **Test alarm in 20 s**, lock the phone, and check it wakes you.

Unofficial and not a medical device: keep CamAPS FX's own alerts on.

**New in v3.17.0:** one glance status everywhere. The widget, the Calm watch face and the Calm number now use the same rules as the "Low coming" notes, so they never say Steady while a low is forecast: 6.0 and falling half a point a reading shows **Low in ~20 min**. The trend comes from the last 15 minutes of readings, never one jump. A fall with insulin still on board says **Falling, may go low** (silent), and a high says **High** instead of Steady. Colours follow the glucose band palette (low red, low side amber, in range green, high orange, very high purple). Home Assistant can pass on a server's own low forecast with `HA_GLANCE` (see the [guide](https://github.com/ahaverty/fx-watcher/blob/main/docs/home-assistant.md#9-a-glance-status-from-your-own-server)). No alarm, buzz or threshold changed. Update the Calm face and Calm number to 1.2.0 for the new colours and words.

**v3.16.1:** nudges clear themselves. The walking and Boost nudges leave the notification shade after 30 min, the bedtime and late home Ease-off ones after 2 h, so an old "Ease-off?" doesn't sit there for the rest of the day. A new nudge of the same kind replaces the old one, and switching Ease-off on clears the walking, late home and bedtime nudges. Home Assistant can set the time per nudge with a `timeout_s` extra (see the [guide](https://github.com/ahaverty/fx-watcher/blob/main/docs/home-assistant.md#8-nudges-from-home-assistant)). The duplicate bolus nudge and the alarms are unchanged.

**New in v3.16.0:** a duplicate bolus guard. When CamAPS's bolus calculator or Add meal box shows the same carbs as an entry FX Watcher saw in the last 15 min (within 25% or 5 g, 15 g or more), a card covers Deliver and Confirm: "You already entered 46 g at 15:56 (6.6 U delivered). CamAPS can take a few minutes to show it." Tap **Cancel** or **It's new food**; it never touches CamAPS. A one-line note shows when you open the calculator within 10 min of a bolus. On by default (Settings > Nudges).

**v3.15.0:** the first public release of everything in 3.14.0 to 3.14.3 below (the calm setup, Carbs for CamAPS with its widgets and plan runner, snack amounts, hypo treatments needing a second Confirm). Meal Log 0.16.1's **Run in CamAPS** needs this version.

**v3.14.3:** hypo treatments from the one-row widget and the three-dots menu need a second **Confirm** tap, because CamAPS records them the moment they are confirmed. On the widget, the purple **15 hypo** chip only arms; **Confirm** then shows at the far left and **Cancel** where the chip was, for six seconds, so a double tap can't log it. In the menu a separate Confirm bar appears under the hypo amounts. The widget frame no longer turns purple while low (purple is only the low chip and the word), and the other amounts read **bolus** so they aren't mistaken for treatments. Carbs for CamAPS now closes CamAPS's finished "Delivered X U of insulin." box itself instead of stopping on it.

**New in v3.14.2:** the carbs sheet's **Meal** tab is now called **Bolus** (it is the bolus calculator). A new last tab, **Meal**, records a **Meal or snack** through Add meal with no bolus; it is also at the bottom of the three-dots menu. The sheet shows up to six quick amounts.

**New in v3.14.1:** snack-sized bolus amounts. The three-dots menu has a **Bolus calculator** row (10 and 15 g, change it in **Settings > Carbs for CamAPS**), and your widget quick amounts can now be under 20 g. Amounts under 20 g are hidden from the menu and the one-row widget while you are low or heading low.

**New in v3.14.0:** the calm setup. **Early low warning**: a buzz and a no-sound notification ("Low coming, take 10 g") when glucose is on course to go under 3.9 in the next 20 to 25 minutes, in three levels chosen from your own Nightscout history, with a journal of whether each warning was followed by a low. **Treating mode**: you arm it, it quiets CamAPS's media-volume alerts for 20 minutes (10 to 30), FX Watcher's own urgent low buzzes instead of ringing, and it ends early and rings at full volume if glucose goes under 2.5 or is not higher after 15 minutes; pump alarms are never touched. **Calm view**: one word and a colour (steady, handled, check, low soon, treating), a silent notification with no glucose number, and a home-screen widget. **Watch server**: a read-only `127.0.0.1` state.json for a Garmin watch face. A new log shows how CamAPS alerts make their sound.

**New in v3.13.2:** an Add meal entry is no longer missed when CamAPS's "Delivered" popup comes up while you are on the Meal screen (entering a slow meal during the bolus countdown). FX Watcher now reads the dialog the Confirm tap belongs to, and logs it when a Confirm lands on a screen it doesn't know.

**New in v3.13.1:** a CamAPS update no longer looks like a new sensor. While CamAPS is reconnecting its Dexcom G7 page shows "---" for the serial, and FX Watcher used to log that as a sensor change.

**New in v3.13.0:** with **Share boluses with other apps** on, FX Watcher now also tells apps like Meal Log about CamAPS **Add meal** entries (hypo treatment, meal or snack, slowly absorbed) and about Boost or Ease-off being started, so a hypo treatment can be logged for you, a snack eaten without a bolus can be asked about, and a "start Ease-off" reminder closes itself. Details in the [README](https://github.com/ahaverty/fx-watcher#bolus-broadcast).

**v3.12.2:** a Boost or Ease-off started with **Now** is recorded the moment you tap Confirm, not only when FX Watcher next sees its countdown bar. Before, an Ease-off set at bedtime with the screen turned straight off stayed unknown until CamAPS was next opened, so reminders could still suggest Ease-off. If CamAPS never shows the bar within 5 minutes, FX Watcher takes the record back.

**v3.12.1:** the Bolus tab tap also works when CamAPS's tabs are only icons (it finds the middle tab of the three), and logs the tab names it saw. While Meal Log's plan is over CamAPS, FX Watcher tells it when an entry box (Carbohydrates, Glucose) is open, so the plan shrinks out of the keyboard's way.

**New in v3.12.0:** optional, off by default: **Settings > Connections > Open the Bolus tab when an app asks**. When Meal Log's "Open CamAPS with this plan" opens CamAPS, FX Watcher taps the Bolus tab once so the calculator is ready. It is the only tap FX Watcher ever makes in CamAPS (never numbers, never Deliver), and only within 20 s of the app asking. Needs the screen reader on.

**New in v3.11.0:** FX Watcher can tell other apps on the phone about each bolus (units, carbs, time), so a separate app can, for example, ask what you ate right after a meal bolus. Off until you turn on **Settings > Connections > Share boluses with other apps**, and only apps that ask for FX Watcher's bolus permission get it. How to listen for it is in the [README](https://github.com/ahaverty/fx-watcher#bolus-broadcast).

**v3.10.1:** opening CamAPS's **Dexcom G7** page now fills in the sensor's serial, pairing code and exact expiry.

**v3.10.0:** sensor changes get recorded. FX Watcher now logs a Dexcom G7 swap to Nightscout as Sensor Stop and Sensor Start, with the pairing code you typed, from CamAPS's own screens and the new sensor's Bluetooth pairing. The main screen shows when the sensor started and the old expiry clears. "Sensor expired", which CamAPS repeats every 5 minutes, is now recorded once.

**v3.9.0:** nudges, optional reminders with their own switches in Settings: a possible duplicate bolus, Boost after a slow meal, and a bedtime check for insulin on board. Only ever a notification, and no dose is suggested. With the screen reader on, CamAPS repeating its "Delivered" message no longer records a second bolus in Nightscout.

**v3.8.0:** faster ways to stop a ringing alarm. While an alarm rings and the phone is unlocked, a big card with **Silence 15 min** (plus Snooze and Open CamAPS where allowed) now sits over whatever app is open, so you don't have to find the notification. And swiping the alarm notification away, on the phone or a watch, now silences it like xDrip's swipe to snooze; before, Android 14+ let you swipe it away while it kept ringing. Urgent lows still come back after 15 min if you're still low. The card needs **Display over other apps** (already in Setup). FX Watcher can also update itself from now on: it checks for a new release every few hours and posts a quiet notification, and the main screen has **Check for update** / **Install** and **Releases** buttons. Android asks you to allow installs from FX Watcher the first time.

**v3.7.0:** fewer phone battery nags at night. The battery warning's Snooze button now snoozes just the battery alert for 60 min (before, it snoozed everything for 2 h, CamAPS alarms included), and replying "snooze" to it does the same. After one battery warning, a new one waits 60 min, so unplugging and replugging the charger doesn't set it off again. The under-15 % alarm ignores that gap but not a snooze. Both lengths are in Settings > Night and battery ("Battery alert gap", "Battery alert snooze length"); a gap of 0 turns it off.

**v3.6.1:** fewer false missed bolus alarms. If the pump's Bluetooth link drops while a bolus is being delivered, CamAPS can't confirm it and never shows "Delivered", even when the bolus went in. FX Watcher now buzzes once instead of ringing: "Pump link dropped during the 1.5 U delivery tapped at 14:00 (10 g), so CamAPS couldn't confirm it. Check the CamAPS graph." A bolus that wasn't tapped, or that went unconfirmed with the link up, still rings as before.

**v3.6:** insulin left in the pump. FX Watcher reads it from CamAPS's "Low / Very low level of insulin in reservoir" alert ("9.8 U of insulin left in reservoir") and from the home screen's (i) panel whenever you open it, and shows it under the status (orange below 20 U). With Nightscout it goes up as device status, so Nightscout's pump pill shows it; with Home Assistant, a `{type: reservoir}` webhook post. Every CamAPS message other than "Delivered" (low reservoir, "Unable to connect to your pump", sensor expiry and anything new) is also posted to Home Assistant as `{type: camaps_alert, kind, text}`, and goes to Nightscout with its kind. Android's empty group summaries over CamAPS's messages no longer fill the log. **Home Assistant users:** if your webhook automation uses a `default:` branch for CamAPS readings, change it to a branch with `{{ trigger.json.type is not defined }}` (see the [guide](https://github.com/ahaverty/fx-watcher/blob/main/docs/home-assistant.md#3-the-webhook-automation)), or the new messages overwrite the auto mode.

**v3.5:** quiet event, for the cinema, a wedding ceremony or a meeting. Tap **Quiet event** on the main screen, pick 1-3 hours or an end time, and FX Watcher first shows what will happen: media volume goes to 0 (CamAPS plays every alert except Urgent Low on the media volume), the phone goes on vibrate, and FX Watcher's own alarms and the missed bolus check buzz the phone and watch instead of ringing. It also lists what still makes sound whatever you do (CamAPS Urgent Low, FX Watcher's urgent low, the pump's own alarms, clock alarms, and Dexcom G7 or xDrip+ alerts if those apps are installed) and what stays silent but still shows or buzzes on a Garmin or other watch. At the end time the volume and ringer go back to how they were, unless you changed them meanwhile, and a notification says so. End it early from the app or the status notification. The bedtime volume raise waits until it is over.

**v3.4:** sensor expiry. When CamAPS warns "Sensor expires in less than 24 hours", FX Watcher shows when the sensor expires and when the 12 h grace period ends (the warning's time plus 24 h, within about 5 minutes). With Home Assistant it also sends a `{type: sensor_expiry, expires, grace_end}` webhook post, e.g. to add calendar events or a task.

**v3.3:** missed bolus check. If CamAPS's bolus calculator showed a bolus (carbs or units above 0) and no "Delivered" follows within 5 minutes, FX Watcher sounds an alarm-style notification: "Bolus not delivered? Calculator showed 46 g / 7.1 U at 12:32, no delivery seen", with Open CamAPS and "I didn't bolus (dismiss)". Any delivery clears it, whatever the amount, so changing the numbers before bolusing is fine. One alert per bolus; the time is in Settings (0 = off). Needs the optional screen reader. With Nightscout it also posts an Announcement, and with Home Assistant a webhook post.

Also in v3.3:
- **Faster alert once Deliver is tapped.** CamAPS's "Delivery will start in" countdown only appears after Deliver is tapped. When FX Watcher sees it and no delivery follows within 60 s plus 10 s per unit (Settings, 0 = off), it alerts "Deliver was tapped at 12:32 but no delivery was confirmed" instead of waiting the full 5 minutes. It works even when the same dose is entered twice within half an hour.
- **Delivery log.** Each countdown tick, the screen going off while a bolus waits, and how many seconds each delivery took after the countdown are logged, so a missed bolus can be traced.
- **Two logs you can copy.** Settings now has a log of FX Watcher itself and a second log, "What FX Watcher saw in CamAPS" (notifications, status, bolus calculator, countdown, deliveries, Boost/Ease-off). Each has Copy last few hours, Copy last 24 h, Copy all and Share; copies come oldest first with the app version and phone on top, ready to paste to a chat or a bug report.
- **Tidier Settings.** Fold-away groups with short labels and hints; the Setup checklist folds away once everything is granted; the app version shows under the status. Same options as before.

**New in v3.2:** bedtime media volume is raised again if you turn it down in the night (say, for a video in bed) and then put the phone down for 10 minutes, instead of staying low until morning. The app's log now keeps about two days instead of the last 80 lines. And slowly absorbed meals from CamAPS's chart: when it was entered, the slow amount and when CamAPS expects it absorbed, sent to Nightscout as a "CamAPS Slow meal" (without a carbs field, so carbs are never counted twice).

**New in v3.1:** basal from CamAPS's chart. Turn the phone sideways to CamAPS's chart and the optional screen reader reads the auto-mode basal line (every rate step on screen) and sends it to Nightscout as 5-minute Temp Basals, hours before Glooko has it. The chart is read from a screenshot that stays in memory and is dropped straight after; nothing is saved. Views it can't fully verify, or zoomed out past about 9 hours, are skipped. After updating, turn the screen reader off and on again in Accessibility settings so Android gives it the new screenshot permission.

**New in v3.0.3:** more reliable Nightscout records from the optional screen reader: a Boost or Ease-off can no longer be logged as cancelled (and then twice) when CamAPS redraws its home screen, a planned Boost is recorded once, a bolus read late is timed when it was delivered, and an updated CamAPS notification can't count as a second bolus.

**New in v3.0.2:** fixes a bolus being sent to Nightscout twice when CamAPS's "Delivered" message was still on screen after reopening CamAPS. Only matters if you use the optional Nightscout and screen reader features.

**New in v3.0:** optional extras, all off until you turn them on:
- **Bedtime media volume.** CamAPS plays most alerts on the media volume, so they're silent if media is turned down. FX Watcher can raise it when you go to bed (after your phone's sleep mode or a set time, once the phone has been put down for 10 min with nothing playing) and put it back in the morning. Fully adjustable, including per day of the week.
- **CamAPS screen reader (read-only).** Records Boost, Ease-off, meals, bolus deliveries and active insulin while you use CamAPS. It cannot tap or change anything.
- **Nightscout.** Sends those events to your Nightscout within a minute.
- Nightscout and the screen reader are set up inside the app (Settings and the Setup list).

See the [README](https://github.com/ahaverty/fx-watcher#optional-extras) for details.

**New in v2.6:** a CamAPS low alert no longer makes auto mode show as "Unknown". CamAPS shows the alert as a second notification next to its status one; FX Watcher now ignores it and keeps reading the status.
