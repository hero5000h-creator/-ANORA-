#!/usr/bin/env bash
# Fetches Tilawa v6's models (MIT, github.com/yazinsai/tilawa, see NOTICE.md) for a pull request's trial app:
# android/app/src/tilawa/assets/tilawa-v6, 41.7 MB. Without them the trial app is built without Tilawa's judge.
set -euo pipefail
D=${1:-$(cd "$(dirname "$0")/.." && pwd)/android/app/src/tilawa/assets/tilawa-v6}
mkdir -p "$D"
get() {
  echo "$3  $D/$2" | sha256sum -c --status 2>/dev/null && return
  curl -fsSL --retry 5 --retry-delay 5 -o "$D/$2" "https://tilawa.dev/v6/$1"
  echo "$3  $D/$2" | sha256sum -c -
}
get models/tilawa-v6-lite-int8/2/model.onnx lite.onnx fa3afec750979740f4477cee9837f9fbe07290eea239e11743baddb06f19d8a0
get models/tilawa-v6-verifier-int8/2/verifier.onnx verifier.onnx 292b3eb01361e3d6c43b4ab07f68770026708e74abd0f9b0a91fc95057299a2a
get reference/ref-v6-45.json ref-v6-45.json 09d628ac59dde4dd5f2c6cb159a3019f1ac95761c012d2eea347991aadc8ee08
