# PermGrant

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**PermGrant** (`io.github.suddenbook.permgrant`) is an OEM-agnostic, root-powered Android application (`Android 13–17+`, API `33–37+`) that audits and batch-configures app permissions across every active Android user profile in a single run via direct SystemServer Binder IPC.

Instead of forking thousands of fragile shell commands (`pm grant`, `cmd appops set`), PermGrant executes inside a privileged `uid=0` `libsu` `RootService` with `AndroidHiddenApiBypass` and cross-version adaptive reflection, then flushes AppOps to disk (`cmd appops write-settings`) so changes survive reboots.

## Features

- **Read-only Audit (Dry Run)**: Inspect exact pending counts per stage and per user before modifying anything on your device.
- **One-Tap Batch Execution**: Configure up to **8 modular, individually toggleable Binder stages** across primary, Work Profile, Private Space, and OEM dual-app user profiles.
- **Direct SystemServer Binder IPC**: Binds `package`, `permissionmgr`, `appops`, `notification`, `contextual_mode` (Android 17+ Zen/DND), `app_hibernation`, `ecm_enhanced_confirmation` (Android 15+), `netpolicy`, `deviceidle`, and `user` directly from `uid=0`.
- **Three-Tier AppOps Safety Model & Process Guards**:
  - **Automatic Process Protection**: PermGrant always skips itself to prevent mid-run self-SIGKILL (`MANAGE_EXTERNAL_STORAGE changed.`), and never applies undeclared or hazardous AppOps to core OS UIDs (`< 10000`, such as `networkstack`, `phone`, `system`) or `FLAG_PERSISTENT` processes.
  - **Hard-blocked (never set `MODE_ALLOWED`)**: Inverted op `AUTO_REVOKE_PERMISSIONS_IF_UNUSED` (handled as `MODE_IGNORED` in Stage 6), empty/deprecated slots, and framework test slots.
  - **Declared Special + Safe Permission-less (ON by default)**: Manifest-declared permission-backed special AppOps (All Files Access `MANAGE_EXTERNAL_STORAGE`, Usage Data Access `GET_USAGE_STATS`, Draw Over Apps, Write Settings, Install Unknown Apps, Exact Alarms, Full-Screen Intent, Manage Media, etc. — strictly scoped to declaring packages), stale normal/runtime op resets, dedicated-UID conflict recovery, plus safe permission-less ops (`QUERY_ALL_PACKAGES`, `WRITE_MEDIA_*`, `SYSTEM_EXEMPT_FROM_SUSPENSION`, etc.) for non-persistent app UIDs.
  - **Hazardous / System-Altering Override (OFF by default, confirmation dialog required)**: Opt-in guardrail for permission-less ops that can affect anti-fraud checks, active VPNs, audio focus, or scoped storage (`LEGACY_STORAGE`, `NO_ISOLATED_STORAGE`, `MOCK_LOCATION`, `ACTIVATE_VPN`, `ACTIVATE_PLATFORM_VPN`, `WRITE_SMS` / switch-alias `WRITE_ICC_SMS`, `TAKE_AUDIO_FOCUS`, `CONTROL_AUDIO*`, `PROJECT_MEDIA`, `READ_DEVICE_IDENTIFIERS`, `COMPUTER_CONTROL`, `START_ACTIVITIES_ON_LOGIN_SCREEN`, `READ_OTP_SMS`, `READ/WRITE_RESTRICTED_MESSAGES`) — scoped strictly to non-persistent app UIDs.
- **Searchable Per-Package Exclusions**: Skip specific third-party or system packages across all runs (persisted with Jetpack DataStore).
- **Structured Shareable Reports**: Per-user and per-stage breakdowns with exact counts and diagnostic error samples, ready to copy or share.
- **Google Material 3 Edge-to-Edge UI**: Jetpack Compose + Navigation 3 with Android 13+ dynamic color support and zero background receivers or services when closed.

## Eight Modular Stages

| # | Stage | Default | SystemServer Binder Mechanism |
|---:|---|---|---|
| 1 | **Runtime permissions** | ON | `IPermissionManager` (`grantRuntimePermission`, restricted allowlisting, blocking-flag cleanup, foreground-before-background ordering) |
| 2 | **AppOps** | ON | Dynamic `AppOpsManager` op discovery + `IAppOpsService` (`setMode` + dedicated-UID `setUidMode` conflict recovery) |
| 3 | **Notifications** | ON | `INotificationManager.setNotificationsEnabledForPackage` + `OP_POST_NOTIFICATION` (skips non-declaring SDK 33+ packages cleanly) |
| 4 | **Notification & DND access** | ON | `INotificationManager.setNotificationListenerAccessGrantedForUser` (installed `NotificationListenerService` components) + DND policy access (`IContextualModeManager` on Android 17+, `INotificationManager` on Android 13–16) + `RECEIVE_SENSITIVE_NOTIFICATIONS` |
| 5 | **Background data & execution** | ON | `INetworkPolicyManager` (`POLICY_ALLOW_METERED_BACKGROUND`, clearing `POLICY_REJECT_METERED_BACKGROUND` on app UIDs) + `RUN_IN_BACKGROUND` / `RUN_ANY_IN_BACKGROUND` |
| 6 | **Auto-revoke & hibernation** | ON | `IPermissionManager.setAutoRevokeExempted` + `AUTO_REVOKE_PERMISSIONS_IF_UNUSED = MODE_IGNORED` fallback + `IAppHibernationService` un-hibernation + `SYSTEM_EXEMPT_FROM_HIBERNATION` |
| 7 | **Restricted settings & ECM** | ON | Android 15+ `IEnhancedConfirmationManager.clearRestriction` + `OP_ACCESS_RESTRICTED_SETTINGS` (graceful API 33–34 fallback) |
| 8 | **Battery / Doze whitelist** | OFF | `IDeviceIdleController.addPowerSaveWhitelistApps` + `SYSTEM_EXEMPT_FROM_POWER_RESTRICTIONS` |

*(Auto-enabling Accessibility Services is intentionally excluded because enabling arbitrary accessibility services can immediately interfere with touch input.)*

## Requirements

- **Android 13 or higher** (`minSdk = 33`, tested up to Android 17 / API 37).
- **Root access** managed by **Magisk**, **KernelSU**, **KernelSU-Next**, or **APatch**.

## Building from Source

Requires **JDK 21** (targeting JVM 17 bytecode) and an Android SDK with API `37.2` platform installed.

```bash
# Run local unit tests and Robolectric Compose UI tests
./gradlew testDebugUnitTest

# Run Android Lint
./gradlew lintDebug

# Build debug and R8-minified release APKs
./gradlew assembleDebug assembleRelease

# Override versionCode / versionName manually
./gradlew assembleRelease -Ppermgrant.versionCode=42 -Ppermgrant.versionName=1.2.3
```

See [docs/testing.md](docs/testing.md) for the full unit, Robolectric, and live-device testing guide.

## Automated GitHub Releases

Pushing a tag matching `v*` (for example `v1.0.0`) or triggering `.github/workflows/release.yml` manually:

1. Runs `testDebugUnitTest` and `lintDebug`.
2. Rotates `versionCode` monotonically using `github.run_number` (overridable on manual dispatch).
3. Signs the release APK automatically if these repository secrets are configured (falling back to an unsigned release APK when unset):
   - `KEYSTORE_BASE64` — Base64-encoded `.jks` keystore file
   - `KEYSTORE_PASSWORD` — Keystore password
   - `KEY_ALIAS` — Signing key alias
   - `KEY_PASSWORD` — Signing key password
4. Publishes the APK and `SHA256SUMS.txt` to GitHub Releases.

## Architecture Principles

- **Two-process isolation**: The Compose UI process stays completely unprivileged; all root SystemServer Binder calls occur inside `PermGrantRootService` (`uid=0`) behind AIDL IPC.
- **One File, One Primary Function, One Responsibility**: Every Kotlin file in `app/src/` encapsulates one atomic responsibility, reuses shared primitives in `core/` and `root/binder/common/`, and documents function inputs and outputs with explicit shape and units.

## License

PermGrant is free software licensed under the **GNU General Public License v3.0 or later**. See [LICENSE](LICENSE) for full terms.
