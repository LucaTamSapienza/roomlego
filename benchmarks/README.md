# Replay RoomLego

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
