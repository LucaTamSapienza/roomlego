# RoomLego 0.13.2 · Prove del 31 dicembre 2026

## Il blocco all'avvio

Con la 0.13.1 due tentativi di video si sono interrotti dopo circa tre secondi. Il messaggio riferito dall'utente corrisponde al ramo in cui il telefono non trova una posa associabile al fotogramma entro quel limite. La causa esatta resta aperta. Una stima retrospettiva basata sull'orologio civile suggeriva uno scarto di circa 0,42 s. Un aggiustamento dell'orologio civile potrebbe produrre lo stesso effetto. La prova diretta successiva ha dato tempi compatibili.

La [sonda temporanea](../../device/clockcheck/run.sh) usa il vettore di rotazione scelto dall'app e, solo su richiesta, Camera2 con la fotocamera posteriore. Sul Huawei con Android 9 abbiamo sottratto il timestamp di ciascun evento dal tempo di consegna misurato con `elapsedRealtimeNanos()`. Valori in ms.

| Prova | Eventi | p10 | Mediana | p90 | Intervallo mediano |
|---|---:|---:|---:|---:|---:|
| Solo rotazione | 240 | 0,32 | 0,82 | 1,52 | 19,99 |
| Rotazione con fotocamera | 240 | 0,34 | 0,51 | 0,80 | 10,00 |
| Fotocamera | 69 | 90,17 | 92,10 | 93,78 | n.d. |

La prova con fotocamera è durata circa cinque secondi. La sonda legge il timestamp e rilascia subito il buffer senza accedere ai pixel. Restituisce statistiche aggregate, senza rete, registrazione di immagini o audio. Il pacchetto temporaneo è stato rimosso dopo ciascuna prova. Questa misura non comprende il ritardo aggiuntivo della pipeline CameraX dell'app. Riferimenti alle basi temporali di [SensorEvent](https://developer.android.com/reference/android/hardware/SensorEvent#timestamp) e [Camera2](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics#SENSOR_INFO_TIMESTAMP_SOURCE).

Per ripetere su un dispositivo di prova con JDK 21, SDK 35, Build Tools 35.0.0 e ADB autorizzato, usare `benchmarks/device/clockcheck/run.sh SERIAL`. Aggiungere `--camera-timing` solo con il consenso esplicito del proprietario. Il test di base richiede esclusivamente il sensore.

## Recupero e verifiche

- Il client usa il timestamp del sensore quando compatibile. Per stimare uno scarto persistente servono almeno 12 eventi distinti in un intervallo di almeno 100 ms con dispersione massima di 20 ms. La stima usa il ritardo minimo. Il ritorno a tempi normali azzera la correzione. Consegna sistematicamente lenta e disallineamento degli orologi restano difficili da distinguere.
- Se mancano abbinamenti per 1,2 s ma arrivano orientamenti recenti, il giro prosegue **Con pause**. La guida usa il tempo di consegna, richiede una pausa misurata di almeno 420 ms, tollera variazioni entro 1,5° sui tre assi e richiede una direzione entro 3° dal bersaglio. Un candidato precedente ancora in attesa viene scartato. Restano i controlli di velocità, inclinazione, rollio e nitidezza. Se mancano anche orientamenti recenti, il timeout di tre secondi rimane attivo.
- [Test JVM](../../../android/app/src/test/java/it/roomlego/VideoTimingTest.kt) con cadenza ricavata dalla prova, scarti sintetici di +425 e −180 ms, discontinuità, eventi ripetuti, passaggio per lo zero e giro completo con pause. In totale 115 test superati su debug e 115 su release. Lint con zero errori e 22 avvisi per variante.
- Emulatore Android 15, fotocamera virtuale e giroscopio simulato. Con la build normale, 14 obiettivi al primo tratto, poi altri due dopo la ripartenza. Nel CSV privato risultano 16 righe `frame_deg`. Saltato il controllo di chiusura. Durante il primo invio l'inoltro ADB è caduto e il server ha registrato `ClientDisconnect`. Ripristinate le porte e reinviata la stessa bozza. Edge e API hanno risposto 200. Il [rilevatore di prova](../../device/review_demo.py) con `--walls` ha prodotto tre proposte oltre la parete e due ritagli. La lista è partita senza selezioni. Selezionati tutti e tre gli arredi della prima foto e deselezionato uno. Dopo l'esclusione erano rimasti tre arredi su cinque. **Annulla** li ha riportati a cinque.
- Secondo giro su emulatore con una copia separata del sorgente Android, identificativo `it.roomlego.pausecheck`, senza configurazione Firebase. In questa sola copia, in `VideoTake.analyze`, sostituire la chiamata a `frameTime` con `val time: Long? = null`. Il resto del codice di acquisizione resta identico. Il giroscopio virtuale è stato azionato a tratti a circa 23°/s, fermandolo in corrispondenza di ciascun bersaglio. La guida è passata a **Con pause** e ha chiesto due correzioni verso sinistra. Risultato di 16 righe `held_frame_deg`, intervallo di 71,26 s fra primo e ultimo fotogramma, scarto angolare massimo rispetto ai bersagli di 1,59° e varianza minima di 353,14. Lo scarto è calcolato dalla posa simulata, senza misurare la precisione della pianta. Il pacchetto sperimentale è rimasto sull'emulatore temporaneo, poi eliminato.
- Sul Huawei eseguito l'aggiornamento via Wi-Fi dalla build 15 alla 16 e riletta la versione 0.13.2. La [sonda HTTPS](../../device/run.sh) ha ottenuto HTTP 200 per Edge, API e Vision. L'Edge accetta 16 immagini. Restano da verificare un giro reale sulla nuova build e l'invio autenticato.

## Sovrapposizioni nelle otto foto manuali

Il [replay locale](../../multiview/walls.py) usa lo stesso profilo Quality sulle tre sequenze. Nella metrica una coppia conta se condivide almeno il 50% dell'area in pianta dell'oggetto più piccolo. Le sovrapposizioni fra oggetti a diverse altezze possono essere corrette. Mancano misure di riferimento indipendenti.

| Sequenza | Pitch medio | Aperture | Arredi | Coppie | Dimensioni gruppi proposti | Coppie se esclusi tutti |
|---|---:|---:|---:|---:|---|---:|
| A | −10,90° | 5 | 24 | 14 | 6 | 8 |
| B | −2,20° | 5 | 19 | 17 | nessuno | 17 |
| C | −27,43° | 5 | 27 | 11 | 2 e 4 | 6 |

Nella sequenza C il pitch varia da −31,26° a −20,54°. Lo scarto di chiusura è 14,41°. Solo il collegamento fra ultima e prima vista ha superato i controlli sulle corrispondenze visive, con 53 punti e una stima di −7,37°. Un singolo collegamento non basta per correggere un giro. Le differenze di scena e di inquadratura impediscono di isolare l'effetto dell'inclinazione. L'app ora mostra l'angolo quando si superano i 20° verso il basso.

La lista conserva i gruppi già segnalati come possibile sfondo. Include anche proposte da verificare con stima oltre la parete, categorie diverse, stessa foto e almeno l'80% di ingombro condiviso rispetto al più piccolo. Per C il controllo riguarda le foto 2 e 5. L'ultima colonna simula un'esclusione totale. La ricostruzione automatica resta invariata finché l'autore non sceglie gli oggetti da scartare. Nessuna misura dipende dal nome della stanza o dal modello di telefono.

Per replicare da root con i pesi già disponibili in locale, fornire uno o più manifest di otto foto. Lo script stampa solo conteggi aggregati e pitch medio.

```sh
HF_HUB_OFFLINE=1 YOLO_OFFLINE=true PYTHONPATH=edge-cloud/vision:benchmarks \
  edge-cloud/vision/.venv-quality/bin/python benchmarks/multiview/walls.py \
  "$CAPTURE/metadata.json"
```
