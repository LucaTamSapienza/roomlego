# SAM 3.1 su Mac · prova locale

Sul Mac con Apple M2 Pro e 16 GB di memoria unificata abbiamo provato prima la quarta e la quinta vista per ambiente, poi tutte le otto viste di ciascun ambiente. Le 16 immagini sono JPEG da 480 × 640 pixel. Il campione serve a verificare la fattibilità e il costo di segmentazione. Le due scene erano già note durante lo sviluppo.

## Riproduzione

Dalla radice del progetto, con `uv` e Python 3.12. La preparazione scarica dipendenze, pesi pubblici e vocabolario CLIP nell'ambiente temporaneo esterno al repository. Usa una cartella temporanea nuova. Il checkpoint pesa 3.493.016.552 byte. Il primo download è scaduto dopo 240 secondi. La ripresa con `curl -C -` ha completato il file e la verifica SHA-256 è riuscita.

```sh
sh benchmarks/sam31/prepare.sh
"$TMPDIR/rl13sam/bin/python" -B benchmarks/sam31/run.py sam
```

Per ripetere su tutti i 16 frame con i pesi già disponibili, aggiungere `--frames 0 1 2 3 4 5 6 7` a entrambi i comandi di inferenza. Il programma cerca le due acquisizioni complete nell'archivio locale di RoomLego. Con `--root` si può indicare una cartella con le due copie esportate. L'inferenza usa solo file locali, stampa un JSON aggregato e tiene immagini, riquadri e maschere in memoria. Entrambi i motori acquisiscono il lock esclusivo condiviso prima del caricamento. Per la prova estesa attendono tre letture a intervalli di 5 secondi con almeno il 40% di memoria libera secondo `memory_pressure -Q` e un'escursione dello swap entro 128 MiB. La prova si interrompe tra i frame se la memoria libera scende sotto il 25% o lo swap cresce di oltre 384 MiB.

Per il confronto, usare l'ambiente Vision già preparato con i pesi L e il vocabolario locale. La prova ha usato Python 3.11.7, PyTorch 2.8.0, Ultralytics 8.3.228 e OpenCV headless 4.14.0.94.

```sh
edge-cloud/vision/.venv-yolo/bin/python -B benchmarks/sam31/run.py yolo
```

## Metodo

SAM usa mlx-vlm 0.8.6 e MLX 0.33.0. Il checkpoint `mlx-community/sam3.1-bf16` contiene 1.961 tensori FP32. Abbiamo caricato i pesi senza conversione e verificato nomi e forme. `predict_multi` ridimensiona a 1008 × 1008, esegue il backbone una volta per vista e valuta sei prompt inglesi con soglia 0,50 e soppressione dei duplicati per prompt a IoU 0,50. I risultati vengono riportati alla risoluzione originale.

YOLO-World v2 L esegue il detector base del progetto su CPU, con il vocabolario completo e il passaggio speculare per le aperture. Dopo la riconciliazione contiamo solo le sei classi comuni. Le soglie e il vocabolario differiscono. I conteggi includono le ripetizioni tra viste. I tempi includono l'elaborazione di un frame già decodificato e, per SAM, la sincronizzazione MLX. Il caricamento comprende gli import specifici del motore. La mediana a caldo usa tutti i frame dopo il primo, rispettivamente 3 e 15. Il picco RSS è del processo. Il picco MLX è una misura distinta della memoria attiva del framework e può sovrapporsi all'RSS.

## Campione di quattro viste

| Misura | YOLO-World v2 L | SAM 3.1 |
| --- | ---: | ---: |
| Caricamento | 9.946 ms | 7.508 ms |
| Primo frame | 728 ms | 7.424 ms |
| Mediana a caldo | 553 ms | 5.377 ms |
| Totale inferenza | 2.467 ms | 23.563 ms |
| Picco RSS | 0,71 GiB | 3,61 GiB |
| Picco MLX | — | 5,38 GiB |
| Massima variazione dello swap campionata | −8 MiB | 0 MiB |

La variazione dello swap è il massimo scarto rispetto all'avvio, misurato dopo il caricamento e dopo ogni frame. Lo swap di sistema era già elevato prima dell'esecuzione di SAM. La prova ha atteso il rilascio del lock. I tempi escludono l'attesa, la lettura del JPEG e il calcolo delle statistiche.

| Prompt | YOLO | SAM |
| --- | ---: | ---: |
| sofa | 2 | 2 |
| chair | 3 | 5 |
| bed | 1 | 1 |
| table | 0 | 4 |
| desk | 2 | 4 |
| cabinet | 4 | 6 |
| Totale | 12 | 22 |

Tutte le 22 maschere sono non vuote. La mediana della frazione di pixel coperti dentro il rispettivo riquadro è 56,9%. Sei coppie di maschere con etichette diverse nello stesso frame hanno IoU ≥ 0,50. Questo è un segnale di possibili duplicati. Senza annotazioni indipendenti, i conteggi e la copertura non permettono di stimare precisione, richiamo o qualità dei contorni. Il confronto riguarda le singole viste prima della fusione in pianta. Le acquisizioni sono scatti a intervalli angolari e la prova ha usato solo il detector, senza tracking.

## Tutte le 16 viste

Nuova esecuzione su entrambi gli archivi, inclusi i quattro frame del campione. I risultati aggregati sono in [yolo16.json](yolo16.json) e [sam16.json](sam16.json).

| Misura | YOLO-World v2 L | SAM 3.1 |
| --- | ---: | ---: |
| Caricamento | 1.034 ms | 3.144 ms |
| Primo frame | 481 ms | 6.297 ms |
| Mediana a caldo | 413 ms | 5.506 ms |
| Totale inferenza | 6.665 ms | 89.791 ms |
| Picco RSS | 0,75 GiB | 3,07 GiB |
| Picco MLX | — | 5,38 GiB |
| Massima variazione dello swap campionata | 0 MiB | 0 MiB |

| Prompt | YOLO | SAM |
| --- | ---: | ---: |
| sofa | 5 | 6 |
| chair | 6 | 10 |
| bed | 4 | 3 |
| table | 0 | 10 |
| desk | 5 | 13 |
| cabinet | 6 | 14 |
| Totale | 26 | 56 |

Le 56 maschere sono non vuote. La copertura mediana dentro il riquadro è 57,7%. Ci sono 14 coppie con etichette diverse e IoU ≥ 0,50. Questo conteggio riguarda le coppie, quindi uno stesso rilevamento può contribuire più volte. Rispetto al campione iniziale il tempo di caricamento cala per entrambi i motori. Le esecuzioni hanno condiviso la cache di sistema e il carico della macchina è variato.

**Decisione**. Mantenere YOLO-World L per il percorso ordinario. SAM richiede 9,7 volte il tempo mediano a caldo sul campione e 13,3 volte sulle 16 viste. Prima di considerare un uso mirato per sagome ambigue servono contorni annotati, verifica delle etichette concorrenti e una misura dell'effetto sulla pianta finale.

## Tracking sui panorami pubblici

```sh
"$TMPDIR/rl13sam/bin/python" -B benchmarks/sam31/track.py
```

La prova usa i JPEG già generati da [Lebombo](https://polyhaven.com/a/lebombo) e [Artist Workshop](https://polyhaven.com/a/artist_workshop), 720 × 960 pixel, FOV orizzontale 54°, pitch −10°, rotazione di 22,5° per passo. Il primo tentativo FP32 con fino a tre maschere iniziali e il secondo con una sola si sono interrotti per la soglia di memoria. Il terzo usa una sola maschera per panorama e converte i pesi e l'ingresso visivo in BF16 in memoria. Le misure del detector sulle 16 viste restano in FP32.

La prima prova BF16 ha cercato una maschera iniziale nelle prime quattro viste. Il test esteso cerca la prima vista idonea fra le 14 che hanno due viste successive. Sceglie quella con punteggio più alto tra le maschere che conservano almeno il 20% dell'area iniziale dopo la proiezione sulla vista successiva. SAM inizializza il tracker con quella maschera e la propaga per due passi senza nuove rilevazioni. La proiezione usa la rotazione nota e l'ottica rettilineare dei panorami. Il controllo sulla prima coppia di immagini ha dato una correlazione dei pixel in scala di grigi di 0,999 nell'area comune per entrambi i panorami.

Per ogni passo si confronta la maschera del tracker con la maschera iniziale riproiettata alla rotazione cumulata. Si valuta solo il caso in cui la proiezione raggiunge almeno il 20% dell'area iniziale. La presenza richiede una maschera non vuota con probabilità ≥ 0,50. L'IoU misura la coerenza con la proiezione, che dipende dalla qualità della segmentazione iniziale. La prova assume lo stesso centro ottico e non misura la robustezza a traslazioni o parallasse.

Con i sei prompt degli arredi, Lebombo non ha fornito una maschera iniziale idonea. La prova separata con `--context` cerca solo in Lebombo con `window`, `door` e `plant`. I risultati sono in [tracking.json](tracking.json) e [tracking-context.json](tracking-context.json). I tempi includono l'estrazione delle feature della vista successiva, la propagazione e la sincronizzazione MLX.

| Panorama | Rotazione cumulata | Tempo del passo | Presenza | IoU con la proiezione |
| --- | ---: | ---: | --- | ---: |
| Artist Workshop | 22,5° | 2.322 ms | Sì | 0,946 |
| Artist Workshop | 45° | 3.225 ms | Fuori criterio di area | — |
| Lebombo con prompt aggiuntivi | 22,5° | 2.309 ms | Sì | 0,125 |
| Lebombo con prompt aggiuntivi | 45° | 2.978 ms | Sì | 0,109 |

Entrambe le prove BF16 hanno raggiunto 7,48 GiB di picco MLX e 0,51 GiB di picco RSS. Il primo salto è riuscito per una maschera in Artist Workshop e ha dato un'IoU bassa in Lebombo anche con presenza positiva. La prova indica che la sola presenza del tracker è insufficiente per associare gli oggetti tra viste. I due esempi sono troppo pochi per stimare un tasso di successo.
