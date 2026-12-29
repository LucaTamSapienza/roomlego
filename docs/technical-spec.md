# Specifiche Tecniche: RoomLego (3-Tier)

Documento di riferimento per l'architettura, i contratti fra moduli, le scelte tecniche e il protocollo sperimentale di **RoomLego**.

Il §3 descrive il contratto attuale. Le funzionalità previste dal piano, tra cui listener, notifiche e vista 3D, restano obiettivi. La demo usa aggiornamenti manuali via API, geometria assistita e due database SQLite locali. Il profilo `benchmark` avvia una seconda istanza di Vision sulla stessa macchina.

---

## 1. Architettura 3-Tier (Continuum On-device <-> Edge <-> Cloud)

RoomLego implementa un'architettura **Type A (3-Tier)** dove ciascun livello ha un ruolo distinto e necessario (rif. slide 7, 19 e 22-24 del corso):

| Livello | Ruolo nel flusso normale | Cosa elabora / conserva |
|---|---|---|
| **Tier 1: Mobile (On-device Android)** | Acquisizione guidata, pre-filtro locale, editing assistito 2D, assemblaggio Lego multi-stanza, fruizione offline | CameraX + MEMS + OpenCV (blur guard), Room (bozze + coda offline), UI 2D/3D, eventuale detector leggero locale |
| **Tier 2: Edge (PC locale, On-premises)** | Offloading computazionale pesante in LAN, aggregazione verticale (da burst di foto a singolo JSON strutturato), protezione privacy (le foto raw non escono dalla LAN) | Container Docker FastAPI + YOLO-World (+ Depth Anything V2 se confermato dallo spike) + fusione per parete |
| **Tier 3: Cloud (GCP + Firebase)** | Persistenza condivisa multi-utente, versioning edifici/stanze, autenticazione, notifiche, endpoint scalabile di benchmark | Firebase Auth, Firestore, Cloud Run (API edifici + stesso container vision per il benchmark), Terraform |

### Flusso dati end-to-end (con entrambi gli archi Mobile <-> Edge ed Edge <-> Cloud)

1. **Mobile -> Edge (LAN, HTTP in demo e HTTPS in produzione, `multipart/form-data`)**: il telefono invia un burst di 8 JPEG binari (ogni 45°, tetto applicativo 20 MiB) + metadati di posa (rotazione relativa MEMS, dimensioni confermate in modalità assistita, `request_id` idempotente, token utente).
2. **Elaborazione locale sull'Edge**:
   - Decodifica i JPEG in memoria, esegue OpenCV o YOLO-World, proietta le rilevazioni sulle 4 pareti e costruisce la proposta di `RoomFloorplan` in JSON. La geometria usa le dimensioni dichiarate. L'uso della depth per la geometria resta in valutazione.
   - Salva la proposta nella propria outbox SQLite locale **prima** di inviare la risposta al telefono.
3. **Edge -> Cloud (`roomlego-api`, WAN HTTPS JSON)**: l'Edge invia la proposta JSON via `PUT /v1/buildings/{b}/proposals/{request_id}` (usando un Service Account locale fuori da Git/Docker). Se la WAN è spenta, risponde subito `sync_status: "PENDING_SYNC"` al telefono e ritenta idempotentemente al ritorno della rete.
4. **Edge -> Mobile (LAN, JSON)**: il telefono riceve la proposta modificabile, la salva in Room e la mostra nell'editor 2D.
5. **Conferma & Lego Builder (`Mobile -> roomlego-api`, online)**: l'autore corregge e conferma la stanza via `POST /v1/buildings/{b}/rooms/{r}/confirm` (pubblicando v1 su Firestore in produzione); il secondo account la legge tramite `GET /v1/buildings/{b}` e aggancia le stanze via `PUT /v1/buildings/{b}/layout` (`409` su modifica concorrente).

> L'invio diretto di foto al Cloud è riservato al benchmark (`roomlego-vision`). Le conferme e i layout passano da `roomlego-api`. Le regole Firestore consentono la lettura diretta ai membri dell'edificio.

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
  - **Cloud Firestore**: documento `buildings/{b}` con layout, connessioni e versione. Le sottocollezioni `rooms` e `proposals` contengono le stanze e le proposte originali per il retry.
- **GCP (con crediti studenti del corso)**:
  - **Cloud Run (Serverless + Autoscaling)**: espone le API di gestione/versioning delle stanze e l'endpoint `/v1/reconstruct` usato nel benchmark Cloud.
  - **Terraform**: definisce in modo riproducibile il servizio Cloud Run, i ruoli IAM e le configurazioni GCP effettivamente usate.
  - *Nota architetturale*: con un singolo servizio Cloud Run, un External HTTP(S) Load Balancer con serverless NEG si aggiunge solo se configurato e dimostrabile in modo reale; altrimenti si evita complessità decorativa.

---

## 3. Contratti API e Schema JSON

### 3.1 `POST /v1/reconstruct` (Edge PC e Cloud Run)

**Request**: `multipart/form-data` con `Authorization: Bearer <token>`. La demo accetta `demo-luca` e `demo-giovanni`. In produzione serve un Firebase ID token.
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
      { "index": 0, "filename": "f0.jpg", "azimuth_deg": 0, "pitch_deg": 0 },
      { "index": 1, "filename": "f1.jpg", "azimuth_deg": 45, "pitch_deg": 0 },
      { "index": 2, "filename": "f2.jpg", "azimuth_deg": 90, "pitch_deg": 0 },
      { "index": 3, "filename": "f3.jpg", "azimuth_deg": 135, "pitch_deg": 0 },
      { "index": 4, "filename": "f4.jpg", "azimuth_deg": 180, "pitch_deg": 0 },
      { "index": 5, "filename": "f5.jpg", "azimuth_deg": 225, "pitch_deg": 0 },
      { "index": 6, "filename": "f6.jpg", "azimuth_deg": 270, "pitch_deg": 0 },
      { "index": 7, "filename": "f7.jpg", "azimuth_deg": 315, "pitch_deg": 0 }
    ]
  }
  ```
- `files` è una parte binaria `image/jpeg` per frame, con nome corrispondente. Limite 20 MiB per l'intero multipart e 24 megapixel per frame. Vision accetta 6–8 frame con indici consecutivi. Gli angoli dell'esempio sono gli obiettivi della guida, mentre l'acquisizione reale invia gli azimut misurati. `roll_deg` è facoltativo e `wall_hint` viene ignorato.

**Response**: `200 OK` (`application/json`, esempio sintetico con valori segnaposto per la telemetria)
```json
{
  "request_id": "550e8400-e29b-41d4-a716-446655440000",
  "room_id": "room_550e8400-e29b-41d4-a716-446655440000",
  "building_id": "bldg_casa_demo",
  "room_name": "Studio",
  "author_uid": "luca",
  "confirmed": false,
  "version": 0,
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
    { "id": "D1", "type": "door", "wall_id": "W2", "offset_m": 1.5, "width_m": 0.9, "confidence": 0.91, "confirmed": false },
    { "id": "WIN1", "type": "window", "wall_id": "W1", "offset_m": 1.3, "width_m": 1.5, "confidence": 0.87, "confirmed": false, "needs_review": true }
  ],
  "furniture": [
    { "id": "F1", "type": "desk", "wall_id": "W1", "x_m": 2.0, "y_m": 0.325, "w_m": 1.6, "d_m": 0.65, "h_m": 0.75, "confidence": 0.90 }
  ],
  "telemetry": {
    "input_bytes": 0,
    "cloud_json_bytes": 0,
    "server_decode_ms": 0,
    "server_inference_ms": 0,
    "server_fusion_ms": 0,
    "server_cloud_sync_ms": 0
  }
}
```

L'offset indica il centro dell'apertura misurato dall'inizio della parete in senso orario. `needs_review` può comparire su aperture o arredi a cavallo di un angolo. OpenCV propone aperture da contorni rettangolari. Gli arredi richiedono YOLO.

**Geometria alla conferma.** L'origine della stanza è in alto a sinistra, con x verso destra e y verso il basso. Le pareti W1, W2, W3 e W4 sono rispettivamente in alto, a destra, in basso e a sinistra. Tutte le misure sono in metri.

- Un'apertura occupa l'intervallo da `offset_m - width_m/2` a `offset_m + width_m/2`. Sulla stessa parete porte e finestre possono toccarsi agli estremi. Una sovrapposizione impedisce la conferma.
- Per gli arredi `x_m` e `y_m` indicano il centro della pianta. `w_m` è la misura lungo la parete e `d_m` quella perpendicolare. L'ingombro lungo gli assi (x, y) è quindi `(w_m, d_m)` su W1 e W3 e `(d_m, w_m)` su W2 e W4. Il rettangolo centrato in `(x_m, y_m)` deve rientrare nella stanza, con tolleranza di 1 mm per lato per gli arrotondamenti.

Una proposta v0 può contenere aperture sovrapposte o arredi fuori perimetro. La conferma restituisce 422 per questi difetti e conserva la proposta. L'autore può correggere la geometria e riprovare con `base_version=0`. L'elenco degli arredi può essere vuoto.

**ACK e retry.** L'Edge salva il JSON in outbox e invia `PUT /v1/buildings/{b}/proposals/{request_id}` con `demo-edge` in locale o Google ID token del service account in produzione. L'API restituisce la proposta diretta con `sync_status=SYNCED`. Il JSON trasmesso ha `server_cloud_sync_ms=0` perché precede l'ACK. La risposta locale misura il tentativo e indica `PENDING_SYNC` se la consegna fallisce. Vision ritenta ogni 5 secondi. Il client può aggiornare lo stato con `GET /v1/buildings/{b}`. Il replay dello stesso contenuto conserva la proposta originale, anche dopo la conferma. Un ID riutilizzato per contenuto diverso produce 409.

**Benchmark.** `ROOMLEGO_BENCHMARK=1` abilita la richiesta con `X-RoomLego-Benchmark: 1`. In modalità `cloud` l'header è obbligatorio. La risposta usa `processed_on=edge` o `cloud`, `version=0`, `confirmed=false`, `sync_status=PENDING_SYNC` e `cloud_json_bytes=0`. La prova salta outbox, scrittura e retry. Gli header `X-RoomLego-Backend` e `X-RoomLego-First-Inference` identificano backend e prima inferenza del processo. In Compose gli URL sono `http://127.0.0.1:8000` per Edge e `http://127.0.0.1:8001` per il profilo `benchmark`. Per Cloud Run usa l'URL HTTPS del servizio Vision.

### 3.2 Schema di Assemblaggio Lego (`BuildingLayout` su Firestore)

`GET /v1/buildings` restituisce `{"buildings":[...]}` con ID, nome e membri. Il dettaglio aggiunge `rooms` e `layout`, inizialmente nullo. Solo l'autore può pubblicare la stanza tramite `POST /v1/buildings/{b}/rooms/{r}/confirm` con `{"base_version":0,"room":...}`. La risposta è la stanza diretta con `confirmed=true` e `version=1`. I membri inviano `PUT /v1/buildings/{b}/layout` con `{"base_layout_version":0,"layout":...}` al primo salvataggio. L'API incrementa la versione, ricalcola l'area e restituisce il layout. Base obsoleta o conferma ripetuta producono 409.

Esempio dopo il primo salvataggio, con la porta D1 dello Studio confermata e la porta D1 della cucina su W4. La cucina misura 3 × 3,5 m e il centro della porta dista 2 m dall'inizio di W4.

```json
{
  "building_id": "bldg_casa_demo",
  "name": "Appartamento Demo",
  "members": ["luca", "giovanni"],
  "version": 1,
  "rooms": [
    { "room_id": "room_550e8400-e29b-41d4-a716-446655440000", "origin_x_m": 0.0, "origin_y_m": 0.0, "rotation_deg": 0 },
    { "room_id": "room_cucina",  "origin_x_m": 4.2, "origin_y_m": 0.0, "rotation_deg": 0 }
  ],
  "connections": [
    {
      "from_room_id": "room_550e8400-e29b-41d4-a716-446655440000",
      "from_door_id": "D1",
      "to_room_id": "room_cucina",
      "to_door_id": "D1"
    }
  ],
  "total_area_m2": 25.2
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
