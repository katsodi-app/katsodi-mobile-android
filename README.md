<div align="center">

<img src="./.github/assets/logo.svg" alt="Katsodi" width="88" />

# Katsodi for Android

**Watch, listen and talk together, from your phone. The native Android client of [Katsodi](https://katsodi.watch).**

[![CI](https://img.shields.io/github/actions/workflow/status/katsodi-app/katsodi-mobile-android/ci.yml?branch=main&style=flat-square&label=CI&logo=githubactions&logoColor=white&labelColor=0d0d10)](https://github.com/katsodi-app/katsodi-mobile-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/katsodi-app/katsodi-mobile-android?style=flat-square&label=release&labelColor=0d0d10&color=c6f36b)](https://github.com/katsodi-app/katsodi-mobile-android/releases/latest)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20·%20API%2026-3ddc84?style=flat-square&logo=android&logoColor=white&labelColor=0d0d10)](#requirements)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1%20·%20Compose-7f52ff?style=flat-square&logo=kotlin&logoColor=white&labelColor=0d0d10)](#tech-stack)
[![Discord](https://img.shields.io/badge/Discord-community-5865f2?style=flat-square&logo=discord&logoColor=white&labelColor=0d0d10)](https://discord.gg/hDpZq49wCU)
[![License](https://img.shields.io/badge/license-AGPL--3.0-534dff?style=flat-square&labelColor=0d0d10)](./LICENSE)

[Download](#download) • [Preview](#preview) • [Features](#features) • [Tech stack](#tech-stack) • [Architecture](#architecture) • [Getting started](#getting-started) • [Building](#building) • [Other platforms](#other-platforms) • [License](#license)

<br/>

<table>
  <tr>
    <td align="center" width="20%"><img src="./.github/assets/home.webp" alt="Katsodi Home" /><br/><sub><b>Home</b></sub></td>
    <td align="center" width="20%"><img src="./.github/assets/rooms.webp" alt="Katsodi Rooms" /><br/><sub><b>Rooms</b></sub></td>
    <td align="center" width="20%"><img src="./.github/assets/search.webp" alt="Katsodi search for блич" /><br/><sub><b>Search</b></sub></td>
    <td align="center" width="20%"><img src="./.github/assets/fandoms.webp" alt="Katsodi Fandoms" /><br/><sub><b>Fandoms</b></sub></td>
    <td align="center" width="20%"><img src="./.github/assets/music.webp" alt="Katsodi Music" /><br/><sub><b>Music</b></sub></td>
  </tr>
</table>

</div>

---

## Download

> [!WARNING]
> **Beta.** The Android app is in active development: every download is a beta test. Expect rough edges, and tell us what breaks in [Issues](https://github.com/katsodi-app/katsodi-mobile-android/issues) or on [Discord](https://discord.gg/hDpZq49wCU).

Get the newest APK from **[Releases](https://github.com/katsodi-app/katsodi-mobile-android/releases/latest)**, or from the download button on [katsodi.watch/overview](https://katsodi.watch/overview).

1. Download `Katsodi.apk` on your phone.
2. Open it and allow your browser to install apps when Android asks.
3. Sign in with your Katsodi account.

> [!NOTE]
> Accounts are created on the website. In the app, **Create an account** and **Forgot password?** open [katsodi.watch](https://katsodi.watch) in your browser; once you are done there, come back to the app and sign in. The app never stores your password: it keeps only the session, encrypted with a key from the Android Keystore.

---

## Preview

Katsodi is one shared space on the web, Windows, Linux and Android. The Android app talks to the same server as the website, so rooms, friends, chat and voice are shared between every device.

| | |
| --- | --- |
| **Home** | Open rooms, your drafts, a fandom shelf and a search for videos, shows, streams, rooms and fandoms. |
| **Rooms** | Public and private rooms with a shared player, a queue, chat with stickers and pictures, roles and invitations. |
| **Fandoms** | 150 worlds of film, anime, games, books, music and sport, with descriptions from Wikipedia. Works offline. |
| **Music** | The website's charts and collections as playlists, a personal player with a media session, music rooms with synced lyrics. |

---

## Features

- **Shared player.** YouTube, VK Video, Twitch, Vimeo, Rutube, SoundCloud, Spotify and more play on one timeline: when a host pauses or seeks, everyone follows. Picture-in-picture and full screen in landscape.
- **Voice.** Room voice over LiveKit with echo cancellation, per-person volume, deafen, and a foreground service that keeps the call alive in the background.
- **Screen sharing.** Watch a member's screen, draw over it with the website's tools (pen, arrow, box, text, stamps), or share your own screen and its sound (Android 10+).
- **Shared browser.** When the presenter hands you control, taps click and two-finger drags scroll the shared page.
- **Chat.** Spoilers, links, stickers and pictures (checked by their first bytes, never written to disk), optimistic sending.
- **Friends and profiles.** Add by `@username`, accept, block; banners, avatars, levels, achievements and time spent together.
- **Deep links.** `katsodi://room`, `invite`, `profile` and `fandom`, plus "Share to Katsodi" from any app.
- **Five palettes**, Russian and English, interface size 85–130 %, and a low-resource mode for older phones.

---

## Tech stack

| Layer | Technology |
| --- | --- |
| Language | Kotlin 2.1, JDK 17 |
| UI | Jetpack Compose (BOM 2024.12), Material 3, Navigation Compose |
| Architecture | MVVM with Hilt 2.54 dependency injection, Kotlin coroutines and Flow |
| Network | OkHttp 4.12, kotlinx.serialization, the versioned `/api/native/v1` API |
| Storage | Room 2.6 (local library), DataStore (preferences), Android Keystore AES-GCM (session tokens) |
| Media | Media3 1.5 (media session), WebView player page, LiveKit Android SDK 2.13 (voice and screen share) |
| Images | Coil 3 |
| Quality | JUnit 5, Turbine, Robolectric, Roborazzi screenshot tests, detekt, baseline profiles |

---

## Architecture

```
katsodi-mobile-android/
├── app/
│   ├── src/main/java/watch/katsodi/app/
│   │   ├── data/              # API client, auth, rooms, people, media, local library, bundled data
│   │   ├── domain/            # Pure rules: timeline sync, chat log, deep links, link checks, lyrics
│   │   ├── media/             # Player host, LiveKit voice, screen share viewer and presenter, music service
│   │   ├── ui/                # Compose screens, components, theme, navigation
│   │   └── di/                # Hilt modules
│   ├── src/test/              # Unit and Roborazzi screenshot tests
│   └── build.gradle.kts       # Version, signing, ABI splits, bundled assets
├── baselineprofile/           # Baseline profile generator and startup benchmark
├── shared-resources/          # Strings, palettes, fandoms, fonts, stickers and posters shared with the other apps
├── config/detekt.yml          # Static analysis rules
├── gradle/libs.versions.toml  # Dependency versions
└── settings.gradle.kts
```

The app is one client of the shared Katsodi server. It holds no business rules of its own that the server does not also enforce: roles and access are decided on the server, and the app only hides buttons that would fail.

`shared-resources/` is exported from the website's sources (strings from `src/lib/i18n.ts`, the palettes, the fandom catalogue and its posters), so every Katsodi app uses the same texts and data. In the Katsodi monorepo the build reads them from `desktop/resources` and `web/public/images/fandoms` instead.

---

## Getting started

### Requirements

- **JDK** `17`
- **Android SDK** with platform `35` (Android Studio Ladybug or newer, or the command-line tools)
- An Android **8.0+** device or emulator (API `26+`)

### Setup

```bash
# Clone
git clone https://github.com/katsodi-app/katsodi-mobile-android.git
cd katsodi-mobile-android

# Open in Android Studio, or build from the command line
./gradlew assembleDebug
```

### Running in development

```bash
# Install the debug build on a connected device or emulator
./gradlew installDebug
```

The debug build talks to a development API server at `http://10.0.2.2:8787` (the emulator's view of your computer). Run that server from the [website repository](https://github.com/katsodi-app/katsodi-web) with `npm run native:api`. For a phone on your network, pass your computer's address:

```bash
./gradlew installDebug -Pkatsodi.apiOrigin=http://192.168.1.20:8787
```

Release builds always use `https://katsodi.watch`.

---

## Testing

```bash
# Unit tests, Android lint and static analysis
./gradlew testDebugUnitTest lintDebug detekt

# Screenshot tests against app/src/test/screenshots
./gradlew verifyRoborazziDebug

# After an intended UI change: record new screenshots
./gradlew recordRoborazziDebug
```

With a device or emulator connected:

```bash
# Refresh the baseline profile and measure cold start
./gradlew :app:generateReleaseBaselineProfile
./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
```

Dependencies are verified against `gradle/verification-metadata.xml`. After adding or updating one, run the build once with `--write-verification-metadata sha256`.

---

## Building

```bash
# Direct-download APKs: one per ABI plus app-universal-release.apk
./gradlew assembleRelease

# Google Play App Bundle
./gradlew bundleRelease
```

Outputs:

- `app/build/outputs/apk/release/` — `arm64-v8a`, `armeabi-v7a`, `x86_64` and the universal APK
- `app/build/outputs/bundle/release/app-release.aab` — for Google Play

**Signing.** The upload key never goes into the repository. Put it in `keystore.properties` (gitignored):

```properties
storeFile=/absolute/path/to/upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

or set `KATSODI_KEYSTORE`, `KATSODI_KEYSTORE_PASSWORD`, `KATSODI_KEY_ALIAS` and `KATSODI_KEY_PASSWORD`. Without them the release outputs are unsigned and cannot be installed.

**Releases.** Pushing a tag like `v0.1.0` runs [`release.yml`](./.github/workflows/release.yml): it builds the signed universal APK and attaches it to a GitHub release as `Katsodi.apk`, which the website's download button links to. Add `KATSODI_KEYSTORE_BASE64` (the keystore file in base64), `KATSODI_KEYSTORE_PASSWORD`, `KATSODI_KEY_ALIAS` and `KATSODI_KEY_PASSWORD` as repository secrets first; until then the workflow stops with a message instead of publishing an unsigned APK. Bump `versionCode` and `versionName` in `app/build.gradle.kts` for every release.

---

## Other platforms

| Platform | Repository | Get it |
| --- | --- | --- |
| Web | [katsodi-app/katsodi-web](https://github.com/katsodi-app/katsodi-web) | [katsodi.watch](https://katsodi.watch) |
| Windows | [katsodi-app/katsodi-desktop](https://github.com/katsodi-app/katsodi-desktop) | [Katsodi-Setup.exe](https://github.com/katsodi-app/katsodi-desktop/releases/latest) |
| Linux | [katsodi-app/katsodi-linux](https://github.com/katsodi-app/katsodi-linux) | [AppImage](https://github.com/katsodi-app/katsodi-linux/releases/latest) (beta) |
| Android | this repository | [Katsodi.apk](https://github.com/katsodi-app/katsodi-mobile-android/releases/latest) (beta) |

There is no iOS version yet.

---

## Contributing

Ideas, bug reports and pull requests are welcome in [Issues](https://github.com/katsodi-app/katsodi-mobile-android/issues); see [CONTRIBUTING.md](./CONTRIBUTING.md), and report security problems privately as [SECURITY.md](./SECURITY.md) describes. For bugs, include your Android version, device and the steps that led to it. Join the community on [Discord](https://discord.gg/hDpZq49wCU).

---

## License

**The code is released under the [GNU AGPL-3.0](./LICENSE) with the additional terms in [NOTICE](./NOTICE):** keep the author attribution "Based on Katsodi by Veracept" in the interface and the sources, mark a modified version as different from the original, and do not use the Katsodi name or logo. A modified version you distribute or run for others must be open under the same licence.

- **Covered:** the Kotlin sources, build scripts and tests.
- **Not covered:** posters, covers and other images in `shared-resources/fandoms`, and the fonts in `shared-resources/fonts` (SIL Open Font License, see the licence files next to them). They belong to their owners; the sources are listed on [katsodi.watch/credits](https://katsodi.watch/credits).

<!-- Katsodi monorepo: android/, published as katsodi-mobile-android. Obsidian vault index: [[docs/Home]] -->
