#!/usr/bin/env bash
# Fetches the harakat judge's model (obadx/muaalem-fastconformer-base-v1, Quran Muaalem License 1.0, see NOTICE.md)
# into the Android assets, 121 MB. A build without it works as before: the setting is not shown.
set -euo pipefail
REV=72a26d0765c70f8359b83972d034fbd11022acc8
D=${1:-$(cd "$(dirname "$0")/.." && pwd)/android/app/src/main/assets/muaalem}
mkdir -p "$D"
get() {
  echo "$3  $D/$2" | sha256sum -c --status 2>/dev/null && return
  curl -fsSL --retry 5 --retry-delay 5 -o "$D/$2" "https://huggingface.co/obadx/muaalem-fastconformer-base-v1/resolve/$REV/$1"
  echo "$3  $D/$2" | sha256sum -c -
}
get fastconformer_streaming_int8.tflite model.tflite 882353de75defb2fd9c28f671497da848ebd8bc0f124aa1639a09f489bca9677
get fastconformer_streaming_processor_f32.tflite mel.tflite 22a1974947a1d46fb38a7d4193aa4765801f711504802456de7ae0a0544ccf2b
