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

Auth demo con `Authorization: Bearer demo-luca` oppure `demo-giovanni` per `bldg_casa_demo`. `demo-outsider` riceve 403. In produzione il servizio verifica l'ID token Firebase e controlla i membri con GET sull'API. Per il cold start di Cloud Run solo la lettura di questa GET ha un timeout di 15 secondi. Per l'Edge la membership già verificata resta in memoria fino a un'ora se il trasporto fallisce. Serve un token valido e certificati Firebase disponibili nella cache SDK durante il distacco WAN. Il PUT usa `demo-edge` in demo o un Google ID token con audience uguale all'URL base dell'API.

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

La pianta usa le dimensioni dichiarate, il centro della stanza come origine dei raggi e l'azimut zero verso W1. Ignora `wall_hint`. La fusione raggruppa rilevazioni vicine per classe e parete. Gli oggetti a cavallo di un angolo possono avere `needs_review: true`. Arredi centrati lungo la parete con profondità e altezza convenzionali. Le rilevazioni `person` sono escluse dalla pianta. OpenCV propone porte e finestre da contorni rettangolari con punteggio di riempimento, senza classificare arredi.

La risposta diretta include `room_name`, `author_uid`, `confirmed=false`, `version=0`, `room_id=room_<request_id>`. L'Edge registra il JSON prima del PUT a `/v1/buildings/{b}/proposals/{request_id}`. ACK positivo produce `SYNCED`, altrimenti `PENDING_SYNC` con retry periodico ogni 5 secondi. Lo stesso ID con contenuto o autore diverso riceve 409. Il JSON inviato contiene lo stato previsto dopo il salvataggio e il tempo di sync ancora a zero. Il tempo misurato del tentativo è nella risposta locale.

Con `ROOMLEGO_BENCHMARK=1` e intestazione `X-RoomLego-Benchmark: 1` si ottiene una proposta provvisoria `PENDING_SYNC` senza scrittura né retry. Il servizio in modalità cloud richiede questa intestazione. Vedi [replay](../../benchmarks/README.md).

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
