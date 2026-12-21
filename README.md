# Wingman for Android

Wingman helps you write a reply in any chat: a keyboard with an AI button above the keys. Tap it and Wingman reads the
conversation on screen and offers a few replies in your tone and language (English, Hindi, Hinglish, Bengali, Banglish).
It can also polish what you typed and answer messages for you while you are away.

This repository is the source code of the Android app as it is released, published under the GNU General Public License
version 3 (see `LICENSE`).

## What is in here

| Folder | What it is |
|---|---|
| `app/` | The Wingman app: sign-in, settings, plans, auto-reply, and the bridge that gets replies for the keyboard. |
| `keyboard/` | The Wingman Keyboard, built into the same APK. It is based on [HeliBoard](https://github.com/Helium314/HeliBoard). |

### The keyboard is based on HeliBoard

`keyboard/` is a modified copy of [HeliBoard](https://github.com/Helium314/HeliBoard) version 4.3-beta2, an open-source
keyboard licensed under GPL-3.0-only, with parts from the Android Open Source Project under Apache-2.0. HeliBoard's
licence files (`keyboard/LICENSE-GPL-3.0`, `keyboard/LICENSE-Apache-2.0`) and the copyright notices in its source files
are kept as they were. Thank you to the HeliBoard, OpenBoard and AOSP authors.

What Wingman changed, from November 2026 onwards:

- HeliBoard is built as a library module inside the Wingman app instead of as its own app.
- Wingman's own code is in `keyboard/src/main/java/helium314/keyboard/wingman/` (the replies panel, the bridge to the
  app, the Hinglish and Banglish set-up).
- Several HeliBoard files were edited to fit that in, for example the suggestion strip, the toolbar, key codes and
  icons, default settings, and some strings and resources.
- A Banglish dictionary was added (`keyboard/DICTIONARIES.md` lists every dictionary and where it came from).
- The keys use the Google Sans font (`keyboard/src/main/res/font/google_sans_regular.ttf`, cut down to Latin, Greek and
  Cyrillic), licensed under the SIL Open Font License 1.1 (`keyboard/LICENSE-OFL-1.1-GoogleSans.txt`).

## Build a debug APK

You need JDK 17 and the Android SDK (platform 37, and NDK 28.0.13004108 for the keyboard's native code; Android Studio
offers to install both).

```
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. If Gradle cannot find the SDK, set `ANDROID_HOME` or
create `local.properties` with `sdk.dir=/path/to/Android/sdk`.

A build from this repository differs from the released app in three ways:

- **Signing.** Wingman's signing key is not in this repository, so your build is signed with Android's debug key. It
  will not install over a released copy of Wingman, and "Continue with Google" and Google Play purchases are tied to the
  released app's key, so they do not work in your build.
- **Firebase.** Without `app/google-services.json` the build leaves out the Google Services and Crashlytics plugins and
  the app sends no analytics or crash reports. To use your own Firebase project, put its `google-services.json` in
  `app/` (`app/google-services.json.example` shows the two package names it needs).
- **Version.** The build number is 1 unless you set `WINGMAN_VERSION_CODE`.

## The reply service is not part of this repository

The replies are written by a separate hosted server. The app sends it the conversation when you ask for a reply and
shows what comes back. That server is a separate program that runs on its own and is not included here. By default a
build talks to Wingman's own service at `https://api.voxtale.live`; set the `VOXTALE_API` environment variable at build
time to point the app at a different server.

## Licence

Wingman for Android is free software: you can redistribute it and modify it under the terms of the GNU General Public
License version 3 as published by the Free Software Foundation. It comes with no warranty. The full text is in `LICENSE`.

Other licences in this repository: the Apache-2.0 parts of HeliBoard (`keyboard/LICENSE-Apache-2.0`), the dictionaries
(`keyboard/DICTIONARIES.md`) and the fonts' Open Font Licences (`app/src/main/assets/licenses/`).
