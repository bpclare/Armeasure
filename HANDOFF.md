# Handoff: AR Measure

## Identity

Repo bpclare/Armeasure (public). App "AR Measure", package com.bpclare.armeasure. Owner: Bryan, building it through
Claude from his phone. Global rules in bpclare/workingwithme.

## What it is

An Android app that measures things in 3D with the phone camera (Google ARCore) and keeps the numbers and photos on
the phone. Items (a car seat, a cushion, anything) follow a checklist (car seat, box) or free measuring. LINE is two
taps (straight 3D distance); TRACE is taps along a curve, added up. SAVE or PHOTO + SAVE (the camera picture with the
line and length drawn on). A tape reading can be typed over any measurement. Export is a ZIP (summary, CSV, JSON,
photos). Started from Contrain's AR window measure (bpclare/Contrain `web/photos/src/measure/`).

## How to work on it

- JDK 17+ and the Android SDK (platform 36). The cloud container needs the SDK installed: command-line tools from
  dl.google.com into /opt/android-sdk, then `sdkmanager "platforms;android-36" "build-tools;36.0.0"`, and
  `local.properties` with `sdk.dir=/opt/android-sdk` (gitignored).
- `./gradlew testDebugUnitTest` for the tests; `./gradlew assembleDebug` to check it builds.
- Work goes to the `next` branch; `main` moves only when Bryan says "ship" (see CLAUDE.md). After a ship, check the
  run in Actions and download the release's APK to confirm the signer and versionCode.

## Things that would be got wrong

- The signing key: CI signs with `app/release.keystore` and the KEYSTORE_PASSWORD secret. A different key means the
  phone refuses every update; never regenerate it.
- The update check reads the LATEST release of bpclare/Armeasure. versionCode comes from the tag (vN). A release must
  carry exactly one `.apk` asset. Builds made by hand are versionCode 1; CI's are run number + 1.
- An APK wrapper around a web page cannot do AR (Android's WebView has no WebXR). Stay native.
- Compose BOM 2026.x needs Android Gradle plugin 9.1 and compileSdk 37; the project is on AGP 8.13.2, compileSdk 36,
  BOM 2025.12.01 on purpose. Upgrading is its own step.
- AR accuracy is unproven until Bryan's tape comparison. Don't claim inches of accuracy that haven't been measured.
- The ARCore hit test accepts depth points, planes (inside their outline) and feature points, nearest first.
- Nothing is hard-deleted except DELETE FOREVER in Trash: items and checklists carry deletedAt, measurements carry
  deletedAt, plain photos move to deletedPhotos. Lists, exports and "measured" checks must use `item.live`.
- Back rules live in `MainActivity` (the screen stack, root Back minimizes) and in each editor's BackHandler (saves or
  keeps a draft). Every new screen or layer needs a test in BackNavigationTest or ArPanelsBackTest.
- The look lives in `ui/Common.kt` (colors, the tape-print face, AppTheme) and `ui/Parts.kt` (TopBar, BottomBar,
  MainButton, SecondButton, Readout, TapeBlade, StatusDot, ListCard). Build screens from those; yellow is only for the
  main action and the readout, green only for measured. New or changed screens need a Before / After mockup first:
  the ScreenshotTour test makes the Before pictures.
- Scans: `scan/` (Tsdf fusion, SurfaceNets mesh, MeshFiles GLB/OBJ, SurfacePath, Picking, MeshView renderer and
  orbit camera, ScanActivity and its controls); the viewer is `ui/ScanScreen.kt`. A scan's model is stored as GLB in
  the item's folder; scan measurements carry `scanId` and are never smoothed. Fusion was only tested on synthetic,
  noise-free depth: real ARCore depth on Bryan's phone is the open question.
- Scan logs (Nov 29): `scan/ScanLog.kt` writes log.txt, log.json and recording.bin (raw depth, confidence, color,
  pose of every third fused frame, up to 200) to Downloads/AR Measure/Scan logs. Replay one here with
  `./gradlew testDebugUnitTest --tests '*ScanReplay*' -Preplay=<zip> [-PreplayVoxel=.. -PreplayMaxDepth=.. -PreplayMinConfidence=.. -PreplayMinWeight=.. -PreplayTag=..]`.
- Checklists live in `files/checklists.json` (seeded from `Checklists.DEFAULTS` the first time). Items refer to one by
  id; steps match measurements by name.

## Current work

Nov 29, 2026: live depth scan shipped (see docs/progress/scan-2026-11-29.md). The hammer log (build 7) showed the
phone scores raw depth far lower than the old bars allowed, and the hammer was hand-held (moving items cannot be scanned:
depth comes from the phone's own motion). Shipped Dec 2 as build 8 (checked: release v8, signed with
the usual key): the "How sure the depth must be" setting (Normal by default) and the live "Not getting depth" warning.
Waiting on Bryan's next log: the hammer set down, scanned on Normal, with his tape numbers.

Dec 12, 2026: Bryan bought a Creality Pika (handheld laser scanner). Shipped Dec 16 as build 9 (checked: release v9, signed with the
usual key): "Add a 3D file" on an item opens OBJ, STL, PLY, GLB (or a ZIP of one) as a scan, thinned to 250,000 triangles at most, original kept and
sent with it, units (mm by default) changeable on the scan. Plan and steps: docs/progress/import-2026-12-12.md. Read a log with the recording reader in the decisions above, or
replay it with ScanReplay (see `app/src/test/.../ScanReplay.kt`).


Build 3 (Nov 18, 2026): the app brought in line with the global rules, editable checklists, the Fold. Waiting on
Bryan's first real test on a seat.

## In flight / waiting on Bryan

- His first seat test with a tape alongside (docs/for-bryan.md).
- Rule fixes answered Nov 18 (docs/decisions.md) and built; progress in docs/progress/rules-fixes-2026-11-18.md.

## Next

Whatever the seat test shows; then the rule fixes he picks.
