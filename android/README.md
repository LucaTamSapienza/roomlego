# RoomLego · Acquisizione locale (Fase 0)

L’app debug `it.roomlego` usa CameraX e il sensore `TYPE_GAME_ROTATION_VECTOR`.
Richiede Android 8.0 o successivo, una fotocamera posteriore e il sensore di rotazione.
Le foto restano nella memoria privata dell’app. L’app non richiede accesso a Internet.

## Build e test

Da `android/` su macOS, con JDK 21, piattaforma Android 35 e Build Tools 35.0.0 già disponibili

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew assembleDebug testDebugUnitTest
```

Il wrapper Gradle 8.11.1 verifica il checksum della distribuzione. Al primo avvio
scarica Gradle e le dipendenze. L’APK è in `app/build/outputs/apk/debug/app-debug.apk`
e il report dei test JVM in `app/build/reports/tests/testDebugUnitTest/index.html`.

## Acquisizione

1. Inserisci il nome, la larghezza e la profondità misurate in metri. Puoi usare la virgola o il punto.
2. Apri la fotocamera e autorizzala. Dal centro della stanza, tieni il telefono verticale.
   Inquadra la prima parete e scatta. La direzione del primo JPEG fissa lo zero.
3. Ruota sul posto verso destra. Per ogni obiettivo da 45° a 315°, fermati e scatta
   quando la guida indica di mantenere la posizione. La tolleranza visiva è ±5°.
   Lo scatto è manuale e registra l’angolo misurato anche fuori tolleranza.
4. Dopo l’ottavo scatto, annota l’ID della cartella. Ripeti per la seconda stanza.

Ogni acquisizione crea `files/bursts/<UUID>/` con `f0.jpg` … `f7.jpg` e
`metadata.json`. Il manifest si aggiorna dopo ogni salvataggio. Se interrompi
la sessione, puoi recuperare le foto già registrate. Una nuova sessione ha un nuovo ID.

`request_id` coincide con l’UUID. Il manifest contiene `room_name`,
`declared_dimensions_m` e `frames` in ordine di scatto. Per ogni foto,
`target_deg` è l’obiettivo e `azimuth_deg` è l’angolo relativo effettivo in
[0°, 360°), crescente in senso orario. `pitch_deg` è positivo verso l’alto.
`roll_deg` misura l’inclinazione laterale del telefono. `pose_source` indica
il campione disponibile all’inizio della cattura CameraX (`capture_start`)
o alla pressione del pulsante (`tap`). La posa è una stima e può derivare
durante il giro. Per leggere le immagini considera l’orientamento EXIF del JPEG.

## Recupero via ADB

Con la build debug installata, il telefono autorizzato e `adb` nel PATH,
esegui sul Mac dopo la fine della cattura

```sh
adb shell run-as it.roomlego ls files/bursts
mkdir -p ../benchmarks/raw_photos
adb exec-out run-as it.roomlego tar -C files -cf - bursts > ../benchmarks/raw_photos/bursts.tar
tar -xf ../benchmarks/raw_photos/bursts.tar -C ../benchmarks/raw_photos
```

L’archivio contiene tutte le sessioni, anche quelle parziali. Per il replay
scegli una cartella con 8 voci in `frames` e verifica che ogni `filename`
corrisponda a un JPEG della dimensione indicata in `bytes`. Il manifest è
locale e il contratto di invio all’Edge sarà definito in Fase 1.
