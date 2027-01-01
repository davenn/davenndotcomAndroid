# Glucose Buddy

Shows the newest glucose reading and its trend on the phone and in Android Auto.
A proof of concept: one reading, no alerts, no history. A native app in plain
Java with no libraries.

**This is not an alarm.** Keep Dexcom's own alerts turned on.

Readings come from davenn.com's `bg_embed`, checked every minute while the phone
screen or the car is showing the app. The phone holds only the read token, typed
in once, and sends it in the `X-BG-Token` header. It is never in this repo.

It ages a reading like Garmin-Glucose does:

- under 15 minutes: red low, green in range, yellow high (70 and 180)
- 15 to 60 minutes: grey, labelled `OLD`, no arrow
- an hour or more: `---`

## See it in the car

1. Open the app, paste the read token, tap **Save and check**.
2. In the phone's Settings, open Android Auto. Tap **Version** until it offers
   developer settings.
3. In the three-dot menu, open **Developer settings** and turn on **Unknown sources**.
4. Check that Glucose Buddy is ticked under **Customize launcher**, then
   connect to the car and open it.

## Why it says it is a media app

Android Auto's Unknown sources setting covers media, messaging and parked apps.
It does **not** cover apps made with Google's car templates: in a real car those
must come from Google Play, though an internal test track is enough. So this
version poses as a media app whose only item is the reading. It plays nothing
and never asks for audio focus. Play on the car screen means "check again".

That is fine for personal use and would not pass Play review. The proper version
is a template app on an internal test track.

## Parts

- `Reading` reads the reply and decides what to show. Tested by `test/run.sh`
- `Api` fetches it and keeps the last one
- `CarService` is what the car sees. Only Android Auto may connect to it
- `MainActivity` is the phone screen

## Status

The reading logic passes its tests. **It has not run on a phone or in a car yet.**
