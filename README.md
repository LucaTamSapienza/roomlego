# RoomLego

> **Android 1.0-rc13** · [Casa walkthrough](docs/casa.md) · [Manage rooms and preview connections](android/README.md#gestire-le-stanze-e-provare-i-collegamenti) · [2D and 3D editor screenshots and checks](docs/editor-design.md).

Collaborative 2D floorplans and 3D previews for **Mobile Edge and Cloud Computing (MECC)**, MSc in Engineering in Computer Science & AI, Sapienza University of Rome, A.Y. 2026–2027. Luca Tam and Giovanni Fiore.

RoomLego is a Type A project. Android selects 16 frames from a guided sweep or captures eight manual JPEGs, each with a measured pose, then sends a multipart request to a PC running Vision. The user enters room dimensions or confirms an optional AR estimate. Vision proposes openings and furniture, saves the JSON in a SQLite outbox and sends it to the building API. Each author edits and confirms a room. Both members can join confirmed rooms by aligning doors and save a versioned layout.

The local demo runs all services on one PC with demo identities and SQLite. The [deployment guide](infra/terraform/README.md) covers Firebase Auth, Firestore and Cloud Run. Ordinary reconstruction sends only JSON from Edge to the API. The separate benchmark path sends JPEGs to the selected Vision endpoint.

## RoomLego 1.0-rc13 · 2 January 2027

**Edifici** now opens **Scansioni salvate** and **Prestazioni** directly. **Nuovo edificio** creates a private building for the signed-in user and opens it for the first scan. The API accepts retries without resetting the building.

The building card loads a local plan before choosing the preview or list layout. Previews render in the background and use a 10 MiB in-memory cache per active account and server. The building menu opens a bottom sheet with **Collega stanze**, **Scansioni salvate**, **Aggiorna dal Cloud** and **Prestazioni**.

For a selected room, **3D** and **Esplora in 3D** open the same interactive scene. **Pianta** opens the 2D plan, **Arredi** opens the furniture list and **Aperture** selects an existing door or window with its width. Published rooms support inspection. The author of a draft can change the opening type and undo the change.

Open a building, switch between 2D and 3D and tap a room. Drag the handle to expand the list. A continuous blue line groups connected rooms. Select a room to highlight it on the drawing and see its measurements, connections and 3D view. Owners can rename a room or move it to the trash from the room menu. The chain icon opens the shared layout.

After capture, **Controlla il giro** lets you inspect individual frames before submitting the scan. Use **Conserva una copia** to keep a private copy on this device. The publication screen shows the edited room before confirmation.

### Earlier changes in RC9

Starting or cancelling **Video guidato** now keeps the camera preview in place. This fixes a crash when the clock dial appeared.

On the building screen, a blue line joins connected rooms in one card. **Riprendi bozza 2D** opens any local changes.

In **Planimetria 2D**, tap a door on the drawing. The selected opening is blue in RC10. You can mark the home entrance even if no other door matches it. Tap a shared passage to see both room names and door IDs. Preview a wall alignment before saving the shared plan. The published scans stay intact. See [the RC9 walkthrough](docs/ux-guided.md) for the previous interface.

[RC3 screens and checks](benchmarks/results/rc3/README.md) · [Android guide](android/README.md) · [Field checklist](docs/field-demo.md) · [Earlier offline walkthrough](benchmarks/results/rc1/demo.html)

During video capture, follow the live clock dial inside the camera preview. It shows the next direction, the accepted angular range, tilt and progress through the 16 views. The four-point ruler remains available before capture.

In a draft you own, open **Vista 3D**. Tap a chair to highlight the whole model. Turn it by 90° or choose **Sposta** and drag anywhere in the 2D plan. **Fine** returns to the same view. Use **⋮ → Seleziona più elementi** to remove several objects in one reversible step. Tap a wall to add a door or window. **⋮ → Misure** includes open and arched doorways. With a saved copy of the same capture, **Aggiungi → Apertura da foto** also accepts jambs marked in separate frames. **Annulla** and **Salva** act on the same draft in 2D and 3D. Published rooms and the assembled building are read-only in 3D.

The latest living-room replay still misses two open passages. An additional YOLO-World and depth check remains opt-in. The [paired replay](benchmarks/multiview/passages.py) reports aggregate counts without exporting images.

The Mac quality profile now checks furniture against open passages and matching crops in other frames. On a private corridor replay, strong overlaps fell from 24 to 20 pairs. The living room still had 21 pairs. These counts include legitimate arrangements such as chairs under desks. Every proposed item in both rooms still needed review.

### Capture and reconstruction

In **Nuova stanza → Misura con il telefono**, tap each floor corner in the preview or aim and press **Segna con il mirino**. Start at the left of the front wall and go clockwise. The fourth point closes the outline. Check both estimates before accepting. A [height assumption](android/README.md#misurazione-opzionale) is optional when tracking works but the floor is missing. Metric accuracy still needs a field test. Return to the center for the separate guided sweep.

Keep the tops of doors in view during the sweep. The Mac quality profile now checks openings across frames and rejects some windows that belong to a room beyond a door. Use **⋮ → Nascondi arredi** to temporarily hide furniture in both 2D and 3D. In [six public panoramas at three inclinations](benchmarks/results/vision-15/README.md), steep tilt lowered recall. A flush door and wide passages remain difficult.

The Mac now reuses feature matches between nearby frames even when the entire turn cannot be aligned. Wide furniture can span several frames. With sufficient depth evidence, a corner sofa becomes two touching editable sections. The [experiment log](benchmarks/results/vision-14/README.md) includes the private replay statistics, 400 geometry trials, [model and product comparison](benchmarks/results/vision-14/research.md) and [Cloud Run checks](benchmarks/results/vision-14/cloud.md).

New scans start with a silent CameraX stream. Keep still until **1/16**, then turn right in place over about 35 seconds. The phone samples a frame every 22.5° and rejects fast motion. The phone matches each image to a sensor pose. On a plain wall, hold still for about one second while the second progress bar fills. The [capture tests](benchmarks/results/vision-13/walls-133.md) cover this case. If frame timestamps cannot be matched, **Con pause** asks you to stop briefly at each target. The manual path is still available. A private sensor log requires a separate choice before starting. The app defaults to light mode and remembers the appearance setting.

The [optional Mac profile](edge-cloud/vision/README.md#profilo-locale-012) combines image embeddings, estimated indoor depth and geometric checks. In **Arredi**, inspect a proposal, check its source in a voluntarily saved photo and correct or discard it. Review evidence stays on the client. A per-photo checklist highlights overlapping objects estimated beyond a wall. Select any that belong to a different room. Undo restores the whole selection. See the [device tests and replay](benchmarks/results/vision-13/phone-132.md). The eight-photo benchmark keeps the original estimator. The [paired comparison](benchmarks/results/vision-12/README.md) reports overlaps and limits on two local captures.

On a guided sweep, Vision looks for common points and checks whether the turn closes. It can consult an optional VGGT-Omega camera model on Apple Silicon. A second view must support a fitted piece of furniture. Under **Arredi → Controlla i bordi**, inspect isolated fragments and select which to discard. **Annulla** restores the whole selection. The 3D view uses the edited plan, supplied dimensions and conventional heights.

Download the standalone [interactive comparison](benchmarks/results/vision-13/report.html) to view three simulated rooms with and without occlusion. The [experiment log](benchmarks/results/vision-13/README.md) includes classroom and home simulations, public panoramas, local model comparisons, Cloud Run measurements and Android checks. The [field procedure](docs/field-demo.md) covers the remaining measurements. In particular, synthetic placements within 30 cm do not establish accuracy on real rooms.

Vision runs YOLO-World v2 Large with [40 furniture types](edge-cloud/vision/vocabulary.py). A second pass looks for openings. When the base is visible, the estimator intersects the camera ray with the floor assuming a level floor. The default lens is 1.45 m above the room center. For partially obscured desks or seats, the estimator can use the top edges of nearby matching objects. Without a reliable reference, rows may still collapse onto one wall. [Public evaluation and limits](benchmarks/results/vision-09/README.md).

Android supports free placement, rotation by type, duplication and an **Aula** catalog for lecture halls. Before an ordinary upload, **Conserva una copia per le prove** saves a private copy for [offline comparisons](android/README.md#copie-private-per-le-prove). Existing plans keep their previous detections. In a running local demo, `python3 scripts/demo-classroom.py` adds a hand-built 24-seat example to Appartamento Demo.

For new captures, **Regola posizione e altezza** lets you specify the rotation point, lens height and radius. With **Aula** selected, aim the first shot straight at the board and optionally measure one desk and chair. Vision can use the top and side edges even when the feet are hidden. The capture guide adjusts the suggested tilt to the lens height.

In a simulation with 50 objects, the standard method placed 3 centers within 30 cm. Classroom calibration placed 49 with 52 proposals. In a second classroom with gaps, calibration and sample sizes placed 22 of 25 with 29 proposals. Both simulations supply correct labels and omit mutual occlusion. Recognition and editing time still need to be measured on real captures. See the [reconstruction plan](docs/reconstruction-plan.md) and [reproducible comparison](benchmarks/results/vision-11/README.md).

## Earlier checks from 0.8 through 0.12

Tap a wall to add an opening, or use **Elenco** to select a small or overlapping item. **Salva** keeps the draft on this device. **Pubblica** locks the geometry and furniture. The author can still rename the room or move it to the trash from the room list. **Vista 3D** opens an interactive OpenGL ES view of a room or the assembled layout. It uses the 2D plan and conventional heights. See the [editor guide](android/README.md) and [field checklist](docs/field-demo.md).

| Check | Evidence |
| --- | --- |
| Android 15 emulator, two temporary Firebase members | Two sets of eight synthetic JPEGs reached YOLO on the Mac directly over HTTPS. Both authors added a door and published. The second member saved a 24 m² layout. The first reopened both rooms in 3D. A test event triggered a local notification. |
| Huawei ANE-LX1, Android 9 | A real capture with 0.7 reached the Mac over Wi-Fi. A retry after HTTP 503 left one v0 proposal in Firestore. No door was detected. A person must verify the dimensions and add the missing opening before publication. |
| Connectivity | With the local API unavailable, the Edge queued a proposal. Android kept the edits across a restart. The worker synced once after reconnection. With Edge unavailable, Android retained all eight images. A separate GCP integration test simulated a failed Edge upload and verified retry, denied access for an outsider and a 409 for a stale layout. |
| Cloud Run in Milan | API and YOLO Vision deployed with Terraform. Vision accepted a 20 MiB multipart request and rejected one extra byte with 413. The [0.8 synthetic session](benchmarks/results/android-cloud/README.md) returned 15/15 successes. |
| Calibration in 0.11 | The Android 15 emulator completed an eight-shot calibrated capture, local sync and 2D and 3D viewing. In a separate synthetic test, the Mac and Cloud Run returned the same geometry, openings and furniture. Two identical Edge uploads created one proposal. Both services rejected an invalid radius. |
| Android 0.12 | Two complete sweeps with simulated sensors on Android 15. Checked local export, the late closure measurement, furniture review with a synthetic detector, bulk exclusion and undo. Physical camera validation is pending. |
| Automated checks, 0.12 | 102 JVM tests per Android variant, lint with 0 errors and 23 warnings per variant, 289 Vision tests with weights, 16 API tests with Firebase emulators and 35 offline tests. |
| Automated checks, 0.11 | 0.11 passed 88 JVM tests per Android variant, lint with 0 errors and 22 warnings per variant, 281 Vision tests with weights, one Docker integration test and 34 offline tests. |

Field validation still needs measured rooms, both team members, notifications on physical devices, a real WAN outage with LAN available and the [90-trial protocol](benchmarks/README.md#controllo-del-protocollo). The synthetic measurements include device and server processing. HTTP body sizes alone cannot establish WAN traffic.

## Local demo

On 29 December 2026, two demo accounts on one Huawei ANE-LX1 used Android 0.3 to assemble Studio and Salotto, two synthetic 4 × 3 m rooms. The saved 24 m² layout (v1) persisted after the services restarted. In a separate test with 0.4 installed, one account moved a desk from W2 to W1 in the editor and confirmed the room. The other account retrieved the updated position. The editor supports windows and furniture.

On macOS, start Docker and connect one authorized Android 8+ device with USB debugging. Use Docker Compose 2.24.4+, Android SDK 35 and JDK 21. Run these commands from the repository root.

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$HOME/Library/Android/sdk"
./scripts/demo-macos.sh start
(cd android && ./gradlew assembleDebug testDebugUnitTest)
"$ANDROID_HOME/platform-tools/adb" install -r android/app/build/outputs/apk/debug/app-debug.apk
```

The script uses Compose project `roomlego` with the benchmark profile. It selects YOLO when the prepared model files are present and reports an OpenCV fallback otherwise. All three ports bind to Mac loopback. The app keeps its default **Server** addresses.

| Service | Android loopback | Mac loopback | Container |
| --- | --- | --- | --- |
| Edge | 8000 | 18800 | 8000 |
| Building API | 8080 | 18880 | 8080 |
| Vision benchmark | 8001 | 18801 | 8000 |

For automatic USB recovery, run `./scripts/demo-macos.sh watch` once per session in a separate terminal after `start`, with exactly one authorized phone connected by USB. Leave it running while you unplug the phone and capture the room. When you plug the same phone back in, the script checks the three ADB reverse mappings every second and restores any missing ones. Approve USB debugging if prompted. Existing mappings take precedence, so a port occupied by another app stays with that app. Press Ctrl+C to end monitoring.

For manual recovery, reconnect and authorize the phone, then run `./scripts/demo-macos.sh reconnect`. Use `./scripts/demo-macos.sh stop` to stop the services and retain their SQLite volumes. For manual Compose, alternate host ports or LAN access, see the [Compose guide](edge-cloud/README.md).

1. Choose **Luca**, open **Appartamento Demo**, create a room and tap **⋮ → Genera 8 immagini di test**. Use 4 × 3 m and tap **Invia 8 foto**.
2. In the editor, remove unwanted detections and use **Elenco** → **Parete · Destra** → **Aggiungi → Porta** for a centered 0.9 m door on the empty wall. Choose **Pubblica** and confirm.
3. Switch to **Giovanni** and create a second 4 × 3 m room with a matching door using **Parete · Sinistra**. Refresh the building and use **Planimetria 2D** to snap the doors and save the layout. The two rectangles total 24 m². Open **Vista 3D** and rotate the layout.
4. Switch to **Outsider** and refresh. The building list should be empty. See the [Android guide](android/README.md) for camera capture, offline drafts and conflict handling.

To demonstrate retry, stop the API from the repository root, send a new room and check for `PENDING_SYNC`. Restart the API and refresh the building after the automatic retry.

```sh
docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml stop api
docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml start --wait api
```

## Local benchmark

The [local report](benchmarks/results/local/README.md) records 30 successful HTTP requests across two public panoramas, with YOLO running in two containers on the same Mac. The second container simulated the cloud endpoint. The replay used loopback and resized images on the Mac. The separate [Cloud Run sessions](benchmarks/results/android-cloud/README.md) include authentication and inference. Actual WAN traffic and publication latency still require field measurements. See the [replay guide](benchmarks/README.md) for authorized datasets and the [Android guide](android/README.md) for the separate on-device resize path.

The [Huawei Benchmark Lab report](benchmarks/results/huawei-local/README.md) covers 15 requests from Android 0.3 over USB to two local YOLO containers. For one synthetic burst, resizing on the phone reduced the median request body by 45.8% and increased median total time by 18.2% compared with the original JPEGs on the same simulated cloud endpoint.

Use [benchmarks/report.py](benchmarks/report.py) to aggregate the 45 local runs into HTML or Markdown. The [report guide](benchmarks/README.md#report-offline-dai-csv) gives the command for all three CSV files.

## Tests

The [RC3 checks](benchmarks/results/rc3/README.md) cover the previous Android editor, including a GPU test on the Huawei. The [RC2 checks](benchmarks/results/rc2/README.md) cover 154 JVM tests per variant, 31 selected tests on Android 9, 353 Vision tests, 19 API tests with Firebase emulators and 36 benchmark tests. See [RC1](benchmarks/results/rc1/README.md) for previous measurements.

From the repository root in an isolated Python 3.11 environment with Docker running.

```sh
python -m pip install -r edge-cloud/api/requirements.txt pytest httpx2 httpx Pillow
python -m pytest -q edge-cloud/api
ROOMLEGO_E2E=1 python -m pytest -q edge-cloud/tests/test_compose.py
```

The Docker test uses isolated ports, synthetic JPEGs and a temporary project. It checks both benchmark modes, offline reconciliation, author permissions, door alignment and version conflicts. For [Firebase emulator setup](edge-cloud/README.md#emulatori-firebase) and the separate rules test, use the local Auth and Firestore emulators with the repository rules.

```sh
ROOMLEGO_FIREBASE_E2E=1 python -m pytest -q edge-cloud/api/test_firebase_emulators.py
```

## Scope and deployment

The current workflow uses assisted dimensions. Opening an empty building fetches its contents. Use **Aggiorna** to refresh a cached list. With Firebase configured, the release app listens for room and layout changes in Firestore while the building is open. It alerts the user to updates and retrieves the latest data through the API on refresh. OpenCV proposes rectangular openings. YOLO adds class detection. Depth estimation is diagnostic. The plan uses the dimensions entered by the author. Synthetic tests exercise the data flow. Real-room accuracy, WAN performance and Cloud Run behavior require separate experiments.

The release app uses Firebase ID tokens and HTTPS. The production Edge verifies membership and sends proposals with a Google ID token for the API audience. Firestore rules grant members read access and restrict writes to the backend. See [Terraform and initial building setup](infra/terraform/README.md) for provisioning and [the API guide](edge-cloud/api/README.md) for the contract.

- [Technical specification](docs/technical-spec.md)
- [Implementation plan](docs/implementation-plan.md)
- [Roadmap](docs/roadmap.md)
- [Course requirements](docs/classroom/README.md)
