# firering / AimRing TH — fork maintenance

Thai-localised fork of **AimBuddy** (aim assist / overlay bot for Android shooters: screen capture + NCNN detector + second-finger touch through Shizuku or root). Skill name requested as `firering`; the project itself is called **AimRing TH**.

## 1. Repos and identity

| What | Where |
| --- | --- |
| Our fork | `https://github.com/hunterklewan/aimring-th` (branch **`master`**) |
| Upstream | `https://github.com/1337Xcode/AimBuddy` (branch **`master`**) |
| Local clone | `~/aimring-th` |
| Package / app id | `com.aimbuddy` (keep it: same id + same signing key = installs over the old copy) |
| Version source | `gradle.properties` → `aimbuddy.versionName` / `aimbuddy.versionCode` (single source of truth; `app/build.gradle` reads them) |
| Branding | `Project.kt` — `OWNER = "hunterklewan"`, `ORIGINAL_OWNER = "1337Xcode"`; the app-update feed reads our releases |
| Thai UI | `app/src/main/res/values-th/strings.xml` (+ `values/`, `values-ru/`, `values-zh/` all carry the AimRing TH name) |

## 2. Layout worth knowing

- `app/src/main/java/com/aimbuddy/` — `MainActivity`, `Project` (repo constants), `StaticField` (persisted prefs), `Http`, `update/` (`AppUpdater`, `ReleaseFeed`), `ui/settings/SettingsScreen.kt`, overlay/renderer, `detector/` (NCNN wrapper + GPU guard), `touch/` (Shizuku/root touch helper `libaimtouch.so`).
- `app/src/main/cpp/` — CMake + ncnn glue. `ndkVersion = '29.0.13113456 rc1'`, `abiFilters 'arm64-v8a'`, ncnn from `app/src/main/ncnn-<ver>-android-vulkan`.
- `model/` — the **model store**: `index.json` (schema 1: id/title/description/version + `param`/`bin`/`profile` entries with size + sha256), one folder per model, `index.py` regenerates the hashes. The app downloads these over HTTP and verifies size+sha256 before swapping.
- `training/` — Python: universal labelling, teacher models, ONNX→NCNN export (`training/universal/`), plus tests.
- `site/` — GitHub Pages (`deploy-pages.yml`).
- `.github/workflows/` — `build-apk.yml` (debug APK on push to master), `release.yml`, `models.yml`, `deploy-pages.yml`. **GitHub Actions is billing-locked for this account**, so builds are done on Kaggle instead (see §5).

## 3. Upgrade to a newer upstream (the routine that works)

```bash
cd ~/aimring-th
git fetch upstream master                     # upstream remote = https://github.com/1337Xcode/AimBuddy.git
git log --oneline -1 upstream/master
git rev-list --count HEAD..upstream/master    # how far behind
git checkout -B th-upgrade upstream/master
git cherry-pick --no-commit <our-branding-commit>   # our single squashed commit, e.g. a559667
```

Conflicts are almost always exactly three files: `values/strings.xml`, `values-ru/strings.xml`, `values-zh/strings.xml`, because our commit renames AimBuddy → AimRing TH. Resolve mechanically — **take upstream, then rename**:

```bash
for f in app/src/main/res/values/strings.xml app/src/main/res/values-ru/strings.xml app/src/main/res/values-zh/strings.xml; do
  git checkout --ours "$f" && sed -i 's/AimBuddy/AimRing TH/g' "$f"
done
git add -A
```

Then:
1. Check Thai coverage against the new English keys (`values-th/strings.xml`): list keys in `values/strings.xml` that are missing from `values-th/` and translate them (fallback is English, but the user reads Thai). One-liner used last time:
   `python3 - <<'PY'` with regex on `<string name="([^"]+)"` for both files, print the missing ones.
2. Bump `gradle.properties`: `aimbuddy.versionName=<upstream>-th` (e.g. `0.1.1-th`) and `aimbuddy.versionCode=+1`.
3. Verify the model store grew: `python3 -c "import json;print([m['id'] for m in json.load(open('model/index.json'))['models']])"` and that each `model/<id>/` has `model.param|bin|json`. New upstream models appear automatically because `index.json` comes from upstream.
4. Commit once, `git branch -f master HEAD`, then push with `-f` (history is rewritten).

**Why the fork exists:** Thai UI + round target rings + own icon + own release feed. Nothing else should diverge, so keep exactly one branding commit — that is what makes the cherry-pick cheap.

## 4. Models (the thing users ask about)

- The APK **carries no model**. On first run the Models screen lists `model/index.json` from our repo and downloads the weights; the old model stays until the new one is complete.
- Current ids: `aimbuddy-general` (General 2, cross-game), `aimbuddy-first-person`, `aimbuddy-third-person`.
- If a release "has no new models", check that `model/index.json` and `model/<id>/` came from upstream and that the release asset list / `models.yml` is current; the app reads the store from the repo, not from the APK.
- Importing your own model: pick a `.tflite`, or `.param` + `.bin` together — the import runs in its own process and refuses NCNN weights that belong to another network.

## 5. Build

- Upstream CI: `build-apk.yml` needs JDK 17, `platforms;android-35`, `build-tools;36.0.0`, `ndk;29.0.13113456`, `cmake;3.22.1`; produces `app/build/outputs/apk/debug/app-debug.apk`.
- **GitHub Actions is unusable** ("account is locked due to a billing issue") — build on Kaggle with the same recipe used for MicMask Pro TH: install the SDK/NDK/CMake packages, `chmod +x gradlew`, `./gradlew assembleDebug`, then fetch the APK from the kernel output with the Kaggle REST API (`GET /api/v1/kernels/output?userName=…&kernelSlug=…` → `kaggleusercontent.com` URL → `curl -L -C -`).
- Debug builds are signed with the debug keystore, so they only replace each other; for install-over-old use the same keystore as the previous AimRing TH release.

## 6. Gotchas

- `pkill -f <script>` kills the calling shell if the command line matches — target the full interpreter path.
- Adreno 840 crash was fixed by ncnn `20260526`; do not roll the prebuilt back. The app also keeps the GPU off after a crash ("GPU guard").
- No usable touchscreen (emulators/cloud phones) → touch helper refuses; the diagnostics screen now names every input device and why it does not fit.
- `values-th/strings.xml` must stay in sync with `values/strings.xml` key names or Android shows the English string — after every upgrade run the missing-key check in §3.

## 7. Kaggle build (working setup, 2026-12-02)

GitHub Actions is billing-locked, so there is a private Kaggle kernel instead:

- Kernel: `autoscreenlineman/aimring-th-build` (python notebook that writes `build.sh` and runs it via subprocess — Kaggle script kernels only accept python/r/rmarkdown).
- Local folder `~/aimring-build/`: `build.sh` + `push.js` (REST `POST /api/v1/kernels/push`, embeds `build.sh` and base64 of `~/micmask-kaggle/micmask-test.keystore` in the driver cell).
- SDK packages: `platforms;android-35`, `build-tools;36.0.0`, `ndk;29.0.13113456`, `cmake;3.22.1`; build `./gradlew --no-daemon :app:assembleDebug`; then `zipalign -f 4` + `apksigner sign --ks aimring.keystore --ks-key-alias micmask` (store/key pass `micmasktest`).
- Fetch the APK: `GET https://www.kaggle.com/api/v1/kernels/output?userName=autoscreenlineman&kernelSlug=aimring-th-build` → pick `files[].fileName == "AimRing-TH.apk"` → `curl -L -C - "<url>"`. `kaggle kernels output` is unusable here.
- **Package ids:** release `com.aimring.th`, debug `com.aimring.th.debug` (applicationIdSuffix). A debug APK therefore installs **side by side** with the release one — if the user wants to replace their existing AimRing, build a release variant or drop the suffix.
- Build takes ~12 min; first run ~17 min (SDK download).

### Gotchas found while building
- Upstream's `values/strings.xml` no longer has `about_based_on`, but our `SettingsScreen.kt` row reads it → `Unresolved reference 'about_based_on'`. Keep the key in `values/`, `values-ru/`, `values-zh/` (and `values-th/`) after every upgrade.
- Signing: the APK is signed with the MicMask test key (`ad8ff0ba…686863`) so our builds replace each other.

## 8. Thermal cap and hidden capture (2026-12-02)

- **Thermal speed cap is now user-controlled.** `ThermalGovernor.apply()` reads prefs `noThermalLimit` (`"1"`/`"0"`, missing = on) via `KEY_NO_THERMAL` in `ThermalGovernor.kt`; on = `setDetectionRateLimit(0f)` always (full rate), off = upstream behaviour (30/s moderate, 15/s severe). UI: Settings › Performance (`PerformanceGroup` in `SettingsScreen.kt`), strings `settings_performance` / `s_no_thermal*` in values, th, ru, zh.
- **Capture needs MediaProjection in this app.** `CaptureSession` (VirtualDisplay + ImageReader) is the only path, so the system asks to start capture every session and the green dot shows. There is no Shizuku-based capture here.
- **How a no-permission capture looks** (reference: user's `/storage/emulated/0/AndroidCSProjects/Aimai`, "ultra" mode): a helper process running as shell through Shizuku exposes a `SystemIPC` binder; the app hands it an `ImageReader` Surface via `TRANSACTION_START_HIDDEN_DISPLAY`, the shell side creates a hidden `VirtualDisplay` (no `MediaProjection`, no dialog, no green dot) and stops it with `TRANSACTION_STOP_HIDDEN_DISPLAY`. Porting this to AimRing means writing that shell-side helper plus its binder + fallback to MediaProjection — a real feature, not a patch.
- Reading the user's huge reference zips: extract under `$HOME` (never on `/sdcard`, 700 MB+), inspect, then `rm -rf` the copy and leave the original zip untouched.

## 9. Hidden mirror through Shizuku (implemented 0.2.0-th)

Ported from the user's AiMai "ultra" mode, which works exactly this way:

- `app/src/main/aidl/com/aimbuddy/IHiddenCapture.aidl` — `start(in Surface, int w, int h)`, `stop()`, `frames()`.
- `HiddenCaptureService` — declared in the manifest, run **as shell** through `Shizuku.bindUserService`; it calls the hidden static `DisplayManager.createVirtualDisplay(name, w, h, displayIdToMirror=0, surface)` by reflection. Shell holds `CAPTURE_VIDEO_OUTPUT`, so the call is allowed and **no capture dialog and no recording dot appear**. `buildFeatures { aidl = true }` is required.
- `HiddenCapture` (app side) — `available()`, `connect()` (5 s latch), `start(ctx, surface, w, h)`, `stop()`; it keeps the `UserServiceArgs` so `unbindUserService` gets the same instance.
- `CaptureSession` has a second constructor `CaptureSession(context, densityDpi, onEnded)` that mirrors through `HiddenCapture`; `resize()` restarts the shell display on a fresh reader surface; `stop()` calls `HiddenCapture.stop()`.
- `MainActivity.requestScreenCapture()` skips the permission dialog when prefs `hiddenCapture` is on (default on) and Shizuku is available, calling `AssistService.startHidden()`; the service reads the `hiddenOnly` extra so null projection data does not fail the start. Any failure inside `beginCapture` falls back to the MediaProjection path.
- Settings › Performance holds both switches: **No thermal limit** (`noThermalLimit`) and **No capture permission (Shizuku)** (`hiddenCapture`).
- Release upload: `POST /repos/hunterklewan/aimring-th/releases` then `POST https://uploads.github.com/repos/.../releases/<id>/assets?name=<file>` with the APK as `--data-binary`. Release `v0.2.0-th` (id 466406777) carries `AimRing-TH-0.2.0-th-debug.apk`.
