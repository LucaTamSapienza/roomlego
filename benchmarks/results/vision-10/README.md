# Geometria 0.10 · 30 dicembre 2026

Il [piano di ricostruzione](../../../docs/reconstruction-plan.md) distingue qualità della cattura, stima delle posizioni e riconoscimento. Qui si misura soprattutto la seconda. Il riferimento è la [0.9.1](https://github.com/LucaTamSapienza/roomlego/tree/023c9ff). Le prove sono di sviluppo e vanno ripetute con annotazioni indipendenti in aula.

Per riprodurre le figure e il prototipo di questa pagina usare il [codice della 0.10](https://github.com/LucaTamSapienza/roomlego/tree/3de3293). Il [confronto 0.11](../vision-11/README.md) usa le modalità di calibrazione disponibili in Android.

## Centri sul pavimento

[centers.py](../../centers.py) confronta mobili dello stesso tipo con la distanza euclidea fra i centri X/Y. La soglia è 30 cm inclusi. L'assegnazione massimizza il numero di coppie valide, poi minimizza la somma delle distanze. Una proposta troppo distante genera un falso positivo e lascia un riferimento senza corrispondenza. Le stanze devono avere le stesse unità, origine, dimensioni e direzione W1. Il vecchio punteggio sulle pareti resta utile per le aperture.

[geometry_trials.py](../../geometry_trials.py) proietta le facce anteriori di oggetti noti su un sensore verticale 900 × 1200 px, con FoV orizzontale di 60°. Ritaglia il poligono visibile prima di calcolare il riquadro. Fornisce a Vision il tipo esatto e la posa esatta. La prova non include il detector, il rumore del sensore, lo spessore delle superfici o la prospettiva del bordo posteriore. Le facce non si oscurano fra loro durante la generazione delle box. Il filtro di occlusione riceve quindi anche riquadri difficilmente osservabili nella realtà.

| Prova | 0.9.1 | 0.10 |
|---|---:|---:|
| 14 scene, centri abbinati su 27 | 16 | 23 |
| Proposte senza abbinamento | 12 | 4 |
| Riferimenti senza abbinamento | 11 | 4 |
| Tre file di tre banchi, centri abbinati | 9/9 | 9/9 |
| Rollio ±10°, centri abbinati | 0/4 | 4/4 |
| Oggetto diviso fra due foto a 3,2 m | 0/3 | 3/3 |
| Stesso caso a 2,1 m, piedi fuori campo | 0/3 | 0/3 |

Il controllo del rollio riproduce la convenzione di [SensorManager](https://developer.android.com/reference/android/hardware/SensorManager#getRotationMatrix(float%5B%5D,%20float%5B%5D,%20float%5B%5D,%20float%5B%5D)). Con il lato destro sollevato, il raggio di un pixel a destra del centro deve puntare più in alto. Il vecchio test sintetico riutilizzava la stessa convenzione errata del proiettore. Un test indipendente usa le righe della matrice Android.

### Oggetti vicini e ripetuti

In 810 configurazioni si variano distanza, posizione o spazio fra due oggetti, fase iniziale e rollio. Cinque viste ruotate di 45° osservano scrivanie, letti e divani. **Eccedenze** somma, per ogni scena, il numero di proposte oltre il numero reale quando positivo. Non indica quanti oggetti siano sicuramente duplicati.

| Configurazione | Centri entro 30 cm, 0.9.1 → 0.10 | Eccedenze, 0.9.1 → 0.10 |
|---|---:|---:|
| 405 scene da un oggetto | 74 → 159 su 405 | 444 → 289 |
| 405 scene da due oggetti | 159 → 364 su 810 | 691 → 462 |

Nessuna di queste scene finisce con meno proposte del numero di oggetti. Restano molti falsi positivi e posizioni lontane dal centro corretto. La fusione dei soli contorni non fornisce una misura di profondità.

Per ripetere il confronto dalla radice con l'ambiente Vision completo di NumPy, OpenCV e SciPy, usare lo stesso generatore su entrambe le versioni.

```sh
work=$(mktemp -d)
git archive 023c9ff:edge-cloud/vision geometry.py | tar -x -C "$work"
PYTHONPATH="$work" python benchmarks/geometry_trials.py > "$work/old.json"
PYTHONPATH=edge-cloud/vision python benchmarks/geometry_trials.py > "$work/new.json"
```

Per una prova misurata eseguire `python benchmarks/centers.py proposta.json riferimento.json`. Entrambi i file contengono una lista `furniture` con `type`, `x_m`, `y_m`. Tenere questi file fuori da Git. In presenza di oggetti diversi con lo stesso centro, la metrica non verifica da sola orientamento e dimensioni.

## Campo visivo e inclinazione

Prova sui panorami pubblici [Artist Workshop](https://polyhaven.com/a/artist_workshop) e [Lebombo](https://polyhaven.com/a/lebombo). Abbiamo generato otto viste distanziate di 45° secondo la [procedura di replay](../local/README.md#ripetere-il-replay), mantenendo dimensioni dichiarate convenzionali e stessa posizione. Nella variante verticale il filtro FFmpeg usa `w=1080:h=1440:h_fov=54:v_fov=VFOV:yaw=YAW:pitch=PITCH`, con VFOV pari a 2 atan(4/3 tan(27°)) in gradi. Impostare nel manifest `capture_fov_deg=54` e lo stesso pitch delle immagini.

| Scena e assetto | Rilevazioni di arredi | Taglio inferiore | Basi accettate sul pavimento |
|---|---:|---:|---:|
| Artist Workshop, orizzontale 62°, pitch 0° | 33 | 20 | 0 |
| Artist Workshop, verticale 54°, pitch 0° | 25 | 14 | 1 |
| Artist Workshop, verticale 54°, pitch −15° | 40 | 7 | 5 |
| Lebombo, verticale 54°, pitch 0° | 4 | 0 | 0 |
| Lebombo, verticale 54°, pitch −15° | 4 | 0 | 0 |

Sono conteggi prima della fusione. Il cambiamento d'inquadratura modifica anche gli oggetti presenti nelle foto. Una base accettata indica che la stima supera i controlli geometrici. Non dimostra che la posizione sia giusta.

## Profondità sperimentale

[depth_hints.py](../../../edge-cloud/vision/depth_hints.py) valuta una seconda ipotesi per oggetti con base tagliata. Confronta le stesse box prima e dopo l'aggiunta di profondità. Usa la [convenzione ottica del progetto Depth Anything](https://github.com/DepthAnything/Depth-Anything-V2/blob/main/metric_depth/depth_to_pointcloud.py) e controlla omogeneità, altezze plausibili, limiti della stanza e coerenza con il taglio inferiore. Le superfici sospese e i monitor rimangono esclusi. Le soglie sono sperimentali. La stima assoluta del modello può avere errori di scala.

Sui due panorami, con entrambe le pose verticali e la vista orizzontale, nessuna posizione finale ha ricevuto una nuova distanza utile. Sulla variante verticale inclinata di Artist Workshop una singola esecuzione CPU sul Mac ha richiesto circa 3,2 s per YOLO e altri 2,2 s per il calcolo della profondità. Sono tempi di calcolo locali, esclusi il caricamento iniziale e il trasporto. **La profondità resta offline.**

Con pesi locali già preparati, dalla directory `edge-cloud/vision` si può usare `python depth_hints.py /percorso/burst`. Il comando stampa i conteggi. L'opzione `--include-plan` include nel JSON anche le due piante private, sotto `assisted` ed `experimental`. Non avvia richieste HTTP di ricostruzione e non modifica le stanze.

## Aula con 50 solidi

[room_trials.py](../../room_trials.py) proietta gli otto vertici di ogni ingombro della [demo](../../../scripts/demo-classroom.py) nelle otto foto. Tiene 24 banchi, 24 sedie, la cattedra e la poltrona. Inquadra dal centro di una stanza 9 × 8 m con campo orizzontale 54°, lente a 1,45 m e inclinazione −10°. Il riferimento comprende tutti i 50 oggetti. Le box possono sovrapporsi ma la generazione non nasconde le parti coperte da altri solidi. Il rilevatore è ideale e anche una sedia è trattata come un parallelepipedo pieno. Queste ipotesi favoriscono la stima dal bordo superiore.

| Metodo sullo stesso giro | Proposte | Entro 30 cm | Entro 60 cm | Entro 1 m |
|---|---:|---:|---:|---:|
| 0.9.1 | 61 | 2 | 6 | 11 |
| 0.10 | 60 | 3 | 7 | 12 |
| 0.10 con margine di esclusione 1,5% | 60 | 1 | 5 | 10 |
| Bordo alto, asse dichiarato e lente al punto previsto | 51 | 49 | 50 | 50 |

Nella proposta 0.10, 22 dei 28 banchi da studente hanno l’asse sbagliato. La prova dal bordo alto riceve l’asse come dato. Nessun punteggio sui centri verifica l’orientamento. A pitch 0°, −10° e −20° la 0.10 ha rispettivamente 2, 3 e 5 centri entro 30 cm. Con dodici foto a −10° ne ha 4 su 67 proposte.

Il [prototipo](../../row_estimate.py) stima il centro dai piani tangenti al bordo superiore e a uno o due lati visibili del riquadro, conoscendo dimensioni convenzionali e orientamento. Per due osservazioni in foto diverse richiede una corrispondenza reciproca univoca entro 25 cm. Non usa la griglia, il numero di file o gli identificativi reali. Confronta quattro tipi di arredo. La variante calibrata riceve la posa esatta della lente, incluse posizione e distanza dall’asse di rotazione. Mantiene le stesse dimensioni convenzionali.

| Variazione singola | Ordinario | Bordo alto | Bordo alto con lente calibrata |
|---|---:|---:|---:|
| Nessuna | 3 | 49 | 49 |
| Lente a 1,30 m | 5 | 4 | 49 |
| Lente a 1,60 m | 1 | 6 | 49 |
| Asse spostato di 40 cm | 3 | 3 | 49 |
| Lente a 30 cm dall’asse | 0 | 8 | 49 |
| Arredi più alti di 8 cm | 3 | 14 | 14 |
| Riquadri perturbati fino al 2% del lato, seme 42 | 4 | 39 | 39 |

Valori entro 30 cm su 50 riferimenti. Misurare la posizione aiuta quando l’errore deriva dalla fotocamera. Restano da verificare su scatti reali le altezze, la visibilità dello schienale, il rilevamento dei piani dei banchi e i casi con oggetti non allineati.

### Giunzioni e sovrapposizione

Con FoV 54° e passo 45° la fusione prima del raggruppamento ricompone 236 dei 250 casi con due tagli complementari. A 50° ne ricompone 248 su 270. Con due oggetti distanti 12 cm il controllo non unisce frammenti di mobili diversi in nessuna delle 270 scene per passo. I numeri riguardano il solo passaggio di giunzione su facce sintetiche. Con FoV 45° e passo 45° il recupero scende a 35 su 261. Evitare di generalizzare a fotocamere più strette.

### Ripetere le prove

Dalla radice del progetto con Python dell’ambiente Vision completo e la directory temporanea della prova precedente.

```sh
PYTHONPATH="$work" python benchmarks/room_trials.py
export PYTHONPATH=edge-cloud/vision
python benchmarks/room_trials.py --with-seams --fov 54
for method in no-join margin top calibrated transverse; do
  python benchmarks/room_trials.py --method "$method"
done
python benchmarks/room_report.py > "$work/aula.html"
```

Per confrontare i quattro tipi su un burst reale, preparare un riferimento in metri nello stesso sistema di coordinate. Il file facoltativo delle misure ha una voce per tipo, ad esempio `{"student_desk":[0.8,0.5,0.74],"chair":[0.45,0.45,0.9]}` in ordine larghezza, profondità e altezza. Sostituire tutti i valori di esempio con quelli osservati.

```sh
cd edge-cloud/vision
PYTHONPATH=. python ../../benchmarks/row_estimate.py /percorso/burst \
  --height 1.45 --offset-x 0 --offset-y 0 --radius 0 \
  --reference /percorso/riferimento.json --sizes /percorso/misure.json
```

`--offset-x` è lo spostamento dal centro verso W2, `--offset-y` verso W3. `--radius` misura la distanza orizzontale della lente dall’asse di rotazione nella direzione dello scatto. Usare `--transverse` per banchi paralleli a W2. L’opzione `--include-centers` stampa anche le posizioni, da tenere private. L’output sperimentale contiene solo i centri per la valutazione offline.
