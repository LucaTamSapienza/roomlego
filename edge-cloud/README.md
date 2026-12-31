# RoomLego Edge e API locale

## Demo USB su macOS

Dalla radice del repository, con Docker attivo e un telefono autorizzato per il debug USB, esegui

```sh
./scripts/demo-macos.sh start
curl -fsS http://127.0.0.1:18800/health
curl -fsS http://127.0.0.1:18880/health
curl -fsS http://127.0.0.1:18801/health
```

Lo script usa `docker compose -p roomlego --env-file /dev/null` con profilo `benchmark` e pubblica su 127.0.0.1. Se trova i pesi YOLO, il vocabolario e i tre file Depth richiesti dal Dockerfile, seleziona `yolo`. Altrimenti indica il file mancante e seleziona `opencv`. Dopo i controlli di salute, inoltra le porte del telefono 8000, 8080 e 8001 verso 18800, 18880 e 18801 sul Mac. In Android usa gli indirizzi predefiniti e apri **Appartamento Demo**.

Se il cavo si scollega, ricollega il telefono e lancia `./scripts/demo-macos.sh reconnect` per ripristinare solo i tre inoltri. `./scripts/demo-macos.sh stop` ferma i tre servizi anche a telefono scollegato. Conserva container, volumi e inoltri USB.

## Avvio manuale

Da `edge-cloud/`, con Docker Compose 2.24.4 o successivo e i due contesti `api/` e `vision/`.

```sh
docker compose up --build -d --wait
curl -fsS http://127.0.0.1:8000/health
curl -fsS http://127.0.0.1:8080/health
curl -fsS -H 'Authorization: Bearer demo-luca' http://127.0.0.1:8080/v1/buildings/bldg_casa_demo
```

`--wait` attende i controlli HTTP di entrambi i servizi. Vision parte dopo l’API e la raggiunge a `http://api:8080`. La demo usa `ROOMLEGO_DEMO=1` e pubblica su loopback. Per la prova da telefono imposta `ROOMLEGO_BIND` all’IPv4 del PC sulla LAN privata prima dell’avvio. Il telefono usa quell’indirizzo sulle porte host configurate. Usa solo dati di prova perché i token demo sono pubblici.

Le variabili seguenti cambiano solo le porte pubblicate sul PC. Il benchmark rimane su loopback.

| Variabile | Default host | Container |
| --- | --- | --- |
| `ROOMLEGO_EDGE_PORT` | 8000 | 8000 |
| `ROOMLEGO_API_PORT` | 8080 | 8080 |
| `ROOMLEGO_BENCHMARK_PORT` | 8001 | 8000 |

Per esempio, se la 8080 è occupata, usa `ROOMLEGO_API_PORT=18880 docker compose up --build -d --wait` e interroga l’API su `http://127.0.0.1:18880`. Vision continua a usare `http://api:8080`.

## Backend e benchmark

Il backend predefinito è `opencv`. Per YOLO prepara prima i pesi e il vocabolario in `vision/weights/` seguendo le istruzioni di Vision. Poi esegui

```sh
ROOMLEGO_BENCHMARK=1 VISION_BACKEND=yolo docker compose --profile benchmark up --build -d --wait
curl -fsS http://127.0.0.1:8001/health
```

Compose passa lo stesso valore al Dockerfile e ai container. Per cambiare backend ricostruisci l’immagine con `--build`. Il profilo `benchmark` avvia una seconda istanza della stessa immagine con `DEPLOY_MODE=cloud`, priva di volumi e raggiungibile solo su `http://127.0.0.1:8001`, anche se `ROOMLEGO_BIND` espone l’Edge in LAN. Imposta `ROOMLEGO_BENCHMARK=1` per abilitare anche il replay sull’Edge. Il profilo funziona anche con `VISION_BACKEND=opencv`.

Le richieste multipart con header `X-RoomLego-Benchmark: 1` saltano la sincronizzazione e l’outbox. In modalità cloud l’header è obbligatorio. Sull’Edge con il valore predefinito `ROOMLEGO_BENCHMARK=0` queste richieste ricevono 403. Il [report locale](../benchmarks/results/local/README.md) documenta 30 richieste su loopback con due container sullo stesso Mac. Il [test Cloud Run](../benchmarks/results/vision-14/cloud.md) usa JPEG sintetici e HTTPS dal Mac. Resta la prova su due reti dal telefono. Per le prove consulta [Replay](../benchmarks/README.md) e per Cloud Run [Terraform](../infra/terraform/README.md).

## Persistenza e prova offline

I volumi Docker separati montano `/data` in lettura e scrittura. L’API usa UID 10001 e salva `roomlego.db`. Vision usa l’utente predefinito della sua immagine e salva `outbox.db`. Se usi bind mount al posto dei volumi, assegna a ciascun utente i permessi di scrittura sulla propria directory, inclusi i file temporanei di SQLite.

Per l’avvio manuale usa lo stesso progetto Compose dell’avvio. Se hai usato lo script macOS, esegui i [comandi per il progetto roomlego](../README.md#local-demo) dalla radice.

```sh
docker compose stop api
# Invia un burst a Vision con un nuovo request_id e controlla PENDING_SYNC.
docker compose start --wait api
# Controlla il dettaglio dell’edificio dopo il retry automatico.
```

`docker compose --profile benchmark down` ferma tutti i servizi e conserva i dati. Aggiungere `-v` elimina entrambi i volumi del progetto. Per i formati JSON e i permessi vedi [API](api/README.md).

## Test end-to-end isolato

Da `edge-cloud/` in un ambiente Python 3.11. Il test richiede Docker attivo, Compose con supporto per `!override` e le dipendenze Python seguenti.

```sh
python -m pip install pytest httpx Pillow
ROOMLEGO_E2E=1 python -m pytest -q tests/test_compose.py
```

Il test crea un progetto Compose con nome casuale, porte temporanee su loopback e volumi dedicati. Usa OpenCV e genera in memoria otto JPEG per richiesta. Verifica l’isolamento dell’estraneo, il campo `needs_review`, la sincronizzazione di Luca, l’arresto dell’API e la proposta offline di Giovanni. Attende la riconciliazione automatica prima del replay, conferma manualmente una porta per stanza e salva il layout. Controlla i conflitti 409 e il numero di stanze. Alla fine rimuove container, volumi e immagini locali del solo progetto di test.

## Emulatori Firebase

Per la prova Auth e Firestore usa Firebase CLI 16 e JDK 25. Da `edge-cloud/` prepara una directory temporanea e copia le regole del repository. Su macOS puoi usare il runtime di Android Studio se è JDK 25.

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
java -version
emulators=$(mktemp -d)
cp ../infra/terraform/firestore.rules "$emulators/firestore.rules"
cd "$emulators"
cat > firebase.json <<'JSON'
{
  "firestore": {"rules": "firestore.rules"},
  "emulators": {
    "auth": {"host": "127.0.0.1", "port": 19099},
    "firestore": {"host": "127.0.0.1", "port": 18787},
    "ui": {"enabled": false}
  }
}
JSON
firebase emulators:start --project demo-roomlego --only auth,firestore
```

In un secondo terminale, da `edge-cloud/` con Python 3.11, esegui

```sh
python -m pip install -r api/requirements.txt pytest httpx2
ROOMLEGO_FIREBASE_E2E=1 python -m pytest -q api/test_firebase_emulators.py
```

La fixture usa solo gli endpoint loopback indicati e il progetto `demo-roomlego`. Crea tre utenti anonimi e un edificio univoco. Verifica prima che l’app rifiuti i token emulati, poi abilita il verificatore Firebase Admin solo nel TestClient HTTPS. Inserisce le proposte con l’SDK amministrativo e verifica conferma, layout, conflitti, lettura diretta dei membri e diniego delle scritture client via REST. Alla fine elimina i propri dati e utenti. Per fermare gli emulatori avviati per questa prova usa Ctrl+C nel primo terminale.
