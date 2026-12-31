# Confronti riproducibili su sequenze di immagini

I [risultati della 0.13.1](../results/vision-13/README.md) riportano le condizioni e i limiti delle prove. Eseguire i comandi dalla radice del progetto con Bash. Usare l’ambiente [Vision con SciPy e profilo qualità](../../edge-cloud/vision/README.md#profilo-locale-012). Solo le prove di rilevamento richiedono i pesi di YOLO, CLIP e Depth Anything. La riproduzione resta locale.

```bash
umask 077
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
export HF_HUB_OFFLINE=1 OMP_NUM_THREADS=3 YOLO_OFFLINE=true
qa="$PWD/edge-cloud/vision/.venv-quality/bin/python"
scripts=benchmarks/multiview
run=$(mktemp -d)
echo "$run"
"$qa" "$scripts/plan_report.py" > "$run/report.html"
"$qa" "$scripts/rows.py" --repeats 30 > "$run/rows.csv"
for task in height general holdout fragments; do
  "$qa" "$scripts/$task.py" > "$run/$task.csv"
done
```

Le prove sulle file usano parallelipipedi proiettati con una funzione distinta dal risolutore. `general.py` confronta il controllo con l’associazione dei riquadri e con i solidi. `holdout.py` introduce misure sbagliate, pose imprecise, mancate rilevazioni e cambi di classe. `fragments.py` prova filtri più aggressivi. L’app lascia la decisione sui ritagli all’utente. Le modalità di confronto vengono attivate nel processo di misura e non modificano i server in esecuzione.

## Panorami pubblici

Le texture provengono da Poly Haven, con licenza CC0. Sono [Lebombo](https://polyhaven.com/a/lebombo), [Artist Workshop](https://polyhaven.com/a/artist_workshop), [School Hall](https://polyhaven.com/a/school_hall), [Church Meeting Room](https://polyhaven.com/a/church_meeting_room) e [Blender Institute](https://polyhaven.com/a/blender_institute). Gli ultimi tre sono stati introdotti dopo la scelta dell’algoritmo. La dimensione immessa serve a rendere replicabile la stima. Non è la misura del locale fotografato.

```bash
for p in lebombo artist_workshop school_hall church_meeting_room blender_institute; do
  curl -fsSL "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/4k/${p}_4k.hdr" -o "$run/$p.hdr"
  case "$p" in
    lebombo|artist_workshop) size=(5 3.5) ;;
    *) size=(9 8) ;;
  esac
  "$qa" "$scripts/panorama.py" "$run/$p.hdr" "$run/$p" --size "${size[@]}"
done
"$qa" "$scripts/parallax.py" "$run"/{lebombo,artist_workshop}.hdr > "$run/parallax.jsonl"
"$qa" "$scripts/score_parallax.py" < "$run/parallax.jsonl" > "$run/parallax.csv"
"$qa" "$scripts/pairs.py" "$run"/{lebombo,artist_workshop}/16 > "$run/pairs.jsonl"
"$qa" "$scripts/pairs.py" "$run"/{school_hall,church_meeting_room,blender_institute}/16 > "$run/independent.jsonl"
```

`panorama.py` produce viste verticali da 720 × 960 px, campo orizzontale 54°, pitch −10°, senza traslazione. `parallax.py` effettua invece il rendering di una stanza sintetica a sei facce con la lente che si sposta su un arco. Salvare solo le misure angolari e i conteggi aggregati.

## Camere VGGT-Omega opzionali

Prova di ricerca non commerciale su Apple Silicon. Controllare le condizioni di [VGGT-Omega](https://github.com/facebookresearch/vggt-omega) e della [conversione MLX BF16 da 1B](https://huggingface.co/mlx-community/VGGT-Omega-1B-512-bf16) prima di scaricare i pesi. Si usa il [port sperimentale MLX](https://github.com/Neywa-Labs/mlx-vlm/pull/2391), senza assumere equivalenza con il runtime ufficiale. La versione di `mlx-vlm` provata da PyPI non includeva questo modulo. Il pacchetto sperimentale viene installato separatamente da Vision. `prepare.sh` controlla gli hash dell’archivio sorgente e dei quattro file del modello. Servono macOS, uv, curl, tar e shasum. La sola verifica dei file locali usa `--verify-only` come secondo argomento.

```bash
export ROOMLEGO_OMEGA="$HOME/Library/Application Support/RoomLego/omega"
bash "$scripts/prepare.sh" "$ROOMLEGO_OMEGA"
"$qa" "$scripts/guided.py" "$run"/{lebombo,artist_workshop}/16 > "$run/guided131.jsonl"
```

Per abilitare il worker nel servizio nativo, esportare la stessa variabile prima di avviare `scripts/edge-macos.sh`. L’inferenza ordinaria funziona anche senza questa variabile. `guided.py` usa il vero handler multipart in un TestClient isolato, con API simulata. Non scrive sul Cloud. Il worker riceve un batch RGB in memoria ed emette soltanto parametri di camera. I pesi da 2.287.782.465 byte restano fuori dal repository.

### Confronto di rotazioni e profondità

La campagna originale usa due [copie esportate](../../android/README.md#copie-private-per-le-prove) con otto immagini. Per ripetere senza dati privati impostare le prime due cartelle sulle viste pubbliche da otto immagini, come sotto. I primi due indici diventano repliche pubbliche. Tenere l’ordine fisso tra i comandi. Se si usano archivi propri, le mappe di profondità e le pose sono dati sensibili. Usare una cartella temporanea privata fuori da Git e cancellare le cache alla fine.

```bash
archives=("$run"/{lebombo,artist_workshop}/8 "$run"/{lebombo,artist_workshop}/{8,16})
for n in 384 512; do
  "$ROOMLEGO_OMEGA/venv-vggt/bin/python" "$scripts/omega.py" "$ROOMLEGO_OMEGA/vggt" \
      "${archives[@]}" --resolution "$n" --private-cache "$run/geo-$n" > "$run/omega-$n.jsonl"
  "$qa" "$scripts/drift.py" "$run/geo-$n" "${archives[@]}" > "$run/drift-$n.jsonl"
done
for task in compare trajectory; do
  "$qa" "$scripts/$task.py" --cache "$run/geo-384" --cache "$run/geo-512" \
      "${archives[@]}" > "$run/$task.jsonl"
done
```

Il file di `compare.py` è pubblicato come `variants.jsonl`. Il profilo controllo in questo script congela la fusione precedente per isolare il contributo di rotazioni e profondità. La prova in `pairs.py` comprende il nuovo risolutore. Le due serie non sono intercambiabili.

## Varchi aperti

La [prova della RC2](../results/rc2/README.md) confronta il percorso ordinario e il recupero dei varchi. Ogni cartella locale deve contenere il file `metadata.json` e i 16 JPEG di una scansione guidata effettuata senza Aula. Usare le variabili indicate all’inizio della pagina. Se il profilo Edge usa `ROOMLEGO_OMEGA`, mantenerlo identico per i due percorsi.

```bash
"$qa" "$scripts/passages.py" "$prima_acquisizione" "$seconda_acquisizione"
```

Il comando esegue entrambe le versioni sugli stessi byte senza passare dalla coda di invio. Alterna l’ordine fra le stanze. Per ogni acquisizione stampa i tempi in secondi, il numero di riquadri proposti, selezionati, validati con la profondità e recuperati con più viste, i totali della pianta e il confronto esatto tra geometria, aperture e arredi. I conteggi prima della fusione riguardano singole viste. Una stessa apertura può essere contata più volte.
