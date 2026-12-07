# Follow-along replay

Feeds recordings through the real recogniser (`QuranListen`, Java, in lockstep) and the real page (`www`, Playwright), then scores what lit up and went red.

Needs node + Playwright, Java 17+, Python 3 with numpy/onnxruntime, and the ONNX Runtime jar of the app's version:
`curl -fsSL -o /tmp/fh/ort.jar https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar`

- `synth.py <out> rec:page:mistakes:style ...` builds clips from everyayah reciters with planted mistakes (sub/omit/rep) and phone-like audio (`clean`, `phone`, `noisy`). Use `PYTHONHASHSEED=0` for the same clips each time.
- `oracle.py audio.s16 first_gid:j out.truth.json [slip keys]` builds the truth file for a real recording.
- `run.sh <set dir> <out dir> [jobs]` replays every `*.s16` + `*.truth.json` in a set. `MODEL=` picks another model; `FH_DECODE_MS` is the simulated decode time (default 150); `FH_DEBUG=1` traces the recogniser.
- `score.py <out dir> [-v] [--json f]` prints lag, late, lost, early, caught mistakes, false reds and faults per 100 words.
