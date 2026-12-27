# BloodWave

A YouTube Music client rewritten in [Blood](https://github.com/anomalyco/blood),
targeting Windows, macOS, Linux, Android and iOS.

![CI](https://github.com/nazrulfajar/BloodWave/actions/workflows/ci.yml/badge.svg)

The application is written in Blood with C audio backends and vendored
codecs. BloodWave's own sources are MIT licensed (see `LICENSE`).
See the codec licensing notes below before redistributing binaries.

> **Pre-alpha warning.** Blood is pre-alpha with no compatibility
> promise before 1.0. Its TLS/HTTP stack (`pkg/http`, `pkg/tls`) is
> unaudited and upstream says not to use it in production. Search
> uses it anyway so the rewrite can be tested end to end — treat
> BloodWave the same way: an experiment, not production software.

## What works today

| Area | Status |
| --- | --- |
| Search YouTube Music (Innertube, `ANDROID_MUSIC` client) | Implemented in Blood (`ytmusic.blood`), stub-tested in CI, usable from the UI Search button and from `bloodwave --search <query>` |
| Queue: next/prev, shuffle, repeat off/all/one | Implemented and unit-tested (`queue.blood`) |
| LRC lyrics with karaoke word timing | Implemented and unit-tested (`lrc.blood`): evenly spread word timings between lines |
| Desktop UI (Windows/macOS/Linux) via Blood `pkg/ui` | Window, search field, clickable track list, transport controls, lyric lines |
| Audio playback (local WAV/FLAC) | Implemented. PCM bytes reach the device unchanged at the file's exact rate/channels/depth: WASAPI exclusive (Windows), ALSA hw: direct (Linux), CoreAudio HAL hog mode (macOS); opening fails instead of resampling when the device cannot do the format. Android AAudio and iOS RemoteIO use the shared mixer and report bitperfect=no. Streaming is connected: Play (UI) and --play-url resolve the Opus itag 251 stream, download, demux and decode it (vendored libopus), then play through the same engine. HLS/AAC (VOD and live) is handled too: playlist parsing, TS demux, AAC decode via vendored faad2 (GPLv2, see native/vendor/faad/COPYING; binaries containing it are GPLv2, BloodWave's own code remains MIT) |
| Sign-in, downloads, themes, scrobbling | Not yet |

## Platform status

Everything below is built by GitHub Actions on free standard runners
(this repo is public, so compute is $0), never on a developer machine.

| Target | Artifact on release | Runner | Notes |
| --- | --- | --- | --- |
| Linux x86_64 | `bloodwave-linux-x86_64.tar.gz` | `ubuntu-24.04` | `blood check` + `blood test` + build + `--self-test` smoke run. Opening the window needs a Vulkan/wgpu runtime on the user's machine |
| Windows x86_64 | `bloodwave-windows-x86_64.zip` | `windows-2025` | Same gate. Blood's Windows support is experimental upstream |
| macOS arm64 | `bloodwave-macos-arm64.tar.gz` | `macos-latest` | Same gate, unsigned |
| Android arm64 | `bloodwave-android-arm64.tar.gz` (`libbloodwave.so` + header) | `ubuntu-24.04` + NDK 27 | Blood `cdylib` for `android-arm64` (API 28+). A NativeActivity/BloodView host app still has to be packaged around it |
| iOS arm64 | `libbloodwave.a` + header | `macos-latest` | Blood `staticlib` for `ios-arm64` (iOS 17.4+). An Xcode host app using `BloodViewController` still has to link it |

## Layout

BloodWave is one Blood package. `package.blood` sets `src/` as its source
root, pins the toolchain and declares native sources, libraries and grants.
Files share a namespace where they work on the same state.

| Directory | Responsibility |
| --- | --- |
| `src/core/` | Tracks, duration parsing, queue transitions, LRC and word timing. No HTTP, window or audio device required. |
| `src/audio/` | WAV/FLAC input, PCM frame alignment, null sink and the device interface. |
| `src/stream/` | Search and resolution (`ytmusic`, `resolve`), HLS, TS and WebM parsing, decoder sessions (`codecs`), playback (`stream`) and fixture comparison (`compare`). |
| `src/desktop/` | CLI entry (`main`), rendering (`view`), event handling (`events`) and playback state transitions (`playback`). |
| `src/mobile/` | C ABI exports for Android and iOS host applications. |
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
  include spaces to exercise CLI argument handling. CI also checks that
  at least 90% of the reference samples were compared.
- Android and iOS checks inspect the library architecture, exported symbols
  and generated header. Tests run on the hosts. These checks do not exercise
  a mobile app, live streaming or physical audio devices.
- CI downloads all five platform artifacts and generates `SHA256SUMS.txt`.
  A `vX.Y.Z` tag triggers a rebuild and checksum verification before the
  publish job creates an unsigned GitHub Release. Only that job can write
  repository contents. After downloading all release files, verify them
  with `sha256sum -c SHA256SUMS.txt`.

## Running the CLI bits

    bloodwave --self-test            # queue + lyrics + duration checks, exits 0/1
    bloodwave --search lo-fi beats   # prints "Title - Artist [video_id]" per result
    bloodwave --engine-selftest      # bit-exact decode+render proof via null sink, exits 0/1
    bloodwave --play song.wav        # play WAV/FLAC bit-perfectly; prints backend and bitperfect yes/no
    bloodwave --resolve <video_id>   # print the Opus stream URL/size for a track
    bloodwave --play-url <video_id>  # stream a YouTube Music track end to end
    bloodwave --play-live <video_id> # play HLS/live streams, following new segments
    bloodwave --decode-check a.webm a.wav  # CI: decode Opus and compare to reference WAV
    bloodwave --decode-check-aac a.ts a.wav # CI: compare AAC with priming delay compensation
    bloodwave                        # desktop window

## Roadmap

1. Move download and decode work off the UI thread. The desktop client
   still buffers whole tracks for progressive playback and whole initial
   HLS playlists. Buffered input is capped at 64 MiB (32 MiB per HLS
   segment). Live updates retain one decoded segment at a time.
2. Android host app (NativeActivity + `pkg/ui/android` Vulkan host)
   and iOS host app (Xcode + `pkg/ui/ios`) around the mobile exports.
3. Sign-in (OAuth), library pages, downloads, themes, mini-player.
4. Resolve the remaining lint warnings and make warnings blocking.

## Credits

- [Blood](https://github.com/anomalyco/blood) — the language, compiler
  and `pkg/ui` / `pkg/http` libraries everything here builds on.
- `docs/KELAYAKAN-Voidz.md` — the earlier feasibility study (Voidz
  Music → Blood) whose CI rules this repo follows.
