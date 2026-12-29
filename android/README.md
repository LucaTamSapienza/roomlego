# RoomLego · Android 0.8 (build 8)

L’app `it.roomlego` (Android 8+, API 26) usa CameraX, la rotazione relativa MEMS e OpenCV.
La pianta assistita parte da dimensioni inserite dall’utente. Nella scansione ordinaria l’app invia i JPEG solo all’Edge.
Il Cloud riceve proposte, modifiche e layout in JSON. La demo sintetica funziona anche senza fotocamera.

## Build e test

Da `android/` su macOS con JDK 21, piattaforma Android 35 e Build Tools 35.0.0

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug assembleRelease testDebugUnitTest testReleaseUnitTest lintDebug lintRelease
```

Il wrapper Gradle 8.11.1 verifica il checksum della distribuzione. Al primo avvio
scarica Gradle e le dipendenze. L’APK è in `app/build/outputs/apk/debug/app-debug.apk`.
I report sono in `app/build/reports/tests/testDebugUnitTest/index.html` e
`app/build/reports/lint-results-debug.html`. I test JVM usano un server HTTP locale
temporaneo e file di prova. Per la verifica di fotocamera, sensori e OpenCV serve un dispositivo.

### Aggiornamento USB in una singola sessione

Dalla radice del repository, con gli inoltri della demo e di Edge attivi, esegui

```sh
python3 scripts/update-android.py --apk android/app/build/outputs/apk/debug/app-debug.apk \
  --model ANE-LX1 --from-version 0.7 --to-version 0.8 --timeout 3600
```

Il comando attende fino a un’ora un solo dispositivo USB autorizzato con il modello,
la versione e gli inoltri richiesti (`18443 → 18443` e `8000 → 18800`).
Salva le modifiche e lascia RoomLego su **Edifici** in primo piano oppure chiudilo.
Lo script tenta una sola installazione, verifica la versione e termina.
Se il collegamento cade durante l’installazione, controlla la versione sul telefono
prima di rilanciare il comando.

## Firebase e Edge HTTPS sul Mac

Abilita email/password in Firebase Auth e prepara i due utenti con le rispettive
caselle. Aggiungi entrambi gli UID all’edificio condiviso in Firestore.
Prima della build, configura localmente `android/app/google-services.json` per
`it.roomlego`. Ogni utente inserisce la propria email nella schermata **Accedi**
e tocca **Imposta o recupera password**. La conferma è generica. Se l’app
segnala un problema di rete, riconnettiti a Internet e riprova. Per gli altri
errori temporanei, riprova più tardi. Apri il link ricevuto nella tua casella, scegli la prima password
e torna nell’app per **Accedi con Firebase**. Lo stesso flusso serve per recuperarla.

### Verifica dell’accesso su schermo piccolo

1. Su Android 9 a 360 dp, apri **Accedi** e scrivi l’email. Prova **Avanti** o
   **OK** sulla tastiera e **Invio** su una tastiera fisica. Il cursore passa
   a **Password**. Con la tastiera aperta, scorri in verticale per raggiungere
   **Accedi con Firebase**.
2. Con la password vuota, verifica che il pulsante sia disattivato e che **Fine**
   o **Invio** non avvii l’accesso. Digita la password e prova **Mostra** e
   **Nascondi**. Con entrambi i campi compilati, **Fine** e **Invio** avviano
   lo stesso accesso del pulsante.
3. Riapri **Accedi** e prova **Imposta o recupera password** con un indirizzo
   valido. Controlla il messaggio sotto il modulo. Ripeti senza rete per
   verificare il messaggio di connessione. Apri **Server** e torna indietro
   per verificare che la password sia vuota.
4. In debug scorri fino a **Demo locale**. In una build debug senza Firebase
   trovi subito le tre identità demo sotto **Accedi**.

### Edge nativo

Sul Mac prepara [YOLO, pesi e ADC utente](../edge-cloud/vision/README.md#edge-in-produzione-su-mac-senza-chiavi-statiche).
L’operatore deve poter impersonare il service account Edge per ottenere ID token.
Dalla radice del repository imposta il progetto e la directory Terraform esterna
già configurata per quel deployment.

```sh
export FIREBASE_PROJECT_ID='ID_DEL_PROGETTO'
export ROOMLEGO_TF_DIR='/percorso/assoluto/terraform'
export EDGE_DIR="$HOME/Library/Application Support/RoomLego/edge/$FIREBASE_PROJECT_ID"
```

Se hai già `edge.crt` e `edge.key` nella directory, passa direttamente all’avvio.
Per creare una nuova coppia con OpenSSL in una directory vuota, usa un certificato
autofirmato con SAN IP `127.0.0.1`. Conserva la chiave privata sul Mac.

```sh
(
  umask 077
  mkdir -p "$EDGE_DIR" && cd "$EDGE_DIR" || exit 1
  test ! -e edge.crt && test ! -e edge.key || exit 1
  openssl req -x509 -newkey rsa:2048 -nodes -days 365 \
    -keyout edge.key -out edge.crt -subj '/CN=127.0.0.1' \
    -addext 'subjectAltName=IP:127.0.0.1'
)
```

Avvia `./scripts/edge-macos.sh` dalla radice. Lo script legge gli output
`api_url` e `edge_service_account` da Terraform e avvia Uvicorn in primo piano
su `https://127.0.0.1:18443` con YOLO, ADC e benchmark abilitato.
La coda persistente è in `$EDGE_DIR/outbox.db`. Usa Ctrl+C per fermarlo.

### Build debug con indirizzi predefiniti

In un altro terminale, con le stesse variabili e l’ambiente di build indicato
sopra, esegui da `android/` i comandi seguenti. Passa le tre proprietà insieme.

```sh
API_URL=$(terraform -chdir="$ROOMLEGO_TF_DIR" output -raw api_url)
VISION_URL=$(terraform -chdir="$ROOMLEGO_TF_DIR" output -raw vision_url)
./gradlew assembleDebug \
  -ProomlegoApiUrl="$API_URL" \
  -ProomlegoVisionUrl="$VISION_URL" \
  -ProomlegoEdgeCert="$EDGE_DIR/edge.crt"
adb reverse tcp:18443 tcp:18443
```

Per ripristinare l’inoltro dopo ogni riconnessione USB, puoi usare al posto
del comando `adb reverse` un secondo processo in primo piano dalla radice.

```sh
./scripts/edge-macos.sh watch-usb
```

Il watcher aspetta che sia collegato un solo dispositivo USB, autorizzato
e con `it.roomlego` installato. Da quel momento segue solo quel telefono,
anche dopo una riconnessione. Usa `adb reverse --no-rebind` per
la sola porta 18443. Se la porta punta altrove, segnala il conflitto e
lascia l’inoltro esistente. Per scegliere un altro telefono, ferma il
watcher con Ctrl+C e riavvialo con il nuovo telefono come unico dispositivo USB.

In **Server** ogni indirizzo
Firebase già salvato ha precedenza sul relativo valore di build. Puoi modificarli
e usare **Verifica connessione**. La build debug accetta per `127.0.0.1` solo
il certificato pubblico incluso nell’APK. Con l’opzione Wi-Fi usa un secondo
certificato per il solo IP configurato. Per gli altri host usa le CA di sistema.
Se rinnovi un certificato, ricompila l’APK. La demo conserva HTTP e
le proprie preferenze. Senza le tre proprietà, configura gli indirizzi Firebase
manualmente. La release usa HTTPS con CA di sistema e indirizzi iniziali vuoti.

### Edge via Wi-Fi senza cavo (debug)

Collega Mac e telefono alla stessa LAN fidata. Imposta in entrambi i terminali
`ROOMLEGO_WIFI_HOST` sull’IPv4 privato del Mac, senza porta. Usa le variabili
della sezione **Edge nativo** e conserva la coppia di certificato e chiave
per USB. Dalla radice del repository, crea la coppia Wi-Fi con SAN IP e avvia Edge.

```sh
export ROOMLEGO_WIFI_HOST='192.168.1.42' # sostituisci con l’IP del Mac
(
  umask 077
  cd "$EDGE_DIR" || exit 1
  test ! -e edge-wifi.crt && test ! -e edge-wifi.key || exit 1
  openssl req -x509 -newkey rsa:2048 -nodes -days 365 \
    -keyout edge-wifi.key -out edge-wifi.crt -subj "/CN=$ROOMLEGO_WIFI_HOST" \
    -addext "subjectAltName=IP:$ROOMLEGO_WIFI_HOST"
) && ./scripts/edge-macos.sh
```

Edge ascolta solo su quell’IP alla porta 18443 e usa `outbox-wifi.db`.
Da `android/`, con lo stesso IP e le variabili della build debug, esegui

```sh
./gradlew assembleDebug \
  -ProomlegoApiUrl="$API_URL" \
  -ProomlegoVisionUrl="$VISION_URL" \
  -ProomlegoEdgeCert="$EDGE_DIR/edge.crt" \
  -ProomlegoWifiHost="$ROOMLEGO_WIFI_HOST" \
  -ProomlegoWifiCert="$EDGE_DIR/edge-wifi.crt"
```

L’APK usa `https://IP:18443` come indirizzo Edge iniziale per Firebase.
Se hai già salvato un indirizzo, aggiornalo in **Server** e scegli
**Verifica connessione**. Per tornare a USB, avvia Edge senza
`ROOMLEGO_WIFI_HOST` e seleziona `https://127.0.0.1:18443` in **Server**.

Se l’IP cambia, ferma Edge, sposta i due file `edge-wifi.crt` e `edge-wifi.key`
fuori dalla directory e ripeti la procedura con il nuovo IP. Installa l’APK
aggiornato e modifica l’indirizzo salvato in **Server**.

#### Manutenzione facoltativa con ADB su Android 9

RoomLego comunica direttamente con Edge via HTTPS senza ADB. Per installare
aggiornamenti o fare debug via Wi-Fi, usa ADB classico solo su una rete fidata
perché il traffico ADB è in chiaro. Collega inizialmente il telefono via USB,
autorizza il debug e imposta `PHONE_IP` sull’IPv4 noto del telefono.

```sh
adb -d tcpip 5555
# Scollega il cavo
adb connect "$PHONE_IP:5555"
adb -s "$PHONE_IP:5555" get-state
```

Al termine, esegui `adb -s "$PHONE_IP:5555" usb` per interrompere l’ascolto
via Wi-Fi e tornare alla modalità USB. Dopo un riavvio può servire di nuovo
il cavo per il debug. [Guida Android ad ADB wireless fino ad Android 10](https://developer.android.com/tools/adb#wireless-adb-android-10).

### Collaudo senza foto private

Per una prova con Firebase, usa un edificio temporaneo condiviso con ID che
inizia per `smoke_`. In debug, apri l’edificio e scegli **Nuova stanza**,
poi **Prova con 8 immagini di test**. L’app salva una bozza con otto JPEG
sintetici. Tocca **Invia all’Edge** per creare una proposta nel Cloud.
Il pulsante è disponibile solo in debug, nella demo o negli edifici Firebase
con quel prefisso. Usa la fotocamera per gli altri edifici e in release.

## Demo locale con due utenti

Avvia Edge e API Cloud in modalità demo. Su USB, con il telefono autorizzato, inoltra
le porte dal Mac. Questi comandi sono per chi esegue la demo.

```sh
adb reverse tcp:8000 tcp:8000
adb reverse tcp:8001 tcp:8001
adb reverse tcp:8080 tcp:8080
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. In debug scegli **Luca**. In **Server** trovi `http://127.0.0.1:8000` per Edge e
   `http://127.0.0.1:8080` per Cloud. Su Wi-Fi inserisci gli indirizzi LAN completi
   con porta, salva e verifica la connessione. La verifica interroga `GET /health`.
2. Apri **Appartamento Demo** (`bldg_casa_demo`), scegli **Nuova stanza** e inserisci
   un nome, per esempio Studio. Tocca **Prova con 8 immagini di test**.
   L’app genera otto JPEG etichettati con angoli da 0° a 315° ogni 45° e
   dimensioni predefinite 4 × 3 m se lasci i campi vuoti. Il nome inizia con
   `TEST ·`. La posa sintetica è deterministica e ogni acquisizione ha un nuovo UUID.
3. Tocca **Invia all’Edge** sulla bozza. In caso di errore di rete o HTTP 503,
   l’app conserva gli otto JPEG. Attendi, verifica la connessione e aggiorna
   l’edificio. Se la proposta è già presente, puoi eliminare le foto locali.
   Altrimenti tocca di nuovo **Invia all’Edge** per ritentare con lo stesso UUID.
   Se l’Edge ha risposto con una proposta in attesa del Cloud, salva le modifiche
   locali e usa **Aggiorna e sincronizza** nell’edificio quando torna la rete.
4. Nell’editor verifica le quote. Scegli **W2 · Destra** per aggiungere una porta centrale da 90 cm.
   Per ripulire le vecchie proposte sintetiche usa **Rimuovi tutte le aperture**. Tocca **Conferma e pubblica v1**. Solo l’autore può pubblicare.
5. Torna a **Edifici**, scegli **Cambia account** e accedi come **Giovanni**.
   Ripeti con una seconda stanza e una porta su W4 di uguali misure.
   Aggiorna l’edificio per leggere le stanze pubblicate.
6. In **Assembla in 2D** scegli la prima stanza, la sua porta e la porta dell’altra
   stanza. La tela supporta zoom e trascinamento a due dita. Verifica area e collegamenti,
   poi salva. In caso di conflitto 409, **Ricarica dal Cloud** aggiorna la versione remota
   e conserva la bozza locale. Per ripartire dalla versione Cloud, apri la bozza,
   scegli **Ripristina ultima versione** e conferma l’eliminazione.
7. L’utente **Outsider** permette di verificare l’isolamento. Usa **Aggiorna dal Cloud**
   per leggere gli edifici a cui ha accesso.

Le bozze e la cache Room sono indicizzate per modalità, utente e URL Cloud.
Cambiando indirizzo Cloud si passa a una cache diversa. Ogni aggancio viene salvato in Room.
Le correzioni dell’editor si conservano con **Salva modifiche locali**. Se una
pubblicazione concorrente precede la conferma, il confronto con la bozza resta
accessibile dalla stanza pubblicata.

## Editor 2D e arredi

All’apertura della proposta l’autore vede il numero di aperture e arredi.
Quando disponibili, il riepilogo mostra i byte dell’intero multipart verso
l’Edge, la dimensione del JSON destinato al Cloud e i tempi di decodifica,
inferenza, fusione e tentativo di sincronizzazione. Quest’ultimo misura il
tentativo durante la richiesta, anche se la consegna avviene più tardi.

L’autore può correggere una proposta prima della pubblicazione. Le stanze confermate
e le proposte degli altri utenti sono in sola lettura. **Aggiungi finestra** inserisce
un’apertura inizialmente al centro di W1. Scegli la parete e indica la larghezza
misurata. Le finestre appaiono in azzurro e le porte in verde.

Il pannello **Arredi** raggruppa i suggerimenti per parete e li ordina per distanza
dall’inizio del muro. La larghezza segue il muro. La profondità si estende verso
l’interno. Vision stima la posizione e la larghezza, mentre profondità e altezza
iniziali sono convenzionali. Il contorno ambra segnala `needs_review` presso un angolo.
Con **Modifica** verifica il tipo, la parete, la distanza del centro e le tre misure
in metri. **Applica** registra la revisione e **Rimuovi arredo** scarta un falso positivo.

**Rivedi possibili doppioni** confronta una coppia alla volta. Cerca arredi dello
stesso tipo con punteggio positivo e almeno l’80% dell’ingombro più piccolo in
comune, anche su pareti diverse. Suggerisce di tenere il punteggio maggiore
(a parità, il primo ID in ordine lessicografico). Ogni confronto usa un arredo
che resta. Scegli **Tieni entrambi** o **Rimuovi** e verifica gli ID prima di
**Applica alla bozza**. **Annulla** scarta la selezione. Dopo l’applicazione,
**Annulla rimozioni dei doppioni** ripristina gli arredi fino al salvataggio
e conserva le altre modifiche.

Con **Aggiungi arredo** scegli il tipo e inserisci le misure senza valori precompilati.
Il campo `confidence` vale zero per gli inserimenti manuali, che non hanno un punteggio
del detector. Le correzioni delle quote della stanza conservano le distanze dalle
pareti di riferimento. Per gli arrotondamenti, app e API ammettono una sporgenza
fino a 1 mm più un margine numerico di `1e-9` m per lato. Oltre questa tolleranza,
correggi l’ingombro prima di salvare.
**Salva modifiche locali** conserva gli arredi in Room. **Conferma e pubblica v1**
invia i centri `x_m`, `y_m`, le dimensioni `w_m`, `d_m`, `h_m` e i campi previsti dall’API.

La planimetria ruota gli arredi insieme alle stanze. Le quote esterne indicano
l’ingombro complessivo, mentre l’area somma le stanze. Due tratti verdi delimitano
il varco fra porte agganciate. Usa due dita per ingrandire gli ingombri.

## Benchmark Lab

Apri un edificio e scegli **Benchmark Lab** in fondo alla schermata. Il laboratorio
usa il servizio Vision dedicato, configurabile in **Server**. In debug con utenza
demo il valore iniziale è `http://127.0.0.1:8001`. Edge e Vision devono avere
`ROOMLEGO_BENCHMARK=1`, con `DEPLOY_MODE=edge` e `DEPLOY_MODE=cloud` rispettivamente.
Per i servizi locali serve anche la modalità demo. Il comando di inoltro della
porta 8001 serve solo per il laboratorio.

1. In debug demo puoi scegliere **8 immagini sintetiche**, generate in una cartella
   temporanea senza creare una stanza. Le immagini da 1280 × 1600 px hanno testo
   e cerchi, senza rettangoli decorativi. Puoi anche selezionare una bozza completa.
   Per una scansione privata, apri il laboratorio **prima dell’upload ordinario**.
2. Scegli una o cinque serie. Il dialogo indica entrambi i destinatari e il numero
   di invii. Per foto private conferma che sono senza persone e autorizza
   esplicitamente l’invio a entrambi i server. Solo **Invia e misura** avvia la serie.
3. Ogni serie usa gli stessi originali per Edge e Cloud Vision, poi li ridimensiona
   sul telefono con OpenCV (`INTER_AREA`, lato lungo massimo 960 px, JPEG 85).
   La terza prova include lettura, riduzione e ricodifica in `resize_ms`.
   La bozza originale rimane intatta. I file temporanei vengono rimossi a fine serie.
4. **Esporta tutte le misure · CSV** apre il selettore di destinazione Android.
   Il file privato `files/benchmark-<hash>.csv` raccoglie progressivamente le righe
   della modalità, dell’utente e dell’URL Cloud correnti. Per identificare le condizioni
   di rete e il deployment, esporta e annota il contesto di ogni sessione.

Ogni richiesta usa `POST /v1/reconstruct`, header `X-RoomLego-Benchmark: 1`,
multipart inferiore a 20 MiB e un nuovo UUID `run_id` come `request_id`. Il
`burst_id` resta fisso. Vision restituisce la pianta senza pubblicarla. Il client
verifica ID, modalità, dimensione del corpo e assenza di JSON inviato al Cloud.
Il CSV distingue i dati sintetici con `synthetic=true`. Contiene stato HTTP o
tipo di errore, tempi monotoni, byte, backend, prima inferenza e telemetria.
I campi indisponibili restano vuoti. Le misure sintetiche servono a verificare
il flusso e vanno escluse dalle valutazioni su ambienti reali.

`body_write_ms` misura la scrittura del multipart nel client HTTP.
`total_ms` parte prima del resize e termina dopo la lettura e verifica della
risposta e la pulizia dei file ridotti. `sent_bytes` e `received_bytes` sono
byte applicativi del corpo. `wan_body_bytes` conta i corpi della prova Cloud
e vale zero per Edge, assumendo Edge su LAN. Queste misure escludono header,
TLS, traffico di autenticazione e ritrasmissioni. `first_inference` segnala
la prima inferenza del processo, separatamente dalla latenza di avvio.

## Acquisizione reale

1. Inserisci il nome, la larghezza e la profondità misurate in metri. Puoi usare la virgola o il punto.
2. Apri la fotocamera e autorizzala. Dal centro della stanza, tieni il telefono verticale.
   Inquadra la prima parete e scatta. La direzione del primo JPEG fissa lo zero.
3. Ruota sul posto verso destra. Per ogni obiettivo da 45° a 315°, fermati e scatta
   quando la guida indica di mantenere la posizione. La tolleranza visiva è ±5°.
   Lo scatto è manuale e registra l’angolo misurato anche fuori tolleranza.
4. OpenCV misura la varianza del Laplaciano in scala di grigi. Da 80 in su l’app
   salva subito lo scatto. Sotto 80 mostra la foto orientata. Una parete uniforme
   può dare un valore basso anche con il telefono fermo. Se la foto è mossa,
   scegli **Ripeti**. Con **Usa comunque** salvi la foto con la posa dello scatto.
   Il campo visivo orizzontale è stimato da sensore, focale e ritaglio, con fallback a 60°.
5. L’app salva la bozza completa prima del controllo di chiusura. Ruota ancora
   verso destra fino a ritrovare la prima inquadratura. Confronta la prima foto
   con la diretta e, quando coincidono, scegli **Misura lo scarto**. Il controllo
   usa la posa del sensore senza scattare una nona foto. **Salta il controllo**
   o **Indietro** conserva la bozza. Tocca **Invia all’Edge** nell’edificio per
   avviare l’upload.

Lo scarto di chiusura è la distanza angolare minima dalla direzione iniziale
e può includere un errore di riallineamento manuale. L’app segnala valori
superiori a 5° e lascia all’utente la scelta di ripetere l’acquisizione.
Dopo una ripresa, il riferimento è la posa scelta con **Allinea e continua**.
La misura resta nella bozza Room fino all’invio o all’eliminazione, anche
dopo la chiusura dell’app. Il multipart e il file `metadata.json` mantengono
gli otto scatti originali. Se chiudi l’app prima della misura, ritrovi la bozza
completa pronta per l’invio.

Per continuare una scansione interrotta, apri lo stesso edificio con lo stesso
account, modalità e URL Cloud. In **Bozze locali** scegli **Riprendi** su una
bozza reale con 1–7 foto, anche dalla 0.6. L’app verifica i dati della bozza,
gli indici e i JPEG locali. Torna nello stesso punto e confronta la prima foto
con la diretta. Quando le inquadrature coincidono, tocca **Allinea e continua**.
La posa attuale diventa lo zero della guida senza aggiungere uno scatto. Con
due foto salvate, la guida riparte dalla foto 3/8 a 90°.

Ogni acquisizione crea `files/bursts/<UUID>/` con `f0.jpg` … `f7.jpg` e
`metadata.json`. Il manifest si aggiorna dopo ogni salvataggio. L’app normalizza
l’orientamento EXIF. `azimuth_deg` è l’angolo relativo effettivo in [0°, 360°),
crescente in senso orario. `pitch_deg` è positivo verso l’alto. `roll_deg` misura
l’inclinazione laterale del telefono. `pose_source` indica il campione all’inizio
della cattura CameraX o alla pressione del pulsante. La posa può derivare durante il giro.

## API e autenticazione

La build debug offre tre identità con token `demo-luca`, `demo-giovanni` e
`demo-outsider`. La build release richiede Firebase Auth e HTTPS per tutti i server.
Per configurare Firebase, abilita email/password e fornisci localmente
`app/google-services.json` per `it.roomlego` prima della build. L’app usa il token ID
Firebase dell’utente autenticato. Gli indirizzi si modificano in **Server** senza ricompilare.

- `POST /v1/reconstruct` invia `metadata` come stringa JSON in modalità `assisted`
  e una parte binaria `files` per JPEG. Il limite di 20 MiB include l’intero multipart.
  La UI richiede otto foto. Il costruttore multipart accetta da sei a otto.
- Alla ricevuta valida, Room salva la proposta e rimuove la bozza nella stessa
  transazione. L’app elimina poi i file locali. Con `PENDING_SYNC` l’Edge gestisce
  la consegna al Cloud. L’app aggiorna lo stato leggendo l’edificio.
- `GET /v1/buildings` e `GET /v1/buildings/{b}` leggono edifici, stanze e layout.
  `POST /v1/buildings/{b}/rooms/{r}/confirm` invia la stanza con `base_version`.
  `PUT /v1/buildings/{b}/layout` invia il layout con `base_layout_version`.

Con Firebase configurato, l’app osserva in sola lettura `buildings/{b}` e
`buildings/{b}/rooms` mentre l’edificio è aperto. I dati confermati dal server
segnalano nuove versioni del layout e nuove stanze o versioni degli altri membri.
Per l’autore, anche la prima lettura dal server può segnalare che una proposta
locale `PENDING_SYNC` è arrivata nel Cloud. Il confronto usa edificio, autore,
ID della stanza e ID della richiesta. **Attiva notifiche** abilita anche la
notifica locale, con permesso Android 13+.

Per verificare il flusso offline in demo, lascia l’Edge raggiungibile e ferma
l’API prima dell’invio. Salva le correzioni dell’autore, chiudi e riapri l’app
e verifica la proposta in attesa. Riavvia l’API e attendi il retry dell’Edge.
Con Firebase, per la stessa prova occorre una verifica dei membri già riuscita
e ancora valida sull’Edge prima di interrompere il collegamento verso il Cloud.
Alla riconnessione, salva eventuali modifiche aperte e scegli **Aggiorna e
sincronizza** nell’edificio. L’app rilegge l’API e conserva le correzioni
locali. Verifica che la proposta compaia una sola volta e che l’autore possa
pubblicarla. Dal secondo account aggiorna l’edificio e verifica la sola lettura.

Le pareti W1–W4 seguono il perimetro in senso orario dall’alto. L’offset è il
centro dell’apertura misurato dall’inizio della parete. Lo snap allinea i centri
con normali opposte e rotazioni di 90°. Accetta una differenza di larghezza
fino a 2 cm. Rifiuta intersezioni superiori a 1 mm su entrambi gli assi.
Il grafo conta le stanze raggiungibili dalla prima stanza inserita.

## Recupero via ADB

Prima dell’invio, scegli una sola acquisizione completa e autorizzata nella build
debug. Segui la [procedura di export per UUID](../benchmarks/README.md#spike-offline-su-un-burst-huawei)
per salvare i JPEG e il manifest in una cartella privata esterna al repository.
