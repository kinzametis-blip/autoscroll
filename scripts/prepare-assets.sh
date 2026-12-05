#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .cache/downloads .cache/models
root="$PWD"
cd .cache/downloads

fetch() {
  local name="$1" url="$2" check
  check="$(awk -v name="$name" '$2 == name { print }' "$root/scripts/speech-assets.sha256")"
  if ! sha256sum --status -c <<< "$check"; then
    curl --fail --location --silent --show-error --retry 3 --max-time 240 "$url" -o "$name.part"
    printf '%s  %s.part\n' "${check%% *}" "$name" | sha256sum -c
    mv -- "$name.part" "$name"
  fi
}

fetch sherpa.aar https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.12.31/sherpa-onnx-static-link-onnxruntime-1.12.31.aar
fetch whisper.tar.bz2 https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2
fetch dolphin.tar.bz2 https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02.tar.bz2
fetch silero_vad.onnx https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx
sha256sum -c "$root/scripts/speech-assets.sha256"

tar -xjf whisper.tar.bz2 --directory ../models --strip-components=1 \
  sherpa-onnx-whisper-tiny/tiny-encoder.int8.onnx \
  sherpa-onnx-whisper-tiny/tiny-decoder.int8.onnx \
  sherpa-onnx-whisper-tiny/tiny-tokens.txt
mkdir -p ../models/dolphin
dolphin_dir=sherpa-onnx-dolphin-base-ctc-multi-lang-int8-2025-04-02
tar -xjf dolphin.tar.bz2 --directory ../models/dolphin --strip-components=1 \
  "$dolphin_dir/model.int8.onnx" "$dolphin_dir/tokens.txt"
cp -- silero_vad.onnx ../models/
