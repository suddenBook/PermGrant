## Summary

Describe the change and the problem it solves.

## Checklist

- [ ] Every modified or added Kotlin file in `app/src/` follows **One File, One Primary Function, One Responsibility**.
- [ ] Shared logic reuses existing `core/` or `root/binder/common/` utilities instead of duplicating code.
- [ ] Every public and internal function includes a KDoc header stating what it computes plus each input and output's shape and units.
- [ ] `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease` passes locally.
- [ ] No hardcoded device-specific user IDs or secrets were introduced.
