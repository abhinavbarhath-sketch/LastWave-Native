<div align="center">

<img src="assets/LastWave_banner_v2_1440p.png" alt="LastWave Banner" width="100%" style="border-radius: 16px;" />

<h1>LastWave <span style="font-size: 0.6em;">(Audiophile Fork)</span></h1>

**Open-source Android YouTube Music client with Liquid Glass UI, Bit-Perfect USB DAC output, native C++ 8D Spatial DSP (HRTF), Lossless FLAC verification &amp; built-in ABX testing.**

<br/>

<p align="center">
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/releases/latest" target="_blank"><img src="https://img.shields.io/github/v/release/abhinavbarhath-sketch/LastWave-Native?style=for-the-badge&amp;label=Latest%20Release&amp;color=38E1FF" alt="Latest release" height="36" /></a>
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/releases" target="_blank"><img src="https://img.shields.io/github/downloads/abhinavbarhath-sketch/LastWave-Native/total?style=for-the-badge&amp;label=Downloads&amp;color=7A8CFF" alt="Downloads" height="36" /></a>
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/stargazers" target="_blank"><img src="https://img.shields.io/github/stars/abhinavbarhath-sketch/LastWave-Native?style=for-the-badge&amp;label=Stars&amp;color=FFB547" alt="Stars" height="36" /></a>
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/blob/main/LICENSE" target="_blank"><img src="https://img.shields.io/github/license/abhinavbarhath-sketch/LastWave-Native?style=for-the-badge" alt="License" height="36" /></a>
</p>

<p align="center">
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/releases/latest"><strong>⬇ Download Latest APK</strong></a> &nbsp;•&nbsp;
  <a href="https://abhinavbarhath-sketch.github.io/LastWave-Native/"><strong>🌐 Website</strong></a> &nbsp;•&nbsp;
  <a href="https://abhinavbarhath-sketch.github.io/LastWave-Native/spatial-dome.html"><strong>🎧 3D Spatial Dome Demo</strong></a> &nbsp;•&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abhinavbarhath-sketch/LastWave-Native"><strong>🔄 Install via Obtainium</strong></a>
</p>

<p align="center">
  Maintained by <a href="https://github.com/abhinavbarhath-sketch"><strong>@abhinavbarhath-sketch</strong></a> as an actively updated fork of
  <a href="https://github.com/Clash-Projects/LastWave-Native">Clash-Projects/LastWave-Native</a>.
  Uses package ID <code>com.lastwave.app.custom</code> so it installs cleanly alongside other builds, with its own in-app updater pointing to this repository.
</p>

</div>

---

## Why This Fork vs Upstream?

This fork stays regularly synced with upstream `main` while shipping a dedicated C++ audiophile & reliability stack:

| Feature | This Fork | Upstream |
|:---|:---:|:---:|
| YouTube Music streaming, Liquid Glass UI, Bit-Perfect USB DAC, AutoEQ, Synced Lyrics | ✅ | ✅ |
| **Native C++ 8D Spatial DSP** (`Spatial8DNode`, `libmysofa` HRTF `.sofa` import, 3D radar UI & offline 8D renderer) | ✅ | — |
| **Lossless Verification Tools** (sharpness / spectral-truth scoring & built-in blind **ABX test engine**) | ✅ | — |
| **Resilient Streaming & Downloads** (opt-in quality policy, safe-mode, DoH, transfer ledger) | ✅ | — |
| **Signed Universal APKs** (Android 7.0+ / API 24+) + `SHA256SUMS.txt` + dedicated in-app updater | ✅ | Upstream |

> Latest published release on `main`: **`v5.5.0.18`** (`versionCode 41059`). Always check the release badge above for the newest build.

---

## Highlights & Interactive Demos

- **🎧 [Try the 3D Spatial Polar Dome in your browser →](https://abhinavbarhath-sketch.github.io/LastWave-Native/spatial-dome.html)**  
  Preview the exact spherical kinematics, world-locked head tracking, and early-reflection taps that drive the C++ spatial engine.
- **🔬 Verify lossless claims yourself** — inspect spectral truth / sharpness scores on downloads and run blind ABX listening comparisons directly in the app.
- **🔐 Verify every APK** — each release includes `SHA256SUMS.txt` and is built & signature-verified by GitHub Actions CI.

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">

#### Playback
- Stream any track or video from YouTube Music
- Background playback with lockscreen & Android Auto controls
- High-res audio downloads with embedded tags & `.lrc` lyrics
- Offline caching, skip silence & sleep timer

</td>
    <td width="50%" valign="top">

#### Audiophile & Spatial Audio
- Bit-Perfect USB DAC output (direct hardware bypass)
- Native 8D Spatial DSP engine with `libmysofa` HRTF (`.sofa`) import
- Lossless FLAC addon support (up to 24-bit Hi-Res) & ABX test engine
- 15-band Parametric EQ, AutoEQ headphone presets & Automix transitions
- Audio normalization (ReplayGain / LUFS) & real-time tempo/pitch control

</td>
  </tr>
  <tr>
    <td width="50%" valign="top">

#### Lyrics & Discovery
- Live millisecond-synchronized lyrics (LRCLIB)
- Lyrics romanization (Japanese, Korean, etc.) & translation
- Spotify Canvas & animated video backgrounds (Apple Music & Tidal)
- Personalized quick picks, mood radios & genre discovery

</td>
    <td width="50%" valign="top">

#### Library, Social & UI
- YouTube Music & Spotify login/sync + playlist imports
- Listen Together, Last.fm scrobbler & Discord Rich Presence
- Material 3 Expressive & Liquid Glass refraction shaders
- Dynamic Monet theming, 19 palettes, AMOLED Pure Black & widgets

</td>
  </tr>
</table>

---

## Getting Started

### Installation

| Channel | Source | Compatibility |
|:---|:---|:---|
| **Stable Release (Recommended)** | [GitHub Releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases/latest) | Android 7.0+ (API 24+) • Universal APK • `SHA256SUMS.txt` |
| **Auto-Updates via Obtainium** | [One-tap Import](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/abhinavbarhath-sketch/LastWave-Native) | Tracks this fork's GitHub Releases automatically |
| **Desktop App (upstream)** | [LastWave-Desktop](https://github.com/Clash-Projects/LastWave-Desktop) | Windows, macOS & Linux |

### Quick Setup

1. Download `LastWave-v*-universal.apk` from [Releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases/latest) (optionally verify against `SHA256SUMS.txt`).
2. Install on your Android device (package ID `com.lastwave.app.custom`).
3. *(Optional)* Open **Settings → Audio** to enable **Bit-Perfect USB DAC**, **8D Spatial Audio**, **AutoEQ presets**, or **Lossless Addons**.

### Verify APK Checksum

```bash
sha256sum -c SHA256SUMS.txt
```

---

## Building from Source

### Prerequisites
- **JDK:** OpenJDK 17 or higher
- **Android SDK:** API Level 37 (`compileSdk = 37`) with CMake & Android NDK (for native C++ audio & USB driver)

### Build Instructions

```bash
# Clone this fork
git clone https://github.com/abhinavbarhath-sketch/LastWave-Native.git
cd LastWave-Native

# Debug build (no signing key required)
./gradlew assembleDebug

# Signed release build (requires keystore env vars / local.properties)
./gradlew assembleRelease
```

Published APKs are built with `-PminSdk=24` (Android 7.0+). Plain local builds default to `minSdk = 29`.

### Release Signing

Release variants refuse to fall back to the debug key. Provide a keystore via environment variable, `-PNAME=value`, `local.properties`, or `.env`:
- `SIGNING_KEY` (base64-encoded keystore), **or**
- `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and optionally `RELEASE_KEY_PASSWORD`.

---

## Support

If this fork helps you, the best way to support it is to ⭐ **star the repo**, watch its [releases](https://github.com/abhinavbarhath-sketch/LastWave-Native/releases), and share bug reports with an in-app diagnostics export.

The original LastWave project is developed upstream by [Clash-Projects](https://github.com/Clash-Projects/LastWave-Native) — please support upstream development directly on their repository.

---

## Acknowledgements

- **[LastWave by Clash-Projects](https://github.com/Clash-Projects/LastWave-Native)** — the upstream project this fork builds upon
- **[Metrolist](https://github.com/MetrolistGroup/Metrolist)** — InnerTubeX & stream resolving
- **[SimpMusic](https://github.com/maxrave-dev/SimpMusic)** — Canvas extraction & Liquid Glass inspiration
- **[InnerTune](https://github.com/z-huang/InnerTune)** — InnerTube extraction architecture
- **[Decent USB Audio Driver](https://github.com/silva96/decent-usb-audio-driver)** — Bit-perfect direct USB DAC engine
- **[AutoEQ](https://github.com/jaakkopasanen/AutoEq)** — Headphone & IEM calibration targets
- **[NewPipe](https://github.com/TeamNewPipe/NewPipeExtractor)** — Stream extraction
- **[SponsorBlock](https://sponsor.ajay.app/)** & **[LRCLIB](https://lrclib.net/)** — Segments & synchronized lyrics

[Full credits →](docs/credits.md)

## Contributors

<p align="center">
  <a href="https://github.com/abhinavbarhath-sketch/LastWave-Native/graphs/contributors">
    <img src="https://contrib.rocks/image?repo=abhinavbarhath-sketch/LastWave-Native" alt="Contributors" />
  </a>
</p>

## Translations

Translations arrive from upstream community localization. Contribute via the [upstream Crowdin project](https://crowdin.com/project/lastwave-native).

## Disclaimer

LastWave is an open-source (GPL-3.0), non-commercial application developed strictly for educational and research purposes. It is not affiliated with Google LLC, YouTube, Spotify, Apple Inc., or Last.fm, and does not host or distribute copyrighted media.
