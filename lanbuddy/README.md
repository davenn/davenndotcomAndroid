# LAN Buddy

Turns the phone into the host for chat, and later games, where there is no
internet: a flight, an auditorium. People join the phone's hotspot, type
`lanbuddy.local:8080` in a browser and pick a nickname. They install nothing.

A native app in plain Java with no libraries. It has no page on davenn.com.

## Parts

- `HostService` keeps everything running with the screen off
- `MdnsResponder` answers for `lanbuddy.local`, however the hotspot address changes
- `WebServer` serves the page; `ChatRoom` runs the chat over WebSockets
- `Page` is what guests see. Everything it needs is inside it, since nothing can
  be loaded from the internet

## Status

Version 0.2 builds into a signed debug APK. Name lookup, nicknames, two-way chat
and reconnecting pass on a desktop. **It has not run on a phone yet.** The open
question is whether the name works over the Pixel's hotspot, so test that first.

The hotspot is open and the chat is not encrypted, on purpose for this test.
The app shows its numeric address as a backup if the name does not work.

## Later

- A kick button for the host
- Games as folders of web files that the app serves, with the game rules in the
  web code, so a new game needs no Android changes
- Syncing those games from davenn.com while online
- A travel router with a captive portal, so the page opens on joining

## Build

`gradlew assembleDebug`, or open the folder in Android Studio. Targets SDK 36;
37 would also need the `ACCESS_LOCAL_NETWORK` runtime permission.
