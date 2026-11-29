# AR Measure

An Android app for measuring things in 3D with the phone's camera (ARCore), with photos, all kept on the phone. Built
for car seats first (a cover's measurements), but it measures anything: start an item, follow a checklist or name
each measurement, and export a ZIP to send on.

Started from Contrain's AR window measure (`web/photos/src/measure/` in bpclare/Contrain): the same idea of a ring
at the screen's center where a tap puts a point, the tape's quarter-inch display and parsing, the photo with the
measurement drawn on. Native instead of WebXR because an APK's WebView has no AR, and ARCore's depth finds a point on
any surface (fabric, curves), where the window tool needed a flat wall.

## Measuring

- **LINE**: put the ring on where it starts, tap anywhere; on where it ends, tap. The straight distance in 3D.
- **TRACE**: tap along a curve (over a seat's bolster, round a cushion's front); the pieces are added up, close to a
  tape laid along it.
- **Save** keeps the number; **Photo + Save** keeps the camera's picture with the line and length drawn on. The next
  checklist step comes up, so a whole seat is measured without leaving AR. **Undo** takes the last point back. On an
  item, **Measure next** goes straight to the next step on its checklist.
- Each measurement can take a tape reading typed over it (the app shows how far AR was off), be renamed, retaken or
  deleted. Inches (to the ¼) or centimeters, switched on Home.
- Best from 1 to 3 feet away, in good light, moving the phone slowly at first so ARCore can find its place.
- Works with the Fold closed or open, upright or sideways. Light or dark follows the phone.

## Checklists, Trash, Settings, Help

- Checklists (car seat, box, and any you make) are edited in Settings: rename, reorder, add, remove, straight line or
  trace. Removed steps stay restorable on the checklist.
- Nothing is deleted for good by accident: a deleted measurement or photo is listed at the bottom of its item with
  RESTORE, a deleted item or checklist goes to Trash, and UNDO shows right after any delete. A RETAKE keeps the old
  reading as a deleted one.
- Editors are full screen; Back keeps what was typed. At Home, Back puts the app in the background.
- Help (Home, ⋯) and the ? on the AR screen explain measuring. The build and its commit are at the bottom of Home's ⋯
  menu.

## The look (Nov 29, 2026)

Taken from a tape measure: neutral screens, tape-blade yellow with black ink for the main action and the readout,
green only for measured, red only for delete, numbers in a condensed tape-print face (Barlow Semi Condensed, OFL,
`docs/design/OFL-Barlow.txt`). The main action sits in a bottom bar. Tokens and parts: `ui/Common.kt`, `ui/Parts.kt`.
Review and mockups: `docs/design/`. Real screenshots of every screen: `./gradlew testDebugUnitTest -Pscreenshots
--tests '*ScreenshotTour*'` (into `app/build/screenshots`).

## Scanning (Nov 29, 2026)

- **Scan** on an item: sweep the phone round the seat; a white wireframe shows the shape forming (like a Quest room
  scan); within about 2 feet a spot also gets fine detail (green). Pause, Finish scan. Two levels (`scan/ScanVolume.kt`):
  a 1.5 cm volume for the whole shape and a 5 mm one for depth within 0.65 m, each a `scan/Tsdf.kt` turned into a
  colored mesh (`scan/SurfaceNets.kt`); the model uses the fine surface where it exists. Saved as GLB in the item's
  folder. An item can hold several scans. Each scan also saves a log to Downloads (`scan/ScanLog.kt`).
- On a scan: one finger turns the model, two zoom and move it. Tap two points: **Along the surface** follows the
  shape (`scan/SurfacePath.kt`: shortest route on the mesh, then pulled tight), **Straight** is the direct line;
  **Save measurement** adds it to the item. ⋯: Rename, Save 3D files (OBJ and GLB), Share, Delete scan.
- The phone (Fold 8 Ultra) has no depth sensor: depth comes from motion, best 1 to 3 feet away in good light.

## Storage

Items live in the app's own files (`files/items/<id>/item.json` and its photos). No server, no account. **Save to
phone** and **Share** (the item's ⋯ menu) write `summary.txt`, `measurements.csv`, `item.json`, the photos and each scan as GLB and OBJ, to
`Downloads/AR Measure/` or the share sheet. Uninstalling the app deletes its items, so export what you want to keep.

## Install and updates

1. On the phone, open the repo's **Releases**, download the latest `measure-N.apk`, open it, and allow installs
   from the browser when Android asks.
2. After that the app checks GitHub when it opens; **Update ready → INSTALL** downloads the new build and Android asks
   once to confirm (the first time, allow installs from AR Measure).

Work collects on the `next` branch; `main` moves only when Bryan says "ship". Every push to `main` runs
`.github/workflows/release.yml`: the unit tests, then a release `vN` with the signed APK.
The repo is public so the app can read its releases without a login (and public repos' Actions minutes are free).
The key is `app/release.keystore`; its password is the `KEYSTORE_PASSWORD` secret. Keep the password: a build signed
by another key can't update the installed app.

## Building here

JDK 17+, the Android SDK (platform 36). `./gradlew testDebugUnitTest` for the tests, `./gradlew assembleDebug` for a
debug APK, `KEYSTORE_PASSWORD=... ./gradlew assembleRelease -PversionCode=N` for a release one.

## Layout

- `geo/Geometry.kt`: distances, traces, inches and centimeters, tape parsing, the projection. Pure, unit-tested.
- `data/`: the model and its JSON, the on-phone store with Trash, the checklists and their store (`Templates.kt`).
- `ar/`: the AR screen (`MeasureActivity`), the frame loop and hit test (`MeasureRenderer`), the camera background,
  and the overlay drawn on the screen and on the photo.
- `ui/`: Home, the item screen, the full-screen editors, Settings (checklist editor, Trash, Help), export, the theme.
  `MainActivity` holds the screen stack and the Back rules.
- Tests: `app/src/test/`: the logic, plus Back on every screen and layer (Robolectric, no phone needed).
- `update/Updater.kt`: the GitHub release check, download and install.
