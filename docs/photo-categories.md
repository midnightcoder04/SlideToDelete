# On-device photo categories

Photos are sorted into a few cleanup categories entirely on the phone. Nothing is downloaded at run time, nothing is
uploaded, and the app still has no `INTERNET` permission. Code: `app/src/main/java/app/slidetodelete/data/categories/`.

## Runtime

| | |
|---|---|
| Library | LiteRT (formerly TensorFlow Lite), Interpreter API |
| Maven | `com.google.ai.edge.litert:litert:1.4.2` (+ `litert-api:1.4.2`, no other dependencies) |
| Licence | Apache-2.0 |
| Native code | prebuilt `libtensorflowlite_jni.so` for arm64-v8a, armeabi-v7a, x86, x86_64 (no NDK needed) |
| 16 KB pages | every `PT_LOAD` segment of all four `.so` files is aligned to 0x4000 (checked by reading the ELF program headers) |
| Manifest | the AAR manifests add nothing (no permissions, no components) |
| Runtime choice | `TfLiteRuntime.FROM_APPLICATION_ONLY`: the copy bundled in the APK, never the Play services runtime |

R8: `proguard-rules.pro` keeps `org.tensorflow.lite.**` (about 30 classes), because the API finds its implementation
by class name and the JNI library looks up classes and fields by name.

## Model

| | |
|---|---|
| Model | EfficientNet-Lite0, int8 (full-integer quantised), 224x224 RGB uint8 in, 1000 ImageNet-1k class probabilities (uint8, scale 1/256) out |
| File | `app/src/main/assets/models/efficientnet_lite0_int8.tflite`, 5,434,517 bytes, stored uncompressed and memory-mapped |
| SHA-256 | `bc2ffe19c1118de0c0c2a9088992da5589722656e0fba81421385300a4a34b16` |
| Downloaded from | `https://storage.googleapis.com/mediapipe-models/image_classifier/efficientnet_lite0/int8/1/efficientnet_lite0.tflite` (MD5 matched the server's `x-goog-hash`) |
| Official listing | https://developers.google.com/edge/mediapipe/solutions/vision/image_classifier, which links https://huggingface.co/litert-community/MediaPipe-ImageClassifier-EfficientNet-Lite0 (same SHA-256 listed there) |
| Licence | Apache-2.0 (model card on Hugging Face, `license: apache-2.0`; EfficientNet-Lite reference code and checkpoints in `tensorflow/tpu` are Apache-2.0 as well) |
| Training data | ImageNet-1k (ILSVRC 2012) |

Training-data note: ImageNet's own terms restrict use of the *images* to non-commercial research. The app ships no
images, only weights that Google publishes under Apache-2.0 for use in products (it is the default model of the
MediaPipe Image Classifier). This is the same position as every app shipping an ImageNet-trained model; if a legal
review wants zero exposure to ImageNet, the only change is the model file and `ImageNetCategories`.

The embedded `labels_without_background.txt` (1000 classes, index 0 = tench) defines the class indices used in
`ImageNetCategories`.

## Categories and how each is decided

All scores are 0..1. Every photo gets at most one category, or none. Precision over coverage.

1. **Person veto / People.** Android's built-in `android.media.FaceDetector` (offline, no model to ship) runs on a
   384 px RGB_565 copy. Any face with confidence >= 0.4, or ImageNet clothing/person classes (suit, gown, jersey,
   swimwear, groom, ballplayer, ...) summing to >= 0.4, means a person is in the picture: the photo is never filed as
   food, documents or anything else. It becomes **People** only if the largest face's eye distance is at least 4% of
   the shorter side (face about a tenth of the frame); score 0.5 at 4% rising to 1.0 at 10%. Default threshold 0.6.
2. **Documents and text.** A classical detector (`DocumentSignal`) on a 384 px greyscale copy cut into 8x8 blocks:
   plain blocks, ink blocks (bimodal: mostly background, some stroke, little in between, spread >= 48) and texture.
   Score = weakest of: ink share 10%..22%, texture share at most 25%..40%, light/dark changes per row in ink blocks
   0.85..1.1. Both polarities are tried (dark-mode screens, blackboards). It is blended with the model's paper/screen
   classes (web site, comic book, crossword, book jacket, menu, envelope, binder, packet):
   `0.6 * detector + 0.4 * min(1, modelSum / 0.4)`. A model category above 0.5 vetoes it. Default 0.6, minimum 0.45
   (so the detector alone needs to be certain, or both must partly agree).
3. **Food, Pets and animals, Landscapes, Vehicles.** The model's probabilities of the top 10 classes (each >= 0.01)
   are summed per category; the best category wins if its sum reaches the category minimum. Defaults: food 0.6
   (min 0.4), animals 0.6 (min 0.4), vehicles 0.6 (min 0.4), landscapes 0.5 (min 0.35).

Left out of the map on purpose: texture-prone sea life (coral, anemones, slugs...), mushrooms, corn, monitors and
televisions, restaurant, cups. Only photos are classified (not screenshots, GIFs or videos).

Expected quality (from the checks below, before tuning on a real library): food, animals and vehicles are the model's
strong suit; landscapes score lower and less consistently (0.3 to 0.6 on clear landscapes); documents catch full-frame
pages, receipts, whiteboards and screens but miss a page lying in a cluttered scene; people depends on an old
frontal-face detector that misses profiles, small faces and sunglasses.

## Switching a category off, and versions

`CategoryRegistry.enabled` is the one list. Removing a category drops it from classification, the Smart hub, swipe
decks and the Browse filter. `CategoryRegistry.version` (stored per photo in `media_analysis.category_version`)
encodes `RULES_VERSION` and the enabled set, so either change makes the next analysis run re-classify every photo.
Bump `RULES_VERSION` whenever the model file, the class map, the detector or the decision rules change.

## Checks done while building it

- Desktop run of the same model file with `ai-edge-litert` (throwaway venv outside the repo) on 28 freely licensed
  Wikimedia Commons thumbnails and 15 synthetic images: pizza 0.90-0.93 food, a plate of citrus 0.93 food, buses 0.92
  vehicles, horses 0.57-0.78 animals, clear landscapes 0.29-0.59 landscapes, sand dunes once misread as brain coral
  (why sea life is excluded).
- The document detector (Python prototype, then the Kotlin port with the same constants) scored 1.0 on all 12
  synthetic receipt/whiteboard photos and on two real book/manuscript pages, and 0 on every natural photo and every
  hard negative tried (bare branches against sky, brick walls, checkerboards, stripes, noise, gradients). It missed a
  real photo of newspapers on a wooden table (the table reads as texture).
- JVM tests: `app/src/test/java/app/slidetodelete/data/categories/`.

## APK size (release, unsigned, measured)

| | before | after | added |
|---|---:|---:|---:|
| play, universal APK | 8,012,987 B | 33,553,778 B | +25.5 MB |
| full, universal APK | 8,018,571 B | 33,575,742 B | +25.6 MB |
| per ABI (what Play delivers from an App Bundle): arm64-v8a | | | +10.0 MB |
| armeabi-v7a | | | +8.2 MB |
| x86_64 / x86 | | | +11.8 / +12.1 MB |

Per ABI it is the native runtime (4.5 MB on arm64, stored uncompressed and page aligned as Android requires for
`extractNativeLibs=false`) plus the 5.4 MB model plus about 75 KB of dex. The universal APK carries all four runtimes.
No ABI filter or split is configured. If the sideloaded `full` APK should stay small, the options are
`ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }` (drops x86 emulators and Chromebooks; about 12.9 MB less) or
per-ABI APK splits for the full flavor.

## Cost

Per photo, on the analysis thread (one core, background priority): MediaStore thumbnail decode (already paid when the
visual signals are computed in the same pass), model about 20-30 ms on a big core and 60-100 ms on a little core,
face detector about 10-40 ms, text detector a few ms (skipped when the model already sees a confident object). For a
photo that was analysed before (the upgrade case) a second thumbnail decode, roughly 5-20 ms, is added. Estimates, not
measured on a phone: about 50-150 ms per photo, so a first pass over 28,700 photos adds roughly 25-70 minutes of
background work once; afterwards only new photos are classified. The analyzer logs the measured means once per run
(`adb logcat -s PhotoCategories`).
