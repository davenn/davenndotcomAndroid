# davenn.com Android apps

Android versions of the apps on [davenn.com](https://davenn.com), one folder per
app. Except where noted, each is a Trusted Web Activity made with
[Bubblewrap](https://github.com/GoogleChromeLabs/bubblewrap): a small Android
app that opens the live page full screen. The apps themselves live in
[davenndotcom](https://github.com/davenn/davenndotcom).

| Folder | Page | Package ID | Status |
|---|---|---|---|
| `cribbage/` | `/cribbage.html` | `com.davenn.cribbage` | Generated, not on Play yet |
| `travelbuddy/` | `/travelbuddy.html` | `com.davenn.travelbuddy` | Native app, not a Trusted Web Activity; see [its README](travelbuddy/README.md) |
| `lanbuddy/` | none, it works offline | `com.davenn.lanbuddy` | Native app, not tested on a phone yet; see [its README](lanbuddy/README.md) |
| `glucosebuddy/` | reads `glucose.html`'s data | `com.davenn.glucosebuddy` | Native app for Android Auto, not tested on a phone yet; see [its README](glucosebuddy/README.md) |

A package ID can never change once the app is on Google Play.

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

## Release a native app

For `travelbuddy/`, `lanbuddy/` and `glucosebuddy/`, which are not on Play. **Merging to `main`
is the release.** GitHub builds, signs and publishes whichever app changed, and
numbers it (0.2.7, 0.2.8). Changing only a `.md` file releases nothing. A push to
any other branch builds the app as a check.

To release without a change, use **Actions > Android apps > Run workflow**. For
a bigger step, such as 0.3, edit `versionName` in the app's `app/build.gradle`.

Once only: in **Settings > Secrets and variables > Actions**, add a repository
secret named `SIGNING_KEY` holding the keystore file as base64. Until then apps
are built but not released. All of them must always be signed with this key, or
phones refuse the update.

To get updates on a phone, add this repo to
[Obtainium](https://github.com/ImranR98/Obtainium) once per app, filter release
titles by `Travel Buddy`, `LAN Buddy` or `Glucose Buddy`, and turn on falling back to older
releases.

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
