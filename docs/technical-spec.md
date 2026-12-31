# Specifiche Tecniche: RoomLego (3-Tier)

Documento di riferimento per l'architettura, i contratti fra moduli, le scelte tecniche e il protocollo sperimentale di **RoomLego**.

Il [piano di ricostruzione](reconstruction-plan.md) distingue il percorso standard, la calibrazione facoltativa e le prove offline. Il §3 descrive il contratto attuale. Android [1.0-rc3](../android/README.md) include misura AR facoltativa, correzione dei varchi da foto, editor 2D e 3D e, con Firebase, listener e notifiche locali. Il profilo demo legge l’API all’apertura di un edificio vuoto, usa aggiornamenti manuali per le stanze in cache e due database SQLite locali. Il profilo `benchmark` di Compose simula Vision Cloud sulla stessa macchina. Le [prove GCP](../benchmarks/results/android-cloud/README.md) usano invece i servizi distribuiti a Milano.

---

## 1. Architettura 3-Tier (Continuum On-device <-> Edge <-> Cloud)

RoomLego implementa un'architettura **Type A (3-Tier)** dove ciascun livello ha un ruolo distinto e necessario (rif. slide 7, 19 e 22-24 del corso):

| Livello | Ruolo nel flusso normale | Cosa elabora / conserva |
|---|---|---|
| **Tier 1: Mobile (On-device Android)** | Acquisizione guidata, pre-filtro locale, editing assistito 2D, assemblaggio Lego multi-stanza, fruizione offline | CameraX + MEMS + OpenCV (blur guard), Room (bozze e cache), UI 2D/3D |
| **Tier 2: Edge (PC locale, On-premises)** | Offloading computazionale pesante in LAN, aggregazione verticale (da burst di foto a singolo JSON strutturato), protezione privacy (le foto raw non escono dalla LAN) | FastAPI, YOLO-World, fusione per parete e outbox SQLite |
| **Tier 3: Cloud (GCP + Firebase)** | Persistenza condivisa multi-utente, versioning edifici/stanze, autenticazione, notifiche, endpoint scalabile di benchmark | Firebase Auth, Firestore, Cloud Run (API edifici + stesso container vision per il benchmark), Terraform |

### Flusso dati end-to-end (con entrambi gli archi Mobile <-> Edge ed Edge <-> Cloud)

1. **Mobile -> Edge (LAN, HTTP in demo e HTTPS in produzione, `multipart/form-data`)**: il telefono invia 16 JPEG dal video guidato (passo nominale 22,5°) oppure 8 foto manuali (45°) entro 20 MiB complessivi + metadati di posa (rotazione relativa MEMS, dimensioni confermate in modalità assistita, `request_id` idempotente, token utente).
2. **Elaborazione locale sull'Edge**:
   - Decodifica i JPEG in memoria, esegue OpenCV o YOLO-World, stima le posizioni sul pavimento e sulle pareti e costruisce la proposta di `RoomFloorplan` in JSON. La geometria usa le dimensioni dichiarate. La profondità stimata può contribuire alla proposta nel profilo qualità del Mac.
   - Salva la proposta nella propria outbox SQLite locale **prima** di inviare la risposta al telefono.
3. **Edge → Cloud**. Il Mac usa credenziali ADC e un ID token del service account per inviare il JSON via `PUT /v1/buildings/{b}/proposals/{request_id}`. In produzione la verifica del token deve riuscire. Per tollerare una breve interruzione, lo stesso processo Edge deve aver già verificato lo stesso utente e lo stesso edificio entro l'ultima ora. Se l'API è irraggiungibile e la membership è ancora in cache, il Mac può restituire la proposta con `PENDING_SYNC` e ritentare la pubblicazione. Altrimenti la bozza fotografica resta sul telefono.
4. **Edge -> Mobile (LAN, JSON)**: il telefono riceve la proposta modificabile, la salva in Room e la mostra nell'editor 2D.
5. **Conferma & Lego Builder (`Mobile -> roomlego-api`, online)**: l'autore corregge e conferma la stanza via `POST /v1/buildings/{b}/rooms/{r}/confirm` (pubblicando v1 su Firestore in produzione); il secondo account la legge tramite `GET /v1/buildings/{b}` e aggancia le stanze via `PUT /v1/buildings/{b}/layout` (`409` su modifica concorrente).

> L'invio diretto di foto al Cloud è riservato al benchmark (`roomlego-vision`). Le conferme e i layout passano da `roomlego-api`. Le regole Firestore consentono la lettura diretta ai membri dell'edificio.

---

## 2. Specifiche dei Moduli

### 2.1 Mobile App Android (`android/`)

- **Linguaggio e architettura**. Kotlin e Jetpack Compose. `RoomModel` è un AndroidViewModel che espone lo stato tramite StateFlow e coordina coroutine, Room, il client HTTP e Auth. La composizione gestisce il ciclo di vita dei listener Firestore.
- **Acquisizione guidata (CameraX + MEMS + OpenCV)**:
  - Usa **rotazione relativa Android** (`TYPE_GAME_ROTATION_VECTOR` / `TYPE_ROTATION_VECTOR`) invece della sola bussola magnetica grezza, per ridurre le interferenze indoor del ferro/cemento armato.
  - La ripresa continua seleziona sedici JPEG sincronizzati con le pose del sensore. Il [percorso manuale](../android/README.md#acquisizione-reale) rimane disponibile. Il log facoltativo resta nell’archivio privato e non modifica il contratto di rete.
  - Mostra inclinazione e rollio. Suggerisce una correzione oltre 5° di rollio e una direzione entro 3° dal bersaglio. La guida adatta il tratto di pavimento da inquadrare alla stanza e alla focale. Nel percorso manuale il giro comprende otto scatti a 45°. Il video esclude i candidati oltre 25°/s, rollio oltre 8°, variazioni di inclinazione oltre 8° o scarto orizzontale oltre 5°. La ripresa completa si conclude entro 90 secondi. Il campo visivo orizzontale è stimato dalla fotocamera e dal ritaglio, con fallback a 60°.
  - Nel percorso manuale **OpenCV** calcola la varianza del Laplaciano. L'utente rivede lo scatto dubbio e sceglie se tenerlo o ripeterlo. Dopo l'ottavo scatto può confrontare la prima immagine con la diretta e registrare lo scarto di chiusura. Dopo una ripresa lo scarto è relativo all'ultimo riallineamento.
- **Editor 2D & Lego Builder (`2D graphics`)**:
  - L'editor mostra pareti quotate, porte, finestre e arredi. Consente selezione, trascinamento, correzioni numeriche, verifica dei doppioni e annullamento. L'utente salva localmente oppure conferma la pubblicazione di v1, che rende la stanza definitiva.
  - **Lego Builder multi-stanza**:
    - Modello geometrico pulito: stanze rettangolari sulla stessa scala, aggancio porta-su-porta imponendo normali opposte e rotazioni discrete in `{0°, 90°, 180°, 270°}`.
    - Validazione automatica: rifiuto di sovrapposizioni fra rettangoli di stanze diverse.
    - Output derivati: area totale dell'edificio e grafo di connettività tra stanze attraverso le porte confermate (non certificazione normativa di sicurezza antincendio).
- **Vista 3D di stanza e casa**
  - OpenGL ES 2.0 nativo con camera ortografica. Nella bozza dell’autore il tocco interseca i volumi visibili con la proiezione corrente. Ogni vertice usa un byte di selezione associato al suo elemento. Il colore viene applicato a tutti i volumi dell’oggetto. La maschera cambia al variare della scena o della selezione. Pareti escluse, si possono rimuovere arredi e aperture insieme con una sola voce nella cronologia. **Sposta** apre una pianta temporanea. Il trascinamento a un dito applica uno spostamento relativo, due dita controllano la vista e **Fine** applica l’intera modifica conservando la camera 3D. Selezione, salvataggio e cronologia di 24 modifiche sono condivisi con il 2D. Il renderer costruisce pareti con aperture e arredi dal JSON della planimetria. Per leggere gli interni nasconde le pareti davanti alla camera. Le quote convenzionali includono pareti di 2,8 m, porte di 2,1 m e davanzali a 0,9 m. La vista usa le dimensioni in pianta confermate o in modifica. Non genera una mesh dalle foto.
- **Storage offline, Auth e Notifiche**:
  - **Room** conserva i riferimenti alle bozze fotografiche, la cache degli edifici e le modifiche locali. Il salvataggio esplicito di [copie per le prove](../android/README.md#copie-private-per-le-prove) usa file privati esclusi dal backup. La coda SQLite con retry idempotente appartiene al PC Edge.
  - **Firebase Auth**: autenticazione dei due account del team (con controllo permessi per edificio).
  - **Notifications**. Firestore segnala l'arrivo di una proposta in attesa, variazioni nelle stanze degli altri membri e versioni della pianta. L'utente può attivare avvisi Android locali. Il listener richiede un edificio aperto e un processo attivo. La demo locale si aggiorna manualmente.
- **Unit test**:
  - Trasformazioni di snap Lego (rotazioni 90°, allineamento porte, rilevamento collisioni/sovrapposizioni).
  - Grafo di connettività stanze e calcolo area totale.
  - Macchina a stati offline/sync e retry idempotente senza duplicati.

### 2.2 Servizio Vision & Ricostruzione condiviso (`edge-cloud/`)

Per i benchmark, Mac e Cloud Run usano il percorso di base con YOLO-World v2 Large. Nelle ricostruzioni ordinarie il Mac può attivare modelli aggiuntivi. La demo locale usa Docker. Il Mac esegue il servizio HTTPS nativo per Firebase, mentre Cloud Run usa un container Linux amd64. Architetture, runtime e risorse di calcolo possono influire sui tempi.

- **Trasporto payload (limite Cloud Run)**:
  - Cloud Run su HTTP/1 ha un limite di **32 MiB** per richiesta.
  - **Vietato usare base64** per il burst di foto (25 MB decimali diventano circa 31,79 MiB in base64 prima dell'overhead HTTP).
  - Si usa sempre **`multipart/form-data` con JPEG binari**, applicando un tetto client-side di **20 MiB** per l'intero burst.
- **Modelli Vision**:
  - **Object Detection**. [YOLO-World v2 Large](../edge-cloud/vision/README.md#yolo-world-v2-large-e-depth-anything-v2-metric-indoor-small) con 40 tipi di arredo, porte, finestre e persona. Il centro degli arredi è espresso in coordinate X/Y. La parete di riferimento indica l’orientamento. Le stime usano la base visibile e il pavimento, oppure la proiezione sulla parete.
  - Il [profilo di qualità del Mac](../edge-cloud/vision/README.md#profilo-locale-012) usa **Depth Anything V2 Metric Indoor Base** e CLIP nelle scansioni ordinarie. La stima del centro può sfruttare la superficie visibile se passa i controlli di scala e ingombro. Il percorso Aula usa le dimensioni campione e la geometria calibrata.
  - Su 16 viste l’Edge prova a correggere la rotazione relativa dal confronto delle immagini. Usa SIFT e, se configurato, VGGT-Omega con verifica indipendente. La riproiezione di un arredo in altre viste può correggerne la posizione. [Metodo e prove](../benchmarks/results/vision-13/README.md).
  - **Depth Anything V2 Metric Indoor (Small)** resta una diagnostica offline. La ricostruzione usa larghezza e profondità fornite dall'utente. Il confronto con le distanze misurate in almeno due stanze è descritto nella [guida Vision](../edge-cloud/vision/README.md).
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

Dalla 0.12 la risposta diretta dell’Edge può contenere `review`, una mappa da ID arredo a indice foto `frame` a base zero, `box` normalizzato [sinistra, alto, destra, basso], motivo `placement` e categoria alternativa facoltativa `alternative`. Il campo è assente dal JSON nell’outbox, dalla conferma e dalle risposte benchmark. Android lo conserva per la revisione locale della bozza. La foto è disponibile solo se archiviata volontariamente per la stessa richiesta.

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
    "calibration": {
      "camera_height_m": 1.5,
      "x_m": 2.1,
      "y_m": 1.8,
      "radius_m": 0.2,
      "classroom": true,
      "desk": { "width_m": 0.8, "depth_m": 0.47, "height_m": 0.74 },
      "chair": { "width_m": 0.48, "depth_m": 0.51, "height_m": 0.86 }
    },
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
- `calibration` è facoltativo. Se manca, Vision usa il centro della stanza, altezza 1,45 m e raggio zero. Un invio precedente senza calibrazione conserva la stessa impronta per il retry.
- Se presente, il blocco richiede `camera_height_m` tra 0,8 e 2,2 m e le coordinate dell’asse di rotazione `x_m` da sinistra (W4) e `y_m` dal fronte (W1). Il raggio orizzontale `radius_m` è tra 0 e 0,8 m, zero se omesso. L’intero cerchio della lente deve restare strettamente dentro la stanza. Con azimut θ in senso orario da W1 la posizione sul piano è `(x_m + radius_m · sin θ, y_m − radius_m · cos θ)`.
- `classroom` è falso per default. Se vero indica le file rivolte a W1. Solo in questo caso si accettano `desk` e `chair`, indipendenti e facoltativi. Ogni esemplare richiede tre dimensioni tra 0,2 e 2,5 m e un’altezza inferiore a quella della lente. Valori incompatibili producono HTTP 422. La calibrazione resta un parametro di Vision e non compare nella proposta sincronizzata.
- `files` è una parte binaria `image/jpeg` per frame, con nome corrispondente. Limite 20 MiB per l'intero multipart e 24 megapixel per frame. Vision accetta 6–8 frame con indici consecutivi. Solo l’Edge ordinario accetta anche esattamente 16 frame. Il suo endpoint di salute dichiara `X-RoomLego-Max-Frames: 16`. Gli azimut corretti esistono soltanto durante l’analisi. Il digest usa i dati originali. Gli angoli dell'esempio sono gli obiettivi della guida, mentre l'acquisizione reale invia gli azimut misurati. `roll_deg` è facoltativo e `wall_hint` viene ignorato.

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
    { "id": "F1", "type": "desk", "wall_id": "W1", "x_m": 2.0, "y_m": 0.325, "w_m": 1.6, "d_m": 0.65, "h_m": 0.75, "confidence": 0.90, "needs_review": true }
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

Per gli accessi, `type=door` conserva la compatibilità con gli identificativi dei collegamenti. Senza `profile` indica una porta. Con `profile=passage` indica un varco aperto e con `profile=arch` un arco. Una finestra usa `type=window` senza profilo. I tipi sono modificabili in v0 e le aperture comunicanti devono ancora rispettare le regole geometriche di aggancio. La curva dell’arco è una convenzione grafica. La scansione non misura l’altezza dell’arco.

L'offset indica il centro dell'apertura misurato dall'inizio della parete in senso orario. Vision imposta `needs_review` su tutti gli arredi stimati e sulle aperture ambigue. La confidenza del detector si riferisce alla presenza dell’oggetto. La posizione e l’orientamento vanno verificati separatamente. Nel JSON manca una distinzione tra stima da pavimento, stima da fila e proiezione sulla parete. OpenCV propone aperture da contorni rettangolari. Gli arredi richiedono YOLO.

**Geometria alla conferma.** L'origine della stanza è in alto a sinistra, con x verso destra e y verso il basso. Le pareti W1, W2, W3 e W4 sono rispettivamente in alto, a destra, in basso e a sinistra. Tutte le misure sono in metri.

- Un'apertura occupa l'intervallo da `offset_m - width_m/2` a `offset_m + width_m/2`. Sulla stessa parete porte e finestre possono toccarsi agli estremi. Una sovrapposizione impedisce la conferma.
- Per gli arredi `x_m` e `y_m` indicano il centro della pianta. `w_m` è la misura lungo la parete e `d_m` quella perpendicolare. L'ingombro lungo gli assi (x, y) è quindi `(w_m, d_m)` su W1 e W3 e `(d_m, w_m)` su W2 e W4. Il rettangolo centrato in `(x_m, y_m)` deve rientrare nella stanza, con tolleranza di 1 mm per lato per gli arrotondamenti.

Una proposta v0 può contenere aperture sovrapposte o arredi fuori perimetro. La conferma restituisce 422 per questi difetti e conserva la proposta. L'autore può correggere la geometria e riprovare con `base_version=0`. L'elenco degli arredi può essere vuoto.

**ACK e retry.** L'Edge salva il JSON in outbox e invia `PUT /v1/buildings/{b}/proposals/{request_id}` con `demo-edge` in locale o Google ID token del service account in produzione. L'API restituisce la proposta diretta con `sync_status=SYNCED`. Il JSON trasmesso ha `server_cloud_sync_ms=0` perché precede l'ACK. La risposta locale misura il tentativo e indica `PENDING_SYNC` se la consegna fallisce. Vision ritenta ogni 5 secondi. Il client può aggiornare lo stato con `GET /v1/buildings/{b}`. Il replay dello stesso contenuto conserva la proposta originale, anche dopo la conferma. Un ID riutilizzato per contenuto diverso produce 409.

**Benchmark.** `ROOMLEGO_BENCHMARK=1` abilita la richiesta con `X-RoomLego-Benchmark: 1`. In modalità `cloud` l'header è obbligatorio. Il confronto usa otto foto e il medesimo backend di base su entrambi i percorsi. La risposta usa `processed_on=edge` o `cloud`, `version=0`, `confirmed=false`, `sync_status=PENDING_SYNC` e `cloud_json_bytes=0`. La prova salta outbox, scrittura e retry. Gli header `X-RoomLego-Backend` e `X-RoomLego-First-Inference` identificano backend e prima inferenza del processo. In Compose gli URL sono `http://127.0.0.1:8000` per Edge e `http://127.0.0.1:8001` per il profilo `benchmark`. Per Cloud Run usa l'URL HTTPS del servizio Vision.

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

1. **Parità algoritmica Edge vs Cloud**: stessi JPEG di partenza, stesse pose, stesso codice Vision, stessi pesi e stesse soglie. Documentare hardware, runtime e architettura dei due nodi. La prova sul Mac usa Vision nativa per l'Edge e un container per il Cloud.
2. **Dataset e ripetizioni**:
   - **3 stanze reali** misurate con il metro (includendo almeno una stanza difficile con occlusioni/controluce).
   - **5 ripetizioni** per destinazione nel Benchmark Lab Android su **2 condizioni di rete** (Wi-Fi veloce vs hotspot/banda limitata), usando lo stesso `burst_id` con un `run_id` nuovo a ogni prova, separando **cold start** e **warm start** su Cloud Run e isolando il tempo fino alla prima pianta (senza scritture Cloud) dal tempo fino all'ACK di salvataggio.
3. **Baseline aggiuntiva del gruppo**:
   - Oltre a `Edge (JPEG HD in LAN)` e `Cloud (JPEG HD su WAN)`, includere **`Cloud con JPEG ridimensionati sul telefono`**, così da quantificare onestamente il vantaggio residuo dell'Edge quando la banda può essere ridotta già lato client. Durante le prove di latenza la pubblicazione è disabilitata. Per misurare il JSON Edge → Cloud serve un invio ordinario separato.
   - Se emerge una condizione in cui il Cloud è più veloce o conveniente (es. rete molto veloce + macchina Cloud più potente del PC), riportarla e discuterla.
4. **Metriche da misurare** (usando durate locali per fase e un `request_id`, senza sottrarre timestamp di clock diversi):
   - **Latenza end-to-end**: dal burst pronto sul telefono fino alla prima pianta visualizzabile e, separatamente, fino alla conferma di salvataggio Cloud (riportare mediana, dispersione, errori/timeout; usare p95 solo con un numero adeguato di campioni).
   - **Traffico WAN**: byte applicativi e byte totali verso il Cloud (inclusi sync e retry).
   - **Qualità / Accuratezza**: precision e recall per classe su porte/finestre/arredi annotati a mano, numero di correzioni manuali richieste e, se la stima dimensionale è automatica, errore assoluto in cm **prima** dell'editing umano (mai riportare accuratezza su misure inserite manualmente).
   - **On-device**: se incluso, misurare un task comune isolato (es. stesso detector leggero esportato) oppure presentare la bozza locale separatamente con la propria qualità.
