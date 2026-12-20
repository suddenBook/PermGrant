# PermGrant

PermGrant is a root-only Android app that audits and batch-configures app permissions for every installed app, across every running user profile, in one run. It talks to SystemServer directly over Binder from a uid 0 process instead of forking `pm grant` and `cmd appops` thousands of times, and it reads every change back before counting it.

It needs Android 13 or newer (API 33 to 37) and root from a manager that libsu supports, such as Magisk, KernelSU or APatch.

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

The scope of a run is third-party apps, system apps, all running users or only the primary one, minus a searchable list of excluded packages.

## Safety model

- PermGrant never changes itself and never changes AppOps of core OS uids (below 10000). Persistent system processes only receive ops their manifest declares.
- An op is switched on by writing `MODE_ALLOWED` and nothing else. No intermediate mode is written, because the platform kills an app whose storage access is taken away even for a moment.
- Permissions fixed by the system or by device policy stay as they are. Ops whose mode follows a runtime permission are settled by granting the permission, never through AppOps.
- Ops that can disturb VPNs, audio focus, scoped storage or anti-fraud checks (`MOCK_LOCATION`, `ACTIVATE_VPN`, `LEGACY_STORAGE`, `PROJECT_MEDIA` and others) stay off until you confirm an explicit opt-in.
- Accessibility services are never enabled.
- The app has no network permission, no analytics and no background components. The root process ends when the app goes away.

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
