#!/usr/bin/env python3
"""Exercise the bundled Sherpa models on synthetic recordings on a Linux host."""
import argparse
from pathlib import Path
import subprocess
import sys
from time import monotonic
import wave

import numpy as np
import sherpa_onnx as sherpa

ALIASES_ID = {"lanjut": "NEXT", "berikutnya": "NEXT", "sebelumnya": "PREVIOUS",
              "berhenti mendengarkan": "STOP"}
ALIASES = ALIASES_ID | {"next": "NEXT", "previous": "PREVIOUS", "back": "PREVIOUS",
                        "stop listening": "STOP"}
FIXTURES = [
    ("next", "en"), ("previous", "en"), ("back", "en"), ("stop listening", "en"),
    ("lanjut", "id"), ("berikutnya", "id"), ("sebelumnya", "id"),
    ("berhenti mendengarkan", "id"), ("good morning everyone", "en"),
    ("we will see what happens next", "en"), ("hari ini cuacanya baik", "id"),
    ("nanti kita lanjut lagi", "id"), ("autoscroll lanjut", "id"), ("next next", "en"),
]


def normalize(text):
    return " ".join(text.lower().strip(" \r\t\n.,!?;:…\"'“”‘’").split())


def read_fixture(path, phrase, language, piper_model):
    if not path.exists():
        if language == "id":
            if piper_model is None:
                raise SystemExit("Pass --piper-model with id_ID-news_tts-medium.onnx to generate Indonesian fixtures.")
            from piper import PiperVoice
            voice = PiperVoice.load(str(piper_model))
            with wave.open(str(path), "wb") as audio:
                voice.synthesize_wav(phrase, audio)
        else:
            subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i",
                            f"flite=text={phrase}:voice=slt", "-y", path], check=True)
    raw = subprocess.check_output(["ffmpeg", "-v", "error", "-i", path,
                                   "-ar", "16000", "-ac", "1", "-f", "s16le", "-"])
    return np.frombuffer(raw, dtype="<i2").astype(np.float32) / 32768


def inspect(samples, asset_dir, whisper, dolphin):
    config = sherpa.VadModelConfig()
    config.silero_vad.model = str(asset_dir / "silero_vad.onnx")
    config.silero_vad.threshold = 0.42
    config.silero_vad.min_silence_duration = 0.27
    config.silero_vad.min_speech_duration = 0.096
    config.silero_vad.max_speech_duration = 5.0
    config.sample_rate = 16000
    vad = sherpa.VoiceActivityDetector(config, buffer_size_in_seconds=6)
    commands, durations = [], []
    for index in range(0, len(samples) - 511, 512):
        vad.accept_waveform(samples[index:index + 512])
        while not vad.empty():
            segment = np.asarray(vad.front.samples, dtype=np.float32)
            vad.pop()
            rms = np.sqrt(np.mean(segment ** 2))
            if not 2560 <= len(segment) <= 56000 or rms < 0.003:
                continue
            if np.count_nonzero(np.abs(segment) >= 0.98) >= len(segment) // 8:
                continue
            start = monotonic()
            primary = decode(whisper, segment)
            command = ALIASES.get(primary)
            if command is None:
                command = ALIASES_ID.get(decode(dolphin, segment))
            durations.append(round((monotonic() - start) * 1000))
            if command is not None:
                commands.append(command)
    return commands, durations


def decode(recognizer, segment):
    stream = recognizer.create_stream()
    stream.accept_waveform(16000, segment)
    recognizer.decode_stream(stream)
    return normalize(stream.result.text)


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("--assets", type=Path, default=Path(".cache/models"))
    args.add_argument("--fixtures", required=True, type=Path)
    args.add_argument("--piper-model", type=Path)
    options = args.parse_args()
    options.fixtures.mkdir(parents=True, exist_ok=True)
    assets = options.assets
    whisper = sherpa.OfflineRecognizer.from_whisper(
        encoder=str(assets / "tiny-encoder.int8.onnx"),
        decoder=str(assets / "tiny-decoder.int8.onnx"),
        tokens=str(assets / "tiny-tokens.txt"), language="", num_threads=2, tail_paddings=1000,
    )
    dolphin = sherpa.OfflineRecognizer.from_dolphin_ctc(
        model=str(assets / "dolphin/model.int8.onnx"), tokens=str(assets / "dolphin/tokens.txt"),
        num_threads=2,
    )
    samples = [read_fixture(options.fixtures / f"{i}.wav", phrase, language, options.piper_model)
               for i, (phrase, language) in enumerate(FIXTURES)]
    cases = [(phrase, signal, [ALIASES[phrase]] if phrase in ALIASES else [])
             for (phrase, _), signal in zip(FIXTURES, samples)]
    gap = np.zeros(12000, dtype=np.float32)
    cases += [
        ("next [750 ms] next", np.concatenate([samples[0], gap, samples[0]]), ["NEXT", "NEXT"]),
        ("lanjut [750 ms] sebelumnya", np.concatenate([samples[4], gap, samples[6]]), ["NEXT", "PREVIOUS"]),
        ("senyap", np.zeros(48000, dtype=np.float32), []),
        ("white noise", np.random.default_rng(0).uniform(-.03, .03, 48000).astype(np.float32), []),
    ]
    passed = 0
    for phrase, signal, expected in cases:
        padded = np.concatenate([np.zeros(2560, dtype=np.float32), signal, np.zeros(8192, dtype=np.float32)])
        actual, durations = inspect(padded, assets, whisper, dolphin)
        passed += actual == expected
        print(f"{'PASS' if actual == expected else 'FAIL'}  {phrase} | expected={expected} actual={actual} | inference_ms={durations}")
    print(f"{passed}/{len(cases)} cases passed")
    return int(passed != len(cases))


if __name__ == "__main__":
    sys.exit(main())
