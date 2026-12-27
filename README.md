# PermGrant

PermGrant is a root-only Android app that audits and batch-configures app permissions for every installed app, across every running user profile, in one run. It talks to SystemServer directly over Binder from a uid 0 process instead of forking `pm grant` and `cmd appops` thousands of times, and it reads every change back before counting it.

It needs Android 13 or newer (API 33 to 37) and root from a manager that libsu supports, such as Magisk, KernelSU or APatch. Xiaomi's HyperOS and MIUI 14 are supported [experimentally](#hyperos-and-miui).

## What a run does

**Audit** is a strict dry run: it only reads, and reports what a grant would change. **Grant all** applies the enabled stages. Both end in a report that says, per user and per stage, what changed, what was already in place, what was skipped on purpose and what failed.

| Stage | Default | What it settles |
|---|---|---|
| Runtime permissions | on | Declared dangerous permissions, allowlisting of restricted ones, flags that block a grant |
| AppOps | on | Special access the manifest declares (all files, usage access, overlays, exact alarms and so on) and permission-less ops |
| Notifications | on | Notification posting for apps that declare it or target Android 12 and older |
| Notification and DND access | on | Notification listener services, Do Not Disturb access, sensitive notification access |
| Background data and execution | on | Unrestricted metered background data and the background run ops |
| Auto-revoke and hibernation | on | Exemption from "manage app if unused", waking hibernated apps |
| Restricted settings | on | Enhanced Confirmation Mode restrictions and the restricted-settings op |
| Battery allowlist | off | Doze allowlist and the power restriction exemption |
| HyperOS permissions | on | Xiaomi's own switches, such as opening windows from the background, lock screen, app list, shortcuts, hidden folders and real instead of blank data |
| Autostart | on | Starting at boot, for push messages and for jobs |
| Make grants last | on | A record of what is allowed as your own choice, which keeps HyperOS from taking it back |
| Notification display | on | Floating notifications, lock screen, badges and permanent notifications, sound and vibration |
| Network access | on | Wi-Fi and mobile data for apps that were cut off in the Security app |
| Battery saver: No restrictions | off | Exemption of third-party apps from being frozen in the background |

The last six stages exist only on HyperOS and MIUI, where the app shows them in a section of their own.

The scope of a run is third-party apps, system apps, all running users or only the primary one, minus a searchable list of excluded packages.

## Safety model

- PermGrant never changes itself and never changes AppOps of core OS uids (below 10000). The AppOps stage and the HyperOS permissions give persistent system processes only what their manifest declares; autostart on HyperOS covers them like any other app.
- An op is switched on by writing `MODE_ALLOWED` and nothing else. No intermediate mode is written, because the platform kills an app whose storage access is taken away even for a moment.
- Permissions fixed by the system or by device policy stay as they are. Ops whose mode follows a runtime permission are settled by granting the permission, never through AppOps. The one exception is HyperOS, where a limit it keeps behind a granted permission is lifted through AppOps.
- Ops that can disturb VPNs, audio focus, scoped storage or anti-fraud checks (`MOCK_LOCATION`, `ACTIVATE_VPN`, `LEGACY_STORAGE`, `PROJECT_MEDIA` and others) stay off until you confirm an explicit opt-in.
- By default the AppOps stage also lets apps read, change and delete your photos, videos and music without asking and, on Android 14 and newer, exempts them from being paused by screen time limits. If you do not want that, turn off "Include safe permission-less AppOps" before the first run or exclude the apps concerned, because PermGrant takes neither back.
- Accessibility services are never enabled.
- The app has no network permission, no analytics and no background components. The root process ends when the app goes away.

## HyperOS and MIUI

Support for MIUI 14 and HyperOS 1 to 4, on Android 13 to 17 and on China and international builds, is experimental. It was built from Xiaomi's firmware and has not been tried on a device yet.

HyperOS adds up to 55 switches of its own that Android does not list, freezes apps in the background, and filters notifications and network access per app. It also takes back what is not on record as your own choice, after every update of an app or of the system and, up to Android 15, at every restart and often within a day. On China builds that includes Android's runtime permissions. The switches for the app list, hidden folders and blank data exist on China builds only. The six stages deal with all this, so that **Grant all** means the same as on other devices. Freezing is lifted only by the last one, which is off by default. The stages also lift limits that were set by hand, such as blank instead of real data, approximate location, hidden camera and chat folders, blocked app launches, notifications kept from floating or off the lock screen, and apps cut off from the network. Exclude the apps you want to keep limited.

Two switches below the stages are on by default and can be turned off on their own. One covers messages with verification codes, MMS, which can cost money, and the advertising ID; the other covers the sound and vibration of notifications and, up to Android 15, their light.

Please report how it went, good or bad, in an [issue](https://github.com/suddenBook/PermGrant/issues). Most useful are the report of a **Grant all** and that of an **Audit** a day later, after a restart and after a few apps have been updated, because it shows what lasted. Add the phone model; the report itself names the HyperOS version and whether it is a China or an international build. It names apps only where something went wrong.

Known limits:

- China builds of HyperOS 1 to 3 turn autostart off again for apps you have not opened in the last 30 days, or never.
- Xiaomi's servers can override single settings, and clearing the data of an app removes its records.
- A second space is covered only while it runs. After a restart, and about a day after you last used it, it does not run until you open it. The report names the users it covered.
- The start of a second space takes back what dual apps were allowed, on Android 14 and 15 every time and from Android 16 on after a system update. Run PermGrant again.
- An app that shares its uid with an excluded one gets no record, because the record would reach the excluded app too. HyperOS then takes back what the app was allowed. The report counts such apps as `SHARED_UID_OUT_OF_SCOPE`.
- Apps you have hidden in the Security app keep their notifications off while "Hide notifications" is on there, and so do their dual apps. HyperOS would remove the first one and switch them off again, so they are left alone and counted as `NOTIFICATIONS_HIDDEN` in the report.
- On China builds, notification channels that an app creates later start filtered. Run PermGrant again.
- On China builds with Android 14 or 15, the Wi-Fi and Bluetooth switches of apps built for older Android versions return to "ask" at every restart.
- HyperOS keeps only apps with "No restrictions" on the Doze allowlist for good, and takes an app with an active VPN off it either way.
- On one phone model for China (codename amethyst), a network block ordered by the authorities looks like any other. It is lifted as well and may return.
- Allowing motion sensors also lets adverts react to a shake of the phone, and allowing floating notifications also allows those of advertising channels.
- Left alone on purpose: "Independent storage", because the app would lose sight of files it saved there; hiding a screen from screen sharing; AI agents that control other apps; roaming; notification importance that was lowered by hand; locking apps in recents; and Sleep mode, which can switch the network off at night.

## Install

Download the APK from [Releases](https://github.com/suddenBook/PermGrant/releases), install it, and grant it superuser access in your root manager. Every push to `main` publishes a signed build together with its `SHA256SUMS`.

Releases are signed with the certificate whose SHA-256 digest is `e905e01c42c36942af5ccf25afb8a77a334258a67e7cce9434c1c2c36159e32f`; `apksigner verify --print-certs` shows it.

## Build

You need the Android SDK with platform 37.2. The Gradle wrapper picks a Java 17 runtime by itself.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

`assembleRelease` signs the APK when `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` are set in the environment. `-Ppermgrant.versionCode` and `-Ppermgrant.versionName` set the version; releases use the commit count.

Debug builds carry a dry-run entry point that audits a device from a root shell without a root manager, which is how the engine is checked on emulators:

```bash
adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/permgrant.apk
adb shell CLASSPATH=/data/local/tmp/permgrant.apk app_process / io.github.suddenbook.permgrant.debug.DryRunCli
```

## Design

The UI process is unprivileged. A libsu `RootService` runs as uid 0, makes every SystemServer call and answers through pipes, so no result is limited by the size of a Binder transaction. The connection belongs to the app process, not to a screen, so leaving the screen does not cut a run short.

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). The interface icons are [Material Symbols](https://github.com/google/material-design-icons) by Google, used under the Apache License 2.0.
