#!/usr/bin/env bash
set -euo pipefail

packages=(clang-19 lld-19 libclang-rt-19-dev libasound2-dev)
if [[ "$1" == linux-x86_64 ]]; then
  packages+=(libwayland-dev libxkbcommon-dev libxcb1-dev libxcb-randr0-dev
    libharfbuzz-dev libfontconfig1-dev libfreetype-dev libdbus-1-dev)
fi

sudo apt-get update -qq
sudo apt-get install -yqq --no-install-recommends "${packages[@]}"
mkdir -p "$RUNNER_TEMP/llvm-bin"
for tool in clang lld; do
  ln -s "$(command -v "$tool-19")" "$RUNNER_TEMP/llvm-bin/$tool"
done
echo "$RUNNER_TEMP/llvm-bin" >> "$GITHUB_PATH"
