# Project instructions

This is a personal, non-commercial modified copy of FUTO Keyboard
(`futo-org/android-keyboard`, imported at commit `0e47cdaf`). It exists to
collect training data for a speech-to-text model fine-tuned on one person's
voice. The keyboard saves each dictation and how the user corrected it, so
normal use produces labeled data with real background noise.

## The plan

1. **Collect** (built, tested on an emulator): save every dictation as audio,
   transcript, per-token confidence and the user's edit.
2. **Flag unsure words** (built): after a dictation, a word is underlined when
   a runner-up beam heard it differently, or when its least likely token is
   below `UnsureWords.LOW_PROBABILITY` (0.5, a guess). The tap menu offers the
   other beams' words and the tokens Whisper nearly chose. The threshold still
   has to be set from real data: each sample's `tokens` now carry `alt`.
3. **Fine-tune** Whisper on the collected data, with label smoothing. The app
   shortens the audio window for short clips (`audio_ctx` in
   `native/jni/org_futo_voiceinput_WhisperGGML.cpp`), so a stock Whisper
   fine-tune may not work; check FUTO's own training recipe first.
4. **Calibrate last**, on dictations the model never trained on. Fine-tuning on
   a few hours of one voice makes a model overconfident, so calibration done
   before it is undone by it.

## Never build locally (enforced)

The development Mac has 8 GB of RAM and a nearly full disk. Do not run gradle,
gradlew or the NDK there. Push a branch, and the `Build APK` workflow
(`.github/workflows/build.yml`) compiles it, runs the unit tests and publishes
the APK. A run takes about 9 minutes.

```bash
gh run watch <id> --exit-status --interval 30
gh run view <id> --log-failed | tail -80
```

Each compile costs 9 minutes, so check imports and signatures before pushing,
and batch fixes.

- **`main`** publishes a normal release tagged `v<run number>`, with the asset
  `futo-keyboard-voicetrain.apk`. Obtainium tracks this. Only the newest two
  `v` releases are kept.
- **Any other branch** overwrites one rolling prerelease, `apk-<branch>`.
- A commit that only changes documentation should carry `[skip ci]` in its
  message, so it does not spend a build or publish a release.
- Workflow artifacts are not used: the account's artifact storage quota is full.
- Limit the build to one ABI with `-Pabi=arm64-v8a`. Do not use
  `-Pandroid.injected.build.abi`, which marks the APK test-only.

## Licence

The code is under the FUTO Source First License 1.1 (`LICENSE.md`). It allows
modification for personal, non-commercial use and free distribution. Keep the
modified-copy notice at the top of `README.md`, and do not remove or hide
FUTO's payment code or licence notices.

## Where the capture code is

| File | What lives there |
| --- | --- |
| `java/src/org/futo/inputmethod/latin/voicetrain/DictationCapture.kt` | The tracker. One pending sample at a time; reads the field while the user edits; finalizes on send, on leaving the field, or when the next dictation starts. |
| `java/src/org/futo/inputmethod/latin/voicetrain/DictationOutcome.kt` | Pure Kotlin: the label and the extraction of the dictated region from the field text. Unit tests are in `tests-unit/`. |
| `java/src/org/futo/inputmethod/latin/voicetrain/VoiceTrainStore.kt` | Writes the WAV and JSON files, and does export and delete. |
| `java/src/org/futo/inputmethod/latin/voicetrain/VoiceTrainUpload.kt` | Sends finished samples to the Upload URL. A `<id>.uploaded` marker file records each one sent. The receiver is `server/voicetrain-drive.gs` (Apps Script, saves to Drive). |
| `voiceinput-shared/.../SampleSource.kt` | Where audio comes from: the microphone, or a WAV file in debug builds (see testing). |
| `native/jni/org_futo_voiceinput_WhisperGGML.cpp` | Returns the text, each token and its probability, and the other beams' texts (kept by `whisper_full_n_alternatives` in `native/jni/src/ggml/whisper.cpp`). |
| `java/src/org/futo/inputmethod/latin/voicetrain/UnsureWords.kt` | Pure Kotlin: aligns the beams word by word and returns the spans to underline. Applied in `ActionInputTransactionIME.markUnsure`. |
| `java/src/org/futo/inputmethod/latin/uix/settings/pages/VoiceInput.kt` | The "Save dictations for training" switch and the Export and Delete all row. |

Samples are stored in `<external files dir>/voicetrain/` as `<id>.wav` (16 kHz
mono 16-bit) and `<id>.json`. `label` is `PENDING`, `UNEDITED`, `EDITED` or
`LOST`. `finalFieldText` keeps the whole field, so labels can be recomputed
later. Password fields and fields that set `IME_FLAG_NO_PERSONALIZED_LEARNING`
are never saved.

## Testing on an emulator

The emulator has no microphone. A debuggable build reads its audio from
`<external files dir>/voicetrain-test-input.wav` when that file exists, and
logs `Using test input ...` under the tag `VoiceTrainTest`.

1. Make a sentence: `say -o test.wav --file-format=WAVE --data-format=LEI16@16000 "..."`.
2. Download the APK from the release (`gh release download <tag>`).
3. Boot the lean emulator with enough memory. At its default 448 MB the app
   freezes: `LEAN_RAM_MB=1536 ~/.claude/skills/lean-android-emulator/scripts/start-lean.sh lean35 5556`.
4. Install, then:
   `adb -s emulator-5556 shell pm grant org.futo.inputmethod.latin.unstable android.permission.RECORD_AUDIO`,
   `ime enable` and `ime set` for `org.futo.inputmethod.latin.unstable/org.futo.inputmethod.latin.LatinIME`,
   and push the WAV to `/sdcard/Android/data/org.futo.inputmethod.latin.unstable/files/voicetrain-test-input.wav`.
5. Open a text field:
   `adb -s emulator-5556 shell am start -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact`,
   tap the field, then tap the microphone key at the top right of the keyboard
   (take a screenshot to find it).
6. Wait about 30 s. Read the result in
   `/sdcard/Android/data/org.futo.inputmethod.latin.unstable/files/voicetrain/`.
   Edit the field with `adb shell input`, hide the keyboard with keyevent 4,
   and read the JSON again to see the label.
7. Stop the emulator when done: `adb -s emulator-5556 emu kill`.

Not covered by the emulator: a real microphone, password fields, and send
detection in a messaging app. Say which of these a change was tested against.
