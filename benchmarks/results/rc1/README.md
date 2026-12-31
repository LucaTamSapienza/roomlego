# RoomLego 1.0-rc1 · 31 dicembre 2026

[Visita guidata in dieci schermate](demo.html) · [Guida Android](../../../android/README.md) · [Prova sul campo](../../../docs/field-demo.md)

Apri `demo.html` dal checkout mantenendo accanto la cartella `schermate`. Le frecce e il selettore passano tra schermate acquisite sull’emulatore Android 15. Il percorso funziona offline. Le aule vengono da una pianta sintetica. La scena della fotocamera e il disegno usato per i due tocchi servono a prove distinte.

| Editor 2D | Due stanze | Verifica dei varchi |
|---|---|---|
| ![Editor di un’aula da 24 posti](schermate/studio.png) | ![Vista tridimensionale di due aule](schermate/intero.png) | ![Varchi con arredi nascosti](schermate/passaggio.png) |

## Ripetibilità del motore

Confronto fra la [0.15](../vision-15/README.md) e `7694bac`. Stesse acquisizioni locali e dimensioni, nessuna correzione prima del conteggio. Le immagini private e i dati di sessione restano fuori dal repository. La prova non ha riscritto stanze né inviato materiale al Cloud.

| Scena | Arredi | Coppie sovrapposte ≥ 50% | Stesso tipo ≥ 80% | Aperture RC |
|---|---:|---:|---:|---|
| Corridoio | 25 → 24 | 24 → 20 | 1 → 0 | 2 porte |
| Soggiorno | 36 → 36 | 21 → 21 | 1 → 1 | 2 porte e 2 finestre |

Per ogni coppia si divide l’area in comune in pianta per quella dell’oggetto più piccolo, dopo aver orientato gli ingombri secondo la parete. Un banco e una sedia possono sovrapporsi correttamente. Una singola rimozione può ridurre più coppie. I conteggi segnalano casi da guardare, non misurano il numero di errori. Tutti i 24 e 36 arredi conservano la richiesta di verifica.

Nel corridoio inclinato verso il basso manca ancora il passaggio ampio. Le due larghezze proposte, 47 e 127 cm, vanno controllate con un metro. Il divano del soggiorno rimane in due sezioni. Non risultano guadagni sui varchi rispetto alla 0.15.

Due esecuzioni locali del profilo qualità a 16 viste, fuori da Aula, hanno prodotto geometria, aperture e arredi identici. Le quattro risposte ricostruite superano la validazione locale `RoomFloorplan`. Tempi di processo con modelli caricati, esclusa la rete, senza valore di confronto statistico.

| Condizione | Corridoio | Soggiorno |
|---|---:|---:|
| Altre prove in parallelo sul Mac | 41,12 s | 122,05 s |
| Dopo la chiusura dell’emulatore e dello stack di test | 25,41 s | 42,81 s |

Il filtro aggiunto controlla la compatibilità tra viste disgiunte prima di eliminare un doppione. Per gli oggetti oltre un passaggio considera maschera, base, profondità e viste in disaccordo. Le proposte mantenute conservano le coordinate. La modalità Aula, il percorso a otto foto e il benchmark conservano il comportamento precedente.

I [13 casi del filtro](../../../edge-cloud/vision/test_guided_furniture.py) coprono anche arredi vicini, TV su mobile e associazione degli identificativi dopo il filtro. Nella scena controllata con tre riferimenti, a parità di osservazioni, l’abbinamento per classe entro 30 cm passa da 3 corretti su 5 proposti a 3 su 3. Restano trovati tutti e tre i riferimenti. Restano banco e sedia sovrapposti. La prova isola il filtro con osservazioni sintetiche.

## Android e servizi

Build 20, codice Android `4aa3814`. La RC riunisce i lavori su Vision, acquisizione, interfaccia e controllo della ricostruzione. Il tema chiaro è quello iniziale. È stata scelta la prima di tre varianti per ciascuna delle 11 viste di progetto. Il confronto dei prototipi ha coperto 66 combinazioni fra schermate, varianti e larghezze. Le verifiche Android seguenti usano l’app nativa.

| Prova | Risultato |
|---|---|
| Gradle con JDK 21, Android SDK 35 | Build debug e release completate. 141 test per variante senza errori o esclusioni. Lint per variante con 0 errori, 24 avvisi e 1 informazione. |
| Huawei ANE-LX1, Android 9 | Aggiornamento Wi-Fi da 0.15 a 1.0-rc1 verificato sul package. APK debug con impostazioni locali. Nessuna apertura remota della fotocamera. |
| [Suite sul dispositivo](../../device/sweep.sh) | 20 test iniziali, poi 29 inclusi i precedenti, con sequenze temporali sintetiche, inclinazione, proiezione e contorno a quattro angoli. D8 degli strumenti 35 avvisa sui metadati Kotlin 2.1, suite completata. |
| [Controllo HTTPS](../../device/run.sh) | Dal telefono, 200 su Edge Wi-Fi con 16 viste, API e Vision su Cloud Run. Listener Mac su loopback e Wi-Fi con zero proposte pendenti o rifiutate al controllo. |
| Vision | 338 test con pesi locali. Controlli Ruff superati. |
| API | 15 test senza emulatori, poi 16 inclusi i precedenti con Auth e Firestore locali su progetto demo. Il primo avvio della CLI Firebase richiedeva Java 25. È stato usato il runtime di Android Studio. Resta un avviso Starlette su httpx nei test API e Vision. |
| Docker Compose | 1 scenario isolato con due autori, API spenta e riaccesa, riconciliazione, conferme, aggancio e conflitto di versione. |
| Analisi benchmark | 36 test superati con le dipendenze di replay. Nell’ambiente minimo 5 di questi erano esclusi. |
| Guida offline | 10 schermate, 3 dimensioni della finestra, versione del repository e copia autonoma. 60 controlli in Chrome, caricamento locale delle immagini e tasti freccia. |

### Cosa è stato provato nell’app

- Emulatore Android 15, 720 × 1536 px a 320 dpi. Demo HTTP isolata con API, Vision Edge e simulatore Cloud su Docker. Le anteprime chiare e scure, gli account di demo e le stanze sintetiche hanno usato solo questo ambiente.
- **Video**. CameraX sulla scena virtuale, telefono verticale, circa −5°. Il primo scatto ha fatto avanzare il contatore. Il solo giroscopio calibrato lasciava 1/16 nella simulazione. Fornendo anche quello non calibrato, il test breve ha raggiunto 2/16. Dopo l’annullamento, una nuova ripresa da 36 secondi ha completato 16/16, controllo di chiusura e invio. La risposta OpenCV sincronizzata aveva area dichiarata di 20 m², zero aperture e zero arredi. I giroscopi simulano una rotazione senza far ruotare la scena virtuale. Questa prova verifica i tempi e il trasferimento.
- **Correzione**. Otto immagini di test generate nell’app, copia privata facoltativa, invio, poi due tocchi sul primo fotogramma. Larghezza proposta 66 cm, correzione a 90 cm e annullamento a 66 cm. Nella proposta dell’aula, rimozione di tutti i 56 arredi con conferma e ripristino di tutti i 56 con un annullamento.
- **Due autori**. Due copie indipendenti della [pianta sintetica](../../../scripts/demo-classroom.py), 9 × 8 m ciascuna, pubblicate tramite l’API locale da due identità demo. Sulla seconda copia porta su W4 a 6,5 m e finestre su W2. Le porte comuni larghe 1,15 m sono state collegate nell’app. V1 da 144 m² riletta dal primo utente via API e poi nell’app. Verifiche di vista completa, singola aula, vista dall’alto, varchi e tema scuro. Il primo accesso senza cache ora legge le stanze dal server. Con una copia locale già popolata si usa Aggiorna.
- **Laboratorio**. Una serie dall’emulatore con immagini sintetiche e OpenCV su Docker locale. Tre risposte HTTP 200. Edge 502,7 ms, originale 1.722,9 ms, ridotta 1.123,4 ms. Un solo campione per percorso in ambiente di sviluppo. Per Cloud Run consultare le [misure separate](../vision-14/cloud.md).
- **Aggiornamento**. Lo script USB riconosce le versioni candidate. Controllato l’ordine fra 0.15, 1.0-rc1, 1.0-rc10, 1.0 e 1.0.1-rc1 e il rifiuto di stringhe non valide. L’installazione fisica ha usato ADB Wi-Fi.

### Ripetere la rotazione virtuale

Usare un AVD di prova in verticale con fotocamera virtuale e profilo locale. Il comando seguente presuppone che il telefono virtuale sia alla prima vista del giro e che i due sensori siano disponibili. Non collegare un dispositivo fisico al comando. L’asse scelto corrisponde alla lieve inclinazione del dispositivo emulato.

```bash
(
  set -e
  emulator_id=emulator-5588
  test "$(adb -s "$emulator_id" shell getprop ro.kernel.qemu | tr -d '\r')" = 1
  set_rotation() {
    adb -s "$emulator_id" emu sensor set gyroscope-uncalibrated "$1"
    adb -s "$emulator_id" emu sensor set gyroscope "$1"
  }
  trap 'set_rotation 0:0:0' EXIT
  set_rotation 0:-0.1739:-0.01445
  sleep 36
)
```

## Verifiche prima della versione stabile

1. Ripetere il metro AR sul telefono in ambienti misurati. Confrontare errori e tocchi mancati con rilevamento automatico e altezza della lente nota.
2. Verificare su una stanza semplice, una ingombra e un’aula le proposte originali, il tempo di correzione e la pianta condivisa di due locali comunicanti. Annotare prima dell’editing porte e finestre visibili.
3. Per il [protocollo del progetto](../../README.md#controllo-del-protocollo) servono tre stanze misurate su due reti, con gli stessi otto scatti autorizzati per cinque serie e tre destinazioni. Le 90 richieste controllate, la verifica fisica della WAN e le prove con gli account del gruppo restano aperte. Le verifiche locali e i precedenti confronti sintetici restano separati.
