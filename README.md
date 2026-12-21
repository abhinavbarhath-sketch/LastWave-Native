<div align="center">

<img src="assets/LastWave_banner_v2_1440p.png" alt="LastWave Banner" width="100%" style="border-radius: 16px;" />

<h1>LastWave</h1>

**Simple Android YouTube Music client with Material UI, Liquid Glass, Bit-Perfect playback, Automix, Lossless addons & advanced audiophile features.**

<br/>

<p align="center">
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/releases/latest" target="_blank"><img src="https://img.shields.io/github/v/release/abhinavbarhath-sketch/LastWave-Native?style=for-the-badge&amp;label=Latest%20release" alt="Latest fork release" height="42" /></a>
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/releases" target="_blank"><img src="https://img.shields.io/github/downloads/abhinavbarhath-sketch/LastWave-Native/total?style=for-the-badge&amp;label=Downloads" alt="Fork release downloads" height="42" /></a>
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/blob/main/LICENSE" target="_blank"><img src="https://img.shields.io/github/license/abhinavbarhath-sketch/LastWave-Native?style=for-the-badge" alt="License" height="42" /></a>
</p>

<p align="center">
  <strong>This is the fork by <a href="https://github.com/abhinavbarhath-sketch">@abhinavbarhath-sketch</a></strong> of
  <a href="https://github.com/Clash-Projects/LastWave-Native">Clash-Projects/LastWave-Native</a> — regularly synced with upstream
  and extended with a native 8D spatial DSP engine, a resilient streaming/downloads expansion, and lossless-verification tools.
  The releases linked here are this fork's builds; the in-app updater checks this repository.
</p>
</div>

---

## Overview

LastWave is a fast, native YouTube Music client for Android that looks great and sounds even better. Built with Material 3 Expressive and Liquid Glass UI, it gives you a clean, fluid design that adapts to your music.

For audio lovers, LastWave packs Bit-Perfect USB DAC output, Lossless FLAC addon support, AutoEQ headphone presets with parametric EQ, smooth Automix transitions, Spotify Canvas & integration, and real-time synced lyrics, all in a lightweight app.

---

## What's different in this fork

This fork starts from upstream [Clash-Projects/LastWave-Native](https://github.com/Clash-Projects/LastWave-Native) (currently the 5.5.0 line, regularly synced with upstream `main`) and adds:

- **Native 8D spatial audio** — a C++17 DSP engine (`LastWaveDspEngine` / `Spatial8DNode`) with `libmysofa` HRTF (.sofa) import, 64-bit parametric EQ, true-peak limiting, a Media3 audio processor, spatial presets, a 3D radar UI, and an offline 8D renderer.
- **Resilient streaming & downloads expansion** (opt-in) — a streaming quality policy with safe-mode, DoH, transfer ledger, and fixes for no-op transfers, wired through dedicated settings.
- **Lossless verification tools** — sharpness / spectral-truth scoring for downloads and streams, plus a built-in ABX test engine to compare quality claims yourself.
- **Fork releases & updater** — signed universal APKs are published from this repository's [Releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases), and the in-app updater checks this fork (builds before 5.4.0.4.3 pointed at upstream and had to be updated manually once).
- **Upstream fixes, ported promptly** — playback, USB bit-perfect, lyrics, Android Auto, and UI fixes from upstream are merged in continuously, on top of the fork's own stability fixes.

> Current `main` is **5.5.0.2**; the newest published build is shown by the release badge at the top of this page.

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">

#### Playback
- Stream any track or video from YouTube Music
- Background playback with lockscreen & Android Auto controls
- High-res audio downloads with embedded tags & `.lrc` lyrics
- Download & cache for offline listening
- Skip silence & sleep timer

</td>
    <td width="50%" valign="top">

#### Audio
- Bit-Perfect USB DAC output (direct hardware bypass)
- Lossless FLAC addon support (up to 24-bit Hi-Res)
- 15-band Parametric Equalizer & AutoEQ headphone presets
- Smart Automix transitions & smooth crossfade
- Audio normalization (ReplayGain / LUFS)
- Real-time tempo & pitch control

</td>
  </tr>
  <tr>
    <td width="50%" valign="top">

#### Lyrics & Discovery
- Live millisecond-synchronized lyrics (LRCLIB)
- Lyrics romanization for non-Latin scripts (Japanese, Korean, etc.)
- Multi-language lyrics translation
- Spotify Canvas & animated video backgrounds (Apple Music & Tidal)
- Personalized quick picks, mood radios & genre discovery
- Search songs, albums, artists, videos, and playlists

</td>
    <td width="50%" valign="top">

#### Library & Account
- Full library management & offline cached library
- Spotify Integration (Account login, Liked Songs sync & deep links)
- Import public playlists from Spotify & Apple Music
- YouTube Music account login & bidirectional sync
- Local & cloud playlists with custom reordering
- Custom audio tag editing & cover art selection

</td>
  </tr>
  <tr>
    <td width="50%" valign="top">

#### Social
- Listen together with friends in real-time
- Built-in Last.fm scrobbler with background tracking
- Safe Discord Rich Presence with live album art
- Export and share lyrics as aesthetic quote cards

</td>
    <td width="50%" valign="top">

#### Interface
- Material 3 Expressive & Liquid Glass UI
- Real-time backdrop refraction shaders
- Dynamic Monet theming + 19 preset color palettes
- Light, Dark, Pure Black (AMOLED), and Dynamic modes
- Interactive home screen widgets & fluid tactile haptics

</td>
  </tr>
</table>

---



## Getting Started

### Installation

| Channel | Source | Compatibility |
|:---|:---|:---|
| **Stable Release (this fork)** | [GitHub Releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases) | Recommended for all users of this fork • Android 7.0+ (API 24+) |
| **Nightly Builds (this fork)** | [GitHub Actions](https://github.com/abhinavbarhath-sketch/LastWave-Native/actions) | Latest automated builds with bleeding-edge features |
| **Desktop App (upstream)** | [LastWave-Desktop](https://github.com/Clash-Projects/LastWave-Desktop) | Official upstream desktop client for Windows, macOS & Linux |

### Quick Setup

1. Install the APK on your Android device.
2. *(Optional)* Navigate to **Settings → Audio** to configure:
   - **Bit-Perfect Output:** Enable exclusive USB DAC mode for bit-perfect audio.
   - **AutoEQ Presets:** Search for your headphones/IEMs to apply calibrated parametric EQ curves.
   - **Lossless Addons:** Enable the modular addon service for 24-bit Hi-Res FLAC playback.
3. Start streaming music, listening to customized radios, and enjoying synced lyrics!

---

## Building from Source

### Prerequisites
- **JDK:** OpenJDK 17 or higher
- **Android SDK:** API Level 37 (`compileSdk = 37`) with CMake & Android NDK installed (for native audio C++ engine & USB driver)

### Build Instructions

```bash
# Clone this fork
git clone https://github.com/abhinavbarhath-sketch/LastWave-Native.git
cd LastWave-Native

# Build the release APK (requires a signing key, see below)
./gradlew assembleRelease

# The generated APK will be at:
# app/build/outputs/apk/release/app-release.apk
```

> [!TIP]
> For local development and debugging, run `./gradlew assembleDebug` or install directly to a connected device via `./gradlew installDebug`. Debug builds need no signing key.

### Release signing

Release variants are always signed, and the build refuses to fall back to the debug key. `./gradlew assembleRelease` therefore fails until you provide a keystore through one of these, set as an environment variable, a Gradle property (`-PNAME=value`), an entry in `local.properties`, or a `.env` file at the repo root:

- `SIGNING_KEY`: the keystore, base64-encoded, or
- `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and, if it differs from the store password, `RELEASE_KEY_PASSWORD`

Published APKs are built with `-PminSdk=24`, so they run on Android 7.0+. A plain local build defaults to `minSdk = 29`.

---

## Support

If this fork has been useful to you, the best support is to ⭐ star the repository, watch its [releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases), and report bugs with a diagnostics export from the app.

Worth knowing: the original LastWave project is developed upstream by [Clash-Projects](https://github.com/Clash-Projects/LastWave-Native). If you'd like to support *its* development, please do so through the upstream repository — donation links intentionally aren't repeated here, since this page describes the fork.



---


## Acknowledgements

LastWave is made possible thanks to these open-source projects:

- **[LastWave by Clash-Projects](https://github.com/Clash-Projects/LastWave-Native)** — the upstream project this fork is built on. Thank you for the app, and for the steady stream of fixes and features merged back here.
- **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** — InnerTubeX & stream resolving
- **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)** — Canvas extraction & Liquid Glass inspiration
- **[InnerTune](https://github.com/z-huang/InnerTune)** — InnerTube extraction architecture
- **[Decent USB Audio Driver](https://github.com/silva96/decent-usb-audio-driver)** — Bit-perfect direct USB DAC audio engine
- **[AutoEQ](https://github.com/jaakkopasanen/AutoEq)** — Headphone & IEM frequency-response calibration targets
- **[NewPipe](https://github.com/TeamNewPipe/NewPipeExtractor)** — Stream extraction & media URL resolving
- **[SponsorBlock](https://sponsor.ajay.app/)** — Video segment detection for music video intro skit synchronization
- **[LRCLIB](https://lrclib.net/)** — Real-time millisecond-synchronized lyrics database

[Here are many more who helped us a lot, thankuuuuuuuuu >3333](docs/credits.md)

---

## Contributors

LastWave wouldn't be possible without our incredible community of contributors — upstream's included, since this fork carries their history. Thank you for making it better every day!

<p align="center">
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/graphs/contributors">
    <img src="https://contrib.rocks/image?repo=abhinavbarhath-sketch/LastWave-Native" alt="Contributors" />
  </a>
</p>

---

## Translations

Translations come from upstream's community localization and arrive here with each upstream sync. To help translate LastWave, please contribute through the [upstream Crowdin project](https://crowdin.com/project/lastwave-native).

---


## Disclaimer

LastWave is an open-source, non-commercial application developed strictly for educational and research purposes.

- **No Affiliation:** This project is not affiliated with, funded, authorized, endorsed by, or in any way associated with Google LLC, YouTube, YouTube Music, Spotify, Apple Inc., Last.fm, or any of their subsidiaries.
- **Content Delivery:** LastWave does not host, store on private servers, or distribute copyrighted media. All playback streams and metadata are resolved directly from public endpoints.
- **Trademarks:** All product names, logos, trademarks, and registered trademarks belong to their respective owners.

