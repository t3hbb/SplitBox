# SplitBox code audit — 2026-12-16

Scope: full source (11 Java files, ~1.2k LOC), merged APK, manifest, gradle config,
git history, lint, and on-device behaviour on an API-34 emulator. Everything below
was either read in source, measured on the built artifact, or observed on-device.

## Verified facts (not assumptions)

- APK `apk/Splitbox-v1.0.1.apk`: `dev.splitbox`, versionCode 2 / versionName 1.0.1,
  minSdk 26, targetSdk 36, signed with the rotated private key (cert `f6b7a793…`).
- Permissions in the **merged** manifest: exactly one real one,
  `REQUEST_INSTALL_PACKAGES` (plus the AGP-injected
  `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which is automatic and harmless).
  No `INTERNET`. The README's privacy claim holds.
- Exported surface: `MainActivity` (launcher), `FileProvider` (`exported=false`),
  androidx `InitializationProvider` + `ProfileInstallReceiver`. Nothing else.
- Git: no keystore, no passwords anywhere in history. `*.keystore`, `*.jks`,
  `keystore.properties` gitignored.
- Lint (AGP 8.10.1): 1 error + 32 warnings. The error is the Windows path in the
  untracked `local.properties` (cosmetic, never shipped).
- On-device (API-34 emulator, `range_test` AVD): app installs, launches, UI renders.
  Two behaviours below were **observed**, not inferred.

## Critical

**C1. `InstallReceiver` is never declared in the manifest — install results never arrive.**
`app/src/main/AndroidManifest.xml` declares only the activity and providers. The
`BroadcastReceiver` used for `PackageInstaller` session callbacks is not declared,
so the system's result `PendingIntent` has no registered receiver to deliver to.
Observed on device: `dumpsys package` resolver table contains only the androidx
receiver; firing an explicit `am broadcast -n dev.splitbox/.InstallReceiver` with
the app in the foreground produced **no dialog** (the failure path would show one).
Consequences: no success snackbar, no failure dialog with the system's reason,
cache files in `cacheDir/apks` are never deleted, `installedGroups` accumulates.
Fix: add `<receiver android:name=".InstallReceiver" android:exported="false" />`
(no intent-filter needed; the explicit PendingIntent from the same app is enough).

## High

**H1. `AppSheet` keeps state in instance fields, not `arguments`.**
`AppSheet.forApp(...)` sets fields on the fragment. On rotation or process death
FragmentManager recreates the fragment with the empty constructor → `pkg`,
`label`, `icon`, `apkPaths` are null → sheet renders blank / "package:null".
Fix: pass everything in a `Bundle` via `setArguments`.

**H2. `CompatSheet` uses a `static` field for its payload.**
Survives configuration change, dies with the process (then the sheet silently
dismisses), and pins drawables/groups between sheet instances. Same fix as H1.

**H3. `ApkToolbox.detectAbi()` returns only the FIRST `lib/<abi>/` entry.**
A universal APK containing both `lib/arm64-v8a/` and `lib/armeabi-v7a/` yields
whichever comes first in zip order → on an arm64-only device a perfectly installable
APK can be reported as an ERROR ("Built for armeabi-v7a"). Fix: collect all ABIs
present and error only when NONE is in `Build.SUPPORTED_ABIS`.

**H4. Install state is lost on rotation.** `InstallFragment.installedGroups` is a
plain field; `MainActivity`'s fragment cache is rebuilt on rotation, so a result
arriving after a rotation can't be matched to a group and the success/failure
label degrades. Also `InstallReceiver.listener` is `static` and holds the fragment
(a leak across configuration changes).

## Medium

**M1. `SplitInstaller.install()` runs on the main thread.** Called directly from
the click handler; the whole APK is streamed into the session synchronously.
Large bundles → jank/ANR. Move to a background executor (the result callback is
async anyway).

**M2. `analyzeAsync` captures `requireView()` before going off-thread** and calls
`sheet.show(getChildFragmentManager())` from the main-thread post without an
`isAdded()` guard → `IllegalStateException` if the fragment detached mid-analysis.

**M3. Cache hygiene.** Files copied to `cacheDir/apks` are deleted only on install
success; failures, abandons and partially-copied files stay forever. No startup
sweep. `copyToCache` also swallows every error per URI (`catch (Throwable ignored)`),
so a failed copy is indistinguishable from "not an APK" and the user gets a
misleading "skipped" warning.

**M4. No signature-consistency or versionCode/downgrade pre-check.** The README
says "checks every part": package name, min/target SDK and ABI are checked,
but not that base+splits share a signing certificate, nor that the version isn't a
downgrade. The system then fails with an opaque message.

**M5. `FileProvider` uses `<root-path name="root" path="/" />`** — the entire
filesystem is shareable via the provider (to whoever you share with). It is
`exported=false` with grants only on share, so exposure is bounded, but
`cache-path` (+ a restricted path for installed-APK sharing) would be tighter.

**M6. Per-operation `Executors.newSingleThreadExecutor()`, never shut down** in
`InstallFragment.analyzeAsync` and `AppsFragment.loadApps` — one idle thread per
operation. Use one shared executor.

**M7. Lint is neutered and unenforced.** `checkReleaseBuilds false` +
`abortOnError false` mean nothing ever blocks on lint; there is no CI and no tests.
At minimum run `./gradlew lint` in CI.

**M8. No `distributionSha256Sum` in `gradle-wrapper.properties`** — supply-chain
hygiene for the Gradle distribution itself.

**M9. `canRequestInstallPermission()` reflection is theatre.** It first tries
`canRequestPackageInstages` (a typo'd method that never exists), then the real
`canRequestPackageInstalls()`, which has existed since API 26 = minSdk. Call it
directly.

## Low / hygiene

- **L1.** `AboutFragment` hardcodes `"1.0.0", 1` — observed on device: About shows
  "Version 1.0.0 (1)" while the package is 1.0.1 (2). Use `BuildConfig` (enable
  `buildFeatures { buildConfig true }`).
- **L2.** `DefaultLocale`: `f.getName().toLowerCase()` in `detectAbi()` without a `Locale`.
- **L3.** Lint warnings worth clearing: 3× `PluralsCandidate`, 3× `NotifyDataSetChanged`,
  12× `UnusedResources`, 2× `Overdraw`, 4× "node replaceable by compound TextView".
- **L4.** Dead code: empty `if (started > 0 && installedGroups.size() == 1) {}` in
  `InstallFragment.startInstall`; empty `else if` branch in `ApkToolbox.analyze`.
- **L5.** Hardcoded user-facing fragments in code ("v" prefix, "Version ", "B"/"MB")
  — fine for one locale, hurts later i18n.
- **L6.** `getPackageArchiveInfo` is deprecated (still correct); no
  `dataExtractionRules` for the `allowBackup=true` posture; no predictive-back
  handling despite `enableOnBackInvokedCallback=true` (harmless).

## What is genuinely good

- One permission, no network, no telemetry — verified in the merged manifest.
- Minimal exported surface; FileProvider not exported; grants only on share.
- `PendingIntent.FLAG_MUTABLE` (required for package-installer sessions) with a
  unique requestCode; `FLAG_UPDATE_CURRENT` is safe here.
- Edge-to-edge insets handled for targetSdk 36; Material 3 + dynamic colour done properly.
- Analysis (parse/ABI/SDK checks) already runs off the main thread for the list paths.
- `<queries>` filter present for package visibility on API 30+.
- Signing key rotated out of git; history rewritten; secrets gitignored.

## Suggested fix order

1. C1 manifest receiver (one line; restores all install feedback + cleanup).
2. H1/H2 argument bundles; H3 ABI set; H4 save install state.
3. M1 background install; M2/M3 guards + cache sweep.
4. L1 version label via BuildConfig; M9 reflection cleanup.
5. M7/M8 CI + wrapper checksum; then lint-warning sweep.

---

## Post-audit fixes (v1.0.2) — applied and device-verified

All of the following were fixed, built, installed on an API-34 emulator and
verified by hand or by logcat.

**NEW CRITICAL (found during verification, after the original audit):**
`InstallReceiver` treated every non-zero status as failure. On Android 14+
the system answers a sideloaded update commit with
`STATUS_PENDING_USER_ACTION` (value **-1**, verified with javap against
android-36) plus a confirmation Intent under `android.intent.extra.INTENT`
(NB: some releases use `android.content.pm.extra.INTENT`; accept both).
Symptom before the fix: "Install failed — <app> — Install failed" with an
empty reason, even though the update was perfectly valid (the same APK
installs fine via `pm install -r`, which is pre-approved). Fix: on -1, launch
the confirmation intent with `FLAG_ACTIVITY_NEW_TASK` and wait; the final
status arrives in a second broadcast. Verified end-to-end: confirmation
dialog -> tap Update -> `status=0 INSTALL_SUCCEEDED` -> package updated.

**C1** `InstallReceiver` now declared in the manifest (`exported=false`).
Verified: results delivered (failure reasons shown verbatim, e.g.
`INSTALL_PARSE_FAILED_NO_CERTIFICATES` for a certificate-less APK).

**H1** `AppSheet` state moved into the fragment `arguments` bundle; the icon
is re-loaded from `PackageManager` instead of being stashed on the fragment.
Verified: sheet renders icon + metadata after open.

**H2** `CompatSheet` groups live in a static registry keyed by a UUID stored
in `arguments`; the entry is replaced whenever a new sheet opens (at most one
sheet is visible at a time), so it survives any number of rotations and the
map cannot grow.

**H3** `detectAbi` -> `detectAbis`: every `lib/<abi>/` entry in the group is
collected and the install is only rejected if NONE match the device; fixes
false rejections of universal APKs on arm64-only devices. Also adds
`Locale.ROOT` to the filename-hint lowercasing.

**H4** `installedGroups` made static so an in-flight install survives
rotation; the shared `installExecutor` keeps staging off the main thread;
failed groups are removed from the registry; the dead
`installedGroups.size() == 1` branch is gone.

**L1** About tab version now comes from `BuildConfig.VERSION_NAME/VERSION_CODE`
(`buildConfig true` enabled). Verified: shows "Version 1.0.2 (3)".

**M1** `SplitInstaller.install` runs on a shared single-thread executor
instead of the main thread.

**M9** `canRequestInstallPermission` calls `canRequestPackageInstalls()`
directly (API 26 = minSdk); the typo-first reflection is gone. Verified:
permission card hidden once granted.

**M10 (new, minor)** `InstallReceiver` logs the full result bundle at INFO
while diagnosing; keep or strip before a store release.

### Still open (unchanged from the audit)
M2 async-UI guards, M3 cache sweep on start, M4/M5 signature + downgrade
pre-checks, M6 FileProvider breadth, M7 CI, M8 wrapper checksum, the lint
warning sweep, and the unused-resource cleanup.
