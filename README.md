# RoomLego

**3-Tier Mobile-Edge-Cloud Collaborative 2D/3D Floorplan Builder**  
Course project for **Mobile Edge and Cloud Computing (MECC)**, MSc in Engineering in Computer Science & AI, Sapienza University of Rome (A.Y. 2026-2027).

## Overview

RoomLego lets two users scan individual rooms with an Android smartphone, refine each room into a structured 2D floorplan (and optional extruded 3D view) via a local PC Edge node, and assemble multiple rooms into a full apartment or building layout by snapping shared doors together ("Lego-style").

The project implements a **Type A (3-Tier)** architecture along the **On-device <-> On-premises Edge <-> Cloud** continuum:

```text
+---------------------------+        LAN (HTTP/multipart)        +-------------------------------+
|   Tier 1: Mobile Android  |  --- 6-8 JPEG frames + poses --->  |     Tier 2: PC Edge Node      |
|  CameraX + MEMS + OpenCV  |  <-- structured JSON (~2-20 KB) -  |  Docker + FastAPI + Vision    |
|  Room (offline) + 2D/3D   |                                    |  (Depth/Detection + Fusion)   |
+---------------------------+                                    +---------------+---------------+
              |                                                                  |
              |  Auth + Realtime sync (shared buildings)                         |  WAN HTTPS (JSON only,
              |                                                                  |  no raw room photos)
              v                                                                  v
+------------------------------------------------------------------------------------------------+
|                         Tier 3: Cloud Backend (GCP + Firebase)                                 |
|   Firebase Auth + Firestore (shared buildings/versions) + Cloud Run (API & Cloud benchmark)    |
|   Provisioned with Terraform                                                                   |
+------------------------------------------------------------------------------------------------+
```

### Core Capabilities

1. **Guided 360° Room Capture (Android)**: CameraX + relative rotation MEMS (compass/gyroscope/inclinometer) + OpenCV blur guard guide the user to capture clean room walls, while Room stores drafts and offline sync queues.
2. **Assisted Floorplan Reconstruction on Edge (PC)**: A containerized FastAPI service processes the high-resolution image burst locally (open-vocabulary detection with YOLO-World + metric depth estimation, with an assisted-dimensions fallback), merges views into an editable 2D room JSON, discards raw images locally for privacy, and forwards only the lightweight JSON to the Cloud.
3. **Lego Door-Snapping & Collaborative Multi-Room Sync**: Two teammates can scan different rooms on separate devices, sync through Firestore, receive notifications when a new room arrives, and snap rooms together door-to-door on a 2D canvas (90° rotation + overlap validation + total area + room connectivity graph).
4. **3-Tier Experimental Evaluation**: The exact same vision/reconstruction container runs on both the local PC Edge and GCP Cloud Run, enabling controlled benchmarks on end-to-end latency (cold/warm, WAN vs LAN), WAN bandwidth reduction (raw vs resized-on-mobile vs Edge-aggregated JSON), and detection/geometry accuracy.

## Repository Structure

```text
roomlego/
├── android/          # Kotlin Android app (MVVM, Coroutines/Flow, CameraX, Room, 2D/3D UI)
├── edge-cloud/       # Shared Docker + FastAPI vision/reconstruction service (Edge & Cloud Run)
├── infra/terraform/  # Terraform IaC for GCP Cloud Run, IAM, and supporting cloud resources
├── benchmarks/       # Reproducible benchmark scripts, aggregated CSVs, and plots
└── docs/
    ├── implementation-plan.md             # Full implementation blueprint (UI, stack, DB, auth, algorithms, DoD)
    ├── roadmap.md                         # Phased roadmap, Day 1-2 spike, 2-person parallel split
    ├── technical-spec.md                  # Architecture, API/JSON contract, Edge/Cloud design, metrics
    └── classroom/
        ├── README.md                      # Index of course & Classroom references for the project
        ├── exam-requirements.md           # Grading formula, Type A/B rules, 5 requirements, oral exam
        └── self-assessment-checklist.md   # Official "Project description" form items mapped to RoomLego
```

## Documentation

- [Full Implementation Plan](docs/implementation-plan.md)
- [Project Roadmap & Parallel Split](docs/roadmap.md)
- [Technical Specification](docs/technical-spec.md)
- [Course & Classroom Requirements](docs/classroom/README.md)

## Team

- **Luca Tam**
- **Giovanni Fiore**

## Quick Start

> Status: **Setup & Spike phase**. Setup commands will be populated as `android/`, `edge-cloud/`, and `infra/terraform/` are implemented.

1. **Edge node (local PC)**: `docker compose up` inside `edge-cloud/` (details to follow in Milestone 1).
2. **Cloud backend (GCP)**: `terraform apply` inside `infra/terraform/` and deploy `edge-cloud/` to Cloud Run.
3. **Android app**: open `android/` in Android Studio, configure Edge LAN IP / Firebase config, and run on a physical Android device or emulator.
