# Termux Manager

An Android app to manage [Termux](https://termux.dev): sessions, packages, scripts and processes.
Written in Kotlin with Jetpack Compose and Material 3 Expressive.

- **Sessions**: create, open, rename, watch, type into and end tmux sessions. See the tabs open in Termux and what runs in them, and end them.
- **Packages**: search, install, remove and upgrade. Changes run in a Termux tab, so you see them and confirm there.
- **Scripts**: save commands and run them with one tap, in a tab, in tmux, or quietly with the output shown in the app.
- **Monitor**: CPU used by Termux, phone memory, storage, and all Termux processes, with stop and force stop.
- **Session timer**: closes Termux after 15 minutes to 2 hours without activity, to save battery. It can wait for running work. Off by default.
- **Themes**: your wallpaper colours, or the four palettes from Tunebox.

## Install

1. Install Termux from F-Droid or [GitHub](https://github.com/termux/termux-app#installation), version 0.109 or newer, and open it once.
2. Download `TermuxManager.apk` from the [latest release](../../releases/latest) and open it. Needs Android 8 or newer.
3. Open Termux Manager and allow access to Termux.
4. The app shows a command that lets other apps use Termux. Copy it, paste it into Termux and press Enter.

Install Termux before Termux Manager: Android only offers the permission if Termux is already there.

Step 4 sets `allow-external-apps = true`. From then on, any app you grant "Run commands in Termux environment" can run commands in Termux, so only allow apps you trust.

## Limits

- Tabs opened by hand in Termux can be listed and ended, not renamed or brought to the front. Termux has no way for other apps to do that. tmux sessions have full control.
- The session timer starts with bash and zsh tabs. It closes tabs and tmux sessions; background services such as `sshd` may keep running.
- Android hides the phone's total CPU load from apps, so the monitor shows what Termux uses.

## Build

Needs JDK 21 and Android SDK 37.1.

```bash
./gradlew testDebugUnitTest assembleRelease
```

On Termux itself, put this in `~/.gradle/gradle.properties` first:

```
android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2
```

Local builds are signed with your debug key and cannot install over a release from GitHub. Uninstall one before installing the other.

GitHub Actions tests every push, tries the app with a real Termux on an emulator, and publishes the APK as a release.

## Looking for Tunebox?

This repository used to hold Tunebox, a YouTube Music client for the terminal. It is kept on the [`tunebox-python`](../../tree/tunebox-python) branch.

## License

GPL-3.0, see [LICENSE](LICENSE). Icons are Google's Material Symbols (Apache 2.0).
