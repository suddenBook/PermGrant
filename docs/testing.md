# PermGrant Testing Guide

PermGrant uses a layered testing strategy built around deterministic **fakes over mocks**, Robolectric Compose UI checks with main-thread enforcement, and an optional strictly read-only live-device root audit test.

## Test Layers

| Layer | Location | Purpose | Command |
|---|---|---|---|
| **JVM Unit Tests** | `app/src/test/kotlin/io/github/suddenbook/permgrant/` | Tests all 8 stages, `AppOpSafetyClassifier` 3-tier rules & switch-alias traps, adaptive API 33/34/35–37 reflection, `BatchPermissionEngine`, and `PermGrantViewModel` using `FakeDeviceGateways`. | `./gradlew testDebugUnitTest` |
| **Robolectric Compose UI Tests** | `app/src/test/kotlin/io/github/suddenbook/permgrant/ui/PermGrantUiRobolectricTest.kt` | Verifies Control screen, Hazardous Ops warning dialog, and Report screen rendering and click semantics with `-Drobolectric.enforceViewMethodsCalledOnMainThread=true`. | `./gradlew testDebugUnitTest` |
| **Android Lint & R8 Release Build** | `:app` | Enforces zero Lint errors and validates surgical R8 keep rules for `PermGrantRootService`, AIDL stubs, and Kotlinx Serialization. | `./gradlew lintDebug assembleDebug assembleRelease` |
| **Instrumented & Live Root Audit** | `app/src/androidTest/kotlin/io/github/suddenbook/permgrant/` | Runs `MainActivitySmokeTest` (3-tab navigation) and `RootAuditLiveTest` (strictly `dryRun = true` read-only audit across all 9 SystemServer Binder services at `uid=0`; skips cleanly on non-rooted devices). | `./gradlew connectedDebugAndroidTest` |

## Live-Device Safety Note

`RootAuditLiveTest` sets `dryRun = true` so it **never** mutates permissions on a connected device. Before running `RootAuditLiveTest` on a rooted device, grant superuser access to `io.github.suddenbook.permgrant` in your root manager (Magisk, KernelSU, KernelSU-Next, or APatch); otherwise the test skips cleanly via `Assume.assumeTrue`.
