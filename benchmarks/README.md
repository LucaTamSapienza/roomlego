# Replay RoomLego

La [campagna 0.13.1](results/vision-13/README.md) confronta video, foto, stima delle rotazioni, ricostruzione di volumi, SAM 3.1 e Vision su Cloud Run. Le [istruzioni di riproduzione](multiview/README.md) separano panorami pubblici e archivi privati.

La [prova 0.11](results/vision-11/README.md) confronta la calibrazione di due aule simulate con il metodo ordinario. La [prova 0.10](results/vision-10/README.md) descrive il precedente prototipo offline. Per generare il confronto interattivo con le dipendenze Vision attive, dalla radice eseguire `PYTHONPATH=edge-cloud/vision python benchmarks/room_report.py > /tmp/roomlego-aula.html`.

[Android e Cloud Run](results/android-cloud/README.md) riporta le tre sessioni da 15 richieste su JPEG sintetici con il Mac come Edge e la Vision di Milano in HTTPS.

[Prova locale con YOLO sui due panorami pubblici](results/local/README.md) con 30 richieste su loopback, dati originali e grafico riproducibile.

[Benchmark Lab su Huawei](results/huawei-local/README.md) con 15 richieste su USB, un burst sintetico e resize sul telefono. Entrambi i percorsi usano container locali sul Mac.

## Report offline dai CSV

[Apri l’esempio HTML](results/report.html) nel browser. Contiene 45 richieste locali, 30 dai panorami pubblici e 15 da un burst sintetico. La griglia mostra le 45 combinazioni mancanti. I CSV disponibili sono privi di annotazioni. L’esempio descrive i percorsi simulati sul Mac.

Dalla radice del repository, con Python 3.11 e la sola libreria standard, rigenerare il file con

```sh
python3.11 benchmarks/report.py --html \
  --android usb-locale benchmarks/results/huawei-local/huawei.csv \
  --replay panorama benchmarks/results/local/lebombo.csv \
  --replay panorama benchmarks/results/local/artist_workshop.csv \
  > benchmarks/results/report.html
python3.11 -m unittest discover -s benchmarks -v
```

La prova di replay usa risposte simulate. La sola libreria standard salta le prove che richiedono dipendenze aggiuntive. Per eseguire tutta la suite servono httpx, NumPy, OpenCV e SciPy, inclusi nell’ambiente [Vision con extra yolo](../edge-cloud/vision/README.md). Dalla radice usare `PYTHONPATH=edge-cloud/vision python -m unittest discover -s benchmarks -v` con quell’interprete.

Senza `--html` l’output su stdout è Markdown. I grafici SVG e lo stile sono incorporati. Il report HTML usa numeri progressivi per burst e reti, ordinati per etichetta privata. I due formati omettono gli identificativi delle richieste, i percorsi e le impronte. Il Markdown conserva le etichette generiche wifi, hotspot, loopback e usb-locale. Le classi estranee al vocabolario Vision ricevono un numero. Tenere privati i CSV e le eventuali diagnostiche della CLI.

Ripetere `--android RETE CSV` per ogni export. La CLI usa `synthetic` per distinguere le acquisizioni reali dai test e la rete indicata quando manca la colonna `network`. Gli export Android sono cumulativi. Per ciascuna rete selezionare le righe della sessione corretta in una copia di lavoro, conservando l'intestazione. Ripetere `--replay ORIGINE CSV` per i file di replay, che riportano già la rete. Dichiarare l'origine come `reale`, `sintetico`, `panorama` o `ignoto`. Il report scarta le copie identiche di uno stesso `run_id` e segnala conflitti di dati o etichette.

Ogni gruppo distingue fonte, origine, burst, rete, sessione, versione, ambiente e backend. Il report numera le sessioni senza pubblicarne gli ID. Per un errore senza backend usa quello dei successi dello stesso target se è univoco. Se il target ha solo errori, usa l’unico backend osservato nel gruppo. In caso di ambiguità conserva un gruppo ignoto. Le mediane usano i successi HTTP 200. L'IQR del tempo totale richiede almeno due campioni. I campi mancanti compaiono come `—`. Con `--split-first` le prove senza indicatore restano nella fase ignota.

Per l’accuratezza si usa la prima ripetizione riuscita e annotata per target nel gruppo, anche con `--split-first`. A parità di ripetizione si sceglie il primo ID in ordine lessicografico. La colonna Annotate indica la copertura sui successi. In questo modo cinque repliche della stessa scena contano una volta. Per valutare la variabilità consultare le singole righe del CSV.

Il grafico mostra i successi per target e la mediana. Le tabelle riportano tempi, byte, errori e copertura. I confronti HTML usano soltanto coppie univoche HTTP 200 con lo stesso burst, ripetizione, rete, origine, ambiente, client e backend. Per ogni metrica si calcola la mediana delle differenze rispetto a Cloud HD sulle coppie con entrambi i valori. La differenza fra due mediane può dare un altro risultato. Con `--split-first` le tabelle distinguono le fasi e i confronti descrivono l’intera serie.

## Controllo del protocollo

Per l'aula usare tre stanze misurate, una ingombra, e gli stessi burst su Wi-Fi e hotspot. Eseguire cinque ripetizioni per ciascuno dei tre target su entrambe le reti. Attendersi 90 identificativi unici per una serie completa. Annotare hardware, endpoint effettivi, build, pesi e condizioni. Un esempio con due export Android già separati per rete e due replay della stessa stanza è

```sh
python3.11 benchmarks/report.py --split-first \
  --android wifi /percorso/android-wifi.csv --android hotspot /percorso/android-hotspot.csv \
  --replay reale /percorso/stanza1-wifi.csv --replay reale /percorso/stanza1-hotspot.csv
```

Per verificare le 90 prove Android su Cloud Run, usare due export privati con le sole righe delle tre stanze misurate. Dichiarare l’ambiente solo dopo aver verificato gli endpoint. Adattare le etichette alle due condizioni scelte.

```sh
python3.11 benchmarks/report.py --html --split-first --check-protocol \
  --deployment cloud-run --networks wifi hotspot \
  --android wifi /percorso/android-wifi.csv \
  --android hotspot /percorso/android-hotspot.csv > /percorso/report.html
```

Per i replay usare `--replay reale CSV` per ciascuna delle sei combinazioni stanza e rete. `--networks` confronta le etichette attese con quelle osservate. Senza questa opzione il controllo usa l’insieme osservato. Per le prove sintetiche su GCP usare `--replay sintetico CSV` oppure il flag Android `synthetic=true`. Il flag sintetico del manifest di replay, se vero, prevale sull’origine dichiarata.

Il report verifica sempre la griglia. `--check-protocol` restituisce 0 se i requisiti verificabili nei CSV sono soddisfatti, 1 per prove esplorative con report disponibile, 2 per input non valido. Per ogni burst e rete deve esserci esattamente una prova per ciascuna delle serie 1–5 e dei tre target. I fallimenti occupano una cella. Un ID duplicato invalida il controllo anche se la copia viene esclusa dal riepilogo. Un conflitto fra righe con lo stesso ID interrompe l’elaborazione.

Il controllo richiede 90 successi HTTP 200, quindi 30 coppie Edge/HD e 30 Ridotto/HD. La matrice mostra successi e tentativi per cella. Le coppie HTTP indicano la copertura per serie. I confronti delle metriche applicano anche i vincoli di gruppo e disponibilità del dato. Un fallimento lascia la griglia occupata e rende la prova esplorativa.

Per superare il controllo servono righe Android con `synthetic=false`, un solo backend riconosciuto su tutti i successi, tempi totali, byte inviati e ricevuti, resize sul telefono per il percorso ridotto e i seguenti campi. I CSV storici restano leggibili. Una griglia completa con metadati insufficienti, un replay o un test sintetico resta esplorativo. Le opzioni CLI indicano condizioni dichiarate e non sostituiscono le evidenze per riga.

- `session_id` identifica una sessione per coppia burst e rete. Servono sei sessioni distinte e una sola `app_version` per l’intera griglia.
- `captured_at_utc` registra l’avvio della richiesta in ISO 8601 UTC. `network` riporta la scelta wifi o hotspot. Una rete vuota usa l’etichetta CLI solo per il riepilogo.
- `deployment` indica cloud-run per l’endpoint Cloud di produzione .run.app, local per la demo, unknown negli altri casi. Le etichette locali riconoscibili prevalgono.
- `auth_ms` viene da `X-RoomLego-Auth-Ms` e misura autenticazione e verifica della membership. Può includere un giro WAN e un avvio a freddo dell’API. Il residuo del totale dopo l’inferenza comprende più componenti.
- `capture_sha256` identifica gli originali prima del resize. L’impronta deve essere presente in ogni prova, stabile tra le due reti e distinta per burst. Replay include anche pose, FOV e dimensioni dichiarate. Confrontare le impronte solo nello stesso client.

Il controllo riguarda la coerenza dei CSV. Conservare fuori dal repository il riscontro fra ID, immagini, stanza misurata e condizioni. Verificare a parte le tre stanze fisiche distinte, la stanza difficile, la provenienza dei JPEG ridotti, la parità di pesi e soglie, le reti e gli endpoint effettivi.

I target `cloud_raw` e `cloud_resized` indicano il percorso richiesto. Per una prova su container locali usare etichette come `usb-locale` o `loopback`. WAN Edge non misurata nel benchmark. Lo zero storico indica pubblicazione disabilitata. Per il flusso ordinario si dispone di una [misura separata del JSON](results/android-cloud/README.md#riproducibilità-e-limiti). Per il traffico totale servono anche membership, intestazioni, TLS ed eventuali retry.

## Eseguire il replay

Usare solo burst autorizzati senza persone. Tenere JPEG, manifest e annotazioni in una directory privata esterna al repository. L'invio richiede `--authorize-upload` e gli URL espliciti. La demo accetta solo loopback. Per la prova con Firebase, omettere `--demo` e usare HTTPS per il Cloud. Il token è richiesto interattivamente, senza registrarlo nel CSV.

Per un test locale avviare due container dalla stessa immagine con `ROOMLEGO_DEMO=1` e `ROOMLEGO_BENCHMARK=1`. Pubblicare la porta 8000 su loopback alle porte 8000 e 8001 rispettivamente con `DEPLOY_MODE=edge` e `DEPLOY_MODE=cloud`. Dalla directory `edge-cloud/vision` eseguire

```sh
uv run --no-sync python ../../benchmarks/replay.py /percorso/burst \
  --edge http://127.0.0.1:8000 --cloud http://127.0.0.1:8001 \
  --network loopback --demo --authorize-upload --output /percorso/risultati.csv
```

La directory contiene `metadata.json` conforme a §3.1 e i JPEG nominati nel manifest. Il replay usa gli stessi JPEG per Edge e Cloud raw. Per Cloud resized, `--resized /percorso/resize` legge i JPEG omonimi ridimensionati sul telefono. Senza questa opzione il PC simula il resize a lato lungo massimo 960 px e qualità JPEG 85. Con `--resized` il totale esclude il resize eseguito prima del replay. Il campo `resize_ms` resta vuoto e il report sospende il confronto dei tempi con Cloud HD, mantenendo quello dei byte. Registrare separatamente il tempo Android.

Il replay calcola l’impronta una volta prima dei cronometri e apre un client HTTP nuovo per prova. Ruota l’ordine dei target di una posizione a ogni serie, partendo da Edge, Cloud HD, Cloud ridotto. Ogni ripetizione genera un nuovo `run_id` per ciascun target, mantenendo il `burst_id`. Il CSV deve essere nuovo. Per l'esperimento completo ripetere su tre stanze misurate, una difficile, cinque ripetizioni per rete e due reti. Annotare hardware, immagine e condizioni. Mantenere pesi e soglie identici. `first_inference` segnala la prima inferenza del processo. Per misurare il cold start effettivo documentare anche avvio dell'istanza e tempi di inizializzazione.

I tempi in ms usano clock monotoni locali. `body_write_ms` misura la scrittura lato client, senza conferma di ricezione. `total_ms` include preparazione, trasporto e lettura della prima proposta. `wan_body_bytes` conta i corpi HTTP della ricostruzione Cloud, esclusi header, TLS, autenticazione, membership e retry. Per Edge la cella resta vuota. Il benchmark disabilita le scritture. Per misurare l'ACK di pubblicazione usare una prova separata del flusso ordinario Edge con `server_cloud_sync_ms`, stato e byte JSON. Rilevare traffico totale e retry con strumenti di rete.

Con `--annotations /percorso/annotazioni.json` il CSV include TP, FP e FN per classe. Usare un array JSON di oggetti con `type`, `wall_id` e `offset_m` del centro, anche per gli arredi. Misurare dal vertice iniziale della parete in senso orario. Per gli arredi usare x su W1, y su W2, larghezza − x su W3 e profondità − y su W4. Annotare tutte le classi e mantenere lo stesso riferimento per ogni ripetizione del burst.

L’abbinamento uno a uno per classe e parete massimizza il numero di coppie entro 30 cm inclusi, poi minimizza la somma delle distanze. Le proposte residue sono FP e i riferimenti residui FN. Il CSV registra `offset_abs_cm_sum` per classe nel JSON `quality`. Il MAE in cm divide la somma degli errori assoluti per i TP con errore disponibile. Una copertura parziale indica quanti TP contribuiscono. Le righe precedenti senza errori conservano precision e recall. Un array vuoto indica una scena annotata senza oggetti. Una cella vuota indica assenza di annotazioni. Calcolare precision e recall sui conteggi della proposta selezionata quando il denominatore è positivo.

Registrare le correzioni dell'editor a parte. Le dimensioni dichiarate dall'utente sono input del percorso assistito.

## Spike offline su un burst Huawei

Usare la build debug su Huawei. Prima dell'invio, che elimina la bozza alla ricevuta, scegliere una sessione completa e autorizzata. Esportare solo quella sessione con ADB, sostituendo l'UUID.

```sh
adb shell run-as it.roomlego ls files/bursts
id=UUID_DEL_BURST
work=$(mktemp -d)
adb exec-out run-as it.roomlego tar -C files/bursts -cf - "$id" | tar -xf - -C "$work"
burst="$work/$id"
```

Il manifest attuale contiene già `building_id`, `mode`, `capture_fov_deg` e le dimensioni dichiarate. Per le prove reali escludere `synthetic: true`, i nomi con prefisso `TEST ·` e le sessioni parziali. Usare i JPEG orientati dall'app. Lo script controlla gli indici 0–7, i nomi `f0.jpg` … `f7.jpg` e i byte dichiarati quando presenti. Legge `azimuth_deg` misurato e conserva pitch e roll. Il valore `target_deg` indica la direzione prevista dalla guida.

Con l'[immagine YOLO preparata](../edge-cloud/vision/README.md), eseguire sul Mac senza rete e con la cartella in sola lettura.

```sh
docker run --rm --network none --cpus=4 -e OMP_NUM_THREADS=3 \
  --mount "type=bind,src=$burst,dst=/burst,readonly" \
  roomlego-vision:yolo python spike.py /burst > "$work/diagnostica.json"
```

Il JSON contiene angoli, risoluzione, conteggi YOLO, tempi per frame e mediana depth in metri nel rettangolo centrale 40–60% sui due assi. `valid_center_pixels` e `center_pixels` indicano la copertura dopo aver escluso persone e arredi. In assenza di pixel validi la mediana è `null`. Conservare il risultato fuori dal repository. La stessa directory `$burst` è utilizzabile per il replay autorizzato.

Per valutare la geometria misurare almeno due stanze, una semplice e una ingombra. Registrare col metro larghezza, profondità e distanze dal punto di scatto alle pareti. Verificare che il primo scatto sia rivolto a W1, che le quattro direzioni principali siano ortogonali e che pitch, roll e deriva siano compatibili con le misure. Confrontare le stime prima dell'editing con le distanze di riferimento solo quando il centro inquadra la parete. Documentare occlusioni e campioni insufficienti. Una mediana depth da sola descrive la superficie visibile nell'inquadratura.
