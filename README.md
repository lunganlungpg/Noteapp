# ✍️ LiveMaths Note 3.x

**Write maths by hand, draw an equals sign, and the answer appears on the page.**

This repository is the 3.x generation of LiveMaths Note: a lean Android notebook
for handwritten maths. Development continues in
[**lunganlungpg/my-note**](https://github.com/lunganlungpg/my-note) (7.x), which
adds a calendar, graphing calculator, unit converter, PDF export and
multi-provider AI. Use this one if you want the small, focused original.

## What it does

- **Handwriting canvas** with multi-page notebooks, stored locally in a Room
  database.
- **Equals-sign detection:** `EqualsSignDetector` and `StrokeClusterer` find the
  `=` you just drew and gather the ink that belongs to that equation.
- **Inline solving with Gemini:** the strokes are rendered to a bitmap
  (`ContextBitmapRenderer`) and solved by Gemini, either the built-in Firebase
  AI Logic backend (protected by App Check) or your own API key, which is kept
  encrypted on the device (`EncryptedSettingsRepository`).
- **Matrix rendering** for answers that are matrices, because `[[1,2],[3,4]]`
  deserves better than a string.

## Download

Get the APK from the [v3.4 release](https://github.com/lunganlungpg/Noteapp/releases/tag/v3.4).
Requires Android 7.0 or newer.

## Build from source

1. Open the project in [Android Studio](https://developer.android.com/studio) and let Gradle sync.
2. Run the `app` configuration on a device or emulator.

No `.env` file or API key is needed to build. To use your own Gemini key, paste it
in the app's **Settings**.

Builds are signed with the committed `debug.keystore` on purpose: every build,
local or from CI, then installs as an update over the previous one instead of
asking you to uninstall first. It is a development key, not a Play Store key.

## Tests and CI

```bash
./gradlew testDebugUnitTest
```

[`build.yml`](.github/workflows/build.yml) runs the unit tests and builds the APK
on every push.
