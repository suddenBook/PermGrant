# Contributing to PermGrant

Thank you for contributing to PermGrant! Please follow these engineering conventions so the codebase stays modular, auditable, and safe across Android versions.

## Engineering Standards

1. **One File, One Primary Function, One Responsibility**
   - Keep every Kotlin file in `app/src/` atomic and focused on a single primary class, interface, stage, gateway, composable component, or helper function.
   - Avoid multi-purpose `Utils.kt` or kitchen-sink files.
2. **Reuse Instead of Rebuild**
   - Before adding new reflection, UID, scope-filtering, or AppOps logic, check `io.github.suddenbook.permgrant.core` and `io.github.suddenbook.permgrant.root.binder.common`.
   - Extract repeated behavior across stages or screens into single-purpose reusable modules.
3. **Structured Function KDoc Headers**
   - Every public and internal function opens with a KDoc comment containing:
     - One concise line stating what the function computes or performs.
     - `@param` entries specifying each input's **shape** and **units**.
     - `@return` specifying the output's **shape** and **units**.
4. **Cross-Version Resilience (API 33–37+)**
   - Never hardcode numeric AppOp codes when dynamic lookup via `AppOpsManager.opToName` / `StageExecutionContext.findOpCodeByName` is available.
   - Never hardcode device-specific user IDs or single-API hidden method signatures; adapt via `ReflectionMethodResolver`.
5. **Pure English**
   - Keep all code, comments, UI copy, commit messages, and documentation in clear, plain English.

## Local Verification Before Opening a Pull Request

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

All unit tests, Robolectric Compose UI tests, Android Lint checks, and debug/release R8 builds must pass cleanly.

## Commit Hygiene

Use concise conventional commits grouped by logical block (for example `feat(engine): ...`, `fix(binder): ...`, `test: ...`, `docs: ...`).
