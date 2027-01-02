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
| `ROOMLEGO_QUALITY` | `1` attiva CLIP sui ritagli e Depth Anything V2 Metric Indoor Base sull’Edge nativo con YOLO. |
| `ROOMLEGO_RECOVER_PASSAGES` | `1` attiva il recupero sperimentale dei varchi aperti nel profilo qualità a 16 viste fuori da Aula. Disattivato di default. |
| `OUTBOX_PATH` | File SQLite, default `outbox.db`. La directory deve esistere. |
| `CLOUD_API_URL` | URL base di roomlego-api. Obbligatorio e HTTPS in produzione. |
| `FIREBASE_PROJECT_ID` | Progetto Firebase richiesto in produzione. |
| `EDGE_SERVICE_ACCOUNT` | Solo Edge in produzione. Email del service account Edge del progetto per ottenere ID token tramite ADC e impersonificazione. |
| `ROOMLEGO_GCLOUD_ACCOUNT` | Facoltativo per l’Edge nativo. Indica l’account utente già autenticato in gcloud che può richiedere un ID token del service account Edge. Richiede `EDGE_SERVICE_ACCOUNT`. |
| `GOOGLE_APPLICATION_CREDENTIALS` | Se manca `EDGE_SERVICE_ACCOUNT`, in produzione Edge indica il file JSON del service account Edge. |
| `ROOMLEGO_BENCHMARK` | `1` abilita il replay esplicito, obbligatorio per `cloud`. |

Auth demo con `Authorization: Bearer demo-luca` oppure `demo-giovanni` per `bldg_casa_demo`. `demo-outsider` riceve 403. In produzione il servizio verifica l'ID token Firebase e controlla i membri con GET sull'API. Per il cold start di Cloud Run solo la lettura di questa GET ha un timeout di 15 secondi. Il PUT usa `demo-edge` in demo o un Google ID token con audience uguale all'URL base dell'API.

Durante un distacco WAN il telefono deve disporre di un token valido e l'SDK deve poter verificare la firma. Un token invalido o scaduto produce 401, certificati indisponibili producono 503. Solo l'Edge può usare la membership in memoria per la stessa coppia utente ed edificio in caso di errore di trasporto, 408, 429 o 5xx. La finestra scade un'ora dopo l'ultima verifica positiva e termina al riavvio. Senza una voce valida la risposta è 503. Una GET con 401, 403, 404 o una lista valida che esclude l'utente invalida la voce e produce 403. Una risposta malformata produce 503.

## Edge in produzione su Mac senza chiavi statiche

Usa le Application Default Credentials (ADC) già attive sul Mac. L’operatore deve avere il ruolo `roles/iam.serviceAccountOpenIdTokenCreator` sul solo service account Edge. Vedi [provisioning IAM](../../infra/terraform/README.md#edge-in-produzione). L’SDK usa le ADC per richiedere un ID token con l’email del service account e l’URL HTTPS dell’API come audience. Il token si rinnova quando necessario.

Imposta `FIREBASE_PROJECT_ID` al progetto Firebase, `CLOUD_API_URL` all’output Terraform `api_url` e, separatamente, `EDGE_SERVICE_ACCOUNT` all’email dell’output `edge_service_account`. Lascia `ROOMLEGO_DEMO` e `GOOGLE_APPLICATION_CREDENTIALS` assenti per usare le ADC utente locali. Non montare mai le ADC utente in un container Docker e non copiarle in un’immagine.

Lo script [edge-macos.sh](../../scripts/edge-macos.sh) rispetta `CLOUDSDK_CONFIG`. In sua assenza, se trova le ADC nella directory SDK specifica del progetto, usa quella directory e il progetto di quota corrispondente. In caso di riautenticazione richiesta, dalla shell locale con `FIREBASE_PROJECT_ID` già impostato usa

```sh
export CLOUDSDK_CONFIG="$HOME/Library/Application Support/RoomLego/gcp/$FIREBASE_PROJECT_ID/sdk"
gcloud auth login --update-adc --project="$FIREBASE_PROJECT_ID"
```

Riavvia i processi Edge attivi dopo il rinnovo. Verifica gli header `X-RoomLego-Outbox-Pending` e `X-RoomLego-Outbox-Rejected` di `GET /health` per ogni indirizzo. I due listener hanno code separate. Una risposta HTTP 200 da sola indica soltanto che il processo risponde. Confronta le proposte in attesa con quelle in Firestore prima di dichiarare riuscita la sincronizzazione.

Se il login della CLI è valido ma le ADC richiedono un nuovo accesso, puoi scegliere esplicitamente l’account operatore della CLI sul Mac. Verifica prima l’account attivo con `gcloud auth list` e la directory SDK in uso. Lancia il servizio dalla radice del progetto con le consuete variabili di configurazione e con `gcloud` nel PATH.

```sh
export ROOMLEGO_GCLOUD_ACCOUNT="$(gcloud auth list --filter='status:ACTIVE' --format='value(account)')"
test -n "$ROOMLEGO_GCLOUD_ACCOUNT" && ./scripts/edge-macos.sh
```

In questa modalità lo script rispetta la directory SDK scelta nella shell. Per ogni rinnovo dell’identità Edge, invoca gcloud per l’account selezionato. L’API riceve solo l’ID token del service account Edge con l’audience dell’API. Il ruolo `roles/iam.serviceAccountOpenIdTokenCreator` sul service account rimane sufficiente. Per tornare alle ADC elimina la variabile con `unset ROOMLEGO_GCLOUD_ACCOUNT` e riavvia l’Edge.

Se l’accesso fallisce durante la consegna, `GET /health` può restituire HTTP 200 con `X-RoomLego-Outbox-Error: authentication`. Controlla il listener che ha ricevuto la scansione. Se serve, rinnova la sessione con `gcloud auth login "$ROOMLEGO_GCLOUD_ACCOUNT"` nella stessa directory SDK. In modalità CLI la coda riprova senza riavvio e conserva la proposta originale. Dopo la consegna, nell’app usa **Aggiorna** sull’edificio.

Per YOLO usa un ambiente dedicato con i pesi già preparati in `weights/` secondo la [procedura di preparazione](#yolo-world-v2-large-e-depth-anything-v2-metric-indoor-small).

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

## Profilo locale 0.12

Per il Mac con RAM sufficiente, prepara una volta i pesi da `edge-cloud/vision`. Il profilo di base resta disponibile in `.venv-yolo`. Evita di aggiornare i pesi mentre il servizio li sta caricando.

```sh
UV_PROJECT_ENVIRONMENT=.venv-quality uv sync --frozen --extra yolo --extra depth --no-install-package opencv-python --reinstall-package opencv-python-headless --python 3.11
.venv-quality/bin/python prepare.py --quality
export ROOMLEGO_QUALITY=1
```

Dalla radice del progetto segui l’[avvio HTTPS del Mac](../../android/README.md#edge-nativo). L’header di salute `X-RoomLego-Quality: depth-base` conferma il caricamento. Il profilo richiede i pesi di [Depth Anything V2 Metric Indoor Base](https://huggingface.co/depth-anything/Depth-Anything-V2-Metric-Indoor-Base-hf) e CLIP ViT-B/32 sul Mac. I checkpoint e le foto restano fuori da Git. Le immagini Docker di base escludono questi due pesi aggiuntivi.

[quality.py](quality.py) confronta i ritagli con il catalogo CLIP, filtra frammenti annidati della stessa classe e usa il rapporto fra profondità stimata e distanza prevista dei pixel di sfondo. Il profilo rifiuta scale instabili, superfici troppo variabili o posizioni incompatibili con i confini. [geometry.py](geometry.py) preserva le intersezioni con il pavimento già valide. Per correggere una classe richiede due frammenti complementari e simili con etichette discordanti, un voto comune e un abbinamento univoco. La stima di una superficie resta un’approssimazione del centro.

Il profilo **Aula** calibrato e le richieste benchmark usano la geometria precedente. Il [confronto locale](../../benchmarks/results/vision-12/README.md) isola il beneficio sulla stessa acquisizione. Il campo facoltativo `review` accompagna solo la risposta diretta quando gli arredi coincidono con quelli restituiti dall’outbox. Le coordinate del riquadro sono normalizzate. Il server scarta gli embedding e le mappe di profondità dopo l’elaborazione.

## Aperture nel video guidato 0.15

Con il profilo locale di qualità e 16 viste, [quality.py](quality.py) esegue un terzo passaggio YOLO-World a 832 px anche in assenza di mobili. Usa CLIP locale per codificare una volta i dieci termini di [apertures.py](apertures.py). Porte aperte e chiuse, passaggi e finestre competono con specchi, cornici, quadri e sfondo. Un riquadro di finestra piccolo e quasi del tutto interno a una porta può appartenere alla stanza successiva. Le parti di finestre tagliate dal bordo alto e i riquadri grandi quanto l’intera inquadratura rimangono casi ambigui.

La fusione confronta i bordi angolari delle aperture fra viste anche oltre lo zero del giro. Una traccia non può contenere due rilevamenti della stessa vista. Il voto di una vista tagliata pesa la metà. Si prendono le mediane dei bordi visibili, si proietta il centro sul rettangolo e si riduce la larghezza entro gli estremi della parete dopo l’arrotondamento. La soglia minima per questa modalità è 20 cm. Le ipotesi partono tutte da confermare. Si richiede una verifica anche quando più viste concordano sulla direzione ma nessuna contiene l’intera altezza dell’apertura.

Le otto foto, il profilo base e il benchmark cloud conservano il percorso precedente. In Aula calibrata questa ricerca di aperture resta attiva, mentre gli arredi continuano a usare le misure campione senza classificazione dei ritagli o stima della profondità. Le maschere di profondità nel profilo ordinario usano i riquadri originali.

Con `ROOMLEGO_RECOVER_PASSAGES=1`, [passage_recovery.py](passage_recovery.py) usa un passaggio YOLO-World aggiuntivo e verifica la profondità ai lati e all’interno dei varchi. Richiede almeno due viste compatibili e una misura per ciascuno stipite, anche da ritagli complementari. Scarta i conflitti con aperture già stimate. Le proposte usano `type=door`, `profile=passage` e richiedono verifica. Prima di attivare la prova aggiornare l’API con il supporto ai profili delle aperture. Il costo può includere una stima di profondità anche nelle viste senza arredi.

## Video guidato 0.13.1

Il percorso ordinario a 16 viste confronta le immagini adiacenti con SIFT. Il [worker VGGT-Omega facoltativo](../../benchmarks/multiview/README.md) su Apple Silicon si abilita impostando `ROOMLEGO_OMEGA` sulla cartella preparata prima di avviare il server. L’header di salute `X-RoomLego-Alignment` riporta la configurazione. Il log indica la sorgente usata per il singolo giro. Il worker usa solo le camere, un processo separato con timeout di 65 secondi e nessun accesso alla rete richiesto. Se i controlli falliscono si mantengono le pose del telefono.

In Aula la [riproiezione](reprojection.py) controlla le file usando i campioni misurati o il catalogo. Nelle altre stanze si può [stimare un volume](solids.py) da un contorno e verificarlo nelle immagini vicine. Un arredo isolato che tocca il bordo laterale senza una stima della distanza può ricevere `isolated_crop` come motivo di verifica. La scelta di rimuoverlo resta all’autore. Vedi [misure e limiti](../../benchmarks/results/vision-13/README.md).

## Contratto

`POST /v1/reconstruct` segue [§3.1](../../docs/technical-spec.md). Un campo `metadata` JSON e 6–8 parti `files` JPEG binarie, normalmente 8. Solo l’Edge ordinario supporta anche 16 parti per il video guidato. Dimensione massima 20 MiB inclusi separatori e metadati, verificata anche in streaming. JPEG orientati dal client, massimo 24 megapixel per frame. Indici consecutivi da zero, nomi univoci, azimut 0–360°, pitch obbligatorio, roll facoltativo, FoV orizzontale effettivo. Il client completa i metadati di acquisizione con `mode=assisted`, `building_id` e `capture_fov_deg`. Le immagini restano in memoria.

La pianta usa le dimensioni dichiarate, il centro della stanza come origine dei raggi e l'azimut zero verso W1. Ignora `wall_hint`. Le rilevazioni `person` sono escluse dalla pianta. OpenCV propone porte e finestre da contorni rettangolari con punteggio di riempimento, senza classificare arredi.

### Fusione 2D

La [geometria](geometry.py) usa larghezza e profondità dichiarate, fotocamera ferma al centro a 1,45 m, pavimento piano, FoV orizzontale, azimut, pitch e roll. Il raggio centrale sceglie la parete di riferimento. L'orientamento iniziale segue questa parete anche per gli oggetti interni. Si può correggere in pianta.

1. Per una base visibile si interseca il raggio inferiore con il pavimento. Per monitor, computer e stampanti serve un piano di appoggio compatibile e di altezza univoca. Una distanza fra 0,55 e 8 m, un'altezza apparente plausibile e la compatibilità con i limiti della stanza sono condizioni necessarie.
2. Quando un banco, una scrivania o una seduta nasconde i piedi di un oggetto dello stesso tipo, si cerca un riferimento intero nella stessa immagine. A parità di altezza, la distanza radiale per la tangente dell'elevazione del bordo superiore è costante. Si usa la mediana dei riferimenti vicini e si controllano la larghezza e la separazione fra le file. Gradinate, piani di altezze diverse e occlusioni estese possono invalidare l'ipotesi.
3. Per pannelli sospesi o in assenza di stime attendibili si usa la parete dietro l'oggetto. Più file possono così occupare la stessa fascia. Una ripresa fuori centro sposta la pianta. Tutti gli arredi proposti richiedono verifica.
4. Si confrontano intervalli angolari orizzontali e verticali, compreso il passaggio da 360° a 0°. Si distingue fra ripetizioni su file con basi diverse e viste dello stesso oggetto. Un frammento al bordo di uno scatto può unirsi a una vista intera sovrapposta. Due viste complete in scatti diversi possono avere un piccolo scarto di azimut se le distanze, le dimensioni e le posizioni sono compatibili. Il controllo in pianta aiuta con i tagli laterali. Tutte le coppie di un gruppo devono essere compatibili.
5. Le viste complete hanno precedenza. Per gli arredi si prendono le mediane delle coordinate e degli ingombri delle viste compatibili con la classe e la parete scelte, privilegiando quelle con distanza stimata. Per la confidenza si usa il massimo. La soppressione finale scarta impronte quasi identiche e indistinguibili e alcuni conflitti deboli fra solidi. Tiene conto di posti vicini, sedie sotto i tavoli e oggetti appoggiati su altri mobili.

Vedi [prove e limiti](../../benchmarks/results/vision-09/README.md) e [test geometrici](test_geometry.py).

Gli arredi hanno profondità e altezza convenzionali. Vision limita la profondità alla dimensione trasversale della stanza e la larghezza allo spazio disponibile intorno al centro arrotondato. Per aperture sovrapposte sulla stessa parete, conserva i centri e limita ciascuna larghezza alla distanza tra i centri. Se questa distanza è inferiore al minimo del profilo (20 cm per il video 0.15 con qualità locale, 5 cm negli altri casi), conserva l'apertura più sicura. Le aperture coinvolte rimaste richiedono verifica e tutte partono con `confirmed=false`. Nel profilo di base la classe proviene dalla rilevazione.

La risposta diretta include `room_name`, `author_uid`, `confirmed=false`, `version=0`, `room_id=room_<request_id>`. L'Edge registra il JSON prima del PUT a `/v1/buildings/{b}/proposals/{request_id}`. ACK positivo produce `SYNCED`, altrimenti `PENDING_SYNC`. Lo stesso ID con contenuto o autore diverso riceve 409. Il JSON inviato contiene lo stato previsto dopo il salvataggio e il tempo di sync ancora a zero. Il tempo misurato del tentativo è nella risposta locale.

Il ciclo di retry riparte ogni 5 secondi. Errori di rete, 408, 425, 429 e 5xx restano in attesa. Per 401, 403 e 404 la proposta viene sospesa al terzo rifiuto, per gli altri 4xx al primo. La tabella SQLite `rejections` conserva lo stato del rifiuto anche dopo un riavvio. Il payload e il digest originali restano in `proposals`. Gli header di `/health` espongono solo i conteggi `X-RoomLego-Outbox-Pending` e `X-RoomLego-Outbox-Rejected` per il database attivo.

Dopo aver risolto la causa del rifiuto, l'operatore può riattivare una singola proposta in locale con `Outbox(path, None).requeue(request_id)` dal modulo `sync`, a servizio fermo e sullo stesso file SQLite. Il metodo restituisce `True` se ha riattivato la proposta. Al riavvio il servizio ritenta con gli stessi byte. Un conflitto di ID o un payload incompatibile richiede una verifica prima del reinvio.

Con `ROOMLEGO_BENCHMARK=1` e intestazione `X-RoomLego-Benchmark: 1` si ottiene una proposta provvisoria `PENDING_SYNC` senza scrittura né retry. Il servizio in modalità cloud richiede questa intestazione. Vedi [replay](../../benchmarks/README.md).

Ogni ricostruzione riuscita espone `X-RoomLego-Auth-Ms` con la somma in millisecondi dei tempi di verifica del token e controllo membership, inclusa l'eventuale GET. La misura esclude parsing, attesa del lock, inferenza e sync. In benchmark `cloud_json_bytes` vale zero. Per la banda del PUT si usa la misura del flusso ordinario.

## YOLO-World v2 Large e Depth Anything V2 Metric Indoor Small

Preparare i pesi una volta con rete disponibile. Il comando verifica gli SHA-256 e salva localmente gli embedding CLIP del catalogo. La build esclude il checkpoint CLIP. Per i comandi successivi usare `--no-sync` per mantenere la variante headless di OpenCV.

```sh
uv sync --frozen --extra yolo --extra depth --no-install-package opencv-python --reinstall-package opencv-python-headless
uv run --no-sync python prepare.py
ROOMLEGO_TEST_MODELS=1 uv run --no-sync pytest -q -s
docker build --build-arg VISION_BACKEND=yolo -t roomlego-vision:yolo .
docker run --rm --network none roomlego-vision:yolo python -c 'from models import Yolo, Depth; import numpy as np; a=np.ones((480,640,3),np.uint8); b=Yolo()(a); print(b,Depth()(a,b).shape)'
```

Rieseguire `prepare.py` quando cambia il vocabolario o si passa dalla 0.8 alla 0.9. I modelli usano CPU e file locali. Preparazione e inferenza sono separate. [vocabulary.py](vocabulary.py) definisce 40 tipi di arredo, porta, finestra e persona. I sinonimi sono codificati con CLIP e sintetizzati in un vettore normalizzato per classe. La persona è esclusa dalla pianta.

- YOLO-World v2 Large esegue una prima inferenza a 832 px. Un secondo passaggio a 640 px su immagine specchiata usa un vocabolario breve per le aperture. Le coordinate vengono riportate nell’immagine originale. [detections.py](detections.py) filtra le ipotesi deboli e concilia etichette sovrapposte. Le configurazioni di più schermi simili e le categorie specifiche delle aule usano indizi di contesto. Rimangono possibili scambi di classe.
- [geometry.py](geometry.py) unisce le osservazioni compatibili del giro. Per un oggetto con base visibile stima l'intersezione del raggio col pavimento, usando la posa dichiarata oppure, per default, il centro a 1,45 m. Tiene conto di azimut, inclinazione, rollio e campo visivo. Per distanze, altezze o occlusioni incompatibili usa una proiezione sulla parete. I pannelli usano la parete. Per alcuni dispositivi è possibile usare il piano di una scrivania. Le posizioni richiedono verifica, specialmente per file fitte, spigoli e gradinate. Depth rimane una diagnostica offline.
- In 0.10 il segno del rollio segue la matrice di Android. Il modulo unisce tagli complementari di oggetti larghi fra viste diverse, con controlli su estensione, altezze e compatibilità della base. Un contorno condiviso privo di base non fornisce la distanza. `spike.py` riporta per ogni vista le cause del ripiego, tra cui ritaglio, occlusione, scala apparente e posizione esterna alla stanza.
- In 0.11 [positioning.py](positioning.py) calcola la posizione della lente per ogni azimut con i [parametri facoltativi](../../docs/technical-spec.md) di Android. Se `classroom` è vero, prova a ricostruire gli ingombri di banchi, sedie, cattedre e poltrone dai bordi visibili. Per `desk` serve il campione del banco. I campioni hanno priorità sui valori di catalogo. Con meno di 15 cm tra il bordo alto e la lente, riquadri incoerenti o risultati fuori stanza rimane la stima ordinaria. Il metodo usa la direzione dichiarata e non genera posti mancanti.
- Il [confronto in aula 0.11](../../benchmarks/results/vision-11/README.md) separa l’errore della posa dall’errore delle dimensioni campione. Il [confronto 0.10](../../benchmarks/results/vision-10/README.md) descrive il prototipo e il comando per `depth_hints.py`. Le diagnostiche di profondità rimangono offline e assumono la posa standard.
- Per i nuovi confronti mantenere gli stessi pesi su entrambi i servizi. Le latenze della 0.8 si riferiscono al modello Small con una sola inferenza per scatto. Vedi la [prova 0.9](../../benchmarks/results/vision-09/README.md).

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

## Verifica degli arredi nel video 1.0 RC1

Nel profilo locale a 16 immagini, fuori da Aula, [guided_furniture.py](guided_furniture.py) confronta passaggi aperti, profondità e corrispondenze tra viste prima di assegnare gli identificativi della revisione. Per escludere un oggetto oltre la porta, le osservazioni devono concordare. Servono un indizio di profondità e una base oltre il muro o conferme da viste distinte. La sola sovrapposizione con la porta non basta.

Il filtro dei doppioni cerca coppie isolate con fotogrammi disgiunti, almeno il 65% dell’area minore in comune, contorni angolari compatibili e somiglianza CLIP o punti SIFT condivisi. Gruppi ambigui e oggetti compatibili come banco e sedia restano modificabili. Test in [test_guided_furniture.py](test_guided_furniture.py). I risultati dipendono anche dalle dimensioni dichiarate e dalla visibilità della soglia. Una stanza sottostimata può far scartare arredi reali.
