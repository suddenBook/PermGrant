# Security Policy

## Scope & Threat Model

PermGrant executes privileged `uid=0` Binder IPC inside an isolated `libsu` `RootService` process strictly when explicitly invoked by the device owner:

- No exported services, broadcast receivers, or `ContentProvider`s are exposed to third-party apps.
- No telemetry, analytics, or network requests are performed by the application.
- Inverted (`AUTO_REVOKE_PERMISSIONS_IF_UNUSED`), empty, deprecated, and test AppOps slots are hard-blocked from receiving `MODE_ALLOWED`.
- Stability- and security-sensitive AppOps (`LEGACY_STORAGE`, `NO_ISOLATED_STORAGE`, `MOCK_LOCATION`, `ACTIVATE_VPN`, `WRITE_SMS`, `PROJECT_MEDIA`, `COMPUTER_CONTROL`, etc.) are disabled by default behind an explicit confirmation dialog.
- Auto-enabling Accessibility Services is intentionally excluded.

## Reporting a Vulnerability

If you discover a privilege escalation bug, IPC exposure, or unintended OS-breaking permission mutation:

1. **Do not** open a public issue with exploit details before a fix is available.
2. Use GitHub's **Private Vulnerability Reporting** ("Report a vulnerability" under the repository's **Security** tab), or contact the maintainer directly.
3. Include your Android version, root manager, reproduction steps, and affected files.

We aim to acknowledge reports within 72 hours and publish a fix promptly.
