# RoomLego 0.13.3 · Acquisizione davanti a una parete uniforme

## Riproduzione

Segnalazione del 31 dicembre 2026 sulla build 16. Il contatore rimaneva fermo per circa un minuto davanti a una parete, con un messaggio che consigliava di cercare dettagli illuminati. Il telefono non aveva conservato le misure di quell'istante. Il messaggio era generico e da solo non dimostra un problema di luce.

Due test di regressione eseguiti prima della modifica hanno riprodotto il blocco a 0/16. Con il telefono immobile e varianza nulla, 1.500 campioni a distanza di 40 ms non producevano un candidato. Anche con varianza 125 e posa corretta, un secondo di attesa lasciava il contatore a zero. Il selettore aspettava il superamento del bersaglio prima di confermare la prima immagine.

Come controllo di plausibilità abbiamo ridimensionato in locale le 24 foto manuali disponibili a 960 × 1280 con interpolazione per area. Sul grigio, campionando il Laplaciano ogni tre pixel, 5 immagini su 24 erano sotto la soglia 80. Minimi delle tre sequenze pari a 43,69, 65,35 e 64,52. JPEG ridimensionati e luminanza di CameraX possono dare valori diversi. Il confronto non ricostruisce il tentativo interrotto.

## Regola nella build 17

- Durante la rotazione il selettore continua a privilegiare il dettaglio e la vicinanza al bersaglio. Un'immagine con varianza almeno 80 può adesso essere confermata anche dopo una sosta di 450 ms in modalità continua.
- Con pochi dettagli la seconda barra misura una pausa di 900 ms. Si conserva il campione con varianza maggiore nella seconda metà della pausa. Variazioni oltre 1,5° su un asse rispetto all'inizio della sosta, più di 250 ms senza campioni, cambio di modalità o perdita dei requisiti azzerano la pausa. In modalità **Con pause** il controllo di stabilità del sensore precede questa misura.
- Il controllo della luce è separato. Se almeno il 96% dei campioni di luminanza è pari o inferiore a 24, oppure pari o superiore a 233, l'app invita a correggere l'esposizione. Le soglie sono euristiche. Una parete senza texture e un'immagine fuori fuoco possono avere varianze simili. Una pausa riduce il mosso ma non garantisce la messa a fuoco.
- Il log Android segnala indice e motivo dell'attesa dopo tre secondi senza avanzamento, poi ogni cinque secondi. Nessun pixel, angolo o identificativo della stanza viene aggiunto al log. Nessuna modifica al contratto di invio, al modello Edge o agli scatti manuali.

## Risultati

| Prova | Risultato |
|---|---|
| [Regressioni e casi limite](../../../android/app/src/test/java/it/roomlego/WallCaptureTest.kt) | Sei test superati. Un minuto senza ruotare conferma una sola direzione. Il giro su pareti uniformi con sincronizzazione assente produce sedici pose. Rotazione, posa instabile, interruzione e fotogrammi quasi neri o saturi sono coperti |
| JVM e lint | 121 test superati per variante, debug e release. Zero errori lint e 22 avvisi per variante |
| Android 9 sul Huawei e Android 15 emulato | 20 test JUnit superati su ciascun runtime con ingressi sintetici, senza aprire fotocamera o sensori. D8 dei Build Tools 35.0.0 segnala avvisi sui metadati Kotlin 2.1 durante la conversione della suite separata |
| CameraX su emulatore Android 15 | La prima immagine ha fatto avanzare il contatore a 1/16 prima della rotazione. Dopo una prima rotazione di 34,55 s il contatore era a 14/16. Un secondo tratto di 5,1 s ha completato il giro. Intervallo di 52,58 s fra le immagini estreme, incluse le pause. Scarto angolare massimo rispetto ai bersagli di 0,93° sulle pose simulate. Varianza minima 361,41 |
| Invio demo su loopback | Controllo di chiusura saltato. HTTP 200 da Edge, proposta sincronizzata con cinque arredi simulati tramite [fixture](../../device/review_demo.py) e `--walls` |
| Installazione sul Huawei | Aggiornamento Wi-Fi dalla 0.13.2 alla 0.13.3 con dati mantenuti. Verificato `versionCode=17`. Da verificare un giro reale in casa |

La scena dell'emulatore conteneva molti dettagli. La prova della parete uniforme è sintetica. Per ripetere sul runtime Android, con JDK 21, SDK 35 e ADB già autorizzato, dalla root eseguire

```sh
(cd android && ./gradlew testDebugUnitTest testReleaseUnitTest lintDebug lintRelease assembleDebug)
benchmarks/device/sweep.sh SERIAL
```

Lo [script](../../device/sweep.sh) prepara una suite temporanea con le classi di selezione e temporizzazione, la esegue con JUnit e la rimuove. La prova CameraX segue la [procedura su emulatore](README.md).
