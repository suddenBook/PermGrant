# PermGrant

Grant permissions to all your apps in one go. PermGrant is for **rooted** Android phones.

## You need

- Android 13 to 17
- Root (Magisk, KernelSU, APatch or similar)

Support for Xiaomi's HyperOS and MIUI 14 is experimental and has not been tried on a device yet.

## How to use

1. Download the APK from [Releases](https://github.com/suddenBook/PermGrant/releases) and install it.
2. Allow superuser access in your root manager.
3. In **Exclusions**, pick the apps PermGrant should leave alone.
4. Tap **Audit** to see what would change. Nothing is changed yet.
5. Tap **Grant all**. The **Report** tab shows what changed and what failed.

## Before you tap Grant all

- **There is no undo.**
- Unless you change it, this covers third-party apps and system apps, for all running users.
- Apps get the permissions they ask for, including camera, microphone, location, contacts and messages.
- Apps can also read, change and delete your photos, videos and music without asking, and on Android 14 and newer screen time limits no longer pause them. If you don't want this, turn off **Include safe permission-less AppOps** before your first run.

### Extra notes for HyperOS and MIUI

- **Include sensitive switches** is on by default. It lets apps read messages with verification codes, send MMS (which can cost money) and use your advertising ID. Turn it off if you don't want that.
- Limits you set yourself, such as approximate location or blocked network access, are lifted. Exclude the apps you want to keep limited.
- The system may take some permissions back later. If that happens, run PermGrant again.

This support is new, so please [tell us how it went](https://github.com/suddenBook/PermGrant/issues). Include your phone model, the report from **Grant all**, and an **Audit** report from a day later, after a restart.

## Privacy

PermGrant has no network access, no analytics and no background services. It never turns on accessibility services.

## More

[Technical details](docs/DETAILS.md): what each step does, safety rules, known limits, how to verify your download and how to build the app.

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). The interface icons are [Material Symbols](https://github.com/google/material-design-icons) by Google, used under the Apache License 2.0.
