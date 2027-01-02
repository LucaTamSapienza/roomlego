# RoomLego · Android 1.0-rc13 (build 32)

L’app `it.roomlego` (Android 8+, API 26) usa CameraX, la rotazione relativa MEMS e OpenCV.
La pianta assistita parte da dimensioni inserite dall’utente. Nella scansione ordinaria l’app invia i JPEG solo all’Edge.
Il Cloud riceve proposte, modifiche e layout in JSON. La demo sintetica funziona anche senza fotocamera.

Da **Edifici** scegli **Nuovo edificio**, scrivi il nome e tocca **Crea edificio**. Serve una connessione all’API. Il nuovo edificio è privato e si apre su **Aggiungi stanza**. Se perdi la risposta, riprova dallo stesso modulo mantenendo il nome. L’API riconosce la richiesta e restituisce lo stesso edificio. Chiudere e riaprire il modulo avvia una creazione distinta. Per la demo locale aggiorna sia API sia Vision.

**Scansioni salvate** mostra il numero di copie su questo telefono per account e server, raggruppate per edificio. Scegli **⋮ → Crea bozza** per riaprire una copia nel suo edificio, oppure **Elimina copia** per cancellarla dopo conferma. **Prestazioni** permette di scegliere una bozza da otto foto tra gli edifici a cui hai accesso. I due comandi sono disponibili anche nel menu **⋯** del singolo edificio, limitati a quell’edificio. La voce delle scansioni nel menu compare solo se esistono copie.

La [galleria Casa](../docs/casa.md) mostra la nuova interfaccia. In **Edifici** apri una scheda e tocca una stanza sulla pianta o nella lista. Dalla maniglia puoi alzare o abbassare il pannello. Tocca la catena accanto ad **Aggiungi stanza** per gestire le porte condivise.

L’aspetto predefinito è chiaro. **Impostazioni → Tema scuro** salva la preferenza sul dispositivo. La [visita guidata](../benchmarks/results/rc1/demo.html) mostra le schermate della demo sintetica. Apri il file localmente insieme alla cartella delle schermate.

Al primo accesso Firebase, se l’elenco è vuoto, l’app cerca gli edifici sul server. Quando apri un edificio senza stanze in cache, rilegge l’API dopo aver caricato le bozze locali. Se manca la connessione puoi usare le bozze. Per rileggere una copia già popolata usa **Aggiorna**. Con più di quattro stanze trovi **Cerca stanza** nel menu dell’edificio.

## Misurazione opzionale

Apri **Aggiungi stanza → Misura con il telefono**. In una stanza rettangolare scegli la parete frontale della futura scansione, per esempio quella con la lavagna.

1. Inquadra un tratto di pavimento con dettagli e spostati lentamente di lato per avviare il tracciamento. Controlla che il piano individuato corrisponda al pavimento. Anche un tavolo può sembrare un piano orizzontale.
2. Da fermo tocca l’angolo tra pareti e pavimento direttamente sull’immagine oppure centralo nel mirino e premi **Segna punto**. Puoi avvicinarti ai punti. Segna il primo davanti a sinistra, il secondo davanti a destra, poi prosegui in senso orario. La linea tratteggiata segue il mirino. Le linee uniscono i punti già segnati. Un impulso tattile conferma il punto se il telefono lo consente. Tocca brevemente senza trascinare. La proiezione usa l’inizio del tocco e scade dopo mezzo secondo. La piccola pianta rimane visibile quando un punto esce dall’inquadratura.
3. Il quarto punto chiude il contorno. Controlla le stime di larghezza e profondità. Con **Annulla ultimo punto** puoi ripetere l’ultimo tocco. **Azzera** permette di ricominciare dopo aver segnato almeno due punti.

La sessione sperimentale usa [ARCore](https://developers.google.com/ar/reference/java/com/google/ar/core/Camera) in locale, senza Cloud Anchors. RoomLego non salva immagini di questa fase. La proiezione della fotocamera e la quota rilevata permettono di segnare un angolo anche fuori dal poligono di pavimento già osservato. Se il tracciamento funziona ma manca il piano, prima di segnare il primo punto apri **Altezza lente**. Inserisci la distanza dal pavimento alla lente tra 0,8 e 2,2 m. Mantieni la stessa quota al primo tocco. Per tornare alla modalità automatica scegli **Rileva il pavimento**. Un errore di altezza altera la scala di tutta la misura.

Un punto deve cadere davanti alla fotocamera, entro 8 m in pianta e ad almeno 50 cm dagli altri. L’app calcola le medie dei lati opposti. Se il quadrilatero è solo approssimativamente rettangolare o la quota è ipotizzata, indica **Stima indicativa**. Scarta lati incrociati e forti incongruenze. Questi controlli non certificano la scala.

**Usa queste misure** riempie i due campi modificabili e azzera la calibrazione precedente. **Indietro** lascia i valori invariati. In caso di tracciamento instabile o servizi AR assenti usa l’inserimento manuale. Per la ripresa successiva torna al centro e ruota sul posto. L’app non usa la traiettoria della misura come posa della fotocamera nel video.

## Verificare porte e finestre

Durante il video cerca di tenere visibili soglia e parte alta delle porte. Fuori dalla modalità Aula calibrata, cerca di restare nella fascia verde da −10° a 0°. L’angolo è un suggerimento. In Aula la guida tiene conto della distanza e dell’altezza. **Altezza per la guida** cambia il suggerimento locale. Per inviare la calibrazione al modello usa **Regola posizione e altezza** prima della ripresa.

Per ricalcolare un video salvato, scegli **⋯ → Scansioni salvate → ⋮ → Crea bozza** e inviala all’Edge. Il risultato precedente rimane separato. Nell’editor, se la proposta contiene arredi, **⋮ → Nascondi arredi** li nasconde in pianta e in 3D. **Mostra tutto** li rende di nuovo visibili. Il filtro conserva gli arredi al salvataggio e alla pubblicazione. Tocca una parete nella pianta per aggiungere un’apertura mancante su una proposta modificabile.

### Leggere il quadrante durante il video

Dopo **Avvia video senza audio** il punto sul quadrante segue la direzione del telefono rispetto alla prima foto. Avvicinalo al settore verde seguendo la freccia. Ogni tacca corrisponde a 22,5°. Il margine mostrato accanto all’obiettivo usa la stessa tolleranza della selezione dei fotogrammi, ±5° oppure ±3° quando la posa è mantenuta. L’inclinazione è indicata separatamente. Se compare il simbolo di pausa, mantieni l’inquadratura fino allo scatto. Quando la parete ha pochi dettagli, il cerchio centrale indica il tempo di attesa.

### Correggere la stanza in 3D

Apri la tua proposta v0 e scegli **Vista 3D**. Le [schermate di esempio](../benchmarks/results/rc3/README.md) mostrano una prova in aula.

- Tocca un arredo. Tutti i pezzi diventano blu. **⋮ → Ruota di 90°** lo ruota. Se è coperto, usa **×** per deselezionare e apri **Elenco**. L’avviso di sovrapposizione segnala una coincidenza in pianta di almeno l’80% dell’ingombro minore.
- **Sposta** apre la pianta a tutto schermo. Trascina da un punto libero con un dito per lasciare visibile l’oggetto. Due dita spostano e ingrandiscono la vista. Le aperture seguono la parete libera più vicina. **Fine** conferma tutti i trascinamenti in una sola modifica e torna alla vista di partenza. **Annulla** scarta l’anteprima.
- Con **⋮ → Seleziona più elementi** il primo elemento resta selezionato. Tocca altri arredi o aperture nella scena o in **Elenco**. Un secondo tocco li deseleziona. Le pareti sono protette. Verifica il conteggio in **Elimina (N)** e il riepilogo prima di confermare. **Esci** abbandona la selezione.
- Tocca la parete e scegli **Aggiungi apertura**, poi **Porta** o **Finestra**. In **⋮ → Misure** trovi anche **Porta senza anta** e **Porta ad arco**. Le bozze esistenti conservano la forma originale. Se una parete è nascosta puoi ruotare la vista o scegliere **Dall’alto**.
- **Annulla** recupera gli ultimi interventi anche passando da una vista all’altra. **Chiudi** torna alla pianta mantenendo le modifiche in memoria. **Salva** conserva la bozza sul dispositivo. **Pubblica** dalla pianta rende definitiva la stanza. La vista dell’intero edificio resta in sola lettura.

### Correggere un’apertura da foto

1. Prima di inviare la bozza usa **Conserva una copia per le prove → Salva copia**. Se riparti da una vecchia copia con **Nuova bozza**, conserva anche la nuova acquisizione perché ha un altro identificativo.
2. Nella tua proposta v0 scegli **Aggiungi → Apertura da foto**. Per correggere una proposta esistente seleziona l’apertura e scegli **Da foto**.
3. Tocca i due bordi verticali in qualunque ordine. Puoi passare a un altro fotogramma tra i tocchi. Scegli il tipo, verifica la parete e la larghezza e conferma. **Annulla ultimo punto** ripete un tocco.
4. La stima proietta i raggi sul rettangolo usando le pose, il campo visivo e il punto di rotazione. Due pareti diverse, bordi distanti meno di 20 cm o un’apertura sovrapposta richiedono una nuova selezione. Verifica le dimensioni in **Misure** prima della pubblicazione.

**⋮ → Nascondi arredi** cambia la visualizzazione. **Elenco → Rimuovi tutti gli arredi** richiede conferma e toglie anche i mobili inseriti a mano dalla bozza. **Annulla** recupera il gruppo nell’editor. L’arco delle porte è convenzionale, il senso di apertura rimane sconosciuto.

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
  --model ANE-LX1 --from-version 1.0-rc12 --to-version 1.0-rc13 --timeout 3600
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
   verificare il messaggio di connessione. Apri **Impostazioni → Connessioni → Configura server** e torna indietro
   per verificare che la password sia vuota.
4. In debug scorri fino a **Demo locale**. In una build debug senza Firebase
   trovi subito le tre identità demo sotto **Accedi**.

### Edge nativo

Per usare il [profilo locale 0.12](../edge-cloud/vision/README.md#profilo-locale-012) prepara l’ambiente dedicato e imposta `export ROOMLEGO_QUALITY=1` nella shell che avvia il server. Vale sia per USB sia per Wi-Fi.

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

In **Impostazioni → Connessioni → Configura server** ogni indirizzo
Firebase già salvato ha precedenza sul relativo valore di build. Puoi modificarli
e usare **Verifica connessione**. La build debug accetta per `127.0.0.1` solo
il certificato pubblico incluso nell’APK. Con l’opzione Wi-Fi usa un secondo
certificato per il solo IP configurato. Per gli altri host usa le CA di sistema.
Se rinnovi un certificato, ricompila l’APK. La demo conserva HTTP e
le proprie preferenze. Senza le tre proprietà, configura gli indirizzi Firebase
manualmente. La release usa HTTPS con CA di sistema e indirizzi iniziali vuoti.

### Edge su hotspot o USB con lo stesso APK debug

Usa questa modalità quando l’IP del Mac cambia. Servono l’APK debug che include `edge.crt`, il servizio Edge avviato **senza** `ROOMLEGO_WIFI_HOST` su `127.0.0.1:18443` e la variabile `FIREBASE_PROJECT_ID` sul Mac. Per usare Firebase e Cloud Run entrambi i dispositivi devono poter accedere a Internet.

- Su un hotspot privato con traffico consentito fra i dispositivi, attiva prima [ADB Wi-Fi](#manutenzione-facoltativa-con-adb-su-android-9). Usa come `PHONE_IP` il nuovo IPv4 del telefono. Con l’hotspot del telefono stesso usa il suo indirizzo di gateway se consente il collegamento.
- Su reti separate usa il cavo dati USB e autorizza il debug. Il collegamento USB non dipende dal Wi-Fi.

Dalla radice del progetto scegli **uno** dei comandi seguenti.

```sh
python3 scripts/edge_link.py --wifi "$PHONE_IP" --watch
python3 scripts/edge_link.py --usb --watch
```

Il comando seleziona un telefono con RoomLego e inoltra solo la porta 18443. Verifica il certificato e la risposta di `/health` passando dal telefono, quindi rimuove la porta temporanea usata per la verifica. Se l’inoltro punta altrove lo lascia invariato e segnala il conflitto. Con `--watch` controlla ogni dieci secondi e ripristina il collegamento allo stesso dispositivo. Imposta facoltativamente `ROOMLEGO_DEVICE_SERIAL` sul seriale atteso per vincolare anche la prima connessione. Se cambia l’IP del telefono, riavvia con il nuovo indirizzo. Ctrl+C ferma i controlli e lascia attivo l’inoltro.

In **Edifici → Impostazioni → Connessioni → Configura server** modifica solo **Edge** in `https://127.0.0.1:18443`, poi **Salva indirizzi**. Riapri la stessa pagina e tocca **Verifica connessione**. Controlla Edge, Cloud e Vision prima di acquisire. Per tornare al Wi-Fi diretto ripristina l’indirizzo HTTPS del Mac configurato nella build. Per confrontare le prestazioni annota quale collegamento hai usato. I tempi via ADB includono il costo dell’inoltro.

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
Se hai già salvato un indirizzo, aggiornalo in **Impostazioni → Connessioni → Configura server** e scegli
**Verifica connessione**. Per tornare a USB, avvia Edge senza
`ROOMLEGO_WIFI_HOST` e seleziona `https://127.0.0.1:18443` in **Impostazioni → Connessioni → Configura server**.

Se l’IP cambia, ferma Edge, sposta i due file `edge-wifi.crt` e `edge-wifi.key`
fuori dalla directory e ripeti la procedura con il nuovo IP. Installa l’APK
aggiornato e modifica l’indirizzo salvato in **Impostazioni → Connessioni → Configura server**.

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
inizia per `smoke_`. In debug, apri l’edificio e scegli **Aggiungi stanza**,
poi **⋮ → Genera 8 immagini di test**. L’app salva una bozza con otto JPEG
sintetici. Tocca **Invia all’Edge** per creare una proposta nel Cloud.
Il pulsante è disponibile solo in debug, nella demo o negli edifici Firebase
con quel prefisso. Usa la fotocamera per gli altri edifici e in release.

## Demo locale con due utenti

Avvia Edge e API Cloud in modalità demo. Con lo [script macOS](../README.md#local-demo) gli inoltri sono già configurati. I comandi qui sotto presuppongono invece servizi locali in ascolto direttamente su 8000, 8001 e 8080 e una shell nella directory Android.

```sh
adb reverse tcp:8000 tcp:8000
adb reverse tcp:8001 tcp:8001
adb reverse tcp:8080 tcp:8080
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. In debug apri la demo locale e scegli **Luca**. In **Impostazioni → Connessioni → Configura server** trovi `http://127.0.0.1:8000` per Edge e
   `http://127.0.0.1:8080` per Cloud. Su Wi-Fi inserisci gli indirizzi LAN completi
   con porta, salva e verifica la connessione. La verifica interroga `GET /health`.
2. Apri **Appartamento Demo** (`bldg_casa_demo`), scegli **Aggiungi stanza** e inserisci
   un nome, per esempio Studio. Tocca **⋮ → Genera 8 immagini di test**.
   L’app genera otto JPEG etichettati con angoli da 0° a 315° ogni 45° e
   dimensioni predefinite 4 × 3 m se lasci i campi vuoti. Il nome inizia con
   `TEST ·`. La posa sintetica è deterministica e ogni acquisizione ha un nuovo UUID.
3. Tocca **Invia all’Edge** sulla bozza. In caso di errore di rete o HTTP 503,
   l’app conserva gli otto JPEG. Attendi, verifica la connessione e aggiorna
   l’edificio. Se la proposta è già presente, puoi eliminare le foto locali.
   Altrimenti tocca di nuovo **Invia all’Edge** per ritentare con lo stesso UUID.
   Se l’Edge ha risposto con una proposta in attesa del Cloud, usa **Aggiorna stato**
   nell’editor quando torna la rete. L’app salva prima le modifiche locali.
4. Nell’editor scegli **⋮ → Misure della stanza** per verificare le quote. Tocca la parete destra
   sulla pianta o scegli **Parete · Destra** in **Elenco**. Con **Aggiungi → Porta** inserisci
   una porta da 90 cm al centro della parete libera. Per ripulire le vecchie proposte
   sintetiche usa **Elenco** e **Rimuovi tutte le aperture**. Scegli **Pubblica**
   e conferma. Solo l’autore può pubblicare.
5. Torna a **Edifici**, scegli **Impostazioni → Cambia account** e accedi come **Giovanni**.
   Ripeti con una seconda stanza e una porta su W4 di uguali misure.
   Aggiorna l’edificio per leggere le stanze pubblicate.
6. In **Planimetria 2D** scegli la prima stanza e tocca la porta sulla pianta.
   Seleziona l’altra stanza e tocca la porta in comune. Scegli **Vedi anteprima**,
   poi **Collega** oppure **Cambia porta**.
   La tela supporta zoom e trascinamento a due dita. Verifica area e collegamenti,
   poi salva. In caso di conflitto 409, **Aggiorna edificio** aggiorna la versione remota
   e conserva la bozza locale. Per ripartire dalla versione Cloud, apri la bozza,
   scegli **⋮ → Ripristina ultima versione** e conferma l’eliminazione.
7. L’utente **Outsider** permette di verificare l’isolamento. Usa **Aggiorna**
   per leggere gli edifici a cui ha accesso.

Le bozze e la cache Room sono indicizzate per modalità, utente e URL Cloud.
Cambiando indirizzo Cloud si passa a una cache diversa. Ogni aggancio viene salvato in Room.

## Editor 2D e arredi

[Schermate e prove del nuovo editor](../docs/editor-design.md). **Arredi** cambia la visibilità. Per pubblicare, scegli **Pubblica** dalla pianta o dal menu **⋮**.

In una proposta dell’autore, **Verifica** raccoglie i mobili da controllare. Con un elemento selezionato scegli **Verifica**. La scheda mostra la causa della stima, le sovrapposizioni e, quando disponibile, un’alternativa. **In pianta** centra l’oggetto. Il cambio di categoria conserva l’ingombro, che puoi correggere con **Misure**. **Tieni** e **⋮ → Scarta** agiscono sulla bozza.

Con una copia privata della stessa acquisizione puoi vedere la foto e il riquadro di origine. Le proposte più vecchie possono essere prive di questi dati. Quando l’Edge trova più arredi forse oltre la parete, la scheda di gruppo permette di escluderli dopo verifica. **Annulla** li ripristina. Le modifiche restano locali fino alla pubblicazione.

Tocca una parete, un’apertura o un arredo sulla pianta. La selezione si evidenzia
e i comandi sotto la pianta cambiano in base all’elemento. **Elenco** permette di
raggiungere gli stessi elementi anche quando si sovrappongono. Pizzica per
ingrandire. Per spostare la vista trascina lo sfondo o un elemento non selezionato
con un dito, oppure usa due dita. **Vista 3D** mostra la stanza
con le modifiche correnti. Scegli **Dall’alto** per confrontarla con la pianta e disattiva **Arredi** per isolare le soglie verdi e i davanzali azzurri. Nella planimetria di più stanze, **Cambia** permette di isolarne una. **Ripristina vista** reimposta l’inquadratura.

- **Misure** modifica larghezza e profondità. Gli arredi conservano la distanza
  dalle pareti di riferimento. Se un elemento esce dal perimetro o due aperture
  si sovrappongono, l’app li segnala in rosso sulla pianta e in **Elenco**.
  Puoi salvare la bozza e correggerli prima di pubblicare.
- Seleziona una parete per usare **Porta**, **Finestra** o **⋮ → Aggiungi arredo**.
  Le pareti in senso orario sono Alto (W1), Destra (W2), Basso (W3) e Sinistra (W4).
  Le porte sono verdi e le finestre azzurre. La porta parte da 90 cm e la finestra
  da 120 cm, ridotti alla lunghezza della parete per le finestre più strette.
  L’app sceglie lo spazio libero
  più vicino al centro in pianta, oppure al tocco in 3D. Verifica sempre le misure.
- **Aggiungi → Arredo** apre un catalogo di 40 tipi. Parte dal gruppo **Aula**. La ricerca
  trova anche oggetti nelle categorie **Ufficio**, **Casa** e **Servizi**.
  Senza parete selezionata l'arredo parte dal centro, tranne i pannelli sospesi.
  Su una parete selezionata parte dal centro della parete. Scegli **Applica**.
- Tocchi ripetuti sullo stesso punto selezionano gli arredi sovrapposti uno per volta.
  Il trascinamento muove quello selezionato. Per orientare una fila, ruota prima
  un banco con **⋮ → Ruota di 90°**, poi in **Misure** spunta **Applica la stessa rotazione agli altri arredi dello stesso tipo**.
  Il numero tra parentesi indica quanti altri elementi cambieranno in tutta la stanza.
  Controlla gli ingombri vicino alle pareti. **Annulla** ripristina il gruppo in un solo passo.
- Tocca prima un elemento e poi trascinalo. Le aperture scorrono sulle pareti.
  Gli arredi possono stare anche al centro. Il trascinamento aggancia il bordo
  entro 8 cm e gli assi degli arredi simili entro 5 cm. La linea bianca indica il retro.
  **Misure** permette di impostare il centro X e Y dall'angolo in alto a sinistra,
  oltre a tipo, larghezza, profondità e altezza.
- **⋮ → Ruota di 90°** ruota intorno al centro, spostandolo se necessario per rientrare
  nella pianta. **Duplica** cerca spazio lungo la fila lasciando 10 cm di distanza,
  poi seleziona la copia. **⋮ → Elimina** rimuove l'elemento.
- Con **Sposta** puoi trascinare da qualsiasi punto della pianta. **Fine** conferma lo spostamento e riporta alla vista di partenza. Con **⋮ → Seleziona più elementi** tocca gli elementi, controlla il conteggio e conferma **Elimina**.
- **Annulla** ripristina fino a 24 modifiche nella sessione corrente. Un trascinamento
  conta come una modifica. **Doppioni** propone arredi dello stesso tipo con punteggio
  positivo e almeno l’80% di sovrapposizione rispetto all’ingombro più piccolo.
  L’app suggerisce il punteggio maggiore e, a parità, il primo ID in ordine
  lessicografico. Esamina le coppie o usa **Seleziona tutti i suggerimenti**,
  controlla le rimozioni e scegli **Applica**. **Ripristina doppioni** recupera
  gli arredi rimossi in questo modo finché resti nell’editor.
- **Dettagli** mostra lo stato e, se disponibile, la telemetria Edge con conteggi,
  byte del multipart e del JSON Cloud, tempi di decodifica, inferenza, fusione
  e tentativo di sincronizzazione. Quest’ultimo riguarda la richiesta iniziale.

Vision stima posizione e larghezza degli arredi. Profondità e altezza iniziali
sono convenzionali. Le posizioni automatiche sono da verificare. Una base nascosta o un’inclinazione
poco affidabile possono portare a una proiezione sulla parete. Gli arredi manuali hanno `confidence` pari a zero. App e API ammettono
una sporgenza fino a 1 mm più un margine numerico di `1e-9` m per lato.

**Salva** conserva la bozza in Room e lascia aperto l’editor. Le aperture
mantengono gli avvisi di verifica e lo stato di conferma. **Annulla** funziona
anche dopo il salvataggio. Se esci con modifiche in sospeso, puoi scegliere
**Salva ed esci**, **Esci senza salvare** o **Annulla**. Salva prima di lasciare
l’app in background, perché il sistema può chiudere il processo.

Con una proposta in attesa del Cloud, **Aggiorna stato** salva le modifiche
e verifica la sincronizzazione nell’editor. In caso di conflitto **Ricarica dal
Cloud** conserva la bozza e verifica la versione remota. **Pubblica** richiede
una pianta valida e sincronizzata. **Pubblica** salva prima la bozza e
conferma le aperture nella copia inviata. Se l’invio fallisce, l’editor mostra
l’errore e conserva la bozza locale. La versione 1 blocca la modifica di geometria e arredi anche
per l’autore. Le proposte degli altri membri sono in sola lettura. Se un’altra pubblicazione precede la tua, usa **Confronta bozza locale**
sulla stanza pubblicata.

## Gestire le stanze e provare i collegamenti

In **Edifici** la scheda aspetta i dati locali prima di mostrare la pianta o il numero di membri. Un indicatore segnala il caricamento. La miniatura viene disegnata in background e riutilizzata finché dati, account e server restano gli stessi.

Apri **⋯** accanto al nome dell’edificio per **Collega stanze**, **Scansioni salvate**, **Aggiorna dal Cloud** e **Prestazioni**. Le scansioni e le prove qui riguardano il solo edificio. Con almeno cinque stanze trovi **Cerca stanza** in fondo all’elenco. Il **Cestino** compare lì se hai stanze da ripristinare. Gli avvisi sugli edifici sono nelle impostazioni del profilo.

Le stanze collegate sono raggruppate in cima all’elenco. Una linea blu continua distingue ogni gruppo, a partire dalla stanza con l’ingresso di casa. La ricerca conserva la linea anche se mostra un solo risultato del gruppo. **Riprendi bozza 2D** apre le modifiche locali. Per vedere quali porte comunicano, tocca **↔** sulla pianta.

Tocca una riga o un’etichetta sulla pianta. La stanza selezionata ha un contorno blu e il nome su fondo nero. Apri **Misure** per le dimensioni, **Collegamenti** per lavorare sulla pianta condivisa o **Esplora in 3D** per vedere la stanza pubblicata. Il selettore **3D** nella scheda della stanza apre la stessa vista di **Esplora in 3D**. Se sei ancora nell’elenco, **3D** mostra tutto l’edificio.

Nella vista della stanza usa **Pianta** per aprire il 2D, **Arredi** per l’elenco filtrato o **Aperture** per selezionare una porta o finestra. La misura in nero si riferisce all’apertura blu. **Fine** toglie la selezione.

- Nelle stanze pubblicate e nelle proposte altrui, **Porta** e **Finestra** passano all’elemento successivo di quel tipo. **Misure** mostra larghezza, posizione e parete. La geometria resta in sola lettura.
- Nelle tue proposte, **Modifica stanza** apre l’editor. **Porta** e **Finestra** cambiano il tipo di apertura. Se non ci sono aperture, scegli la parete su cui aggiungerne una. Scorri il pannello per spostare l’apertura o aprire il menu accanto a **Sposta**. Puoi annullare una modifica con la freccia curva.

Se sei l’autore, tocca **⋯** accanto al nome nella scheda della stanza. Le acquisizioni con lo stesso nome restano distinte.

- **Rinomina** salva il nome della proposta sul telefono. Per condividerlo, apri la stanza e scegli **Pubblica**. Per una stanza già confermata, la rinomina aggiorna subito il nome condiviso e mantiene i collegamenti.
- **Sposta nel cestino** richiede conferma. Se la stanza è l’unica della pianta salvata, l’app avvisa che la svuoterà per tutti. Se è collegata, scollegala prima e salva la nuova pianta. **Cestino → Ripristina** recupera la stanza nell’elenco e lascia intatta la pianta corrente. Le copie private delle acquisizioni restano separate.
### Unire due stanze

1. Apri **Planimetria 2D** o **Riprendi bozza 2D**. Se la pianta è vuota, scegli la prima stanza pubblicata. Quando c’è una sola stanza, puoi sostituirla da **⋮ → Cambia stanza iniziale**.
2. Tocca il **+** sulla porta che comunica con l’altra stanza. La selezione diventa blu. La scheda indica stanza, porta, posizione sulla pianta e larghezza. Puoi usare due dita per ingrandire o scegliere **⋮ → Elenco porte**.
3. Scegli la stanza da collegare e tocca la stessa apertura vista dall’altro lato. Per unire le due porte la differenza di larghezza deve essere al massimo di 2 cm. Verifica la rotazione in **Verifica allineamento**. **Collega stanze** crea una bozza locale.
4. Tocca la spunta su un collegamento per leggere i due nomi e gli identificativi delle porte. **Salva planimetria** condivide le modifiche con i membri dell’edificio.

### Ingresso e pareti

- Per la porta esterna tocca il segnaposto e scegli **Imposta come ingresso**. Compare una casetta. Questa porta può avere qualunque larghezza valida e resta riservata all’ingresso. Per spostare l’indicazione usa **⋮ → Ingresso di casa**, poi tocca la nuova porta.
- Se vedi uno scalino, scegli **⋮ → Allinea pareti**. Usa **Ripristina** per rivedere la posizione iniziale. **Applica allineamento** sposta insieme la stanza e quelle collegate a valle. L’app corregge la posizione della porta nella sola pianta di insieme. Il rilievo della singola stanza resta invariato.
- La proposta è disponibile per scarti fino a 50 cm se non crea sovrapposizioni e la porta resta sulla parete. Usa **Ripristina posizione** per annullare una correzione. Condividi il risultato con **Salva planimetria**.
- In **⋮** trovi anche **Annulla ultimo collegamento**, **Scollega stanza** e **Ripristina ultima versione** quando disponibili. Scollega prima le stanze alle estremità. Ripristinare la versione condivisa elimina le modifiche locali dopo conferma.

Le quote esterne indicano l’ingombro complessivo. L’area somma le stanze. La vista 3D usa le stesse correzioni della pianta 2D. [Esempio illustrato](../docs/ux-guided.md).

## Copie private per le prove

Prima di **Avvia video senza audio** puoi abilitare **Conserva foto e dati dei sensori**. La scelta vale per quel giro. La copia contiene i JPEG, il manifest e `sensors.csv` con timestamp monotoni in ns, vettore di rotazione, giroscopio e accelerometro se disponibili, pose e nitidezza dei fotogrammi scelti. Le righe `sensor_offset_ns` riportano le correzioni applicate nella colonna `x` in ns. Le righe `frame_deg` usano il tempo del fotogramma, le righe `held_frame_deg` quello della consegna durante una pausa. La misura di chiusura successiva aggiorna il manifest. Il log resta fuori dal multipart e dalla nuova bozza di replay. Se non selezioni la casella, puoi comunque archiviare le foto dopo la ripresa.

A 8/8 o 16/16 foto, prima dell'invio ordinario, scegli **Conserva una copia per le prove** e
**Salva copia** per quella specifica acquisizione. Il salvataggio è facoltativo.
L'archivio privato dell'app è separato per modalità, utente, servizio ed edificio
e resta fuori dal backup Android. La ricezione della proposta elimina la bozza
fotografica di lavoro. Una copia volontaria rimane fino a **Elimina copia** o
alla cancellazione dei dati dell'app. Il logout conserva le copie. Prima di
abbandonare un edificio o cambiare servizio, elimina quelle che non servono
più. Per accedervi in seguito occorre tornare nello stesso contesto.

- **⋯ → Scansioni salvate → ⋮ → Crea bozza** mantiene le immagini e le pose ma
  assegna un nuovo identificativo. Il successivo invio genera un'altra proposta v0.
  Usa questa opzione solo se vuoi una seconda stanza nello stesso edificio.
- Per un confronto puramente locale sul Mac apri **Copie private per le prove**,
  prendi il codice di otto caratteri, collega il dispositivo debug via ADB e,
  dalla radice del progetto, esegui il comando sostituendo il codice di esempio.

```sh
python3 scripts/export-capture.py 0123abcd
```

Con più dispositivi aggiungi `-s SERIALE_ADB`. Lo script legge esclusivamente
una copia già archiviata e salva gli 8 o 16 JPEG con `metadata.json` e l’eventuale `sensors.csv` in
`~/Library/Application Support/RoomLego/captures/<uuid>/`. Rifiuta un codice
ambiguo, copie incomplete o una destinazione già esistente. Nessun upload.
La cancellazione sul telefono lascia intatta la copia sul Mac. Rimuovi anche
quella al termine delle prove. Il [replay verso il Cloud](../benchmarks/README.md)
richiede consenso separato per immagini senza persone.

## Benchmark Lab

Apri **Edifici → Prestazioni** oppure **⋯ → Prestazioni** in un edificio. Il laboratorio
usa il servizio Vision dedicato, configurabile in **Impostazioni → Connessioni → Configura server**. In debug con utenza
demo il valore iniziale è `http://127.0.0.1:8001`. Edge e Vision devono avere
`ROOMLEGO_BENCHMARK=1`, con `DEPLOY_MODE=edge` e `DEPLOY_MODE=cloud` rispettivamente.
Per i servizi locali serve anche la modalità demo. Il comando di inoltro della
porta 8001 serve solo per il laboratorio.

1. In debug demo puoi scegliere **8 immagini sintetiche**, generate in una cartella
   temporanea senza creare una stanza. Le immagini da 1280 × 1600 px hanno testo
   e cerchi, senza rettangoli decorativi. Puoi anche selezionare una bozza completa da 8 foto, inclusi i video della 0.12. I video da 16 fotogrammi sono esclusi da tutte le prove Edge e Cloud.
   Per una scansione privata, apri il laboratorio **prima dell’upload ordinario**.
2. Scegli la rete effettiva (**Wi-Fi**, **Hotspot** o **Altra**) e una o cinque
   serie. La rete è dichiarata da chi esegue il test. Il dialogo indica entrambi i destinatari e il numero
   di invii. Per foto private conferma che sono senza persone e autorizza
   esplicitamente l’invio a entrambi i server. Solo **Invia e misura** avvia la serie.
3. Ogni serie usa gli stessi originali per Edge e Cloud Vision e li ridimensiona
   sul telefono con OpenCV (`INTER_AREA`, lato lungo massimo 960 px, JPEG 85).
   L'ordine ruota fra le serie. La prova ridotta include lettura, riduzione e ricodifica in `resize_ms`.
   La bozza originale rimane intatta. I file temporanei vengono rimossi a fine serie.
4. **Esporta tutte le misure · CSV** apre il selettore di destinazione Android.
   Il file privato `files/benchmark-<hash>.csv` raccoglie progressivamente le righe
   della modalità, dell’utente e dell’URL Cloud correnti. Per identificare le condizioni
   di rete e il deployment, esporta e annota il contesto di ogni sessione.

La scheda **Tempi mediani** sintetizza l’ultima serie di invii per destinazione usando solo i tempi validi delle risposte HTTP 200. I tentativi falliti restano visibili nel dettaglio e nel CSV.

Ogni misura apre una nuova connessione per includere lo stesso tipo di costo
in tutti e tre i percorsi. Un invio fallito resta nel CSV senza ritrasmissione
automatica. [Esempio su Cloud Run](../benchmarks/results/android-cloud/README.md).

Un avvio del laboratorio genera un nuovo `session_id`. Il CSV riporta anche
`captured_at_utc`, `app_version`, `network`, `deployment` e `auth_ms` per la
verifica del token e dell'edificio sul server. L'app rileva Cloud Run dal
dominio HTTPS del servizio Vision, la demo usa `local` e le altre destinazioni
restano `unknown`. La scelta **Altra** lascia la rete vuota. Prima della prima
misura il telefono calcola `capture_sha256` su pose, dimensioni e foto
originali, senza nome stanza, ID utente o edificio. Al primo nuovo test i campi
aggiunti restano vuoti sulle righe storiche. Conserva l'export in privato.

Ogni richiesta usa `POST /v1/reconstruct`, header `X-RoomLego-Benchmark: 1`,
multipart fino a 20 MiB e un nuovo UUID `run_id` come `request_id`. Il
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
e resta vuoto per Edge. Lo zero storico indica una misura assente. I dati escludono header,
TLS, traffico di autenticazione e ritrasmissioni. `first_inference` segnala
la prima inferenza del processo, separatamente dalla latenza di avvio.

## Acquisizione reale

### Video guidato

La nuova scansione si apre in modalità continua. Tieni il telefono verticale e inquadra la prima parete. Scegli **Avvia video senza audio**, aspetta da fermo che compaia **1/16** e ruota lentamente verso destra tenendo l’obiettivo sopra lo stesso punto del pavimento. Mantieni altezza e inclinazione e segui il contatore e la barra di avanzamento. Punta a circa 35 secondi per giro. Sopra 10°/s il punteggio diminuisce. Oltre 25°/s il telefono scarta i candidati e invita a rallentare. Se superi un obiettivo senza immagini utilizzabili, torna indietro seguendo i gradi sullo schermo. Alla fine completa il controllo di chiusura. Con una parete uniforme o poca luce puoi annullare la ripresa e scegliere **Passa alle 8 foto manuali**.

Se leggi **Pochi dettagli**, mantieni l’inquadratura per circa un secondo. La seconda barra mostra la pausa necessaria per quello scatto. Quando il contatore avanza segui la direzione indicata. Se il telefono segnala che l’immagine è troppo scura o chiara, controlla la lente e l’illuminazione.

Se compare **Con pause**, ruota nel verso indicato e fermati su ciascun obiettivo finché il contatore avanza. Punta a un dettaglio illuminato. La guida cambia automaticamente quando l’app riceve orientamenti recenti ma per 1,2 s non riesce ad associare i fotogrammi. Richiede almeno 420 ms di stabilità, variazioni entro 1,5° sui tre assi e direzione entro 3° dal bersaglio. Senza letture recenti la ripresa può ancora interrompersi. Vedi le [prove di sincronizzazione](../benchmarks/results/vision-13/phone-132.md).

CameraX ImageAnalysis richiede 1280 × 960 con fallback. Il telefono usa il timestamp del frame e interpola le pose vicine. Valuta il dettaglio sulla luminanza ed esclude frame senza posa, con rollio oltre 8°, variazione di inclinazione oltre 8° o direzione fuori dalla finestra di ±5°. Durante la rotazione richiede varianza del Laplaciano almeno 80 e preferisce i fotogrammi vicini alla direzione richiesta. Un fotogramma valido può essere confermato anche restando fermi per 450 ms. Con pochi dettagli, dopo 900 ms sullo stesso bersaglio, conserva il fotogramma migliore della seconda metà della pausa. Vedi le [prove su pareti uniformi](../benchmarks/results/vision-13/walls-133.md). Il giro scade dopo 90 secondi. Nessun MP4 o audio viene registrato. La prima immagine scelta fissa l’origine. Le 16 direzioni nominali vanno da 0° a 337,5° con passo 22,5° e campo visivo sovrapposto. Solo a giro completo i 16 JPEG entrano nella bozza. Il manifest locale conserva per ogni frame il bersaglio in `target_deg`, la posa effettiva e il tempo `elapsed_ns` in nanosecondi, stimato alla consegna nelle pause. La misura di chiusura confronta la prima vista con quella a fine giro. La ripresa interrotta riparte dall’inizio. Il sensore stima la rotazione, mentre altezza e dimensioni restano misure manuali.

Dopo l’invio apri **Verifica**. Il pulsante **Foto · possibili arredi fuori stanza** apre una lista con selezione inizialmente vuota. Se le foto sono disponibili, controlla il riquadro di ogni oggetto. Anche misure imprecise della stanza possono spostare un oggetto oltre il perimetro. Spunta soltanto le proposte da escludere.

Scegli **Verifica → Controlla i bordi** per verificare gli arredi che compaiono solo in un ritaglio laterale. Se hai conservato le immagini, la foto evidenzia il riquadro di origine. Seleziona eventuali errori prima di toccare **Escludi**. **Annulla** ripristina l’intera selezione.

### Otto foto manuali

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
   o **Indietro** conserva la bozza. Da **Controlla il giro** tocca **Invia all’Edge** per
   avviare l’upload.

Lo scarto di chiusura è la distanza angolare minima dalla direzione iniziale
e può includere un errore di riallineamento manuale. L’app segnala valori
superiori a 5° e lascia all’utente la scelta di ripetere l’acquisizione.
Dopo una ripresa, il riferimento è la posa scelta con **Allinea e continua**.
Lo scarto copre solo il tratto successivo. Room e il manifest privato
`metadata.json` registrano `closure_deg` e `closure_partial` fino all'invio
o all'eliminazione. Il multipart di Android e il replay omettono questi campi.
Se chiudi l’app prima della misura, ritrovi la bozza
completa pronta per l’invio.

Per continuare una scansione interrotta, apri lo stesso edificio con lo stesso
account, modalità e URL Cloud. In **Bozze locali** scegli **Riprendi** su una
bozza reale con 1–7 foto, anche dalla 0.6. L’app verifica i dati della bozza,
gli indici e i JPEG locali. Torna nello stesso punto e confronta la prima foto
con la diretta. Quando le inquadrature coincidono, tocca **Allinea e continua**.
La posa attuale diventa lo zero della guida senza aggiungere uno scatto. Con
due foto salvate, la guida riparte dalla foto 3/8 a 90°.

### Calibrazione facoltativa

In **Aggiungi stanza** inserisci larghezza e profondità in metri. Con le impostazioni
standard parti dal centro, con la lente a circa 1,45 m da terra e il telefono
vicino al corpo. Per una prova misurata scegli **Regola posizione e altezza**.

1. Misura da terra fino all’obiettivo posteriore e mantieni quella quota per tutto il giro.
2. Scegli **Al centro** oppure **Altro punto**. Guarda la parete frontale W1, tocca sulla pianta il punto in cui ruoterai e correggi le distanze da sinistra (W4) e dal fronte (W1).
3. Il **Raggio** è la distanza orizzontale dall’asse di rotazione del corpo alla lente. Lasciandolo vuoto si assume zero.
4. Attiva **Aula** solo con file rivolte verso W1. Con **+ Banco campione** e **+ Sedia campione** puoi inserire larghezza, profondità e altezza di un esemplare per tipo. Misura la sedia fino alla sommità dello schienale. In una stanza di casa lascia disattivata **Aula**.

Tutte le misure sono in metri. La bozza conserva la calibrazione per la ripresa,
il nuovo invio e l’eventuale copia privata. Le proposte già salvate restano invariate.
Per confrontare le stesse foto scegli **Conserva una copia per le prove → Salva copia** prima dell’invio.

Usa il formato ritratto e punta perpendicolarmente a W1, la lavagna in aula. Dal
secondo scatto la guida consiglia di fermarti entro 3° dal bersaglio. Se il
telefono pende di lato, raddrizzalo prima di regolare l’inclinazione verso
il basso. La stima tiene conto della lente, del ritaglio e del lato più corto
della stanza. Cerca di vedere sia i piedi dei mobili sia la parte superiore
delle porte. Questi suggerimenti non bloccano lo scatto.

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
Firebase dell’utente autenticato. Gli indirizzi si modificano in **Impostazioni → Connessioni → Configura server** senza ricompilare.

- `POST /v1/reconstruct` invia `metadata` come stringa JSON in modalità `assisted`
  e una parte binaria `files` per JPEG. Il limite di 20 MiB include l’intero multipart.
  La UI richiede 8 foto manuali o 16 fotogrammi video. Il costruttore accetta da 6 a 8 oppure 16.
  Per i video la dimensione totale deve essere strettamente inferiore a 20 MiB.
  L’app riduce i singoli JPEG che superano la quota prevista e controlla il corpo completo prima di salvare.
  Il multipart usa gli indici consecutivi 0–15 e le pose misurate. I tempi e i bersagli restano locali.
  Per la ricostruzione video sull’Edge compatibile con 16 immagini il client attende fino a 300 s in lettura, 60 s in scrittura e 310 s per la chiamata completa.
- Alla ricevuta valida, Room salva la proposta e rimuove la bozza nella stessa
  transazione. L’app elimina poi i file locali. Con `PENDING_SYNC` l’Edge gestisce
  la consegna al Cloud. L’app aggiorna lo stato leggendo l’edificio.
- `GET /v1/buildings` e `GET /v1/buildings/{b}` leggono edifici, stanze e layout.
  `POST /v1/buildings/{b}/rooms/{r}/confirm` invia la stanza con `base_version`.
  `PUT /v1/buildings/{b}/layout` invia il layout con `base_layout_version`.

Con Firebase configurato, l’app osserva in sola lettura `buildings/{b}` e
`buildings/{b}/rooms` mentre l’edificio è aperto. I dati confermati dal server
segnalano nuove versioni del layout e nuove stanze o versioni degli altri membri.
Il primo confronto usa la cache locale, anche per gli aggiornamenti avvenuti
ad app chiusa. Per l’autore, anche la prima lettura dal server può segnalare che una proposta
locale `PENDING_SYNC` è arrivata nel Cloud. Il confronto usa edificio, autore,
ID della stanza e ID della richiesta. **Attiva notifiche** abilita anche la
notifica locale, con permesso Android 13+. Gli avvisi successivi hanno notifiche
distinte. Se un listener si interrompe, l’app mostra un avviso. Aggiorna
l’edificio e riaprilo per riattivare l’ascolto.

Per verificare il flusso offline in demo, lascia l’Edge raggiungibile e ferma
l’API prima dell’invio. Salva le correzioni dell’autore, chiudi e riapri l’app
e verifica la proposta in attesa. Riavvia l’API e attendi il retry dell’Edge.
Con Firebase, avvia la prova subito dopo un accesso e una verifica dei membri
riusciti. Il token del telefono e la verifica dei membri sull’Edge hanno
una validità di circa un’ora ciascuno, calcolata dall’ultimo rinnovo. Anche
i certificati per verificare il token devono essere disponibili sull’Edge.
Un riavvio dell’Edge durante l’interruzione può impedire la verifica. In caso
di errore di accesso o rete ripristina Internet e riprova prima di uscire
dall’account.
Alla riconnessione scegli **Aggiorna stato** nell’editor o **Aggiorna** nell’edificio. L’app rilegge l’API e conserva le correzioni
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
