# BloodWave

A YouTube Music client rewritten in [Blood](https://github.com/anomalyco/blood),
targeting Windows, macOS, Linux, Android and iOS.

![CI](https://github.com/nazrulfajar/BloodWave/actions/workflows/ci.yml/badge.svg)

BloodWave is a YouTube Music client written entirely in Blood.
Search, queue and karaoke-lyrics logic live in the files below;
the code here is MIT (see `LICENSE`).

> **Pre-alpha warning.** Blood is pre-alpha with no compatibility
> promise before 1.0. Its TLS/HTTP stack (`pkg/http`, `pkg/tls`) is
> unaudited and upstream says not to use it in production. Search
> uses it anyway so the rewrite can be tested end to end — treat
> BloodWave the same way: an experiment, not production software.

## What works today

| Area | Status |
| --- | --- |
| Search YouTube Music (Innertube, `ANDROID_MUSIC` client) | Implemented in Blood (`ytmusic.blood`), stub-tested in CI, usable from the UI Search button and from `bloodwave --search <query>` |
| Queue: next/prev, shuffle, repeat off/all/one, seek-by-position | Implemented and unit-tested (`queue.blood`) |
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

## CI/CD

- `.github/workflows/ci.yml` runs on every push/PR: installs the
  pinned Blood 0.0.24 (the installer verifies SHA256SUMS), then
  `blood pkg lock`, `blood check`, `blood test`, builds all five
  targets and smoke-runs the desktop binaries with `--self-test`.
  Lint is gated on zero errors (warnings/advice reported). Desktop jobs run an Opus decode-check against an ffmpeg-generated fixture, and a nightly workflow runs the same CI daily. Releases include SHA256SUMS.txt.
- `.github/workflows/release.yml`: pushing a `vX.Y.Z` tag re-runs
  the same reusable workflow and publishes a GitHub Release with all
  platform artifacts attached. There are no signing secrets.

Local builds are intentionally not part of the workflow (see
`docs/KELAYAKAN-Voidz.md` for why): edit locally, verify in CI.

## Layout

    package.blood    package manifest: pinned toolchain, ui + http deps, mobile exports
    main.blood       desktop UI, CLI modes (--self-test, --search), app state
    track.blood      Track struct, duration parsing/formatting
    queue.blood      playback queue state machine (shuffle/repeat/next/prev)
    lrc.blood        LRC parser, karaoke word timings, active-line lookup
    ytmusic.blood    Innertube search request + tolerant result parser
    audiofile.blood  WAV/FLAC decoding that keeps PCM bytes exact (no float conversion)
    audioengine.blood bit-perfect engine: null-sink proof + device playback via BwAudio
    stream.blood     Innertube player resolver, download, Opus decode session
    webm.blood       WebM/EBML demuxer for the Opus track (packets, channels, preskip)
    ts.blood         MPEG-TS demuxer: PAT/PMT -> PES payloads -> ADTS AAC frames
    hls.blood        HLS media playlist parser and URL resolution
    native/bwaudio.c C output backends: WASAPI exclusive, ALSA hw:, CoreAudio HAL, AAudio, RemoteIO
    native/bwopus.c  libopus decode session; native/vendor/opus/ vendored libopus (BSD)
    mobile.blood     C ABI exports (bw_version_code, bw_active_line) for Android/iOS builds

## Running the CLI bits

    bloodwave --self-test            # queue + lyrics + duration checks, exits 0/1
    bloodwave --search lo-fi beats   # prints "Title - Artist [video_id]" per result
    bloodwave --engine-selftest      # bit-exact decode+render proof via null sink, exits 0/1
    bloodwave --play song.wav        # play WAV/FLAC bit-perfectly; prints backend and bitperfect yes/no
    bloodwave --resolve <video_id>   # print the Opus stream URL/size for a track
    bloodwave --play-url <video_id>  # stream a YouTube Music track end to end
    bloodwave --play-live <video_id> # play HLS/live streams, following new segments
    bloodwave --decode-check a.webm a.wav  # CI: decode Opus and compare to reference WAV
    bloodwave                        # desktop window

## Roadmap

1. Audio engine: a streaming decoder/output path for Blood (the
   blocker for actual playback), then gapless/crossfade behaviour
   from the original app.
2. Android host app (NativeActivity + `pkg/ui/android` Vulkan host)
   and iOS host app (Xcode + `pkg/ui/ios`) around the mobile exports.
3. Sign-in (OAuth), library pages, downloads, themes, mini-player.
4. Tighten CI: make `blood lint` blocking once it is clean.

## Credits

- [Blood](https://github.com/anomalyco/blood) — the language, compiler
  and `pkg/ui` / `pkg/http` libraries everything here builds on.
- `docs/KELAYAKAN-Voidz.md` — the earlier feasibility study (Voidz
  Music → Blood) whose CI rules this repo follows.