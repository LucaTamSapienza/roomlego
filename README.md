# RoomLego

Collaborative 2D floorplans for **Mobile Edge and Cloud Computing (MECC)**, MSc in Engineering in Computer Science & AI, Sapienza University of Rome, A.Y. 2026–2027. Luca Tam and Giovanni Fiore.

RoomLego is a Type A project. Android captures eight JPEGs and relative poses, then sends a multipart request to a PC running Vision. The user supplies the room dimensions. Vision proposes openings, saves the JSON in a SQLite outbox and sends it to the building API. Each author edits and confirms a room. Both members can join confirmed rooms by aligning doors and save a versioned layout.

The local demo runs all services on one PC with demo identities and SQLite. The [deployment guide](infra/terraform/README.md) covers Firebase Auth, Firestore and Cloud Run. Ordinary reconstruction sends only JSON from Edge to the API. The separate benchmark path sends JPEGs to the selected Vision endpoint.

## Local demo

Use Docker Compose 2.24.4+, Android SDK 35, JDK 21 and an Android 8+ device with USB debugging. Run the following from the repository root.

```sh
cd edge-cloud
docker compose up --build -d --wait
curl -fsS http://127.0.0.1:8000/health
curl -fsS http://127.0.0.1:8080/health
curl -fsS -H 'Authorization: Bearer demo-luca' http://127.0.0.1:8080/v1/buildings
```

OpenCV is the default backend. To run YOLO and the optional local benchmark, prepare the weights with [Vision](edge-cloud/vision/README.md) and run this command from `edge-cloud/`.

```sh
ROOMLEGO_BENCHMARK=1 VISION_BACKEND=yolo docker compose --profile benchmark up --build -d --wait
curl -fsS http://127.0.0.1:8001/health
```

For the same profile with OpenCV, set `VISION_BACKEND=opencv`. Both instances share the same image. The benchmark instance runs in cloud mode on loopback with no persistent volume. It requires `X-RoomLego-Benchmark: 1`. The [replay guide](benchmarks/README.md) explains how to use authorized captures. On one PC the replay measures local execution and loopback transport.

### Android over USB

From `edge-cloud/` on macOS, with the device connected and authorized.

```sh
cd ../android
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug testDebugUnitTest
adb reverse tcp:8000 tcp:8000
adb reverse tcp:8080 tcp:8080
adb reverse tcp:8001 tcp:8001
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

In **Server**, set Edge to `http://127.0.0.1:8000` and Cloud to `http://127.0.0.1:8080`. Port 8001 is for benchmark replay only. For a private LAN use `ROOMLEGO_BIND` as described in the [Compose guide](edge-cloud/README.md).

1. Choose **Luca**, open **Casa demo**, create a room and tap **Prova con 8 immagini di test**. Use 4 × 3 m and tap **Invia all’Edge**.
2. In the editor, remove unwanted detections and add a door on W2 with center 1.5 m and width 0.9 m. Tap **Conferma e pubblica v1**.
3. Switch to **Giovanni** and create a second 4 × 3 m room with a matching door on W4. Refresh the building and use **Assembla in 2D** to snap the doors and save the layout. The two rectangles total 24 m².
4. Switch to **Outsider** and refresh. The building list should be empty. See the [Android guide](android/README.md) for camera capture, offline drafts and conflict handling.

To demonstrate retry, stop the API with `docker compose stop api` from `edge-cloud/` before sending a new room. Vision returns `PENDING_SYNC`. Run `docker compose start --wait api` and refresh the building after the automatic retry. Use `docker compose --profile benchmark down` to stop the stack while keeping the two SQLite volumes.

## Tests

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

The current workflow uses assisted dimensions and manual refresh. OpenCV proposes rectangular openings. YOLO adds class detection. Depth estimation is experimental and the decision on automatic geometry awaits measured rooms. Synthetic tests exercise the data flow. Real-room accuracy, WAN performance and Cloud Run behavior require separate experiments.

The release app uses Firebase ID tokens and HTTPS. The production Edge verifies membership and sends proposals with a Google ID token for the API audience. Firestore rules grant members read access and restrict writes to the backend. See [Terraform and initial building setup](infra/terraform/README.md) for provisioning and [the API guide](edge-cloud/api/README.md) for the contract.

- [Technical specification](docs/technical-spec.md)
- [Implementation plan](docs/implementation-plan.md)
- [Roadmap](docs/roadmap.md)
- [Course requirements](docs/classroom/README.md)
