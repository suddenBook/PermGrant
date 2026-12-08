# Security Policy

## Scope & Threat Model

PermGrant executes privileged `uid=0` Binder IPC inside an isolated `libsu` `RootService` process strictly when explicitly invoked by the device owner:

- No exported services, broadcast receivers, or `ContentProvider`s are exposed to third-party apps.
- No telemetry, analytics, or network requests are performed by the application.
- PermGrant automatically excludes itself from all batch runs so storage or permission changes can never terminate its own UI or RootService IPC process mid-run.
- Permission-backed special AppOps (such as `MANAGE_EXTERNAL_STORAGE`, `SYSTEM_ALERT_WINDOW`, `WRITE_SETTINGS`, `GET_USAGE_STATS`, and `ACCESS_HID`) are strictly restricted to packages that declare the corresponding permission in their manifest, and undeclared/hazardous permission-less AppOps are never applied to core OS UIDs (`< 10000`) or `FLAG_PERSISTENT` processes (such as `networkstack`, `systemui`, or `phone`).
- Inverted (`AUTO_REVOKE_PERMISSIONS_IF_UNUSED`), empty, deprecated, and test AppOps slots are hard-blocked from receiving `MODE_ALLOWED`.
- Stability- and security-sensitive AppOps (`LEGACY_STORAGE`, `NO_ISOLATED_STORAGE`, `MOCK_LOCATION`, `ACTIVATE_VPN`, `WRITE_SMS`, `PROJECT_MEDIA`, `COMPUTER_CONTROL`, etc.) are disabled by default behind an explicit confirmation dialog.
- Auto-enabling Accessibility Services is intentionally excluded.

## Reporting a Vulnerability

If you discover a privilege escalation bug, IPC exposure, or unintended OS-breaking permission mutation:

1. **Do not** open a public issue with exploit details before a fix is available.
2. Use GitHub's **Private Vulnerability Reporting** ("Report a vulnerability" under the repository's **Security** tab), or contact the maintainer directly.
3. Include your Android version, root manager, reproduction steps, and affected files.

We aim to acknowledge reports within 72 hours and publish a fix promptly.
