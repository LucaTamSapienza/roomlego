# Piano Implementativo: RoomLego (3-Tier MECC)

Piano iniziale di **RoomLego** (Luca Tam e Giovanni Fiore, Sapienza MECC 2026-2027). I nomi proposti per classi, tabelle e file descrivono il disegno iniziale. Per i contratti attuali consultare le [specifiche](technical-spec.md). La [roadmap](roadmap.md) e la [scheda di collaudo](field-demo.md) distinguono i risultati dalle verifiche aperte. I requisiti del corso sono in [Classroom](classroom/README.md).

---

## 1. Prodotto e Flussi Utente (Schermata per Schermata)

L'app permette a due utenti di scansionare singole stanze con uno smartphone Android, ottenere una planimetria 2D assistita tramite elaborazione sul PC Edge locale, sincronizzare le versioni sul Cloud e assemblare l'intero appartamento/edificio agganciando le stanze porta-su-porta ("tipo Lego").

### Mappa delle schermate Android

1. **Login / Account (`LoginScreen`)**
   - Accesso con **Firebase Auth** (email/password, 2 account reali del team + 1 account estraneo per testare l'isolamento dei permessi).
   - Se già autenticato in precedenza, consente comunque l'accesso alle bozze locali in Room.

2. **Home Edifici (`BuildingListScreen`)**
   - Lista degli edifici condivisi a cui l'utente appartiene (`members array-contains uid`), con numero stanze, area totale e stato sync.
   - Configurazione rapida nodo Edge: stato connessione (`GET /health`) + campo `host:port` modificabile al volo (o tramite QR mostrato dal PC all'avvio) così funziona subito sia su Wi-Fi sia su hotspot in aula senza ricompilare.
   - Azioni: apri edificio predisposto, apri **Benchmark Lab**.

3. **Dettaglio Edificio (`BuildingDetailScreen`)**
   - Elenco delle stanze dell'edificio (con autore, stato `PROPOSED / CONFIRMED`, versione e stato sync) + **"Scansiona nuova stanza"** + **"Assembla Casa (Lego 2D)"**.
   - Aggiornamento live via listener Firestore (in sola lettura); quando arriva una nuova stanza confermata o finisce un sync, mostra una **Notification** locale Android (FCM resta fuori dal percorso critico MVP).

4. **Acquisizione Stanza 360° (`CaptureScreen`)**
   - Impostazioni pre-scatto: nome stanza, dimensioni `(W, D)` in metri (obbligatorie in modalità **Assistita**, opzionali solo se la **Automatica** supera lo Spike di Fase 0).
   - **HUD CameraX + MEMS + 2D Graphics**:
     - Radar circolare a 360° guidato da rotazione relativa (`TYPE_GAME_ROTATION_VECTOR`) con **8 scatti ogni 45°** (copre tutte e 4 le pareti ortogonali 0°/90°/180°/270° e garantisce overlap con FoV ~60°).
     - Livella pitch/roll per tenere il telefono verticale + controllo deriva a fine giro.
     - Controllo anti-blur **OpenCV** al momento dello scatto (varianza del Laplaciano): mostra gli scatti poco nitidi e offre **Ripeti** o **Usa comunque**.
   - Invio `multipart/form-data` (JPEG binari, tetto 20 MiB) al PC Edge, oppure salvataggio in Room come `DRAFT` se l'Edge non è raggiungibile.

5. **Editor & Revisione Stanza 2D (`RoomEditorScreen`)**
   - Mostra la proposta di pianta 2D restituita dall'Edge: pareti quotate, porte, finestre e arredi proposti per parete.
   - Editing assistito: correzione dimensioni `(W, D)`, spostamento/eliminazione di falsi positivi, aggiunta manuale di una porta mancata, **Salva** per la bozza, poi **Pubblica** e **Pubblica v1** (disponibile online dopo che la proposta è sincronizzata).
   - Mostra stato sync della proposta (`SYNCED` / `PENDING_SYNC`) e riepilogo telemetria (ms, KB).
   - **Vista 3D** apre la scena della stanza in OpenGL ES con altezze convenzionali dichiarate.

6. **Lego Builder Multi-Stanza (`LegoAssemblerScreen`)**
   - Tela **2D graphics** interattiva (pan/zoom) con tutte le stanze confermate dell'edificio.
   - Regola anti-conflitto: ciascuno scansiona e conferma la propria stanza; l'assemblaggio layout è online e protetto da controllo ottimistico (`base_layout_version` -> `409 Conflict` se due salvataggi competono).
   - Interazione snap: seleziona `Porta A` (Stanza 1) -> tocca `Porta B` (Stanza 2) -> validazione larghezza comune -> rotazione automatica `0°/90°/180°/270°` + check non-sovrapposizione (tolleranza **1 mm**) -> salvataggio.
   - Barra inferiore: **Area totale (m²)**, stato connettività tra stanze e pulsante **Vista 3D**.

7. **Benchmark Lab (`BenchmarkScreen`)**
   - Separato dalla produzione, esegue burst di replay autorizzati (senza persone) su 3 target:
     1. **Edge PC** (JPEG HD su LAN),
     2. **Cloud Vision Raw** (JPEG HD su WAN -> `roomlego-vision`),
     3. **Cloud Vision Resized** (JPEG ridimensionati sul telefono -> WAN -> `roomlego-vision`),
     4. *(opzionale)* **On-device** su task comune isolato.
   - Esporta CSV con `burst_id`, `run_id` distinto per ogni ripetizione, tempi monotoni scomposti, byte applicativi WAN e stato cold/warm.

### Flusso di scrittura con un solo responsabile del retry per fase

| Operazione | Unico responsabile retry | Comportamento |
|---|---|---|
| `POST /v1/reconstruct` (Mobile -> Edge) | **Android** fino a ricevuta PC | Invia burst JPEG + pose; se Edge non risponde resta `DRAFT` in Room. |
| `PUT /v1/buildings/{b}/proposals/{request_id}` (Edge -> Cloud) | **Edge** (outbox SQLite locale) | Salva proposta JSON in SQLite prima di rispondere al telefono; se WAN è spenta risponde `PENDING_SYNC` e ritenta idempotentemente finché la WAN torna. |
| `POST /v1/buildings/{b}/rooms/{r}/confirm` (Mobile -> Cloud API) | **Android** (online) | Conferma la proposta modificata dall'autore e pubblica v1 condivisa su Firestore. |
| `PUT /v1/buildings/{b}/layout` (Mobile -> Cloud API) | **Android** (online) | Salva layout Lego in transazione verificando `base_layout_version` (`409` su conflitto). |

**Comportamento a WAN spenta (demo chiave)**: con Internet staccato e LAN attiva, `Mobile -> Edge` funziona normalmente, l'Edge calcola e restituisce la pianta con `sync_status = PENDING_SYNC`, la mette nella propria outbox SQLite; appena torna la WAN l'Edge invia il JSON una sola volta (`request_id` idempotente), e l'utente conferma e pubblica la stanza v1. Nessun fallback automatico di foto raw verso il Cloud.

---

## 2. Stack Tecnico Concreto & Configurazione

### 2.1 Mobile Android (`android/`)
- **Linguaggio & Build**: Kotlin `2.0+`, Gradle Kotlin DSL, Android Studio, `minSdk = 26`, `targetSdk = 35`.
- **UI & Grafica**: **Jetpack Compose** + Material 3 + Compose `Canvas` nativo (radar 360°, editor 2D, Lego Builder); **OpenGL ES** per la vista 3D di stanza e casa.
- **Architettura**: **MVVM**, Coroutines (`StateFlow` / `SharedFlow`), manual DI via `AppContainer`.
- **Camera & Sensori**: **CameraX**, `SensorManager` con `TYPE_GAME_ROTATION_VECTOR` + gravità (pitch/roll), orientamento EXIF normalizzato prima dell'invio.
- **Image Processing**: **OpenCV Android SDK** (`org.opencv:opencv:4.10.0`) per anti-blur (varianza Laplaciano) e resize JPEG nella baseline benchmark.
- **Storage & Sync**: **Room** (KSP) per cache edifici, bozze `DRAFT` (con path JPEG locali cancellati dopo ricevuta Edge) e stato locale; **Firestore** in **sola lettura** lato client per listener real-time (nessuna scrittura cieca da client).
- **Networking**: **Retrofit 2 + OkHttp 4** (`MultipartBody.Part` binari, interceptor Firebase ID Token). HTTP consentito sulla LAN privata dedicata dell'Edge (IP configurabile da UI/QR); **HTTPS obbligatorio** su Cloud Run e Firebase.
- **Notifiche**: notifica locale Android (con canale e permesso Android 13+) su sync completato / nuova stanza rilevata dal listener; FCM solo come extra opzionale post-MVP.
- **Testing**: `JUnit`, `kotlinx-coroutines-test`, test puri JVM su `LegoSnapper`, overlap 1 mm, grafo connettività e stati offline (`./gradlew test`).

### 2.2 Servizio Vision & API Cloud (`edge-cloud/`)
Per evitare che un semplice salvataggio JSON aspetti il cold start di PyTorch e per tenere bassi i costi, il backend Cloud separa **due servizi leggeri/dedicati su Cloud Run**:

1. **`roomlego-api` (API JSON leggera, Cloud Run: 1 vCPU / 512 MiB, `min_instances = 0`)**:
   - Espone `PUT /v1/buildings/{b}/proposals/{request_id}`, `POST /v1/buildings/{b}/rooms/{r}/confirm`, `PUT /v1/buildings/{b}/layout`.
   - Verifica auth, membership su Firestore, versioning (`409`) e salva i JSON su Firestore (niente PyTorch, avvio istantaneo).
2. **`roomlego-vision` (Container Vision condiviso tra Edge PC e Cloud Run benchmark)**:
   - Python `3.11`, **FastAPI + Uvicorn**, `ultralytics` (**`yolov8s-worldv2`** con vocabolario congelato: `door, window, desk, chair, table, sofa, bed, bookshelf, cabinet, person`), opzionale `Depth-Anything-V2-Metric-Indoor-Small` (subordinato allo Spike Fase 0), `opencv-python-headless`, `numpy`.
   - Pesi **pre-scaricati nel `Dockerfile`** (zero download a runtime, funziona a WAN spenta sull'Edge).
   - **Architettura & Sizing**: su PC Apple Silicon gira la build nativa ARM; su Cloud Run si pusha immagine `linux/amd64` con **4 vCPU / 8 GiB RAM** (da validare nello Spike), `concurrency = 1`, `timeout = 120s`, **`min_instances = 0`** sempre (per evitare ~2,60 $/giorno di costi idle; si alza a `1` solo durante la finestra di test warm-start o demo).
   - **Payload**: multipart binario con tetto applicativo **20 MiB** (ben sotto il limite HTTP/1 di 32 MiB di Cloud Run). Foto raw eliminate in un blocco `finally` subito dopo l'inferenza, mai salvate su disco persistente né nei log.
   - **Outbox SQLite**: attiva solo con `DEPLOY_MODE=edge` (disattivata su Cloud Run), conserva solo i JSON in attesa di WAN.

### 2.3 Cloud & Infrastruttura (`infra/terraform/`)
- **Firebase**: Auth (Email/Password) + Cloud Firestore (regione EU, es. `europe-west8`).
- **GCP + Terraform**: `main.tf`, `variables.tf`, `outputs.tf` per Artifact Registry, Service Account, IAM e i due servizi Cloud Run (`roomlego-api` e `roomlego-vision`). Impostare subito budget alert sui crediti GCP.

---

## 3. Sicurezza, Auth e Regole Firestore

- **Mobile -> Cloud (`roomlego-api` / `roomlego-vision`)**: Firebase ID Token in `Authorization: Bearer <token>`, verificato lato server con `firebase-admin` + controllo esplicito di `uid in building.members` e di autore prima di ogni scrittura (dato che l'Admin SDK bypassa le rules).
- **Edge -> Cloud (`roomlego-api`)**: il PC Edge usa un Service Account JSON montato localmente (fuori da Git e fuori dal Docker image) per inviare `PUT /proposals/{request_id}`; `roomlego-api` ricontrolla che l'`author_uid` sia membro dell'edificio.
- **Offline (WAN spenta)**: prima dello stacco WAN entrambi gli account effettuano login fresco (i Firebase ID token durano 1 ora); sull'Edge la sessione/membership già vista resta valida per il test offline, e al rientro WAN il push della proposta usa il Service Account del PC.
- **Firestore Security Rules (`firestore.rules`)**: sola lettura client ai soli membri dell'edificio; scritture dirette client negate (tutto passa da `roomlego-api`).

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /buildings/{buildingId} {
      allow read: if request.auth != null
        && request.auth.uid in resource.data.members;
      allow write: if false;

      match /rooms/{roomId} {
        allow read: if request.auth != null
          && request.auth.uid in get(/databases/$(database)/documents/buildings/$(buildingId)).data.members;
        allow write: if false;
      }
    }
  }
}
```

---

## 4. Schema Room e Algoritmi Chiave

### 4.1 Tabelle Room (`android/data/local/`)
- **`buildings`**: `id (PK)`, `name`, `membersJson`, `layoutJson`, `version`, `totalAreaM2`, `updatedAt`.
- **`rooms`**: `id (PK)`, `buildingId (FK)`, `requestId (UNIQUE)`, `name`, `authorUid`, `geometryJson`, `openingsJson`, `furnitureJson`, `proposalSync` (`DRAFT | PENDING_SYNC | SYNCED`), `confirmed (Boolean)`, `version`, `updatedAt`.
- **`draft_bursts`**: `requestId (PK)`, `roomId`, `framePathsJson`, `manifestJson` (cancellati appena l'Edge conferma la ricevuta).
- **`benchmark_runs`**: `runId (PK)`, `burstId`, `target`, `networkProfile`, `coldStart`, `uploadMs`, `serverInferenceMs`, `totalMs`, `appBytesSent`, `appBytesReceived`, `status`, `timestamp`.

### 4.2 Ricostruzione Stanza (`edge-cloud/app/geometry.py`)
- **Convenzioni coordinate**: metri, origine `(0, 0)` in alto a sinistra, `x` verso destra, `y` verso il basso; pareti `W1(N), W2(E), W3(S), W4(W)` ordinate in senso orario; `offset_m` = distanza del **centro** dell'apertura dall'estremo `from` verso `to` (`width/2 <= offset <= L - width/2`).
- **Proiezione in modalità assistita**: utente al centro stanza, 8 scatti ogni 45° livellati, primo scatto verso `W1`. Per una detection centrata al pixel orizzontale `u`, l'angolo è `theta = yaw + atan((u - cx) / fx)` e il raggio `(sin(theta), -cos(theta))` interseca il rettangolo `W x D` individuando parete e `offset_m`. Se una box attraversa uno spigolo, viene marcata da confermare nell'editor. Deduplicazione di detection ravvicinate della stessa classe sulla stessa parete.
- **Modalità automatica (subordinata allo Spike Giorno 1-2)**: Depth Anything V2 Metric Indoor mascherando `person` e arredi rilevati da YOLO-World, campionando le distanze ortogonali lungo le 4 direzioni principali `0°/90°/180°/270°`. Se su 2 stanze reali l'errore supera ~20-25 cm o è instabile, si congela subito la modalità assistita.

### 4.3 Snap Lego Porta-su-Porta (`android/domain/geometry/LegoSnapper.kt`)
- Ogni stanza piazzata ha `(originX, originY, rotationDeg ∈ {0, 90, 180, 270})`, con `world(p) = origin + R(p)` dove `R90(x, y) = (-y, x)`. A `90°` e `270°` l'ingombro globale scambia `W` e `D`.
- **Requisiti di snap (`RoomA.doorA <-> RoomB.doorB`)**: stanze distinte, porte confermate e libere, larghezza porta coerente (se differiscono fino a 2 cm si propone misura comune; oltre si chiede correzione prima dello snap).
- **Calcolo**: unica `rotB` tale che `rotate(normB, rotB) == -normA`; `originB = posA - rotate(doorB_center, rotB)`.
- **Controllo sovrapposizione esatto (tolleranza 1 mm)**: calcola AABB di tutte le stanze dai 4 vertici trasformati; confronta la lunghezza di intersezione sui due assi `(overlapX, overlapY)` e rifiuta lo snap se **entrambi** superano `0.001 m` (consente contatto esatto muro-su-muro, blocca qualsiasi compenetrazione reale).
- Aggiorna grafo di connettività e `totalAreaM2`.

---

## 5. Struttura Cartelle e Definition of Done

```text
roomlego/
├── android/          # Kotlin Compose MVVM, CameraX, MEMS, OpenCV, Room, LegoSnapper + JUnit
├── edge-cloud/       # FastAPI: api_service (roomlego-api) + vision_service (Edge & roomlego-vision)
├── infra/terraform/  # Artifact Registry, Service Accounts, Cloud Run (api + vision)
└── benchmarks/       # Script replay, CSV appaiati, grafici matplotlib
```

| Fase | Criterio di uscita (Definition of Done) |
|---|---|
| **Fase 0 (Spike, gg 1-2)** | 2 stanze reali su Android fisico -> inferenza reale su PC Edge e su `roomlego-vision` (Cloud Run `linux/amd64`, multipart < 20 MiB, zero OOM) -> decisione scritta: automatica vs assistita. |
| **Fase 1 (Fondamenta, gg 3-5)** | Login Firebase, cattura guidata 8 scatti/45° con blocco anti-blur OpenCV; `roomlego-api` e `roomlego-vision` deployati via `terraform apply` (`min=0`); primo percorso verticale `Mobile -> Edge -> Cloud`. |
| **Fase 2 (Core + Lego, gg 6-11)** | 2 account scansionano 2 stanze, conferma v1, snap Lego 2D con check overlap 1 mm e controllo conflitti `409`; **demo WAN spenta** riuscita (Edge risponde `PENDING_SYNC`, zero duplicati al ritorno WAN); account estraneo bloccato. |
| **Fase 3 (Test + 3D, gg 12-15)** | `./gradlew test` (LegoSnapper, collisioni, rotazioni, stati sync) e `pytest` verdi; vista **3D estrusa** aggiunta solo se 2D e sync sono già stabili. |
| **Fase 4 (Benchmark & Orale, gg 16-20)** | 3 stanze × 5 run su 2 reti (Edge vs Cloud raw vs Cloud resized, cold vs warm start, precision/recall), grafici pronti; form inviato, badge GCP e *summary handout* completati. |
