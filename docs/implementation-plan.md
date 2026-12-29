# Piano Implementativo: RoomLego (3-Tier MECC)

Questo documento è il piano operativo su cui costruiremo **RoomLego** (Luca Tam & Giovanni Fiore, Sapienza MECC 2026-2027). Integra [technical-spec.md](technical-spec.md), [roadmap.md](roadmap.md) e i vincoli ufficiali in [docs/classroom/](classroom/README.md) scendendo al livello concreto di schermate, stack, versioni, database, auth, rete LAN, algoritmi e criteri di completamento.

---

## 1. Prodotto e Flussi Utente (Schermata per Schermata)

L'app permette a due utenti di scansionare stanze con uno smartphone Android, ottenere una planimetria 2D assistita tramite elaborazione sul PC Edge locale, sincronizzare le versioni sul Cloud e assemblare l'intero appartamento/edificio agganciando le stanze porta-su-porta ("tipo Lego").

### Mappa delle schermate Android

1. **Login / Account (`LoginScreen`)**
   - Accesso con **Firebase Auth** (email/password, 2 account reali del gruppo + 1 account estraneo usato per test di isolamento permessi).
   - Stato offline: se l'utente ha già effettuato il login in precedenza, accede comunque alle bozze locali in Room.

2. **Home Edifici (`BuildingListScreen`)**
   - Lista degli edifici/appartamenti condivisi a cui l'utente appartiene (`members[]`), con numero stanze, area totale e badge stato sync (`SYNCED` / `PENDING_SYNC` / `OFFLINE`).
   - Impostazioni nodo Edge: banner rapido con stato connessione PC Edge (`GET /health`, verde/rosso) + configurazione `host:port` (inserimento manuale o QR mostrato dal PC all'avvio).
   - Azioni: crea nuovo edificio, apri edificio esistente, apri **Benchmark Lab**.

3. **Dettaglio Edificio (`BuildingDetailScreen`)**
   - Elenco delle stanze già scansionate (con autore, versione e stato sync) + pulsante **"Scansiona nuova stanza"** + pulsante **"Assembla Casa (Lego 2D)"**.
   - Aggiornamento in tempo reale via Firestore listener; quando l'altro membro del team salva una stanza mentre l'app è in background, arriva una **Notification** Android.

4. **Acquisizione Stanza 360° (`CaptureScreen`)**
   - Impostazioni pre-scatto: nome stanza, modalità (**Assistita** con larghezza/lunghezza opzionali o **Automatica** se validata nello Spike), scelta target (**Edge** di default in produzione; **On-device** per bozza locale).
   - **HUD CameraX + MEMS + 2D Graphics**:
     - Radar circolare a 360° guidato da rotazione relativa (`TYPE_GAME_ROTATION_VECTOR`) che mostra gli spicchi già coperti e il prossimo angolo bersaglio (es. 6-8 scatti calcolati dal FOV reale della camera).
     - Livella inclinazione (pitch/roll) per tenere il telefono verticale.
     - Controllo anti-blur **OpenCV** al momento dello scatto: se la varianza del Laplaciano è sotto soglia, lo scatto viene bloccato con avviso immediato *"Foto mossa, ripeti"*.
     - Check deriva a fine giro (confronto orientamento iniziale vs chiusura giro).
   - Al termine: invio `multipart/form-data` al PC Edge (o salvataggio locale in Room se Edge non raggiungibile).

5. **Editor & Revisione Stanza 2D (`RoomEditorScreen`)**
   - Visualizza la proposta di pianta 2D restituita dall'Edge (o la bozza locale): pareti quotate, porte, finestre, arredi proposti per parete.
   - Editing assistito: correzione rapida di larghezza/lunghezza, spostamento/eliminazione di una porta o mobile falso positivo, aggiunta manuale di una porta mancata dal detector, conferma finale (`confirmed = true`).
   - Mostra stato sync (`SYNCED` o `PENDING_SYNC` se la WAN era spenta durante l'elaborazione sull'Edge) e un mini-riepilogo telemetria (ms, KB).
   - **Extra Fase 3**: toggle `[ 3D ]` che apre una vista 3D estrusa (altezze convenzionali dichiarate) generata dallo stesso JSON.

6. **Lego Builder Multi-Stanza (`LegoAssemblerScreen`)**
   - Tela **2D graphics** interattiva (pan/zoom) con tutte le stanze confermate dell'edificio.
   - Regola anti-conflitto semplice: un autore scansiona la propria stanza, una sola persona alla volta modifica il layout assemblato (controllato da campo `version` con controllo ottimistico su Firestore).
   - Interazione snap: seleziona `Porta A` di `Stanza 1` -> tocca `Porta B` di `Stanza 2` -> anteprima snap magnetico (rotazione multipla di 90° + controllo collisioni) -> conferma salvataggio.
   - Mostra in barra inferiore: **Area totale (m²)**, **connettività tra stanze** (quante stanze collegate) e pulsante opzionale `[ 3D Casa ]` (Fase 3).

7. **Benchmark Lab (`BenchmarkScreen`)**
   - Modalità separata dalla produzione, dedicata agli esperimenti della slide 3.
   - Seleziona un burst di replay salvato (foto + pose pre-acquisite su scene di test autorizzate senza persone) e lancia lo stesso input su:
     1. **Edge PC** (JPEG HD in LAN -> JSON al Cloud),
     2. **Cloud Run Direct** (JPEG HD su WAN),
     3. **Cloud Run Resized** (JPEG ridimensionati sul telefono -> WAN),
     4. **On-device** (task isolato / bozza locale, se implementato).
   - Esporta i risultati in JSON/CSV con `request_id`, durate locali scomposte, byte inviati/ricevuti e stato cold/warm start.

### Matrice degli stati di rete (comportamento deterministico)

| Condizione rete | Cosa succede in produzione |
|---|---|
| **LAN (Edge) ON + WAN (Cloud) ON** | Telefono -> Edge (JPEG) -> Edge elabora e salva JSON su Cloud -> Edge risponde `SYNCED` al telefono. |
| **LAN (Edge) ON + WAN (Cloud) OFF** | Telefono -> Edge (JPEG) -> Edge elabora, salva il JSON nella propria outbox locale e risponde subito al telefono con `sync_status = PENDING_SYNC`. Appena torna la WAN, l'Edge completa il push idempotente verso il Cloud (`request_id`) senza duplicati. |
| **LAN (Edge) OFF + WAN ON/OFF** | **Nessun fallback automatico di foto raw verso il Cloud** (coerenza privacy). L'app salva il burst/bozza in Room (`DRAFT`) e avvisa l'utente che l'elaborazione completa avverrà al rientro in LAN con l'Edge. |

---

## 2. Stack Tecnico Concreto & Configurazione

### 2.1 Mobile Android (`android/`)
- **Linguaggio & Build**: Kotlin `2.0+`, Gradle Kotlin DSL, Android Studio, `minSdk = 26`, `targetSdk = 35`.
- **UI & Grafica 2D/3D**: **Jetpack Compose** + Material 3 + Compose `Canvas` nativo per radar 360°, editor planimetria 2D e Lego Builder; **WebView + Three.js locale (bundled in `assets/`)** per la vista 3D estrusa opzionale (così funziona anche offline senza CDN).
- **Architettura & Concorrenza**: **MVVM**, Kotlin **Coroutines** (`StateFlow` / `SharedFlow`), DI leggera (manuale via `AppContainer` o Hilt se preferito; manual DI riduce boilerplate e tempi di build).
- **Camera & Sensori**: **CameraX** (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`), `SensorManager` con `TYPE_GAME_ROTATION_VECTOR` (rotazione relativa priva di salti magnetici indoor) + `TYPE_GRAVITY` / accelerometro per pitch e roll.
- **Image Processing**: **OpenCV Android SDK** da Maven Central (`org.opencv:opencv:4.10.0`) per check blur (varianza del Laplaciano) e ridimensionamento JPEG nella baseline benchmark.
- **Storage Locale**: **Room** (con KSP) per cache edifici/stanze e stati bozza/sync.
- **Networking**: **Retrofit 2 + OkHttp 4** (`MultipartBody.Part` per JPEG binari, interceptor per header `Authorization: Bearer <id_token>`, timeout espliciti separati per Edge LAN vs Cloud WAN).
- **Firebase & Notifiche**: `firebase-auth`, `firebase-firestore`, `firebase-messaging` (FCM per notifiche background quando arriva una nuova stanza, oppure `WorkManager` + polling listener con notifica locale se si vuole evitare un backend FCM separato; preferibile FCM tramite `firebase-admin` direttamente dal servizio Cloud/Edge quando salva la nuova versione!).
- **Testing**: `JUnit 4/5`, `kotlinx-coroutines-test`, test puri JVM sulla logica di geometria, snap Lego, collisioni e stati sync (eseguibili con `./gradlew test` senza emulatore).

### 2.2 Servizio Edge & Cloud Condiviso (`edge-cloud/`)
- **Runtime**: Python `3.11`, gestione dipendenze con `uv` (o `pip` + `requirements.lock`), **FastAPI + Uvicorn**.
- **Modelli Vision**:
  - **Object Detection**: `ultralytics` con **`yolov8s-worldv2`** (open-vocabulary, classi prompt configurabili via env/JSON: `door, window, desk, chair, table, sofa, bed, bookshelf, cabinet`).
  - **Depth Estimation (soggetta allo Spike Fase 0)**: `Depth-Anything-V2-Metric-Indoor-Small` (via `transformers` o esportato in ONNX Runtime `onnxruntime` per ridurre footprint RAM e tempi di startup).
  - **OpenCV**: `opencv-python-headless` + `numpy`.
- **Packaging Docker & Risorse Cloud Run**:
  - **Pesi baked dentro l'immagine Docker** (scaricati a build-time nel `Dockerfile`, mai scaricati da Hugging Face a runtime!) così i cold start su Cloud Run restano prevedibili e l'Edge funziona anche a **WAN spenta**.
  - **Sizing Cloud Run**: almeno **4 vCPU e 8 GiB RAM** (da verificare nello Spike Giorni 1-2; 4 GiB rischia OOM caricando PyTorch + Depth + YOLO-World insieme), `timeout = 120s`, `max_instances = 3-5`, `min_instances = 0` nei test cold-start (e `1` nei test warm-start o per la demo).
  - **Limite payload Cloud Run HTTP/1**: massimo **32 MiB**. L'app comprime ogni scatto a risoluzione controllata (es. `1280x960` o `1600x1200`, qualità JPEG 85 -> ~300-800 KB per foto, totale 8 foto ~3-6 MB in binario multipart, ben lontano dai 32 MiB anche con burst HD!).
- **Outbox Locale sull'Edge**: piccolo database **SQLite** (solo sull'istanza Edge, disattivato su Cloud Run tramite env `DEPLOY_MODE=edge|cloud`) che conserva esclusivamente i **JSON** in stato `PENDING_SYNC` (mai le foto) finché la WAN non torna disponibile e il push idempotente verso il Cloud va a buon fine.

### 2.3 Cloud & Infrastruttura (`infra/terraform/`)
- **GCP**: Artifact Registry (immagine Docker di `edge-cloud/`), **Cloud Run** (servizio `roomlego-cloud-api`, autoscaling configurato), Service Account dedicato con permessi minimi su Firestore/FCM.
- **Firebase**: Firebase Auth (Email/Password) + Cloud Firestore (regione EU, es. `europe-west8` Milano o `europe-west1` per latenze realistiche e coerenti con Roma).
- **Terraform**: `main.tf`, `variables.tf`, `outputs.tf` che creano Artifact Registry, Service Account, ruoli IAM e servizio Cloud Run (niente risorse inutili o Load Balancer finto su un solo servizio).

---

## 3. Sicurezza, Auth, Rete LAN e Regole Firestore

### 3.1 Autenticazione `Mobile -> Edge -> Cloud` (anche a WAN spenta)
1. L'app autentica l'utente su **Firebase Auth** e invia il Firebase ID Token (JWT) in `Authorization: Bearer <token>` a ogni chiamata verso Edge e Cloud.
2. **Con WAN attiva**: sia l'Edge sia Cloud Run verificano il JWT con `firebase-admin` (che scarica e mette in cache le chiavi pubbliche Google) e controllano che `uid` sia nei `members` dell'edificio.
3. **Con WAN spenta (LAN attiva)**:
   - L'Edge conserva in cache locale (persistita in SQLite/file) le ultime chiavi pubbliche Google (JWKS) + la lista autorizzata `(building_id -> members[])` già sincronizzata.
   - Quindi verifica crittograficamente la firma del JWT offline senza chiamare Google, elabora la stanza e la mette nella propria outbox SQLite (`PENDING_SYNC`).
   - Al ritorno della WAN, l'Edge autentica il push verso l'API Cloud usando il proprio Service Account dedicato (o API key/IAM token GCP), inviando `author_uid`, `building_id`, `request_id` idempotente e il JSON della stanza.

### 3.2 Trasporto LAN Mobile <-> Edge
- Su LAN locale si abilita **TLS con certificato auto-firmato** generato per il PC Edge (con CA di sviluppo importata nella `res/xml/network_security_config.xml` di Android) **oppure**, durante lo Spike iniziale, cleartext limitato esplicitamente agli IP privati LAN (`192.168.x.x` / `10.0.2.2` emulatore) per poi passare a TLS locale prima della consegna.
- Verso il Cloud (Cloud Run / Firebase) è sempre **HTTPS obbligatorio**.
- **Privacy foto**: sul PC Edge i file multipart vengono decodificati in RAM (`io.BytesIO`) senza mai essere scritti su disco persistente né loggati; a fine richiesta vengono deallocati.

### 3.3 Regole di Sicurezza Firestore (`firestore.rules`)

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /buildings/{buildingId} {
      allow read, update, delete: if request.auth != null
        && request.auth.uid in resource.data.members;
      allow create: if request.auth != null
        && request.auth.uid in request.resource.data.members;

      match /rooms/{roomId} {
        allow read, write: if request.auth != null
          && request.auth.uid in get(/databases/$(database)/documents/buildings/$(buildingId)).data.members;
      }
    }
  }
}
```
*Verifica obbligatoria prima dell'orale*: tentare lettura/scrittura di un edificio con un terzo account Firebase estraneo e confermare risposta `PERMISSION_DENIED`.

---

## 4. Schema Dati Locale (Room) e Algoritmi Chiave

### 4.1 Tabelle Room (`android/data/local/`)
- **`buildings`**: `id (PK)`, `name`, `membersJson`, `layoutJson` (posizioni/rotazioni Lego e connessioni porte), `version`, `totalAreaM2`, `updatedAt`.
- **`rooms`**: `id (PK)`, `buildingId (FK)`, `requestId (UNIQUE)`, `name`, `authorUid`, `geometryJson`, `openingsJson`, `furnitureJson`, `syncStatus` (`DRAFT | PENDING_SYNC | SYNCED | CONFLICT`), `version`, `processedOn`, `updatedAt`.
- **`benchmark_runs`**: `id (PK)`, `datasetId`, `target` (`EDGE | CLOUD_RAW | CLOUD_RESIZED | ON_DEVICE`), `networkProfile`, `coldStart`, `uploadMs`, `serverMs`, `totalMs`, `bytesSent`, `bytesReceived`, `timestamp`.

### 4.2 Algoritmo di Ricostruzione Stanza (`edge-cloud/app/geometry/`)

1. **Modalità Assistita (sempre garantita, baseline sicura)**:
   - L'utente fornisce o conferma `(width_m, depth_m)` della stanza e associa gli scatti alle 4 pareti `W1..W4` (automaticamente raggruppati per settori da 90° rispetto all'azimuth iniziale `0°`, correggibili).
   - Su ogni scatto `i`, YOLO-World estrae bounding box `(cx, cy, bw, bh, class, conf)`.
   - Per ogni rilevazione su una parete `W_k` di lunghezza `L_k`, l'angolo orizzontale rispetto al centro della foto viene calcolato da `cx` e `capture_fov_deg` e proiettato lungo `W_k` per stimare `offset_m` e `width_m`.
   - **Deduplicazione multi-scatto**: due rilevazioni della stessa classe sulla stessa parete con `|offset_1 - offset_2| < 0.45 m` vengono fuse in un'unica proposta (tenendo la confidenza maggiore e la media pesata della posizione).
   - Output: proposta di `openings[]` (porte, finestre) e `furniture[]` (arredi accostati a parete) con `confirmed = false`, pronti per conferma/correzione nell'editor 2D.

2. **Modalità Automatica con Depth (validata nello Spike Fase 0)**:
   - Per ogni scatto, `Depth Anything V2 Metric Indoor` produce la mappa di profondità `D(u, v)` in metri.
   - Si mascherano i pixel appartenenti a mobili/persone rilevati da YOLO-World e si campiona la fascia centrale verticale (evitando pavimento e soffitto) per stimare la distanza mediana `d_i` dal centro di scatto alla parete in direzione `azimuth_i`.
   - Le 4 direzioni ortogonali principali forniscono le stime `(d_N, d_E, d_S, d_W)` -> `width_m = d_E + d_W`, `depth_m = d_N + d_S`, confrontate nello spike con le misure reali prese col metro.

### 4.3 Algoritmo di Snap Lego Porta-su-Porta (`android/domain/geometry/LegoSnapper.kt`)

Funzione pura (zero dipendenze Android -> 100% coperta da unit test JVM):
1. Ogni stanza `R` ha rettangolo locale `[0, W] x [0, D]`; ogni porta `p` su una parete `W1(N), W2(E), W3(S), W4(W)` ha centro locale `(px, py)` e normale esterna unitaria `n ∈ {(0,-1), (1,0), (0,1), (-1,0)}`.
2. Dato l'aggancio richiesto `RoomA.doorA <-> RoomB.doorB` (con `RoomA` già piazzata a `(oxA, oyA, rotA)`):
   - Calcola posizione globale `posA` e normale globale `normA` di `doorA`.
   - Trova l'unica rotazione `rotB ∈ {0, 90, 180, 270}` tale che `rotate(normB_local, rotB) == -normA` (pareti affacciate con normali opposte).
   - Ruota il rettangolo e il centro locale `doorB` di `rotB`, ottenendo `posB_rot`.
   - Calcola traslazione `originB = posA - posB_rot` in modo che le due porte coincidano esattamente.
3. **Controllo collisioni (AABB)**:
   - Calcola il bounding box globale di `RoomB` ridotto di una tolleranza `eps = 0.05 m` sui bordi (per consentire il contatto muro-su-muro).
   - Se interseca il bounding box di qualsiasi altra stanza già piazzata nell'edificio, **rifiuta lo snap** restituendo `SnapResult.OverlapConflict(conflictingRoomId)`.
4. **Grafo e metriche derivate**:
   - Aggiunge l'arco `(RoomA, RoomB)` al grafo di connettività e ricalcola `total_area_m2 = sum(area_i)`.

---

## 5. Struttura del Codice, Workflow Git & Definition of Done

### 5.1 Struttura target dei moduli

```text
roomlego/
├── android/app/src/main/java/it/sapienza/roomlego/
│   ├── data/
│   │   ├── local/        # Room DB, Entities, DAOs
│   │   ├── remote/       # Retrofit Edge/Cloud API, Firestore repo, Auth interceptor
│   │   └── repository/   # RoomLegoRepository, OfflineSyncCoordinator
│   ├── domain/
│   │   ├── model/        # RoomFloorplan, BuildingLayout, SyncStatus, Telemetry
│   │   └── geometry/     # LegoSnapper, OverlapChecker, ConnectivityGraph, WallMapper
│   └── ui/
│       ├── login/        # LoginScreen + ViewModel
│       ├── buildings/    # BuildingListScreen, BuildingDetailScreen
│       ├── capture/      # CaptureScreen (CameraX + MEMS + OpenCV blur guard)
│       ├── editor/       # RoomEditorScreen (Canvas 2D + toggle 3D WebView)
│       ├── lego/         # LegoAssemblerScreen (Canvas 2D snap porta-su-porta)
│       └── benchmark/    # BenchmarkScreen + CSV exporter
├── edge-cloud/
│   ├── app/
│   │   ├── main.py       # FastAPI routes (/health, /v1/reconstruct, /v1/buildings/*)
│   │   ├── auth.py       # Firebase JWT verify + offline JWKS cache (Edge)
│   │   ├── vision.py     # YOLO-World + optional Depth Anything V2 loader/inference
│   │   ├── geometry.py   # Wall projection, dedup, floorplan JSON builder
│   │   ├── cloud_sync.py # Edge -> Cloud HTTPS client + SQLite outbox worker
│   │   └── config.py     # DEPLOY_MODE=edge|cloud, thresholds, model paths
│   ├── tests/            # pytest unit/integration tests
│   ├── Dockerfile        # Multi-stage con pesi ML pre-scaricati
│   └── docker-compose.yml
├── infra/terraform/
│   ├── main.tf           # Artifact Registry, Cloud Run, Service Account, IAM
│   ├── variables.tf
│   └── outputs.tf
└── benchmarks/
    ├── scripts/          # Analisi CSV e generazione grafici (matplotlib)
    ├── results/          # CSV aggregati e PNG grafici per l'orale
    └── replay_manifest.json
```

### 5.2 Workflow Git per 2 persone
- Branch `main` sempre compilabile; lavoro su feature branch brevi (`feat/android-capture`, `feat/edge-vision`, `feat/lego-snap`, `feat/terraform-cloudrun`) con PR incrociata veloce tra Luca e Giovanni.
- Nessun segreto nel repo (`google-services.json`, chiavi service account, `.tfvars` locali restano fuori da Git).

### 5.3 Definition of Done (criteri verificabili per ogni fase)

| Fase | Criterio di uscita ("è davvero fatto") |
|---|---|
| **Fase 0 (Spike)** | 2 stanze reali scansionate da Android fisico -> elaborazione riuscita su PC Edge e su Cloud Run via multipart binario (< 32 MiB) -> decisione documentata: stima automatica vs pianta assistita. |
| **Fase 1 (Fondamenta)** | App Android fa login Firebase, scatta burst guidato 360° bloccando foto mosse con OpenCV; container Docker risponde a `/v1/reconstruct` sia in locale sia su Cloud Run deployato via `terraform apply`. |
| **Fase 2 (Core 3-Tier + Lego)** | 2 account scansionano 2 stanze, Edge inoltra solo JSON al Cloud, arriva notifica al secondo account, le 2 stanze si agganciano tipo Lego con controllo collisioni; demo a **WAN spenta** riuscita (pianta ok -> `PENDING_SYNC` -> 1 sola versione al ritorno WAN). |
| **Fase 3 (Test + 3D opzionale)** | `./gradlew test` e `pytest` verdi (snap, collisioni, offline/retry senza duplicati, auth estraneo bloccato da `firestore.rules`); vista 3D estrusa aggiunta solo se 2D e sync sono già stabili. |
| **Fase 4 (Benchmark & Orale)** | Grafici pronti su 3-4 stanze reali × 3 acquisizioni × 2 reti (Edge vs Cloud raw vs Cloud resized, cold vs warm start, precision/recall per classe); form inviato, badge verificati, demo provata da entrambi. |
