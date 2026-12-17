# LibreLetter

**Free to Type**

[Русский](README.ru.md) | English

LibreLetter is a free, open-source on-screen keyboard for Android phones and tablets. It is designed for everyday typing, including with screen readers, and lets you adapt the appearance and position of keys to your needs.

Highlights include:

- **Accessible typing.** TalkBack users can choose double-tap or lift-to-type input, use labelled keys and configure spoken feedback for entered characters.
- **Detailed keyboard customization.** Adjust colors, font and weight, key borders and spacing, keyboard height and scale. Letter-row offsets can be configured separately for each layout.
- **Contrast and readability.** The Graphite dark theme is selected on first installation. Ready-made high-contrast themes and custom colors are also available.
- **Tools close to the letters.** A permanent number row, numeric keypad, symbol pages and editing toolbar are available on the keyboard. Multiple language layouts and a choice of voice-input service are included.
- **Open source.** The project is licensed under GPL-3.0-only, and its source code is available in this repository.

The current version is 0.4.12.

## Installation

Requires Android 14 or later. Use the release APK for normal installation; debug builds are for testing.

1. Download [LibreLetter 0.4.12](releases/LibreLetter-0.4.12.apk) and open it on your Android device. If prompted, allow installation from the source used to open the file.
2. Open LibreLetter, select **1. Enable LibreLetter in system settings**, and enable it in the keyboard list.
3. Return to LibreLetter, select **2. Set LibreLetter as default**, choose it, and try the test field.

## Building

You need JDK 17, Android SDK Platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` or open the project in Android Studio.

```sh
sh ./gradlew :app:assembleDebug :app:lintDebug
sh ./gradlew :app:assembleRelease :app:lintRelease
```

On Windows use `.\gradlew.bat`. The debug APK is generated under `app/build/outputs/apk/debug/`. The release build produces an unsigned APK. Sign it with your own key for distribution. Updates to an existing installation need a compatible signing key and an increased `versionCode`.

## License

GPL-3.0-only. See [LICENSE](LICENSE). The application declares no third-party runtime library dependencies. The Gradle Wrapper is a build tool from the [Gradle project](https://github.com/gradle/gradle), distributed under the Apache License 2.0.
