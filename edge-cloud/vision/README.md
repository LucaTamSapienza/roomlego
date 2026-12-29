# roomlego-vision

Python 3.11, FastAPI, porta 8000. Eseguire i comandi da `edge-cloud/vision`.

## Edge locale

```sh
uv sync --frozen --python 3.11
uv run --no-sync pytest -q
docker build -t roomlego-vision:local .
docker run --rm -p 127.0.0.1:8000:8000 -v roomlego-outbox:/data \
  -e ROOMLEGO_DEMO=1 -e DEPLOY_MODE=edge -e VISION_BACKEND=opencv \
  -e OUTBOX_PATH=/data/outbox.db roomlego-vision:local
curl http://127.0.0.1:8000/health
```

Per Compose con API sullo stesso network aggiungere `CLOUD_API_URL=http://api:8080`. In demo, senza URL, le proposte restano in attesa. Il volume SQLite conserva JSON, digest e stato per il retry dopo il riavvio. Usare un volume dedicato per ambiente. Una replica e un processo Uvicorn per database.

| Variabile | Valori |
| --- | --- |
| `ROOMLEGO_DEMO` | Solo `1` abilita lo sviluppo locale. In produzione omettere. |
| `DEPLOY_MODE` | `edge` predefinito, `cloud` solo benchmark. |
| `VISION_BACKEND` | `opencv` predefinito, `yolo` con ambiente dedicato e pesi preparati. |
| `OUTBOX_PATH` | File SQLite, default `outbox.db`. La directory deve esistere. |
| `CLOUD_API_URL` | URL base di roomlego-api. Obbligatorio e HTTPS in produzione. |
| `FIREBASE_PROJECT_ID` | Progetto Firebase richiesto in produzione. |
| `EDGE_SERVICE_ACCOUNT` | Solo Edge in produzione. Email del service account Edge del progetto per ottenere ID token tramite ADC e impersonificazione. |
| `GOOGLE_APPLICATION_CREDENTIALS` | Se manca `EDGE_SERVICE_ACCOUNT`, in produzione Edge indica il file JSON del service account Edge. |
| `ROOMLEGO_BENCHMARK` | `1` abilita il replay esplicito, obbligatorio per `cloud`. |

Auth demo con `Authorization: Bearer demo-luca` oppure `demo-giovanni` per `bldg_casa_demo`. `demo-outsider` riceve 403. In produzione il servizio verifica l'ID token Firebase e controlla i membri con GET sull'API. Per il cold start di Cloud Run solo la lettura di questa GET ha un timeout di 15 secondi. Il PUT usa `demo-edge` in demo o un Google ID token con audience uguale all'URL base dell'API.

Durante un distacco WAN il telefono deve disporre di un token valido e l'SDK deve poter verificare la firma. Un token invalido o scaduto produce 401, certificati indisponibili producono 503. Solo l'Edge può usare la membership in memoria per la stessa coppia utente ed edificio in caso di errore di trasporto, 408, 429 o 5xx. La finestra scade un'ora dopo l'ultima verifica positiva e termina al riavvio. Senza una voce valida la risposta è 503. Una GET con 401, 403, 404 o una lista valida che esclude l'utente invalida la voce e produce 403. Una risposta malformata produce 503.

## Edge in produzione su Mac senza chiavi statiche

Usa le Application Default Credentials (ADC) già attive sul Mac. L’operatore deve avere il ruolo `roles/iam.serviceAccountOpenIdTokenCreator` sul solo service account Edge. Vedi [provisioning IAM](../../infra/terraform/README.md#edge-in-produzione). L’SDK usa le ADC per richiedere un ID token con l’email del service account e l’URL HTTPS dell’API come audience. Il token si rinnova quando necessario.

Imposta `FIREBASE_PROJECT_ID` al progetto Firebase, `CLOUD_API_URL` all’output Terraform `api_url` e, separatamente, `EDGE_SERVICE_ACCOUNT` all’email dell’output `edge_service_account`. Lascia `ROOMLEGO_DEMO` e `GOOGLE_APPLICATION_CREDENTIALS` assenti per usare le ADC utente locali. Non montare mai le ADC utente in un container Docker e non copiarle in un’immagine.

Per YOLO usa un ambiente dedicato con i pesi già preparati in `weights/` secondo la [procedura di preparazione](#yolo-world-v2-small-e-depth-anything-v2-metric-indoor-small).

```sh
export UV_PROJECT_ENVIRONMENT=.venv-yolo
uv sync --frozen --extra yolo --no-install-package opencv-python --python 3.11
export VISION_BACKEND=yolo
```

Per OpenCV usa invece questo ambiente.

```sh
export UV_PROJECT_ENVIRONMENT=.venv
uv sync --frozen --python 3.11
export VISION_BACKEND=opencv
```

Avvia il backend scelto nella stessa shell.

```sh
mkdir -p "$HOME/Library/Application Support/RoomLego/edge"
DEPLOY_MODE=edge OUTBOX_PATH="$HOME/Library/Application Support/RoomLego/edge/outbox.db" \
  uv run --no-sync uvicorn app:app --host 127.0.0.1 --port 8000 --no-access-log
```

Il servizio ascolta su loopback. Per l’app release usa un proxy HTTPS come descritto nella guida Terraform. Per avviare l’Edge con il file JSON del service account, lascia `EDGE_SERVICE_ACCOUNT` assente e imposta `GOOGLE_APPLICATION_CREDENTIALS` al percorso del file.

## Contratto

`POST /v1/reconstruct` segue [§3.1](../../docs/technical-spec.md). Un campo `metadata` JSON e 6–8 parti `files` JPEG binarie, normalmente 8. Dimensione massima 20 MiB inclusi separatori e metadati, verificata anche in streaming. JPEG orientati dal client, massimo 24 megapixel per frame. Indici consecutivi da zero, nomi univoci, azimut 0–360°, pitch obbligatorio, roll facoltativo, FoV orizzontale effettivo. Il client completa i metadati di acquisizione con `mode=assisted`, `building_id` e `capture_fov_deg`. Le immagini restano in memoria.

La pianta usa le dimensioni dichiarate, il centro della stanza come origine dei raggi e l'azimut zero verso W1. Ignora `wall_hint`. Le rilevazioni `person` sono escluse dalla pianta. OpenCV propone porte e finestre da contorni rettangolari con punteggio di riempimento, senza classificare arredi.

### Fusione 2D

La proiezione segue il [piano §4.2](../../docs/implementation-plan.md#42-ricostruzione-stanza-edge-cloudappgeometrypy). Per confrontare due box della stessa classe, Vision usa gli intervalli di azimut ed elevazione ricavati dagli assi centrali delle box con FoV, pitch e roll. L'azimut è circolare, quindi gli scatti vicini a 360° e 0° si confrontano direttamente. Nel confronto principale, la parte comune deve coprire più della metà di **entrambe** le estensioni su ciascun asse. Nello stesso scatto serve anche un'intersezione superiore a metà dell'area angolare unita (IoU > 0,5).

Per gli arredi in scatti diversi, Vision può recuperare una corrispondenza anche quando la box cambia dimensioni. Calcola l'intersezione in pianta divisa per l'area dell'ingombro minore, scambiando larghezza e profondità su W2 e W4. Richiede almeno il 50% di area comune e più di metà dell'estensione verticale minore in comune. Per due box complete sulla stessa parete, ciascun centro deve cadere nell'intervallo dell'altro arredo. Per una box tagliata dal bordo laterale o un cambio di parete, il centro può spostarsi. In questo caso serve più di metà dell'estensione orizzontale minore in comune.

Vision associa prima le coppie del confronto principale per IoU decrescente, poi quelle recuperate in pianta per frazione comune decrescente. Tutte le coppie di un gruppo devono essere compatibili, così una box intermedia da sola non può unire due arredi distinti. Si confrontano pareti diverse solo se almeno una box attraversa uno spigolo. In quel caso si usa il segmento sulla parete del raggio centrale, anche quando il raggio colpisce il vertice.

La soppressione finale (NMS) confronta le impronte 2D degli arredi della stessa classe e parete, anche nello stesso scatto e su fasce verticali diverse. L'editor rappresenta un solo livello e ante, cassetti o oggetti impilati possono produrre la stessa impronta. Se l'intersezione copre almeno il 75% dell'unione (IoU ≥ 0,75), Vision conserva la proposta con confidenza maggiore e la marca con `needs_review`. A parità di confidenza prevale la prima proposta nell'ordine deterministico della fusione. Solo le proposte conservate possono sopprimere altre proposte. L'ordine originale dei superstiti determina gli ID consecutivi.

Il limite sull'area unita richiede che entrambe le impronte siano quasi coincidenti. Per due arredi di uguale larghezza sulla stessa parete, la distanza tra i centri può arrivare a un settimo della larghezza. Un arredo piccolo interamente contenuto in uno più grande può restare distinguibile. Per le coppie della stessa classe rimaste con almeno il 50% dell'area minore in comune, Vision segnala entrambi gli arredi con `needs_review`. Il campo segnala anche spigoli, associazioni recuperate in pianta e alternative in conflitto. L'editor 2D può perdere l'informazione su oggetti realmente sovrapposti in verticale.

Per scegliere la parete si preferisce una vista che non tocca il bordo laterale dell'immagine, poi la confidenza più alta. Centro e larghezza sono le mediane delle viste sulla parete scelta con lo stesso stato di taglio. La confidenza è il massimo del gruppo. La proiezione assume una camera ferma e un oggetto vicino alla parete. Parallasse, occlusioni e box quasi identiche di oggetti diversi possono ancora causare duplicati o fusioni errate. Le soglie esprimono una maggioranza geometrica e vanno verificate con annotazioni reali.

Gli arredi hanno profondità e altezza convenzionali. Vision limita la profondità alla dimensione trasversale della stanza e la larghezza allo spazio disponibile intorno al centro arrotondato. Per aperture sovrapposte sulla stessa parete, conserva i centri e limita ciascuna larghezza alla distanza tra i centri. Se questa distanza è inferiore al minimo di 5 cm già usato per le proposte, conserva l'apertura più sicura. Le aperture coinvolte rimaste richiedono verifica e tutte partono con `confirmed=false`. La classe proviene sempre dalla rilevazione.

La risposta diretta include `room_name`, `author_uid`, `confirmed=false`, `version=0`, `room_id=room_<request_id>`. L'Edge registra il JSON prima del PUT a `/v1/buildings/{b}/proposals/{request_id}`. ACK positivo produce `SYNCED`, altrimenti `PENDING_SYNC`. Lo stesso ID con contenuto o autore diverso riceve 409. Il JSON inviato contiene lo stato previsto dopo il salvataggio e il tempo di sync ancora a zero. Il tempo misurato del tentativo è nella risposta locale.

Il ciclo di retry riparte ogni 5 secondi. Errori di rete, 408, 425, 429 e 5xx restano in attesa. Per 401, 403 e 404 la proposta viene sospesa al terzo rifiuto, per gli altri 4xx al primo. La tabella SQLite `rejections` conserva lo stato del rifiuto anche dopo un riavvio. Il payload e il digest originali restano in `proposals`. Gli header di `/health` espongono solo i conteggi `X-RoomLego-Outbox-Pending` e `X-RoomLego-Outbox-Rejected` per il database attivo.

Dopo aver risolto la causa del rifiuto, l'operatore può riattivare una singola proposta in locale con `Outbox(path, None).requeue(request_id)` dal modulo `sync`, a servizio fermo e sullo stesso file SQLite. Il metodo restituisce `True` se ha riattivato la proposta. Al riavvio il servizio ritenta con gli stessi byte. Un conflitto di ID o un payload incompatibile richiede una verifica prima del reinvio.

Con `ROOMLEGO_BENCHMARK=1` e intestazione `X-RoomLego-Benchmark: 1` si ottiene una proposta provvisoria `PENDING_SYNC` senza scrittura né retry. Il servizio in modalità cloud richiede questa intestazione. Vedi [replay](../../benchmarks/README.md).

Ogni ricostruzione riuscita espone `X-RoomLego-Auth-Ms` con la somma in millisecondi dei tempi di verifica del token e controllo membership, inclusa l'eventuale GET. La misura esclude parsing, attesa del lock, inferenza e sync. In benchmark `cloud_json_bytes` vale zero. Per la banda del PUT si usa la misura del flusso ordinario.

## YOLO-World v2 Small e Depth Anything V2 Metric Indoor Small

Preparare i pesi una volta con rete disponibile. Il comando verifica gli SHA-256 e salva localmente gli embedding CLIP delle dieci classi della specifica. La build esclude il checkpoint CLIP. Per i comandi successivi usare `--no-sync` per mantenere la variante headless di OpenCV.

```sh
uv sync --frozen --extra yolo --extra depth --no-install-package opencv-python --reinstall-package opencv-python-headless
uv run --no-sync python prepare.py
ROOMLEGO_TEST_MODELS=1 uv run --no-sync pytest -q -s
docker build --build-arg VISION_BACKEND=yolo -t roomlego-vision:yolo .
docker run --rm --network none roomlego-vision:yolo python -c 'from models import Yolo, Depth; import numpy as np; a=np.ones((480,640,3),np.uint8); b=Yolo()(a); print(b,Depth()(a,b).shape)'
```

I modelli usano CPU e file locali. YOLO esegue inferenza a 640 px con soglia 0,15. Il test sintetico riporta le rilevazioni sulla porta disegnata anche quando sono vuote. Depth produce una mappa metrica mascherando persone e arredi. La decisione sull'uso della profondità per la geometria resta sospesa fino allo spike con stanze reali.

Fonti dei pesi [YOLO-World](https://docs.ultralytics.com/models/yolo-world/) e [Depth Anything V2 Metric Indoor Small](https://huggingface.co/depth-anything/Depth-Anything-V2-Metric-Indoor-Small-hf).

Per eseguire `spike.py` in Docker offline su otto JPEG, seguire la [procedura Huawei](../../benchmarks/README.md#spike-offline-su-un-burst-huawei). La [prova locale sui panorami pubblici](../../benchmarks/results/local/README.md) contiene i risultati e i comandi di replay.

### Valutazione offline della profondità

`depth_review.assess_depth(captures)` confronta gli esiti di `spike.py` prima dell'editing con misure indipendenti. Passare una lista di dizionari per almeno due acquisizioni reali in stanze diverse, una semplice e una ingombra. Ogni dizionario contiene i seguenti campi.

| Campo | Contenuto |
| --- | --- |
| `capture_id` | Identificativo univoco del burst originale |
| `room_id` | Identificativo della stanza |
| `reference` | Riferimento alla scheda di misurazione di quel punto di scatto |
| `distances_m` | Distanze ortogonali in metri dal punto di scatto alle pareti, indicizzate da `W1` a `W4` |
| `visibility` | Per ciascuna parete, `clear` se l'operatore ha verificato che tutto il riquadro centrale inquadra la parete. Usare `occluded` o `unknown` negli altri casi |
| `rows` | Lista originale delle otto righe JSON di `spike.py` |

La provenienza e la visibilità richiedono una verifica dell'operatore. Una finestra, un mobile non rilevato o una persona possono alterare la mediana. Solo gli indici 0, 2, 4 e 6 corrispondono rispettivamente a W1, W2, W3 e W4. Si escludono pose oltre 5° dal bersaglio o dalla verticale, centri anche parzialmente mascherati, riferimenti mancanti e profondità non finite o non positive. I 5° seguono la guida Android per l'azimut e sono un criterio prudenziale anche per pitch e roll.

La proiezione assistita assume che l'obiettivo resti al centro della stanza. Per la prova metrica ruotare attorno all'obiettivo e misurare da quel punto. Se il telefono ruota attorno al corpo con raggio `r`, nelle viste frontali la distanza dalla parete si riduce di circa `r` e la somma delle distanze opposte sottostima la dimensione di circa `2r`. Per un raggio di 35 cm lo scarto può raggiungere 70 cm. Nella proiezione frontale lo scarto laterale cresce come `r · tan(α)`, dove `α` è l'angolo del raggio rispetto alla normale alla parete. Se l'obiettivo si sposta, annotare la posizione per ogni scatto e usare le distanze da ciascuna posizione per valutare le singole pareti. Le somme richiedono un'origine comune. La revisione usa la mediana centrale senza correzioni per le pose entro 5°.

Il rapporto riporta gli identificativi, il motivo di ogni esclusione e gli errori in centimetri, con segno e assoluti. Per la profondità della stanza si sommano le distanze W1 e W3, per la larghezza W2 e W4. Il limite di 20 cm usa l'estremo inferiore dell'intervallo del piano §4.2. Si applica a ciascuna parete, alle due dimensioni e all'escursione degli errori con segno tra tutti i campioni validi, così errori opposti non si compensano nella decisione. L'escursione segnala variabilità tra pareti e stanze. Per valutare la ripetibilità servono acquisizioni ripetute.

`decision=insufficient_evidence` indica acquisizioni insufficienti, provenienza incompleta o campioni esclusi. Gli errori misurabili restano nel rapporto. Con dati completi `assisted` indica errori oltre il limite o instabilità, mentre `candidate_for_review` richiede una decisione umana. Tutti gli esiti lasciano la ricostruzione in modalità assistita. I test usano solo dati sintetici.
