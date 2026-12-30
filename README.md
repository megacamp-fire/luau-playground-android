# Luau Playground for Android

An offline Android app for experimenting with Luau. The app embeds the official
Luau runtime (pinned as a Git submodule), provides local script projects and a
mobile-friendly editor, and renders a lightweight OpenGL ES 2.0 preview.

## Compatibility

- Minimum Android version: **Android 5.0 (API 21)**.
- The native Luau runtime is configured for `armeabi-v7a`, `arm64-v8a`, `x86`,
  and `x86_64`.
- The preview uses OpenGL ES 2.0.
- No network permission or online service is used at runtime.

Building requires JDK 17, Gradle 8.7, Android SDK platform 35, Android NDK
26.1.10909125, and CMake 3.22.1. Android Gradle Plugin 8.6.1 is configured
in the project.

## Build

Clone with the pinned Luau submodule:

```sh
git clone --recurse-submodules https://github.com/devart-aqua/luau-playground-android.git
cd luau-playground-android
gradle :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To build without installing the Android toolchain locally, open the repository's
**Actions** tab, run **Build Android APK**, then download the
`luau-playground-android-debug` artifact from that workflow run.

## Current simulator scope

The app runs Luau locally with a restricted environment. It exposes
`print`, `Vector3` construction and basic arithmetic, `Color3.new` /
`Color3.fromRGB`, Euler `CFrame.new` / `CFrame.Angles` composition, and a small
`Instance` hierarchy with `Parent`, `GetChildren`, `GetDescendants`, `IsA`, and
`Destroy`. Parts below `workspace` inherit parent `Pivot` transforms and render
their position, size, orientation, color, and block/ball/wedge shape. The
preview has grid/axes, tap-to-select property editing, frame/reset camera,
drag-to-orbit, and pinch-to-zoom. The API is a local simulation, not Roblox's
engine; physics, exact engine semantics, and non-Euler rotation features are
not implemented.

Scripts are saved locally as multiple named projects with debounced recovery
drafts. The project menu supports create, rename, duplicate, delete, single
script import/export, and bounded ZIP bundle import/export. The editor includes
syntax colors, line numbers, smart indentation, live Luau suggestions,
undo/redo, paired delimiter insertion/overtype/deletion, block-aware
indentation with `end`/`until` completion, API insertion suggestions, runnable
examples, and output copy/clear controls. Runtime errors navigate to their
reported source line. Toggle a breakpoint at the cursor and choose **Run to
breakpoint** from **Debug**. **Step** replays from the start to the next line;
it is not a state-preserving debugger.

The **More** menu also provides case-insensitive find/next, exact replace,
function outline and line navigation, a searchable offline API reference,
editable local snippets, and editor font/contrast preferences. Projects can
contain multiple named files; a script can load another file with
`require("ModuleName")`, which runs that module once and caches its return
value. The simulator includes a deliberately limited `TweenService` whose
`Play()` applies goal properties immediately, plus a `RunService` that emits
one simulated Heartbeat after script completion rather than running a real-time
frame loop.

Choose **Scan** in the editor toolbar to capture a photo or select an image,
crop and straighten it, then review the recognized Luau with an OCR confidence
score before replacing or inserting it.
Recognition uses a bundled Tesseract language model and has no network or
model-download dependency. For the strongest offline accuracy, photograph
printed or clear handwritten code in good light, with the entire line of code
visible and a plain background.

The interface uses a compact stacked workspace on phones and a side-by-side
editor/preview layout on wide screens. Rotating the device reflows the
workspace, and the app icon and touch controls use Android 5-compatible
resources and widgets.

Run the native simulator regression tests on a host with CMake and a C++17
compiler:

```sh
cmake -S tests -B build/engine-tests
cmake --build build/engine-tests --parallel
ctest --test-dir build/engine-tests --output-on-failure
```

The GitHub Actions workflow also runs Android UI smoke tests on API 21 and API
35 emulator images before publishing the build artifact.

Each run is limited to 256 KiB of source, 32 MiB of VM allocations, 32 KiB of
output, and approximately two seconds of execution. File access, `os`,
`debug`, `require`, and Roblox client injection are not provided.

Luau is included from [luau-lang/luau](https://github.com/luau-lang/luau) at
release `0.751`; its MIT license is in `third_party/luau/LICENSE.txt`.
