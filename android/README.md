# RoomLego · Android

L’app `it.roomlego` (Android 8+, API 26) usa CameraX, la rotazione relativa MEMS e OpenCV.
La pianta assistita parte da dimensioni inserite dall’utente. L’app invia i JPEG solo all’Edge.
Il Cloud riceve proposte, modifiche e layout in JSON. La demo sintetica funziona anche senza fotocamera.

## Build e test

Da `android/` su macOS con JDK 21, piattaforma Android 35 e Build Tools 35.0.0

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug testDebugUnitTest lintDebug compileReleaseKotlin
```

Il wrapper Gradle 8.11.1 verifica il checksum della distribuzione. Al primo avvio
scarica Gradle e le dipendenze. L’APK è in `app/build/outputs/apk/debug/app-debug.apk`.
I report sono in `app/build/reports/tests/testDebugUnitTest/index.html` e
`app/build/reports/lint-results-debug.html`. I test JVM usano un server HTTP locale
temporaneo e file di prova. Per la verifica di fotocamera, sensori e OpenCV serve un dispositivo.

## Demo locale con due utenti

Avvia Edge e API Cloud in modalità demo. Su USB, con il telefono autorizzato, inoltra
le porte dal Mac. Questi comandi sono per chi esegue la demo.

```sh
adb reverse tcp:8000 tcp:8000
adb reverse tcp:8080 tcp:8080
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

1. In debug scegli **Luca**. In **Server** trovi `http://127.0.0.1:8000` per Edge e
   `http://127.0.0.1:8080` per Cloud. Su Wi-Fi inserisci gli indirizzi LAN completi
   con porta, salva e verifica la connessione. La verifica interroga `GET /health`.
2. Apri **Casa demo** (`bldg_casa_demo`), scegli **Nuova stanza** e inserisci
   un nome, per esempio Studio. Tocca **Prova con 8 immagini di test**.
   L’app genera otto JPEG etichettati con angoli da 0° a 315° ogni 45° e
   dimensioni predefinite 4 × 3 m se lasci i campi vuoti. Il nome inizia con
   `TEST ·`. La posa sintetica è deterministica e ogni acquisizione ha un nuovo UUID.
3. Tocca **Invia all’Edge** sulla bozza. Questo gesto avvia l’upload per entrambe
   le modalità di acquisizione. Se l’Edge è offline, riapri la bozza e ritenta
   con lo stesso UUID. Se la proposta è in attesa del Cloud, salva le modifiche
   locali e usa **Aggiorna e sincronizza** nell’edificio quando torna la rete.
4. Nell’editor verifica le quote. Aggiungi una porta su W2, centro 1,5 m e larghezza
   0,9 m. Tocca **Conferma e pubblica v1**. Solo l’autore può pubblicare.
5. Torna a **Edifici**, scegli **Cambia account** e accedi come **Giovanni**.
   Ripeti con una seconda stanza e una porta su W4 di uguali misure.
   Aggiorna l’edificio per leggere le stanze pubblicate.
6. In **Assembla in 2D** scegli la prima stanza, la sua porta e la porta dell’altra
   stanza. La tela supporta zoom e trascinamento a due dita. Verifica area e collegamenti,
   poi salva. In caso di conflitto 409, **Ricarica dal Cloud** sostituisce la bozza
   di layout con la versione remota. Ripeti le modifiche su quella versione.
7. L’utente **Outsider** permette di verificare l’isolamento. Usa **Aggiorna dal Cloud**
   per leggere gli edifici a cui ha accesso.

Le bozze e la cache Room sono indicizzate per modalità, utente e URL Cloud.
Cambiando indirizzo Cloud si passa a una cache diversa. Il layout in modifica
resta in memoria fino al salvataggio. Gli aggiornamenti sono manuali.

## Acquisizione reale

1. Inserisci il nome, la larghezza e la profondità misurate in metri. Puoi usare la virgola o il punto.
2. Apri la fotocamera e autorizzala. Dal centro della stanza, tieni il telefono verticale.
   Inquadra la prima parete e scatta. La direzione del primo JPEG fissa lo zero.
3. Ruota sul posto verso destra. Per ogni obiettivo da 45° a 315°, fermati e scatta
   quando la guida indica di mantenere la posizione. La tolleranza visiva è ±5°.
   Lo scatto è manuale e registra l’angolo misurato anche fuori tolleranza.
4. OpenCV misura la varianza del Laplaciano in scala di grigi. Sotto 80 l’app chiede
   di ripetere lo scatto. La soglia iniziale va calibrata su foto reali. Il campo
   visivo orizzontale è stimato da sensore, focale e ritaglio, con fallback a 60°.
5. Dopo l’ottavo scatto trovi la bozza nell’edificio. Una sessione interrotta
   conserva le foto parziali. Per riprendere la scansione inizia una nuova sessione.

Ogni acquisizione crea `files/bursts/<UUID>/` con `f0.jpg` … `f7.jpg` e
`metadata.json`. Il manifest si aggiorna dopo ogni salvataggio. L’app normalizza
l’orientamento EXIF. `azimuth_deg` è l’angolo relativo effettivo in [0°, 360°),
crescente in senso orario. `pitch_deg` è positivo verso l’alto. `roll_deg` misura
l’inclinazione laterale del telefono. `pose_source` indica il campione all’inizio
della cattura CameraX o alla pressione del pulsante. La posa può derivare durante il giro.

## API e autenticazione

La build debug offre tre identità con token `demo-luca`, `demo-giovanni` e
`demo-outsider`. La build release richiede Firebase Auth e HTTPS per entrambi i server.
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

Le pareti W1–W4 seguono il perimetro in senso orario dall’alto. L’offset è il
centro dell’apertura misurato dall’inizio della parete. Lo snap allinea i centri
con normali opposte e rotazioni di 90°. Accetta una differenza di larghezza
fino a 2 cm. Rifiuta intersezioni superiori a 1 mm su entrambi gli assi.
Il grafo conta le stanze raggiungibili dalla prima stanza inserita.

## Recupero via ADB

Per conservare i JPEG per il replay, esportali **prima dell’invio** dalla build debug.

```sh
adb shell run-as it.roomlego ls files/bursts
mkdir -p ../benchmarks/raw_photos
adb exec-out run-as it.roomlego tar -C files -cf - bursts > ../benchmarks/raw_photos/bursts.tar
tar -xf ../benchmarks/raw_photos/bursts.tar -C ../benchmarks/raw_photos
```

L’archivio contiene tutte le sessioni ancora locali, anche quelle parziali.
Per il replay reale scegli una cartella con otto voci in `frames` e verifica
che ogni `filename` corrisponda a un JPEG della dimensione indicata in `bytes`.
Escludi gli esempi con `synthetic: true` e i nomi con prefisso `TEST ·`.
