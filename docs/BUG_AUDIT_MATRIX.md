# LastWave Stability Audit Matrix — Phase 0 (2026-12-18)

Base: fork `feat/streaming-downloads-extra-ui` @ `6f8652e6` (v5.4.0.35+), branch
`fix/full-stability-audit`. Tracker snapshot: Clash-Projects/LastWave-Native,
67 open issues / 22 open PRs. Fork is **134 ahead / 83 behind `upstream/main`** —
upstream already merged fixes for several clusters (#991, #1011, 5.4.1 playback
restoration, USB prestart PR #1014, Sentry triage #1074). Rows marked
**Sync** must be cherry-picked/reconciled, never rewritten.

Verification limits on this phone: Robolectric tests and native builds cannot
run locally (see memory `local-build-env`); pure-Kotlin logic is verified with
standalone kotlinc/JUnit, everything else is CI-gated (`build.yml`) + device QA.

## P0 — crashes / shutdown / silent playback

| Issue | Location (local) | Verified root cause | Overlap | Local status → action |
|---|---|---|---|---|
| #1049 rewind shutdown (Flip6, Android 17) | `MusicPlayer.kt:3874-3897` seekTo clamps ≥0; `:4111-4176` previous() guarded; `ExclusiveUsbOutput.noteSeek` | No negative-seek/OOB path found in Kotlin. Seek targets coerced ≥0, previous() bounds-checked. Suspect is native/HAL teardown under rapid seek — **not proven without tombstone/logs** | Upstream `01977af4` silent-output recovery (sink reopen) not in fork | Cannot reproduce without diagnostics → **Sync** upstream sink-reopen fix; device stress QA |
| #1052 false crashes + launcher anim (Pixel 10 Pro) | `diagnostics/Diagnostics.kt:53-81` | IDLE background exits filed as `UNKNOWN_TERMINATION` crash reports even when detail text says "routine low-memory reclaim or swipe" (`:72-73`). Launcher/Pixel crash: no window-animation suspect in themes; splash remove race in `LaunchBrand.kt:150-193` is unproven | PR #1030 (open) fixes filing; upstream #1074 Sentry triage merged | **Fix locally** (classification, F3) + device QA for launcher |
| Silent-play (no audio, playing UI) | `MusicPlayer.kt:6365,6423` recovery loop; `MusicPlayerSession.kt:270-281` classifier | Recovery loop is unbounded (`while(isActive)`, capped backoff) and breaks only on `isExplicitlyUnplayableFailure`. Bot-check/VPN-login/403-login errors are **not** classified → infinite silent buffering with `error=null`. Exhaustion copies at `:1712-1717,:1754-1759` set `error` but not `isPlaying=false` | Upstream #1076 sink reopen | **Fix locally** (F8): classify bot/sign-in/VPN-login as unplayable; terminal copies clear `isPlaying` |
| #757 resolve failure | `MusicPlayer.kt:8243-8246`; `MusicPlayerQueue.kt:825-833` | Terminal path sets `error` + `isPlaying=false` correctly | — | No code defect proven; needs diagnostics per device/network |

## P1 — media session / focus / queue / USB

| Issue | Location | Verified root cause | Overlap | Action |
|---|---|---|---|---|
| #1048 controls freeze + Recents kill | `MusicPlaybackService.kt:710-733`; `MusicPlaybackServiceCar.kt:268-275`; `SettingsPreferences.kt:449` | **Already fixed locally**: swipe stops only if pref on (default false) or no track; demoteIfIdle no-ops when track loaded. Residual: position excluded from publish signature while playing (`MusicPlaybackServiceSession.kt:815`) → sub-1.5s seeks stale on legacy session; `START_NOT_STICKY` by design with resumption restore | Upstream went compat-first (`82877ec8`, deletes `PlaybackSessionPlayer`); fork kept Media3+legacy hybrid | Keep local architecture; fix seek-stale residual only if device QA confirms. **Do not merge upstream session rewrite wholesale** |
| #1036/#993/#992/#1001 controls | `PlaybackSessionPlayer.kt:268` delegates correctly; `MusicPlaybackServiceSession.kt:827-849` custom layout published+signature-guarded; `MusicPlayer.kt:2290,2864` noisy/focus applied to current deck only | Standby decks keep stale `pauseOnHeadphoneDisconnect`/focus settings after settings change (only current `player` updated). OriginOS: no hardcoded package check found (dynamic `packageName`) — #1001 QQ-package prompt is vivoOrigin-build behavior, needs device QA | Upstream `cc031171`, `aa510383` | **Fix locally** (F4 focus) + apply noisy setting in `activePlayer` setter alongside focus |
| #1009 focus leak (PR #1033) | `MusicPlayer.kt:2401` AutoMix swap `setAudioAttributes(...,false)`; `:9586` hot-swap assigns `activePlayer` with no claim; `MusicPlayerAutomix.kt:475` crossfade claims `true` ignoring `audioFocusPolicy==1` | Standby decks built focus-off (`:9453`, `Automix:220`); two of three hand-offs never reclaim → audible deck holds no focus after swap/upgrade | PR #1033 open (setter approach) | **Fix locally** (F4): claim in `activePlayer` setter respecting `audioFocusPolicy==0`; delete `:2401` release; delete `:475` unconditional claim |
| #942 offline shuffle blip | `MusicPlayerQueue.kt:401` no downloaded-only filter; `MusicPlayer.kt:7313` offline-not-downloaded throws generic IOException; `MusicPlayerQueue.kt:684,699` keep-playing-during-resolve by design | Shuffle order includes undownloaded tracks; resolve→fail→retry→fallback→skip keeps prior song audible 1–2s per hop. Classifier lacks offline-not-downloaded → slow path | PR #1012 changes manual queue ordering only | **Fix locally** (F9): classify offline-not-downloaded as unplayable (fast skip) |
| #940 USB first-grant | `UsbDacMonitor.kt:81` permission→refresh; `MusicPlayer.kt:2908-2916` collector→`applyDacRoutingFor`; `NativeProcessingAudioSink.kt:1484-1492,1786,1818,1839` start-failure latch | Grant chain exists locally. Remaining suspect: `exclusiveStartFailed` latches on prestart open failure, resets only on wanted false→true transition / configure / reset — replug resets via route change, matching report. Not provable without DAC+logs | Upstream PR #1014 (merged) USB prestart fixes not in fork | **Sync** upstream prestart fix; device QA with USB diagnostic export. No blind native patch |
| #837 JLab (0x3654) no audio | `audio/decent-usb-audio-driver/.../UsbAudioDevice.kt` quirk table (no 0x3654 rule) | Reporter diagnosis plausible (hardwareVolume UAC1 mute, 24-bit alt=2 dropped) but unverified on that headset | — | Needs device QA; quirk rule candidate for `vid=0x3654` |
| #838 Qualcomm Direct <Android 14 | settings/USB prefs gating | Option hidden below API 34 per report; code gate unverified | — | Device QA / settings trace in Phase 1 |
| #1012 manual queue (PR) | `MusicPlayerQueue.kt`; test `PlayNextOrderTest` present locally + in CI filter | Local test exists; ordering behavior to re-verify against PR diff | PR #1012 open | Verify locally; cherry-pick missing ordering logic only |
| #754 repeat inverted feel | `MusicPlayer.kt:5966` `nextIndex==currentIndex → return`; `:5926-5933` endless refill before repeat-all | Single-track queue + REPEAT_ALL: ExoPlayer wraps to same index, code returns without replaying. Cycle order itself is correct (OFF→ALL→ONE) | — | **Fix locally** (F6): replay current when REPEAT_ALL wraps to itself |
| #835 Liked tracks skip | `playback/resolve/` no liked-specific logic (grep 0) | Not proven from scorer; likely resolve-failure auto-skip (`scheduleUnavailableMediaSkip`) | — | Needs diagnostics for reported track |

## P1 — matching / resolution / errors

| Issue | Location | Verified root cause | Overlap | Action |
|---|---|---|---|---|
| #1042/#1017/#790 wrong song | `InnerTubeMusicApiStreamResolver.kt:1305-1363`; `TextMatch.kt:67-98`; `LosslessMusicApi.kt:1248-1253,1647-1760` | Main paths are gated (vetoes, duration, artist). Bypass holes: (a) duration gates skip when either duration unknown (`TextMatch:83-85`, `UpgradeCandidate:12`); (b) YT artist gate loose ORs (blank artist passes `:1316`, any ≥2-char token `:1420-1424`); (c) lossless has no absolute score floor (`>= best-250` only); (d) MasterGuard called without ISRC (`Lossless:1015`) | Upstream `1fb7734f` strict JioSaavn match (different source) | Tightening (a)/(b) risks breaking unknown-duration legit tracks — **product decision + device QA**, no blind change this pass |
| #932 VPN login gate | `MusicPlayer.kt:225,8249-8255` `VpnYoutubeLoginRequiredException`; classifier lacks it | VPN + no YT account → hard login exception even though fallback clients may work; also loops silently in recovery (see silent-play) | #409 closed (old) | **Fix locally** (F8): classify as unplayable so queue advances/errors explicitly instead of loop |
| #830/#889 addon/Last.fm errors | `HomeRepository.kt:188,373,411,466`; `AuthRepository.kt:97,166,228,294`; `ScrobbleRepository.kt:262` — zero `errorBody()` reads in `data/` | Non-2xx → `body()==null` → "Empty response from Last.fm" hides code/message/status (incl. Dec-1 Pro cutoff, error 17 private profiles) | PR #869 open | **Fix locally** (F2): `readLastFmBody` helper + error 17; Friends-screen retry UI from PR #869 is **not applicable here** — this fork has no FriendsScreen (verified) | |

## P1/P2 — parser / UI / navigation

| Issue | Location | Verified root cause | Overlap | Action |
|---|---|---|---|---|
| #733 album artist = "Álbum" | `ArtistHelper.kt` (no `canonicalReleaseType`); `InnerTubeMusicApiParsers.kt:968-970,786,837`; `InnerTubeMusicApi.kt:2151-2154,2172-2178` | English-only release-type comparisons. pt-BR "Álbum" passes as artist; tracks inherit it; Room download repair only filters stats, not release labels | PR #1022 open | **Fix locally** (F1): `canonicalReleaseType`/`isReleaseTypeLabel` + localized stat words |
| #991 plays-as-artist (closed upstream) | `ArtistHelper.kt:50-115` covers EN/FR stats only | Italian "7,2 Mln riproduzioni • Track 1" not matched (no pt/it/es/de… words) → leaks locally despite upstream closure | Upstream `be67cc40` merged, not in fork | **Sync** localized counters in F1 |
| #1011 status-bar icons (closed upstream) | `ui/theme/Theme.kt:112-118` unconditional `!isDark`; no `SystemBarIconAppearance` in repo | Player surface (dark artwork in light theme) never drives window appearance → dark icons on dark | Upstream `cd1c19ab` merged, not in fork | **Fix locally** (F5): player-surface holder applied by Theme (port of upstream design) |
| #1032 back doesn't close player | `ui/player/PlayerHost.kt:699-703`; `ui/common/PredictiveBackScreen.kt:86-91` (own warning) | Competing PredictiveBackHandlers: pushed screen's handler (registered on navigate, after player's) wins LIFO over player's → pops background while player stays | Upstream #1074 nav-crash fix (different) | **Fix locally** (F7): `LocalBackCoveredByPlayer` disables underlying handlers while expanded — no NavGraph edit |
| #1015 like glitch | `LikedSongsManager.kt:313-336` refresh rollback | Optimistic keys kept if Room **read** fails during refresh (`:318-326`) → heart can stick wrong until next successful refresh | — | **Fix locally** (F10): failed refresh re-reads/reconciles instead of keeping optimistic state blindly |
| #996 Auto lyrics sync | `AndroidAutoNowPlaying.kt:6-7`; `MusicPlaybackServiceSession.kt:785-815`; `MusicPlaybackServiceCar.kt:98-122` | Published per lyric-line change (500ms car tick, position excluded while playing). Verified flicker: blank timed LRC rows made `lyricLineAt` null → subtitle flipped lyric→badge for every instrumental gap | — | **Fixed locally** (F11): hold the last non-blank line; `CarLyricLineTest` added. Device QA (head unit) still required |
| #759/#734 home hide-all | `FeedScreen.kt`, `HomeSectionsScreen.kt` | Per PR #927: toggles missing + `hasAnyFeedSections` stuck true | PR #927 open | **Sync** PR #927 on merge; no local rewrite |
| #778 font setting navigation | settings routes | Unverified locally (no trace yet) | — | Phase 1 trace; note NavGraph currently has unrelated in-progress edits by another session — coordinate before editing |
| #882/#853/#776/#758/#789/#946/#731/#728/#745 | various | Insufficient diagnostics in reports (desktop #946/#853 are not this Android codebase); #731 lyrics timing overlaps #996 mechanism | — | Cannot reproduce without diagnostics; no speculative fixes |

## New code-smell findings (this sweep)

- No `GlobalScope` in main sources. ~70 force-unwraps (`!!`) repo-wide — sampled
  playback uses are guarded; full audit deferred (no proven crash path).
- R8 keeps present for serialization/JNI/Media3/widgets/workers
  (`app/proguard-rules.pro:9-101`). InnerTubeX keep at `:54` — verify against
  upstream `588f5a6f` (Ktor JSON classes) on sync.
- Local files scan: all cursors `.use{}`-closed; issue is full-rescan cost,
  not leaks (`LocalMusicLibrary.kt:544-663`).
- Stale comments contradicting code: `SettingsPreferences.kt:446-448`,
  `MusicPlayer.kt:537-538` (stop-on-task-removed default). Comment cleanup
  rides with F4 commit.
- `notifyExclusiveUsbMayStart()` (`NativeProcessingAudioSink.kt:1494`) has no
  callers — dead code marking the intended prestart re-arm point for #940.

## Fix order (one atomic commit each, on `fix/full-stability-audit`)

F1 localized release-type/stat parser (#733/#991) → F2 Last.fm error bodies
(#830) → F3 routine-exit classification (#1052) → F4 audio-focus hand-off
(#1009/#1036) → F5 status-bar holder (#1011) → F6 single-track repeat-all
(#754) → F7 predictive-back coverage (#1032) → F8 silent-play classification
(#932/#757) → F9 offline-not-downloaded fast skip (#942) → F10 like-refresh
rollback (#1015) → F11 car lyric gap hold (#996). Sync-only rows (#940 prestart, #991/#1011 upstream forms,
#759/#734 PR #927, session architecture) are reconciled at merge time, not
rewritten here.
