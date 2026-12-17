<p align="center">
  <img src="icon.png" alt="installer" width="120">
</p>

<h1 align="center">installer</h1>

<p align="center">A tiny app that installs APKs. Nothing more, nothing less.</p>

---

## What it is

I wanted to press Enter on an `.apk` in [yazi](https://github.com/sxyazi/yazi) and get the normal Android
install prompt, without a big app in the way. So this is that: no screens, no menus, no ads, no
dependencies. It opens, hands the file to Android's own installer, and gets out of the way.

You see the same "Install" and "Installing…" screens you already know. `installer` just gets you there faster.

## Using it

1. Install the app and open it once. It will send you to two settings pages:
   - **Install unknown apps**: allow it
   - **All files access**: allow it
2. After that, open any `.apk` with **installer** (from a file manager, or from yazi, see below) and tap **Install**.

Tapping the app icon later just opens its App info page, handy for checking permissions.

## With yazi (Termux)

Add an opener to `~/.config/yazi/yazi.toml`:

```toml
[opener]
installer = [
  { run = 'f=$(readlink -f %s1); e=$(echo "$f" | sed "s/%/%25/g; s/ /%20/g; s/#/%23/g"); case "$f" in /storage/*|/sdcard/*) am start -a android.intent.action.VIEW -n com.nejuni.installer/.MainActivity -d "file://$e" -t "application/vnd.android.package-archive" >/dev/null 2>&1 ;; *) termux-open %s1 ;; esac', desc = "Install with installer", for = "android", orphan = true },
]

[open]
prepend_rules = [
  { url = "*.apk", use = [ "installer", "reveal" ] },
]
```

Files in shared storage open directly. Files inside Termux's own home folder go through `termux-open` instead,
because other apps can't read that folder.

## How it works

- `installer` receives the APK, serves it to the system package installer through a small built-in file provider, and waits.
- When you finish (or cancel), it closes itself, so Back takes you straight to where you were.
- If an app shares the file in a way that can't be passed on, it makes a temporary copy in its cache and deletes it afterwards.

## Details

- Package: `com.nejuni.installer`
- Android 11 or newer
- Pure Java, no AndroidX, no Kotlin runtime, so the APK is tiny and uses almost no memory
- Permissions: `REQUEST_INSTALL_PACKAGES` and `MANAGE_EXTERNAL_STORAGE`, nothing else (no internet)

## Building

Push to GitHub and the included workflow builds a signed APK (it uses your `KEYSTORE_*` secrets if you set
them, otherwise the debug key). Tag a release like `v1.0.0` to publish it on the Releases page.

To build locally you need JDK 17, Android SDK 36 and Gradle 9.8:

```
gradle :app:assembleRelease
```
