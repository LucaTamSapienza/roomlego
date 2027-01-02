# roomlego-api

FastAPI su Python 3.11. Le planimetrie in modalità assistita seguono [le specifiche §3](../../docs/technical-spec.md). L’API riceve solo JSON. Vision gestisce gli scatti e l’outbox.

Per creare un edificio il client genera un UUID per ogni nuova richiesta e lo riutilizza se perde la risposta. A parità di utente, identificatore e nome, la ripetizione restituisce lo stesso edificio senza azzerare stanze o pianta. Riutilizzare l’identificatore con un nome diverso restituisce 409. Il server assegna l’ID dell’edificio. Il nome accetta da 1 a 128 caratteri stampabili e deve contenere almeno un carattere diverso da uno spazio.

## Demo locale con Compose

Dalla radice del repository, con Docker Compose v2 o successivo.

```sh
cd edge-cloud
docker compose up --build -d --wait api
curl -fsS http://127.0.0.1:8080/health
curl -fsS -H 'Authorization: Bearer demo-luca' http://127.0.0.1:8080/v1/buildings
```

Per avviare anche Vision, con il suo Dockerfile in `edge-cloud/vision`, esegui `docker compose up --build -d --wait`. Vision ascolta sulla porta 8000, usa `http://api:8080` sulla rete interna e salva l’outbox in `/data/outbox.db`. Vedi [la guida Compose](../README.md) per selezionare il backend, abilitare i benchmark e verificare la sincronizzazione.

Le due porte sono pubblicate su loopback. Per provare da Android su una LAN privata, imposta `ROOMLEGO_BIND` all’IPv4 del PC sulla rete scelta e ricrea i container con `docker compose up -d`. Il telefono usa l’IP del PC sulle porte 8000 e 8080. I token demo sono pubblici e la modalità demo usa HTTP, quindi usa solo dati di prova.

`docker compose down` conserva i volumi `api-data` e `vision-data`. Il primo contiene `/data/roomlego.db` e il secondo l’outbox. Il comando `docker compose down -v` elimina entrambi e azzera la demo.

## Test e avvio senza Docker

Da `edge-cloud/api` in un ambiente Python 3.11 isolato.

```sh
python -m pip install -r requirements.txt pytest httpx2
python -m pytest -q
ROOMLEGO_DEMO=1 ROOMLEGO_DB_PATH="$TMPDIR/roomlego.db" python -m uvicorn main:app --port 8080
```

I test usano database temporanei e dati sintetici. Verificano accessi, conferme, retry, persistenza, geometria e conflitti concorrenti. Le verifiche dei token di produzione usano risposte simulate.

## Contratto

`GET /health` restituisce `{"status":"ok"}`. Per le altre rotte usa `Authorization: Bearer <token>`. In demo, `demo-luca` e `demo-giovanni` sono membri di `bldg_casa_demo` con UID `luca` e `giovanni`. `demo-outsider` ha UID `outsider` e vede una lista vuota. Solo `demo-edge` può inviare proposte.

| Metodo e percorso | Corpo | Risposta |
|---|---|---|
| GET /v1/buildings | — | Oggetto con array `buildings` di riepiloghi `building_id`, `name`, `members` |
| POST /v1/buildings | `{"name":"Università","request_id":"4d7b6e42-3cb6-41f1-9ae0-c729e8de0e49"}` | Riepilogo del nuovo edificio privato, con il solo utente autenticato in `members` |
| GET /v1/buildings/{b} | — | Riepilogo con `rooms`, `trash` dell’autore e `layout` inizialmente nullo |
| PATCH /v1/buildings/{b}/rooms/{r} | `request_id`, `base_version`, `base_revision`, `action` e parametri dell’azione | `room` aggiornata e `cleared_layout` se la pianta è stata svuotata |
| PUT /v1/buildings/{b}/proposals/{request_id} | RoomFloorplan | Proposta diretta con `sync_status=SYNCED` |
| POST /v1/buildings/{b}/rooms/{r}/confirm | `{"base_version":0,"room":...}` | RoomFloorplan confermata v1 |
| PUT /v1/buildings/{b}/layout | `{"base_layout_version":0,"layout":...}` | BuildingLayout con versione incrementata |

RoomFloorplan aggiunge `room_name`, `author_uid` e `confirmed` al §3.1. La proposta Edge parte da v0, `confirmed=false`, con stato `PENDING_SYNC` o `SYNCED`. Il server conserva la prima proposta per edificio e request ID. Il replay restituisce la proposta originale anche dopo la pubblicazione. Le durate del retry possono cambiare. Il riuso con dati diversi o lo stesso room ID per un’altra proposta produce 409.

L’autore conferma una proposta sincronizzata, mantenendo identificatori, autore e versione di partenza. Per lo snap deve confermare anche le singole porte. Il layout include nome e membri dell’edificio e può contenere un sottoinsieme delle stanze confermate. Il server ricalcola l’area totale e controlla rotazioni, sovrapposizioni oltre 1 mm, porte libere, normali opposte, centri entro 1 mm e larghezze entro 2 cm. Per gli aggiornamenti usa la versione salvata come `base_layout_version`.

La pianta può indicare una porta libera e confermata con `entrance` (campi `room_id` e `door_id`). Una connessione può precisare `to_offset_m`, il centro del passaggio nella parete locale della seconda stanza. Lo scarto rispetto alla porta pubblicata può essere al massimo di 50 cm. La verifica considera tutti gli ingombri delle aperture corrette e mantiene le tolleranze sui centri e sulle larghezze. Entrambi i campi sono facoltativi e riguardano solo il layout condiviso.

Alla conferma, aperture sovrapposte sulla stessa parete o arredi oltre il perimetro di più di 1 mm producono 422. La proposta v0 resta modificabile. Per gli arredi il centro è `(x_m, y_m)` e l’ingombro sugli assi x e y è `(w_m, d_m)` su W1 e W3, `(d_m, w_m)` su W2 e W4.

Solo l’autore può modificare i metadati. Ogni PATCH incrementa `revision` (inizialmente 0) e lascia invariata la versione geometrica. `rename` richiede `room_name` per una stanza confermata. Una proposta riceve il nome definitivo alla conferma. `trash` rimuove la stanza dall’elenco attivo e `restore` la reinserisce. La ricevuta originale dell’Edge resta immutata. Il cestino è reversibile e i documenti rimangono in Firestore con le stesse regole di lettura dell’edificio.

Una stanza già posizionata può essere cestinata solo se è l’unica della pianta, senza collegamenti, con `clear_layout_version` esplicito e aggiornato. In quel caso la stessa transazione svuota la pianta e ne incrementa la versione. Il ripristino recupera la stanza senza sovrascrivere la pianta corrente.

Gli errori usano `detail`. Il codice 401 indica credenziali assenti o errate, 403 accesso negato, 404 stanza assente, 409 conflitto e 422 dati incoerenti.

## Produzione

Con `ROOMLEGO_DEMO` assente, le rotte dati richiedono HTTPS. Cloud Run disattiva la modalità demo anche in presenza di `ROOMLEGO_DEMO=1`. I client presentano un Firebase ID token del progetto `GOOGLE_CLOUD_PROJECT`. L’Edge presenta un Google ID token con audience `EDGE_TOKEN_AUDIENCE`, email verificata `EDGE_SERVICE_ACCOUNT` e subject `EDGE_SERVICE_ACCOUNT_ID`. Il server ricontrolla l’appartenenza dell’autore all’edificio dentro la transazione.

Sul PC Edge, Vision usa `DEPLOY_MODE=edge`, `FIREBASE_PROJECT_ID`, `CLOUD_API_URL` con l’URL HTTPS dell’API e `GOOGLE_APPLICATION_CREDENTIALS` con il percorso interno del file JSON del service account montato in sola lettura. `IDTokenCredentials.from_service_account_file` usa l’URL API come audience. La build release Android richiede HTTPS anche verso Vision. Il Compose locale è configurato per la demo.

Vedi [Terraform](../../infra/terraform/README.md#edge-in-produzione) per l’avvio di Vision fuori demo, Firestore e la configurazione del proxy Cloud Run.
