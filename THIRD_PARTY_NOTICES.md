# Third-party notices

| Komponen | Versi atau distribusi | Lisensi |
| --- | --- | --- |
| sherpa-onnx Android | 1.12.31, AAR static-link ONNX Runtime | [Apache-2.0](docs/LICENSE-sherpa-onnx.txt) |
| Whisper Tiny multilingual | Encoder dan decoder INT8 distribusi `sherpa-onnx-whisper-tiny` | [MIT](docs/LICENSE-whisper.txt) |
| Dolphin Base multilingual CTC | INT8 2025-04-02, fallback exact khusus frasa Indonesia | [Apache-2.0](docs/LICENSE-dolphin.txt) |
| Silero VAD | Model ONNX distribusi Sherpa | [MIT](docs/LICENSE-silero-vad.txt) |
| ONNX Runtime | Ditautkan statis dalam AAR Sherpa untuk ABI yang dipakai | [MIT](docs/LICENSE-onnxruntime.txt) |
| AndroidX, Compose Material, Kotlin Coroutines | Versi terkunci di Gradle | Apache-2.0 |
| JUnit | 4.13.2, tes unit | EPL-1.0 |

Sumber aset dan SHA-256 tercantum di [skrip persiapan](scripts/prepare-assets.sh) serta [daftar hash](scripts/speech-assets.sha256). Aset berada di APK dan tidak diunduh di HP.

Model dan engine berasal dari [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx), [Whisper](https://github.com/openai/whisper), [Dolphin](https://github.com/DataoceanAI/Dolphin), [Silero VAD](https://github.com/snakers4/silero-vad), dan [ONNX Runtime](https://github.com/microsoft/onnxruntime).
