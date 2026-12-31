# RoomLego 0.14 · 31 dicembre 2026

[Confronto di prodotti, algoritmi e modelli](research.md) · [Test di sincronizzazione e Cloud Run](cloud.md) · [Uso della misura AR](../../../android/README.md#misurazione-opzionale)

## Diagnosi di una scansione guidata

Il replay locale della 0.13.3 ha riprodotto esattamente gli arredi della proposta originale in coda. La ripresa privata ha fornito 16 fotogrammi in circa 67 secondi, campo orizzontale 53,85°, inclinazione da circa −12° a −20,5° e scarto di chiusura di circa 15°. La stanza era dichiarata di 5 × 3,5 m, senza calibrazione. Queste dimensioni sono stime. Nella sessione archiviata erano presenti circa 6.800 campioni per ciascuna delle tre serie di sensori, orientamento, accelerometro e giroscopio. L’Edge usa la posa di ciascun JPEG. Le serie grezze restano locali.

Il Mac esegue YOLO-World v2 L, un passaggio aggiuntivo per le aperture, CLIP ViT-B/32 per i ritagli e Depth Anything V2 Metric Indoor Base. Il profilo Aula calibrato salta CLIP e profondità e verifica per riproiezione le misure degli arredi. Nella ripresa domestica, solo 11 delle 16 coppie adiacenti avevano corrispondenze SIFT affidabili. La chiusura tra ultimo e primo fotogramma richiedeva circa −9,55°. Il controllo globale ha mantenuto gli orientamenti del sensore. Il fatto che il servizio disponga anche di VGGT-Omega non significa che le sue pose siano state adottate. Nella richiesta originale il server ha impiegato circa 31,6 s per l’inferenza e 15 ms per la fusione. Sono arrivati 2.256.067 byte al Mac e 7.392 byte di JSON al cloud.

### Come cambia la fusione

- I contorni di oggetti larghi che escono da un bordo e rientrano dal successivo sono confrontati prima di proiettarli sulle pareti. Servono inizio e fine visibili, una vista intermedia piena, livelli angolari compatibili e una sola continuazione possibile. Il confronto include il passaggio da 15 a 0. Un primo controllo di somiglianza visiva applicato anche ai bordi sottili ha lasciato due proposte e 33 sovrapposizioni. I ritagli troppo diversi per estensione ora usano la geometria.
- Una singola sagoma rettangolare ha portato le coppie sovrapposte da 31 a 33. Quando la traccia del divano passa su una parete adiacente e almeno tre punti di profondità per lato sostengono una svolta, il motore stima due sezioni contigue. Nel replay le sette viste consecutive da 3 a 9 sono diventate due parti modificabili della stessa ipotesi a L. La profondità della seduta è da catalogo. Non esiste un vincolo rigido che colleghi le due parti nell’editor.
- Anche con un giro globalmente incerto si riusano le corrispondenze SIFT delle singole coppie valide. Si controllano etichetta, parete, copertura reciproca, dispersione dei punti e assenza di concorrenti. Sono esclusi banchi, tavoli e sedute da questa seconda fusione. I punti restano in memoria sul Mac. Nessuna modifica alle otto foto, alla modalità Aula calibrata o alle stanze già sincronizzate.

### [Replay fattoriale, 25 combinazioni](replay.csv)

Una coppia è contata se l’intersezione in pianta copre almeno metà dell’area minore. L’indice può includere una sedia sotto un tavolo e un televisore sopra un mobile. Il numero di incroci tra sezioni di divano usa invece una soglia di 0,0005 m² per includere anche piccoli incroci.

| Profilo | Coppie iniziali | Solo punti comuni | Solo contorno e angolo | Entrambi | Arredi finali |
|---|---:|---:|---:|---:|---:|
| YOLO | 44 | 35 | 44 | 35 | 37 |
| YOLO + CLIP | 44 | 35 | 44 | 35 | 37 |
| + Depth V2 Small | 31 | 22 | 31 | 22 | 36 |
| + Depth V2 Base | 31 | 22 | 30 | 21 | 36 |
| Base, dimensioni dichiarate aumentate del 40% | 27 | 16 | 28 | 17 | 35 |

A scala originale, Base scende da 41 a 36 arredi, da 31 a 21 coppie (−32,3%) e da tre a due sezioni di divano con zero intersezioni reciproche. Le sei aperture sono rimaste sei. Un conteggio invariato non conferma che siano tutte corrette. Nel controllo con 7 × 4,9 m le sovrapposizioni sono ancora meno, ma la sagoma del divano torna rettangolare. Ottimizzare il solo conteggio sarebbe fuorviante. Restano da verificare oggetti sulle superfici, porzioni della stanza accanto, tavolini, etichette e distanza dai muri. Il campione è stato usato nello sviluppo e non ha un rilievo di riferimento.

Il profilo attivo resta Base. Il singolo punto di differenza rispetto a Small non basta per stabilire una superiorità generale. Le prove con SAM 3.1 hanno incontrato prima un ambiente temporaneo con metadati di dipendenze incompleti, poi la protezione di memoria su M2 Pro da 16 GB. Anche con BF16 e riducendo i sei prompt al solo divano non è stata completata una serie. Nessun risultato parziale è incluso nel confronto. Per riprovare, usare [l’ambiente SAM](../../sam31/README.md) e [sweep_labels.py](../../sam31/sweep_labels.py) con il percorso privato dell’archivio ed eventualmente `--label sofa`.

## [400 simulazioni](holdout.csv)

Stessi semi del [controllo 0.13](../vision-13/holdout.csv), sole righe `frames=16` e `solid=1`. Due livelli di occlusione per 100 semi in ciascun ambiente. Gli abbinamenti sono uno a uno per categoria. Le soglie in tabella sono cumulative.

| Ambiente | Versione | Proposte totali | Entro 30 cm | Entro 60 cm | Entro 1 m |
|---|---|---:|---:|---:|---:|
| Misto | 0.13 | 3.339 | 634 | 1.265 | 1.537 |
| Misto | 0.14 | 3.302 | 643 | 1.266 | 1.537 |
| Aula | entrambe | 10.146 | 1.480 | 3.018 | 3.847 |

Le 200 righe di aula restano identiche. Il simulatore perturba le pose e i riquadri, perde osservazioni e introduce errori di classe. Non produce immagini con cui provare SIFT. La stabilità delle file simulate protegge da una regressione geometrica. La resa sui banchi reali rimane da misurare.

## Verifiche e riproduzione

- Su Huawei ANE-LX1, Android 9, la chiamata SDK `checkAvailability` ha restituito `SUPPORTED_INSTALLED`. La verifica non ha aperto la fotocamera. Restano da provare il tracciamento del pavimento, la deriva del percorso e l’errore in metri. La 0.14 build 18 è stata installata come aggiornamento. Dal telefono, dopo l’installazione, HTTPS 200 su Edge, API e Vision e limite di 16 frame sull’Edge.
- Android ha compilato sia debug sia release. Per ogni variante 124 test JVM superati. Lint senza errori, con 24 avvisi e una segnalazione informativa per variante, inclusi orientamento bloccato e aggiornamenti dipendenze. I test coprono rotazione, scala, rumore, ordine degli angoli e rifiuto di geometrie incoerenti. Nessuna misura fisica è stata ricavata da questi test.
- Vision ha superato 314 test standard e il test facoltativo con i pesi reali, eseguito separatamente. API ha superato 15 test locali. La [prova cloud](cloud.md) include sia l’errore iniziale sia la ripetizione dopo la correzione.

Dalla radice, con ambiente qualità, SciPy e pesi già preparati, specificare in `ARCHIVE` una directory privata con manifest e sedici JPEG. Per usare anche il controllo opzionale delle pose impostare `ROOMLEGO_OMEGA` come sul Mac. Lo script stampa solo conteggi aggregati su stdout, con tipo di posa e numero di coppie valide su stderr.

```sh
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks:$PWD/benchmarks/multiview"
export HF_HUB_OFFLINE=1 YOLO_OFFLINE=true OMP_NUM_THREADS=3
python_quality="$PWD/edge-cloud/vision/.venv-quality/bin/python"
"$python_quality" benchmarks/multiview/guided_replay.py "$ARCHIVE" > /tmp/roomlego-replay.csv
"$python_quality" - <<'PY' > /tmp/roomlego-holdout.csv
from holdout import trials
import csv, sys
rows = list(trials(only_solid=True))
out = csv.DictWriter(sys.stdout, fieldnames=rows[0], lineterminator="\n")
out.writeheader()
out.writerows(rows)
PY
```

Le proposte complete, le immagini, i dati dei sensori, le credenziali e il confronto grafico del locale privato restano fuori dal repository.
