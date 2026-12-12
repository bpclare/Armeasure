# Decisions

Bryan's answers, newest last. A later answer names what it replaces.

| Date | Question | Answer (his words where given) |
|---|---|---|
| Nov 17, 2026 | What to build | "take contrains ar measurement tool and camera controls and build it out in a separate app to measure things like a vehicle seat to get measurements for a cover" |
| Nov 17, 2026 | Where data lives | "store everything locally no need for a database": measurements and photos on the phone |
| Nov 17, 2026 | How it ships | "Can it just be a GitHub repo and an apk I install from git?" with automatic updates: a public repo, an APK per GitHub release, the app checks for a newer release on launch and offers INSTALL |
| Nov 17, 2026 | Phones and users | "just android just me using it". So native Android (ARCore), not a web page; no accounts |
| Nov 17, 2026 | What it measures | "it won't just be for car seats that's just one example and one of the first things I want to try": general items, car seat as the first checklist |
| Nov 17, 2026 | Repo name | "measure", then created as "Armeasure" (replaces "measure") |
| Nov 18, 2026 | Bring the app in line with the new global rules (theme follows the phone, full-screen editors, restorable deletes, in-app help, commit shown, no dashes) | "Fix all now" |
| Nov 18, 2026 | Mockups for those rule fixes | "Build straight" (no mockup round for rule fixes) |
| Nov 18, 2026 | Checklists | "Editable in settings": add, rename, reorder, remove steps; make new checklists; car seat and box become starting copies |
| Nov 18, 2026 | Fold | "Both": AR works folded or open, turned any way |
| Nov 19, 2026 | New global rule: nothing goes live until "ship" | "Wait for ship". Work collects on the `next` branch; `main` (which publishes the phone update) moves only when Bryan says ship. Replaces "every push to main releases" |
| Nov 19, 2026 | New global rule: checks use zero Actions minutes | "Keep GitHub building updates". The repo is public, so the release build on Actions costs no minutes; tests still run in the session first |
| Nov 19, 2026 | New global rule: normal-case labels, build number in the menu | "When next touched". Each screen changes the next time it is worked on for another reason |
| Nov 29, 2026 | Tracing round a shape: "When 2 measurement points are on top of each other when measuring a curve that should complete a circle and close the measurement" | Close it "Both" ways: snap when the ring is over the first dot (or within about an inch of it), and a Close loop button from 3 points. After closing: "Stop and wait" for Save or Photo + Save; Undo reopens |
| Nov 29, 2026 | Design pass: "Use our design plugins and let's make the app sleek and user friendly". Mockups (Before / After) | "Build it as shown": tape-yellow main buttons and readout, green only for measured, main action in a bottom bar, build number in the ⋯ menu, every screen including those not shown |
| Nov 29, 2026 | Typeface for numbers | "Tape print for numbers": Barlow Semi Condensed for big numbers and titles, built into the app |
| Nov 29, 2026 | "Can we offer to smooth a curve also?" | Smoothing does "Both": evens out shaky points, then rounds the corners between taps so the length follows the curve. Offered "On the measurement" (a Smooth switch showing both numbers). Default "On for every trace": new traces are smoothed; traces saved before this keep their numbers until Smooth is switched on |
| Nov 29, 2026 | "Are there any other measuring methods we can use? Like how the quest 3 maps a room?" Offered: a photo scan (RealityScan) to import, a live depth scan in the app, a photo with a size marker, a Bluetooth laser | "Live depth scan in AR Measure": sweep the phone and build a 3D model in the app, Quest style |
| Nov 29, 2026 | Live depth scan: what for | All four: measure along the surface (two taps, the line follows the shape), measure later on the saved scan (a 3D viewer), send the 3D model (in Save to phone / Share), see what's covered while scanning |
| Nov 29, 2026 | Scan detail | "As fine as the phone can" |
| Nov 29, 2026 | His phone | "Z fold 8 ultra" |
| Nov 29, 2026 | Scans per item | "Several scans per item" (seat back, cushion, headrest each its own) |
| Nov 29, 2026 | Where to measure along the surface | "On the 3D model": turn it, tap two points, the line follows the surface; saved with the item's measurements |
| Nov 29, 2026 | 3D file in Save to phone / Share | "Both": OBJ and GLB |
| Nov 29, 2026 | Scan colors | "Keep colors" |
| Nov 29, 2026 | Scan mockups | "Good, ship": approved as shown, and ship once built and tested |
| Nov 29, 2026 | "Let's log what's going on so you can read it and we can make judgements. First scan is rough" | "Stats plus a depth recording": each scan logs a readable summary, per-frame numbers and a recording of every few frames' raw depth, confidence, color and pose, so Claude can replay it. "Save to Downloads only": saved automatically to Downloads, AR Measure, Scan logs; Bryan attaches it in the chat |
| Nov 29, 2026 | Bryan's Quest 3 room scan picture: "Are we not able to scan like this to get the shape?" Live mesh while scanning | "Yes, live mesh": white triangles over the camera as the shape forms (his Quest picture is the reference look) |
| Nov 29, 2026 | How fine the scan should be | "Can it be zoomable? Scan and get the shape then zoom in for details?": read as two levels. The whole scan builds a coarse, solid shape (about 1.5 cm); wherever the phone comes within about 2 feet, a fine 5 mm layer is built too; the model uses the fine detail where it exists. Zoom in the viewer to see it. Replaces "As fine as the phone can" (5 mm everywhere) |
| Nov 29, 2026 | Shipping | "Ship both together": the scan logs and the live mesh in one update |
| Nov 29, 2026 | Hammer scan log read: the hammer was held in hand and moving, and the phone scored nearly all its depth under 32 of 255 (the shape level needed 96+, detail 160+, so detail used nothing). Lower the bars? | "A setting I can change": Settings, Scanning, How sure the depth must be: Strict (shape 96, detail 160, the old values), Normal (32, 64, the default), Loose (12, 32). Replaces the fixed 96 / 160 |
| Nov 29, 2026 | Live warning when little depth comes through | "Yes, with the likely fix": the scan's top line says "Not getting depth. Set the item down, keep it still, and walk the phone slowly around it, 1 to 3 feet away." when under 5% of the last ~2 s of depth was usable |
| Nov 29, 2026 | Next test | "Yes, set it down": the hammer set down, phone walked around it, a tape taken of the length and head width |
| Dec 12, 2026 | "I read about an app that uses a video or maybe a bunch of pictures to form a 3d model. Can we do anything like that?" Offered: try RealityScan first, build import now, or build photo scanning into the app | "I bought the creality pika should I just wait for that?": the Pika (a handheld laser / structured-light scanner, maker's figure 0.03 to 0.1 mm, saves OBJ, STL, PLY) replaces photo scanning |
| Dec 12, 2026 | Should AR Measure open the Pika's 3D files (measure along them, keep them with the item, send them)? | "Yes, build it now": an item's ⋯ menu gets "Add a 3D file" (OBJ, STL, PLY, GLB, or a ZIP holding one); the file becomes one of the item's scans, measured on like a phone scan; the original file is kept and sent with it. Files carry no units: millimeters by default (the Creality and STL habit), changeable on the scan |
