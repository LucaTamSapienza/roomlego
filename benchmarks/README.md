# Replay RoomLego

[Prova locale con YOLO sui due panorami pubblici](results/local/README.md) con 30 richieste su loopback, dati originali e grafico riproducibile.

[Benchmark Lab su Huawei](results/huawei-local/README.md) con 15 richieste su USB, un burst sintetico e resize sul telefono. Entrambi i percorsi usano container locali sul Mac.

Usare solo burst autorizzati senza persone. Tenere JPEG, manifest e annotazioni in una directory privata esterna al repository. L'invio richiede `--authorize-upload` e gli URL espliciti. La demo accetta solo loopback. Per la prova con Firebase, omettere `--demo` e usare HTTPS per il Cloud. Il token è richiesto interattivamente, senza registrarlo nel CSV.

Per un test locale avviare due container dalla stessa immagine con `ROOMLEGO_DEMO=1` e `ROOMLEGO_BENCHMARK=1`. Pubblicare la porta 8000 su loopback alle porte 8000 e 8001 rispettivamente con `DEPLOY_MODE=edge` e `DEPLOY_MODE=cloud`. Dalla directory `edge-cloud/vision` eseguire

```sh
uv run --no-sync python ../../benchmarks/replay.py /percorso/burst \
  --edge http://127.0.0.1:8000 --cloud http://127.0.0.1:8001 \
  --network loopback --demo --authorize-upload --output /percorso/risultati.csv
```

La directory contiene `metadata.json` conforme a §3.1 e i JPEG nominati nel manifest. Il replay usa gli stessi JPEG per Edge e Cloud raw. Per Cloud resized, `--resized /percorso/resize` legge i JPEG omonimi ridimensionati sul telefono. Senza questa opzione il PC simula il resize a lato lungo massimo 960 px e qualità JPEG 85. Registrare separatamente il tempo Android quando il resize avviene sul telefono.

Ogni ripetizione genera un nuovo `run_id` per ciascun target, mantenendo il `burst_id`. Il CSV deve essere nuovo. Per l'esperimento completo ripetere su tre stanze misurate, una difficile, cinque ripetizioni per rete e due reti. Annotare hardware, immagine e condizioni. Mantenere pesi e soglie identici. `first_inference` segnala la prima inferenza del processo. Per misurare il cold start effettivo documentare anche avvio dell'istanza e tempi di inizializzazione.

I tempi in ms usano clock monotoni locali. `body_write_ms` misura la scrittura lato client, senza conferma di ricezione. `total_ms` include preparazione, trasporto e lettura della prima proposta. `wan_body_bytes` conta i corpi HTTP della ricostruzione Cloud, esclusi header, TLS, autenticazione, membership e retry. Il benchmark disabilita le scritture. Per misurare l'ACK di pubblicazione usare una prova separata del flusso ordinario Edge con `server_cloud_sync_ms`, stato e byte JSON. Rilevare traffico totale e retry con strumenti di rete.

Con `--annotations /percorso/annotazioni.json` il CSV include TP, FP e FN per classe. Usare un array JSON di oggetti con `type`, `wall_id` e `offset_m` del centro, anche per gli arredi. L'abbinamento è univoco e privilegia la distanza minima entro 30 cm sulla stessa parete per la stessa classe. Calcolare precision e recall sui conteggi aggregati quando il denominatore è positivo. Registrare le correzioni dell'editor a parte. Le dimensioni dichiarate dall'utente sono input del percorso assistito.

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
