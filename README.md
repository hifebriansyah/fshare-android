# fshare for Android

The native Android app of [fshare](https://github.com/hifebriansyah/fshare-web) (project `../fshare-web`): share files between devices, at home and from anywhere.
Kotlin and Jetpack Compose, no WebView; Android 8.0 (API 26) and later.

## What it does

- **Shared** and **My files**: the shared files need no login at home. My files are only for your account.
  Files go to the one that is open, also what other apps share.
- The same history as the web page: the newest file at the bottom, grouped by day, this phone's own files on the right. Search by name, in all folders. The list
  refreshes every 5 seconds while the app is open.
- **Send**: choose files in the app, take a photo with the camera button, or use Share in any other app. Shared text is sent as a text file. Uploads go one at a time, show their progress,
  can be cancelled, and go on when the app is left.
- A photo from the camera button is only sent, not kept in the phone's gallery. fshare uses the phone's own camera app, so it needs no camera permission.
- **Look**: pictures (pinch or tap twice to zoom), video, audio, PDF and text (the first 256 KB).
- **Download** saves to the phone's Downloads folder, also after the app is closed.
- **Folders**: make, rename and remove them, and move files into them. A folder itself cannot be moved.
- **Trash**: what you remove can be put back for 30 days.
- **Recordings**: what is said is shown as text under the player. The server writes it down the first time, which takes about four times as long as
  the recording, and keeps it.
- **People** in My files: the faces that the server found in the photos. Tap somebody to see their photos and to give them a name.
- **Photo sync** copies photos and videos from the camera (`DCIM/Camera`), screenshots and voice recordings to My files, by month (`Photos/2026-12`, `Recordings/2026-12`): the old
  ones and each new one. Only on Wi-Fi, also when the app is closed. What the server has already is not sent again. Pictures of
  other apps (WhatsApp, Instagram, downloads), screen recordings and recordings of phone calls are left out. It is a copy, one way: nothing is ever deleted, not on the phone and not on the server.

## Local and Tunnel

The switch at the top chooses how the app reaches the server. Both show the same files, and one login is good for both.

- **Local**: the address on the home network. Faster, and the shared files need no login.
- **Tunnel**: `https://fshare.situs.id`, from anywhere. Everything needs a login. Files over 50 MB go in parts, because Cloudflare takes at most 100 MB
  in one request.

The login opens the browser: Google, then "Continue", and back to the app. There are no passwords. It needs internet, also at home. Accounts are
made on the server (see the README of the website).

## Server address

This is the address for Local. It starts with `mf-asus.local:3004`. Tap "fshare" at the top to change it. Names that end in `.local` do not work on every phone (older versions
of Android and some networks do not look them up): use the computer's IP address then. Without a port, 3004 is used.

The connection at home is plain HTTP, like the web page, and anyone on the network can read and remove the shared files. Use it on a trusted network only.
The login is kept in the app's own storage, left out of Android's backup, and forgotten when this address changes.

## Build

Needs JDK 17 and the Android SDK with platform 36 (`ANDROID_HOME`).

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew testDebugUnitTest lintDebug assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release APK is signed with this machine's debug key, which is fine for installing it by hand.

To try it without touching the real files, run the server on this computer with another home folder, and give the emulator the address `10.0.2.2`:

```bash
cd ../fshare-web && cargo build && HOME=/tmp/fshare-test ./target/debug/fshare
```

## Files

| File | What it is |
|---|---|
| `Files.kt` | A shared file, the history by day, names, sizes and addresses |
| `Api.kt` | The server's API |
| `Uploads.kt` | The queue, and the service that keeps it going |
| `Camera.kt` | Where the camera app puts a photo that is sent |
| `Sync.kt` | Photo sync: what is new, and the jobs that send it |
| `FshareViewModel.kt` | The list, what other apps share, downloads |
| `SignIn.kt` | The login through the browser |
| `Settings.kt` | The server's address, the login, and which files this phone sent |
| `ui/App.kt`, `ui/Viewer.kt` | The history and the login, and a file over the whole screen |
| `ui/Pictures.kt`, `ui/Wallpaper.kt`, `ui/Theme.kt` | Small pictures, the doodles behind the history, colours |
| `tools/make_icons.py` | Writes the icons ([Lucide](https://lucide.dev), ISC License) and the logo as vector drawables |
