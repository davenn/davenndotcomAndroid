# davenn.com Android apps

Android versions of the apps on [davenn.com](https://davenn.com), one folder per
app. All but Wi-Fi Chat are Trusted Web Activities made with
[Bubblewrap](https://github.com/GoogleChromeLabs/bubblewrap): each is a small Android
app that opens the live page full screen. The apps themselves live in
[davenndotcom](https://github.com/davenn/davenndotcom).

| Folder | Page | Package ID | Status |
|---|---|---|---|
| `cribbage/` | `/cribbage.html` | `com.davenn.cribbage` | Generated, not on Play yet |
| `wifichat/` | none, see below | `com.davenn.wifichat` | Hand-written, not on Play |

A package ID can never change once the app is on Google Play.

## Wi-Fi Chat

A native app for chatting with no internet, such as on a plane. One Android
phone runs a hotspot and this app. Everyone else, iPhones included, joins the
hotspot and opens the address the app shows in a browser. Nothing to install
or scan.

- `ChatServer.java` is the whole chat: a small web server with no Android in
  it, so it can be run and tested on a desktop JVM. Its comments describe the
  endpoints.
- `assets/chat.html` is the page everyone sees. It is served over plain http
  from an address, so nothing in it may need a secure page (service workers,
  wake lock, clipboard).
- `ChatService.java` keeps the server running while the phone is locked.
- `MainActivity.java` shows the address, with the same page below it.

Messages are only in memory and are gone when the app stops. The hotspot's
password is what keeps strangers out; traffic is not otherwise encrypted.

Build with `./gradlew assembleDebug` in `wifichat/`. The Bubblewrap steps below
do not apply to it.

## When to rebuild

Changes to a page reach the Android app on their own. Rebuild only for the
icon, name, start URL, notification support, or a new Play target SDK
requirement.

## Add an app

The page's manifest must be live first, with 512x512 PNG icons, because
Bubblewrap downloads both from the site.

```
npm install -g @bubblewrap/cli
mkdir cribbage
cd cribbage
bubblewrap init --manifest https://davenn.com/manifest-cribbage.json
bubblewrap build
```

When `init` asks where to keep the signing key, give a path **outside this
repo**. Commit the generated project, including `twa-manifest.json`.

## Release an update

1. In the app's folder, edit `twa-manifest.json`.
2. Run `bubblewrap update`, which regenerates the project and raises the version.
3. Run `bubblewrap build`.
4. Upload `app-release-bundle.aab` in Play Console.

## Known problems on Windows

- **Setup quits after "Decompressing", with no error.** Bubblewrap's unzip
  library fails on Node 24.16.0. Node 24.18.0 works.
- **"Could not reserve enough space for object heap".** Bubblewrap installs a
  32-bit JDK, which cannot start with its default 1536 MB. Set
  `org.gradle.jvmargs=-Xmx1024m` in the app's `gradle.properties`, and again
  after `bubblewrap update`, which rewrites that file.
- **"'gradlew.bat' is not recognized".** The Claude desktop app's terminal sets
  `NoDefaultCurrentDirectoryInExePath`. Build from a normal PowerShell window,
  or run `Remove-Item Env:NoDefaultCurrentDirectoryInExePath` first.

## Signing keys

This repo is public. Never commit a keystore or a password. Back both up
somewhere safe.

## Link the app to the site

Without this, the app shows a browser address bar. In the davenndotcom repo,
`.well-known/assetlinks.json` needs an entry for each package ID with two
SHA-256 fingerprints: the upload key's, and the Play app signing key's from
Play Console. One file covers every app.
