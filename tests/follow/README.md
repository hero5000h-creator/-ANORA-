# Follow-along replay

Feeds recordings through the real recogniser (`QuranTrack`, Java, in lockstep) and the real page (`www`, Playwright), then scores what lit up and went red.

Needs node + Playwright, Java 17+, Python 3 with numpy/onnxruntime, and the ONNX Runtime jar of the app's version:
`curl -fsSL -o /tmp/fh/ort.jar https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar`

- `synth.py`, `oracle.py` and `tools/wtime` line words up with quran-asr-small (not the app's model): `curl -L -o ~/.cache/anora/quran-asr-small.onnx https://huggingface.co/Abdou/quran-asr-small/resolve/main/model.onnx` (or `QASR_ALIGN_MODEL=path`).
- `synth.py <out> rec:page:mistakes:style ...` builds clips from everyayah reciters with planted mistakes (sub/omit/rep) and phone-like audio (`clean`, `phone`, `noisy`). Use `PYTHONHASHSEED=0` for the same clips each time.
- `oracle.py audio.s16 first_gid:j out.truth.json [slip keys]` builds the truth file for a real recording.
- `run.sh <set dir> <out dir> [jobs]` replays every `*.s16` + `*.truth.json` in a set. `MODEL=` picks another model (default: the app's, joined from its parts); `FH_VOWELS=1` runs the vowel check (the app's model hears the vowels itself; `FH_HARAKAT=path` for the older vowel model); `FH_DECODE_MS` is the simulated decode time (default 150); `FH_DEBUG=1` traces the recogniser.
- The replay runs the follow-along engine the app uses (`QuranTrack`, the walk over the words due). `FH_ENGINE=old` replays with the older engine (`QuranListen`, still in the app behind the setting «محرّك المتابعة الجديد»), to compare; `FT_*` set the walk's prices (see the top of `QuranTrack.java`).
- `FH_OLDV=1` replays with the judge as it was before the round 55 verdicts (omission weighed as a whole, strong and two-witness substitutions), to compare.
- `score.py <out dir> [-v] [--json f]` prints lag, late, lost, early, caught mistakes, false reds and faults per 100 words.
- `FH_SHOT=file.png` ends the follow-along with the exit button after the recording and photographs «ملخّص التلاوة» (`FH_NIGHT=1` in the night paper; `FH_REV=1` then taps «راجع الأخطاء» and prints where the follow-along starts again).

## With the harakat judge

`tools/muaalem.sh /tmp/mu`, a Python with `ai-edge-litert` and `numpy`, then
`FH_VOWELS=1 MU_NET="python tests/follow/muaalem_net.py /tmp/mu" tests/follow/run.sh <set> <out>`.
The Java (`Muaalem.java`) is the phone's; only the two networks run in Python. `MU_SURE`, `MU_DOUBT`, `MU_AFTER` change its limits.

## Walking over sounds (the trial's engine)

`FH_SOUNDS=1` beside the line above makes `QuranTrack` walk over rows of sounds (`Sounds.java`) instead of the app's own recogniser. The rows come from the harakat judge's networks as a stand-in, which is weaker than a streaming model (it writes every 520 ms, with no ends of words). It tests our walk, not Quran Lab's model: their licence (NPL-1.3, section 15) puts conditions on a model of ours that is benchmarked against theirs, so the two are not scored side by side.
