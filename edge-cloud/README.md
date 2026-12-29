# RoomLego Edge e API locale

Da `edge-cloud/`, con Docker Compose 2.24.4 o successivo e i due contesti `api/` e `vision/`.

```sh
docker compose up --build -d --wait
curl -fsS http://127.0.0.1:8000/health
curl -fsS http://127.0.0.1:8080/health
curl -fsS -H 'Authorization: Bearer demo-luca' http://127.0.0.1:8080/v1/buildings/bldg_casa_demo
```

`--wait` attende i controlli HTTP di entrambi i servizi. Vision parte dopo l’API e la raggiunge a `http://api:8080`. La demo usa `ROOMLEGO_DEMO=1` e pubblica su loopback. Per la prova da telefono imposta `ROOMLEGO_BIND` all’IPv4 del PC sulla LAN privata prima dell’avvio. Il telefono usa quell’indirizzo sulle porte 8000 e 8080. Usa solo dati di prova perché i token demo sono pubblici.

## Backend e benchmark

Il backend predefinito è `opencv`. Per YOLO prepara prima i pesi e il vocabolario in `vision/weights/` seguendo le istruzioni di Vision. Poi esegui

```sh
VISION_BACKEND=yolo docker compose up --build -d --wait
```

Compose passa lo stesso valore al Dockerfile e al container. Per cambiare backend ricostruisci l’immagine con `--build`. Per consentire i benchmark locali imposta `ROOMLEGO_BENCHMARK=1` all’avvio, mantenendo la scelta di `VISION_BACKEND`. Solo le richieste multipart con header `X-RoomLego-Benchmark: 1` saltano la sincronizzazione e l’outbox. Il valore predefinito è `0` e queste richieste ricevono 403. Per Cloud Run consulta [Terraform](../infra/terraform/README.md).

## Persistenza e prova offline

I volumi Docker separati montano `/data` in lettura e scrittura. L’API usa UID 10001 e salva `roomlego.db`. Vision usa l’utente predefinito della sua immagine e salva `outbox.db`. Se usi bind mount al posto dei volumi, assegna a ciascun utente i permessi di scrittura sulla propria directory, inclusi i file temporanei di SQLite.

```sh
docker compose stop api
# Invia un burst a Vision con un nuovo request_id e controlla PENDING_SYNC.
docker compose start --wait api
# Controlla il dettaglio dell’edificio dopo il retry automatico.
```

`docker compose down` conserva i dati. `docker compose down -v` elimina entrambi i volumi del progetto. Per i formati JSON e i permessi vedi [API](api/README.md).

## Test end-to-end isolato

Da `edge-cloud/` in un ambiente Python 3.11. Il test richiede Docker attivo, Compose con supporto per `!override` e le dipendenze Python seguenti.

```sh
python -m pip install pytest httpx Pillow
ROOMLEGO_E2E=1 python -m pytest -q tests/test_compose.py
```

Il test crea un progetto Compose con nome casuale, porte temporanee su loopback e volumi dedicati. Usa OpenCV e genera in memoria otto JPEG per richiesta. Verifica l’isolamento dell’estraneo, il campo `needs_review`, la sincronizzazione di Luca, l’arresto dell’API e la proposta offline di Giovanni. Attende la riconciliazione automatica prima del replay, conferma manualmente una porta per stanza e salva il layout. Controlla i conflitti 409 e il numero di stanze. Alla fine rimuove container, volumi e immagini locali del solo progetto di test.
