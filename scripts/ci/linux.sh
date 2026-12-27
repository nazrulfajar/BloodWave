#!/usr/bin/env bash
set -euo pipefail

packages=(clang-19 lld-19 libclang-rt-19-dev libasound2-dev)
if [[ "$1" == linux-x86_64 ]]; then
  packages+=(libwayland-dev libxkbcommon-dev libxcb1-dev libxcb-randr0-dev
    libharfbuzz-dev libfontconfig1-dev libfreetype-dev libdbus-1-dev
    xvfb xauth xdotool mesa-vulkan-drivers patchelf fonts-dejavu-core)
fi

sudo apt-get update -qq
sudo apt-get install -yqq --no-install-recommends "${packages[@]}"
mkdir -p "$RUNNER_TEMP/llvm-bin"
for tool in clang lld; do
  ln -s "$(command -v "$tool-19")" "$RUNNER_TEMP/llvm-bin/$tool"
done
echo "$RUNNER_TEMP/llvm-bin" >> "$GITHUB_PATH"

if [[ "$1" == linux-x86_64 ]]; then
  # pkg/ui compiles a headless fallback when webgpu headers are absent.
  cd "$RUNNER_TEMP"
  curl --retry 3 -fsSL https://github.com/gfx-rs/wgpu-native/releases/download/v29.0.1.1/wgpu-linux-x86_64-release.zip -o wgpu.zip
  echo "95a4d90c071005a98d03eab348beaa6b07e16eb00d1dcdb9f8348f75eb97ec5a  wgpu.zip" | sha256sum -c -
  unzip -q wgpu.zip -d wgpu
  sudo cp -r wgpu/include/webgpu /usr/local/include/
  sudo install -m755 wgpu/lib/libwgpu_native.so /usr/lib/x86_64-linux-gnu/
fi
