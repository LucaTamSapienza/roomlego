# RoomLego

Collaborative 2D floorplans for **Mobile Edge and Cloud Computing (MECC)**, MSc in Engineering in Computer Science & AI, Sapienza University of Rome, A.Y. 2026–2027. Luca Tam and Giovanni Fiore.

RoomLego is a Type A project. Android captures eight JPEGs and relative poses, then sends a multipart request to a PC running Vision. The user supplies the room dimensions. Vision proposes openings, saves the JSON in a SQLite outbox and sends it to the building API. Each author edits and confirms a room. Both members can join confirmed rooms by aligning doors and save a versioned layout.

The local demo runs all services on one PC with demo identities and SQLite. The [deployment guide](infra/terraform/README.md) covers Firebase Auth, Firestore and Cloud Run. Ordinary reconstruction sends only JSON from Edge to the API. The separate benchmark path sends JPEGs to the selected Vision endpoint.

## Verified on 29 December 2026

After USB recovery, the first real room capture reached YOLO on the Mac with eight images. The proposal included repeated furniture suggestions. Version 0.5 adds optional duplicate review and undo. On 29 December 2026, the 0.5 debug and release builds with Firebase each passed 35 JVM tests. Lint reported 0 errors and 20 warnings per variant. On the Mac, all 22 Vision tests passed with YOLO and Depth weights loaded. No tests were skipped.

Terraform deployed the API and YOLO Vision for `linux/amd64` on Cloud Run in Milan (`europe-west8`). Each service scales from zero to two instances. Firebase Auth uses email and password. Firestore enforces the deployed access rules.

The Mac integration test used two temporary Firebase members and one outsider. A Cloud Vision benchmark request with eight synthetic JPEGs returned HTTP 200. In a separate check, the Edge outbox sent two JSON fixtures using keyless Application Default Credentials. The members confirmed the rooms and assembled a 24 m² layout at v1. The other member read it back. Both the API and Firestore denied the outsider with HTTP 403. A stale layout update returned HTTP 409. The test data and temporary accounts were removed.

A second Mac test ran native YOLO Vision in FastAPI TestClient with two temporary Firebase members and an outsider. Each room used eight synthetic JPEGs. After membership verification, blocking only the Edge HTTP client to the Cloud Run API produced `PENDING_SYNC`. The worker retried automatically after reconnection. Replaying the same request ID left two proposals and two rooms in Firestore. The members added doors manually, confirmed both rooms and saved a 24 m² layout at v1. A stale update returned HTTP 409. All test resources were removed.

On the Android 15 emulator, two temporary Firebase users signed in and read a temporary building. A simulated event triggered the Firestore listener and an Android notification. An ADB disconnect left the draft intact. On retry, the app sent eight synthetic JPEGs over HTTPS via ADB reverse to YOLO on the Mac. The Edge synced a 790-byte JSON payload through Cloud Run to Firestore. One user confirmed the room in the app and the other read it back. The temporary data and accounts were removed.

On 29 December 2026, we installed and launched Android 0.5 (build 5) on the Huawei ANE-LX1 running Android 9. The upgrade from 0.4 preserved the local room. After the standard transfer stopped, we capped the transfer at 3.8 MB/s and verified the APK’s SHA-256 checksum before running `pm install -r`. **Verifica connessione** showed Edge online, Cloud online and Vision online.

After verifying the APK’s SHA-256 checksum, we installed and launched Android 0.6 (build 6) on the Huawei over ADB Wi-Fi with USB disconnected. The user was still signed in after the update and the shared building was visible. An independent HTTPS check on the phone returned HTTP 200 from all three `/health` endpoints. It used the APK’s public certificate only for the LAN Edge running YOLO on the Mac.

On the Android 15 emulator, **Server** showed all three services online with Edge reached directly at its private IP, without ADB reverse. At 360 dp, Gboard moved focus from email to password. The 0.6 app uploaded eight synthetic JPEGs directly to the Mac over HTTPS without ADB reverse. Edge synced a 789-byte JSON payload to Firestore. One user confirmed the room in the app and the second user read it back. We removed the test building and accounts. The 0.6 debug and release builds each passed 35 JVM tests. Lint reported 0 errors and 20 warnings per variant.

Notifications on the Huawei, the WAN outage test and controlled benchmarks with measured rooms remain pending. See the [Android Wi-Fi guide](android/README.md#edge-via-wi-fi-senza-cavo-debug).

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

1. Choose **Luca**, open **Appartamento Demo**, create a room and tap **Prova con 8 immagini di test**. Use 4 × 3 m and tap **Invia all’Edge**.
2. In the editor, remove unwanted detections and select **W2 · Destra** for a centered 0.9 m door. Tap **Conferma e pubblica v1**.
3. Switch to **Giovanni** and create a second 4 × 3 m room with a matching door using **W4 · Sinistra**. Refresh the building and use **Assembla in 2D** to snap the doors and save the layout. The two rectangles total 24 m².
4. Switch to **Outsider** and refresh. The building list should be empty. See the [Android guide](android/README.md) for camera capture, offline drafts and conflict handling.

To demonstrate retry, stop the API from the repository root, send a new room and check for `PENDING_SYNC`. Restart the API and refresh the building after the automatic retry.

```sh
docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml stop api
docker compose -p roomlego --env-file /dev/null -f edge-cloud/compose.yaml start --wait api
```

## Local benchmark

The [local report](benchmarks/results/local/README.md) records 30 successful HTTP requests across two public panoramas, with YOLO running in two containers on the same Mac. The second container simulated the cloud endpoint. The replay used loopback and resized images on the Mac. WAN, Cloud Run and publication latency remain to be measured. See the [replay guide](benchmarks/README.md) for authorized datasets and the [Android guide](android/README.md) for the separate on-device resize path.

The [Huawei Benchmark Lab report](benchmarks/results/huawei-local/README.md) covers 15 requests from Android 0.3 over USB to two local YOLO containers. For one synthetic burst, resizing on the phone reduced the median request body by 45.8% and increased median total time by 18.2% compared with the original JPEGs on the same simulated cloud endpoint.

Use [benchmarks/report.py](benchmarks/report.py) to aggregate the 45 local runs into Markdown. The [report guide](benchmarks/README.md#report-markdown-dai-csv) gives the command for all three CSV files.

## Tests

Earlier local runs on 29 December passed 23 JVM tests per Android variant after successful debug and release builds. Lint reported 0 errors and 19 warnings per variant. The local suites passed 17 tests across the API, Firebase emulators and Compose, 8 for Vision and 6 for report aggregation.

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

The current workflow uses assisted dimensions. The local demo refreshes manually. With Firebase configured, the release app listens for room and layout changes in Firestore while the building is open. It alerts the user to updates and retrieves the latest data through the API on refresh. OpenCV proposes rectangular openings. YOLO adds class detection. Depth estimation is experimental and the decision on automatic geometry awaits measured rooms. Synthetic tests exercise the data flow. Real-room accuracy, WAN performance and Cloud Run behavior require separate experiments.

The release app uses Firebase ID tokens and HTTPS. The production Edge verifies membership and sends proposals with a Google ID token for the API audience. Firestore rules grant members read access and restrict writes to the backend. See [Terraform and initial building setup](infra/terraform/README.md) for provisioning and [the API guide](edge-cloud/api/README.md) for the contract.

- [Technical specification](docs/technical-spec.md)
- [Implementation plan](docs/implementation-plan.md)
- [Roadmap](docs/roadmap.md)
- [Course requirements](docs/classroom/README.md)
