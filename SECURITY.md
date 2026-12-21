# Security & Privacy Policy

## Supported Versions

Security fixes and diagnostic-redaction updates are provided for the latest release line (`5.4.x`) built from `main`.

## Reporting a Vulnerability

Please **do not** file a public GitHub issue for security bugs, credential exposure, or native memory-safety vulnerabilities.

Instead, report vulnerabilities privately through GitHub Security Advisories on this repository with:
- LastWave app version / commit SHA
- Reproduction steps or PoC input (without live user tokens)
- Affected component (Android Kotlin layer, native C++ DSP/USB driver, or InnerTube integration)

### Response SLA
- **Initial acknowledgement:** within **7 days**
- **Triage & fix target:** within **30 days** for verified high/critical issues

## Privacy & Data Guarantees

1. **Trackers off by default:** LastWave does not enable ad SDKs or third-party behavioral analytics trackers. Crash / diagnostic sharing only occurs when explicitly initiated or opted in by the user.
2. **Diagnostic redaction:** `Diagnostics` redacts authorization tokens, YouTube cookies, Last.fm/Spotify keys, and sensitive headers before writing support logs.
3. **Local-first storage:** EQ profiles, playback history, offline downloads, and scrobble retry queues live locally inside the app sandbox (`DataStore` / `Room`) and can be verified cleanly with backup dry-runs or cleared via Settings.
