# BloodWave

![CI](https://github.com/nazrulfajar/BloodWave/actions/workflows/ci.yml/badge.svg)

BloodWave plays local audio and searches YouTube Music. It uses
[Blood 0.0.25](https://github.com/anomalyco/blood/releases/tag/v0.0.25)
for the shared catalog and queue logic, Blood `pkg/ui` on desktop, Android
Views on Android and UIKit on iOS.

> **Experimental builds.** The desktop HTTP/TLS stack is pre-alpha and
> unaudited. The mobile apps use the system HTTPS clients. Online search
> and playback depend on an unofficial service that can refuse requests.
> There is no sign-in, background playback on mobile, or store distribution.

## Run an app

Download the artifact for your platform from a successful [CI run](https://github.com/nazrulfajar/BloodWave/actions/workflows/ci.yml).
On Windows, extract `bloodwave-windows-x86_64.zip` once and run `bloodwave.exe`.
For other platforms, unpack GitHub's outer ZIP first. Tagged releases publish the individual files.

| Platform | Application | Requirements |
| --- | --- | --- |
| Windows | `bloodwave-windows-x86_64.zip` → `bloodwave.exe` | x86_64; unsigned |
| Linux | `bloodwave-linux-x86_64.tar.gz` → `./bloodwave` | x86_64, Vulkan and a graphical session; keep the bundled `libwgpu_native.so` beside the binary |
| macOS | `bloodwave-macos-arm64.app.zip` → `BloodWave.app` | Apple silicon; ad hoc signature, no notarization. The `.tar.gz` contains the CLI binary. |
| Android | `bloodwave-android-arm64.apk` | Android 9+ (API 28), `arm64-v8a`. Install the test-signed APK. Each build uses a fresh disposable key; replacing a different build requires removing the previous install and its data. |
| iOS Simulator | `bloodwave-ios-simulator-arm64.zip` → `BloodWave.app` | Apple silicon, Xcode with iOS 17.4+ simulator. Install by dragging the extracted app onto a running simulator. |
| iPhone/iPad | `bloodwave-ios-arm64-unsigned.ipa` | iOS 17.4+. Requires Apple signing and provisioning before installation. |

The unsigned Android `.aab` is for distribution tooling. The Android library
archive, iOS `.a` and generated C header remain available to embedders.
CI has no production signing credentials.

### Listening

- **Desktop:** enter the full WAV or FLAC path in the local field and
  click **Open file**, then **Play**. For online playback, enter a query
  in the separate search field, click **Search**, select a row and press
  **Play**. The CLI also accepts paths with spaces. The desktop engine
  requests the source format directly using WASAPI exclusive, ALSA `hw:`
  or CoreAudio HAL. Unsupported device formats can fail to open.
- **Mobile:** tap **Open audio** and select one or more tracks with the
  system file picker, or search and tap a result. A successful search or
  file selection replaces the current queue. Use Prev, Play/Pause, Next,
  Repeat all and the seek slider. The player pauses when the app leaves
  the foreground. A queue belongs to the current session.
- Desktop resolves WebM/Opus or HLS/AAC. Mobile uses Blood to select an
  HTTPS AAC/MP4 or HLS URL and hands it to MediaPlayer or AVPlayer. Mobile
  output uses the OS mixer. Some results have no compatible direct URL.

BloodWave sources are MIT licensed. See `native/vendor/opus/COPYING` and
`native/vendor/faad/COPYING` for third-party licenses. Binaries including
FAAD2 are subject to GPLv2. The Linux package includes wgpu-native v29.0.1.1
under the MIT license (see `platforms/linux/LICENSE-wgpu-native`).


## Artwork

Remote tracks load cover thumbnails from YouTube's public image CDN. Only
validated video ids (1–64 ASCII letters, digits, `_` or `-`) become
`i.ytimg.com` URLs; downloads are bounded at 1.5 MiB with timeouts, centre-cropped
to 320 × 320, and cached in memory on desktop and in memory plus disk on Android
and iOS. Until a cover loads, and for local files without artwork, components
show the first-grapheme placeholder.

## Design reference

Use the [BloodWave design guide](DESIGN.md) and [editable FigCraft file](docs/design/BloodWave.figcraft)
for desktop and mobile UI work. The [home screen preview](docs/design/BloodWave-Home.png)
shows the intended design. See the platform notes above for current app behavior.

## Layout

The desktop package uses `src/` with the dependencies, grants and native
sources in `package.blood`. CI stages the shared sources under the smaller
`platforms/mobile/package.blood` manifest for mobile. This keeps the
desktop window, network and decoder implementations out of both host apps.

| Directory | Responsibility |
| --- | --- |
| `src/core/` | Tracks, duration parsing, queue transitions, LRC and word timing. No HTTP, window or audio device required. |
| `src/audio/` | WAV/FLAC input, PCM frame alignment, null sink and the device interface. |
| `src/stream/` | Search and resolution (`ytmusic`, `resolve`), HLS, TS and WebM parsing, decoder sessions (`codecs`), playback (`stream`) and fixture comparison (`compare`). |
| `src/desktop/` | CLI entry (`main`), rendering (`view`), event handling (`events`) and playback state transitions (`playback`). |
| `src/mobile/` | UTF-8 C ABI for search requests/results, player requests/results and queue advancement. |
| `platforms/` | Android activity and JNI, UIKit scene and controller, macOS bundle metadata. |
| `native/` | Device and decoder implementations in C. Third-party sources and licenses live in `native/vendor/`. |
| `scripts/ci/` | Runner setup and shared verification and packaging commands. |

## Testing and releases

Builds, tests and artifact creation run **only on standard GitHub-hosted
runners**. See [the feasibility study](docs/KELAYAKAN-Voidz.md).
For a branch already on GitHub, use Actions → CI → Run workflow and
select the branch, or `gh workflow run ci.yml --ref <branch>`.

- Pushes to `main`, pull requests and manual runs use
  [CI](.github/workflows/ci.yml). [Nightly](.github/workflows/nightly.yml)
  and [Release](.github/workflows/release.yml) call the same workflow.
- Add tests to a sibling `*_tests.blood` in the same namespace. Use the
  HTTP stub for search and resolver cases. The suite is independent of
  YouTube availability. `blood check`, `blood test` and lint errors block
  the build. Lint warnings and advice are reported.
- The first job runs actionlint and generates one two-second test tone,
  encoded as WebM/Opus and HLS/TS/AAC. All three desktop runners run both
  self-tests and compare decoded audio against the reference WAV. Paths
  include spaces to exercise CLI argument handling. Desktop startup checks
  require a visible window on Windows, macOS and Linux (Xvfb with Mesa). CI also checks that
  at least 90% of the reference samples were compared.
- Android builds the APK from a validated App Bundle, checks native library
  alignment and APK signatures, installs it on a Google APIs emulator
  with ARM translation, and verifies launch, Blood catalog parsing and playback progress
  using a separate instrumentation APK. A translated
  emulator is not a physical ARM64 device.
- Apple builds a macOS bundle, a device IPA and a separate simulator app.
  The simulator smoke test starts the UI, exercises the Blood response and
  queue API, and waits for AVPlayer progress on the generated reference WAV.
- CI checks both mobile library architectures and ABI exports, downloads
  all platform artifacts and computes `SHA256SUMS.txt`. A `vX.Y.Z` tag
  rebuilds the same targets and verifies checksums before publishing to
  GitHub Releases. Only the publish job can write repository contents.
  To verify the downloaded set, run `sha256sum -c SHA256SUMS.txt`.
- Automated checks do not verify live service availability, physical
  speakers, vendor-specific devices, or production signatures.

## Running the CLI bits

    bloodwave --self-test            # queue + lyrics + duration checks, exits 0/1
    bloodwave --artwork-check ID     # fetch + crop + resize cover thumbnail; exits 0/1
    bloodwave --search lo-fi beats   # prints "Title - Artist [video_id]" per result
    bloodwave --engine-selftest      # bit-exact decode+render proof via null sink, exits 0/1
    bloodwave --play song.wav        # play WAV/FLAC bit-perfectly; prints backend and bitperfect yes/no
    bloodwave --resolve <video_id>   # print the Opus stream URL/size for a track
    bloodwave --play-url <video_id>  # stream a YouTube Music track end to end
    bloodwave --play-live <video_id> # play HLS/live streams, following new segments
    bloodwave --decode-check a.webm a.wav  # CI: decode Opus and compare to reference WAV
    bloodwave --decode-check-aac a.ts a.wav # CI: compare AAC with priming delay compensation
    bloodwave                        # desktop window

## Implemented locally

- Desktop search, stream resolution, chunk downloads, Opus/AAC decode,
  local audio reads, artwork fetch/crop and audio device writes run on
  bounded worker mailboxes instead of blocking the UI thread. Pending work
  is latest-wins per channel, stale generations are discarded, and the
  worker bus is tested in CI.
- Search supports server pagination cursors with duplicate filtering, URL
  parsing for track, album, artist, playlist, podcast and episode links,
  and keeps playback untouched while queries change or fail. Audio uses
  bounded chunk buffers (64 MiB track cap, 32 MiB segment cap) with
  limited reconnect retries for progressive and HLS streams.
- Session snapshots are schema v2 with ordered v1 migration, per-profile
  isolation, paused restore, profile switching, missing-file detection,
  relink, and profile-data clearing that leaves original audio files
  untouched. Settings persist per profile (autoplay, lyrics size, history,
  yearly recap, bit-perfect and volume/mute).
- Desktop has Jelajah and Podcast pages, deterministic local
  **Mix BloodWave**, actual listening-time **Recap BloodWave** with
  privacy-safe share preview, local LRC sidecar loading, sleep timer,
  software volume/mute outside bit-perfect mode, and keyboard shortcuts
  (Space, Left/Right, N/P/M/L/Q/=/−).
- Manual QA still needs live accounts, official API credentials and
  physical devices for the external integrations listed in the plan
  (OAuth/account library, official player embed, background/OS media
  sessions, RSS feeds, downloads with explicit rights, social features
  and cross-device targets).

## Credits

- [Blood](https://github.com/anomalyco/blood) — the language, compiler
  and `pkg/ui` / `pkg/http` libraries everything here builds on.
- `docs/KELAYAKAN-Voidz.md` — the earlier feasibility study (Voidz
  Music → Blood) whose CI rules this repo follows.
