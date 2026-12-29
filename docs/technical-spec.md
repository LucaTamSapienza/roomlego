# Specifiche Tecniche: RoomLego (3-Tier)

Documento di riferimento per l'architettura, i contratti fra moduli, le scelte tecniche e il protocollo sperimentale di **RoomLego**.

---

## 1. Architettura 3-Tier (Continuum On-device <-> Edge <-> Cloud)

RoomLego implementa un'architettura **Type A (3-Tier)** dove ciascun livello ha un ruolo distinto e necessario (rif. slide 7, 19 e 22-24 del corso):

| Livello | Ruolo nel flusso normale | Cosa elabora / conserva |
|---|---|---|
| **Tier 1: Mobile (On-device Android)** | Acquisizione guidata, pre-filtro locale, editing assistito 2D, assemblaggio Lego multi-stanza, fruizione offline | CameraX + MEMS + OpenCV (blur guard), Room (bozze + coda offline), UI 2D/3D, eventuale detector leggero locale |
| **Tier 2: Edge (PC locale, On-premises)** | Offloading computazionale pesante in LAN, aggregazione verticale (da burst di foto a singolo JSON strutturato), protezione privacy (le foto raw non escono dalla LAN) | Container Docker FastAPI + YOLO-World (+ Depth Anything V2 se confermato dallo spike) + fusione per parete |
| **Tier 3: Cloud (GCP + Firebase)** | Persistenza condivisa multi-utente, versioning edifici/stanze, autenticazione, notifiche, endpoint scalabile di benchmark | Firebase Auth, Firestore, Cloud Run (API edifici + stesso container vision per il benchmark), Terraform |

### Flusso dati end-to-end (con entrambi gli archi Mobile <-> Edge ed Edge <-> Cloud)

1. **Mobile -> Edge (LAN, HTTP `multipart/form-data`)**: il telefono invia un burst di 8 JPEG binari (ogni 45°, tetto applicativo 20 MiB) + metadati di posa (rotazione relativa MEMS, dimensioni confermate in modalità assistita, `request_id` idempotente, token utente).
2. **Elaborazione locale sull'Edge**:
   - Decodifica i JPEG e li elimina in un blocco `finally` al termine della richiesta (niente foto su disco persistente o nei log), esegue YOLO-World (e la depth se validata nello Spike), proietta le rilevazioni sulle 4 pareti e costruisce la proposta di `RoomFloorplan` in JSON (~2-20 KB).
   - Salva la proposta nella propria outbox SQLite locale **prima** di inviare la risposta al telefono.
3. **Edge -> Cloud (`roomlego-api`, WAN HTTPS JSON)**: l'Edge invia la proposta JSON via `PUT /v1/buildings/{b}/proposals/{request_id}` (usando un Service Account locale fuori da Git/Docker). Se la WAN è spenta, risponde subito `sync_status: "PENDING_SYNC"` al telefono e ritenta idempotentemente al ritorno della rete.
4. **Edge -> Mobile (LAN, JSON)**: il telefono riceve la proposta modificabile, la salva in Room e la mostra nell'editor 2D.
5. **Conferma & Lego Builder (`Mobile -> roomlego-api`, online)**: l'autore corregge/conferma la stanza via `POST /v1/buildings/{b}/rooms/{r}/confirm` (pubblicando v1 su Firestore); il secondo account la legge in sola lettura via listener Firestore e aggancia le stanze "tipo Lego" via `PUT /v1/buildings/{b}/layout` (`409` su modifica concorrente).

> **Nota importante sui due archi**: solo l'**invio diretto di foto** al Cloud è riservato al Benchmark Mode (`roomlego-vision`). Auth, listener Firestore in sola lettura e conferme/layout JSON usano `roomlego-api` anche in produzione.

---

## 2. Specifiche dei Moduli

### 2.1 Mobile App Android (`android/`)

- **Linguaggio e architettura**: Kotlin, **MVVM**, **Coroutines / StateFlow / SharedFlow**, Repository pattern con sorgenti locali (Room) e remote (Edge REST, Cloud API / Firestore).
- **Acquisizione guidata (CameraX + MEMS + OpenCV)**:
  - Usa **rotazione relativa Android** (`TYPE_GAME_ROTATION_VECTOR` / `TYPE_ROTATION_VECTOR`) invece della sola bussola magnetica grezza, per ridurre le interferenze indoor del ferro/cemento armato.
  - Misura l'angolo di inclinazione (pitch/roll) e il field-of-view effettivo della camera dopo crop per calcolare l'intervallo di scatto (es. 6-8 scatti con sovrapposizione nota) e controllare la deriva a fine giro.
  - **OpenCV**: calcola la nitidezza (varianza del Laplaciano) al momento dello scatto e blocca/fa ripetere automaticamente le foto mosse prima ancora dell'upload.
- **Editor 2D & Lego Builder (`2D graphics`)**:
  - Vista singola stanza: pareti quotate, porte, finestre, arredi proposti per parete, modifica manuale assistita di dimensioni/posizione.
  - **Lego Builder multi-stanza**:
    - Modello geometrico pulito: stanze rettangolari sulla stessa scala, aggancio porta-su-porta imponendo normali opposte e rotazioni discrete in `{0°, 90°, 180°, 270°}`.
    - Validazione automatica: rifiuto di sovrapposizioni fra rettangoli di stanze diverse.
    - Output derivati: area totale dell'edificio e grafo di connettività tra stanze attraverso le porte confermate (non certificazione normativa di sicurezza antincendio).
- **Vista 3D estrusa (Milestone opzionale / Fase 3)**:
  - Estrusione delle pareti, aperture e volumi arredi a partire dal solo JSON 2D validato, usando altezze convenzionali dichiarate (es. pareti 2.8 m, porte 2.1 m, scrivanie 0.75 m), renderizzata ad esempio via Three.js in WebView.
- **Storage offline, Auth e Notifiche**:
  - **Room**: bozze locali, cache delle planimetrie, coda offline di sincronizzazione con retry idempotente (`request_id` univoco, nessun duplicato).
  - **Firebase Auth**: autenticazione dei due account del team (con controllo permessi per edificio).
  - **Notifications**: notifica quando un altro membro dell'edificio sincronizza una nuova stanza (anche con app in background).
- **Unit test**:
  - Trasformazioni di snap Lego (rotazioni 90°, allineamento porte, rilevamento collisioni/sovrapposizioni).
  - Grafo di connettività stanze e calcolo area totale.
  - Macchina a stati offline/sync e retry idempotente senza duplicati.

### 2.2 Servizio Vision & Ricostruzione condiviso (`edge-cloud/`)

Un **unico container Docker** (Python + FastAPI) che gira sia sul **PC Edge** sia su **GCP Cloud Run**, garantendo parità esatta di codice, pesi e soglie nel benchmark.

- **Trasporto payload (limite Cloud Run)**:
  - Cloud Run su HTTP/1 ha un limite di **32 MiB** per richiesta.
  - **Vietato usare base64** per il burst di foto (25 MB decimali diventano circa 31,79 MiB in base64 prima dell'overhead HTTP).
  - Si usa sempre **`multipart/form-data` con JPEG binari**, applicando un tetto client-side di **20 MiB** per l'intero burst.
- **Modelli Vision**:
  - **Object Detection**: **YOLO-World** (`yolov8s-worldv2`, vocabolario congelato: `door, window, desk, chair, table, sofa, bed, bookshelf, cabinet, person`).
  - **Depth Estimation (soggetta allo Spike di Fase 0)**: **Depth Anything V2 Metric Indoor (Small)**. Se lo spike su 2 stanze reali mostra errore eccessivo o instabilità nella chiusura del giro, la pipeline passa alla **modalità assistita**: l'utente fornisce/conferma larghezza e lunghezza stanza, e l'Edge usa i modelli per mappare aperture e arredi per parete.
- **Separazione servizi Cloud Run & costi**:
  - **`roomlego-api`** (leggero, 1 vCPU / 512 MiB, senza PyTorch): gestisce proposte, conferme v1 e layout su Firestore.
  - **`roomlego-vision`** (pesante, 4 vCPU / 8 GiB, immagine `linux/amd64`, **`min_instances = 0`** di default per evitare costi idle): acceso solo nei test/benchmark Cloud.
- **Privacy & Sicurezza**:
  - Foto raw elaborate in memoria o directory temporanea effimera ed eliminate immediatamente a fine richiesta; nessuna immagine salvata nei log.
  - Token di autenticazione verificato sia sull'Edge sia sul Cloud, con controllo accesso per `building_id`.

### 2.3 Cloud Backend & Infrastruttura (`infra/terraform/`)

- **Firebase**:
  - **Firebase Authentication** (utenti del gruppo e verifica accesso estraneo).
  - **Cloud Firestore**: persistenza di `buildings`, `rooms`, `connections` e versioni (per JSON da pochi KB non serve uno storage binario esterno a pagamento; se si usasse Cloud Storage for Firebase va tenuto conto che richiede piano Blaze).
- **GCP (con crediti studenti del corso)**:
  - **Cloud Run (Serverless + Autoscaling)**: espone le API di gestione/versioning delle stanze e l'endpoint `/v1/reconstruct` usato nel benchmark Cloud.
  - **Terraform**: definisce in modo riproducibile il servizio Cloud Run, i ruoli IAM e le configurazioni GCP effettivamente usate.
  - *Nota architetturale*: con un singolo servizio Cloud Run, un External HTTP(S) Load Balancer con serverless NEG si aggiunge solo se configurato e dimostrabile in modo reale; altrimenti si evita complessità decorativa.

---

## 3. Contratti API e Schema JSON

### 3.1 `POST /v1/reconstruct` (Edge PC e Cloud Run)

**Request**: `multipart/form-data`
- `metadata` (JSON string):
  ```json
  {
    "request_id": "550e8400-e29b-41d4-a716-446655440000",
    "building_id": "bldg_casa_demo",
    "room_name": "Studio",
    "mode": "assisted",
    "declared_dimensions_m": { "width": 4.2, "depth": 3.5 },
    "capture_fov_deg": 62.0,
    "frames": [
      { "index": 0, "filename": "f0.jpg", "azimuth_deg": 0.0, "pitch_deg": -2.1, "wall_hint": "W1" },
      { "index": 1, "filename": "f1.jpg", "azimuth_deg": 60.0, "pitch_deg": -1.4, "wall_hint": "W1" }
    ]
  }
  ```
- `files`: array di file binari `image/jpeg` (`f0.jpg`, `f1.jpg`, ...).

**Response**: `200 OK` (`application/json`, esempio sintetico illustrativo)
```json
{
  "request_id": "550e8400-e29b-41d4-a716-446655440000",
  "room_id": "room_studio_01",
  "building_id": "bldg_casa_demo",
  "version": 1,
  "processed_on": "edge",
  "sync_status": "SYNCED",
  "geometry": {
    "estimation_mode": "assisted",
    "width_m": 4.2,
    "depth_m": 3.5,
    "ceiling_height_m": 2.8,
    "area_m2": 14.7,
    "walls": [
      { "id": "W1", "from": [0.0, 0.0], "to": [4.2, 0.0] },
      { "id": "W2", "from": [4.2, 0.0], "to": [4.2, 3.5] },
      { "id": "W3", "from": [4.2, 3.5], "to": [0.0, 3.5] },
      { "id": "W4", "from": [0.0, 3.5], "to": [0.0, 0.0] }
    ]
  },
  "openings": [
    { "id": "D1", "type": "door", "wall_id": "W3", "offset_m": 2.9, "width_m": 0.9, "confidence": 0.91, "confirmed": false },
    { "id": "WIN1", "type": "window", "wall_id": "W1", "offset_m": 1.3, "width_m": 1.5, "confidence": 0.87, "confirmed": false }
  ],
  "furniture": [
    { "id": "F1", "type": "desk", "wall_id": "W1", "x_m": 2.0, "y_m": 0.5, "w_m": 1.6, "d_m": 0.8, "h_m": 0.75, "confidence": 0.90 }
  ],
  "telemetry": {
    "input_bytes": 16420110,
    "cloud_json_bytes": 1890,
    "server_decode_ms": 95,
    "server_inference_ms": 620,
    "server_fusion_ms": 38,
    "server_cloud_sync_ms": 140
  }
}
```

### 3.2 Schema di Assemblaggio Lego (`BuildingLayout` su Firestore)

```json
{
  "building_id": "bldg_casa_demo",
  "name": "Appartamento Demo",
  "members": ["uid_luca", "uid_compagno"],
  "version": 4,
  "rooms": [
    { "room_id": "room_salotto", "origin_x_m": 0.0, "origin_y_m": 0.0, "rotation_deg": 0 },
    { "room_id": "room_cucina",  "origin_x_m": 5.0, "origin_y_m": 0.0, "rotation_deg": 0 }
  ],
  "connections": [
    {
      "from_room_id": "room_salotto",
      "from_door_id": "D1",
      "to_room_id": "room_cucina",
      "to_door_id": "D1"
    }
  ],
  "total_area_m2": 34.0
}
```

---

## 4. Protocollo Sperimentale (Slide 3)

Per evitare confronti falsati all'orale, gli esperimenti seguono regole rigorose:

1. **Parità algoritmica Edge vs Cloud**: stessi JPEG, stesse pose, stesso container Docker, stessi pesi e stesse soglie su PC Edge e su GCP Cloud Run (documentando l'hardware dei due nodi).
2. **Dataset e ripetizioni**:
   - **3 stanze reali** misurate con il metro (includendo almeno una stanza difficile con occlusioni/controluce).
   - **5 ripetizioni** automatizzate via script di replay su **2 condizioni di rete** (Wi-Fi veloce vs hotspot/banda limitata), usando lo stesso `burst_id` ma un `run_id` nuovo a ogni prova (per non colpire la cache idempotente), separando **cold start** e **warm start** su Cloud Run e isolando il tempo fino alla prima pianta (senza scritture Cloud) dal tempo fino all'ACK di salvataggio.
3. **Baseline aggiuntiva obbligatoria**:
   - Oltre a `Edge (JPEG HD in LAN -> JSON al Cloud)` vs `Cloud (JPEG HD su WAN)`, includere **`Cloud con JPEG ridimensionati sul telefono`**, così da quantificare onestamente il vantaggio residuo dell'Edge quando la banda può essere ridotta già lato client.
   - Se emerge una condizione in cui il Cloud è più veloce o conveniente (es. rete molto veloce + macchina Cloud più potente del PC), riportarla e discuterla.
4. **Metriche da misurare** (usando durate locali per fase e un `request_id`, senza sottrarre timestamp di clock diversi):
   - **Latenza end-to-end**: dal burst pronto sul telefono fino alla prima pianta visualizzabile e, separatamente, fino alla conferma di salvataggio Cloud (riportare mediana, dispersione, errori/timeout; usare p95 solo con un numero adeguato di campioni).
   - **Traffico WAN**: byte applicativi e byte totali verso il Cloud (inclusi sync e retry).
   - **Qualità / Accuratezza**: precision e recall per classe su porte/finestre/arredi annotati a mano, numero di correzioni manuali richieste e, se la stima dimensionale è automatica, errore assoluto in cm **prima** dell'editing umano (mai riportare accuratezza su misure inserite manualmente).
   - **On-device**: se incluso, misurare un task comune isolato (es. stesso detector leggero esportato) oppure presentare la bozza locale separatamente con la propria qualità.
