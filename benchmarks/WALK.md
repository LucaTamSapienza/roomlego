# Confronto a 16 scatti tra RC3 e percorso AR

Il benchmark genera stanze sintetiche, simula le detection e valuta le proposte
prima dell'editing. Misura l'effetto delle pose e della traiettoria sulla
ricostruzione. Ogni stanza ha un seed e produce una riga CSV per metodo.

[Risultati e limiti](results/walk/README.md) · [Confronto interattivo](results/walk/compare.html) · [Percorso sul telefono](../android/WALK.md)

## Esecuzione

Dalla radice del checkout, con Python 3.11 e l'ambiente Vision che include
NumPy, OpenCV, SciPy e Pydantic. I comandi usano il codice del checkout corrente.

```sh
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
PY="$PWD/edge-cloud/vision/.venv-quality/bin/python"
"$PY" -B -m unittest -v test_walk_trials
"$PY" -B benchmarks/walk_trials.py --split validation --method center
"$PY" -B benchmarks/walk_trials.py --split validation --method static
"$PY" -B benchmarks/walk_trials.py --split validation --method walk
"$PY" -B benchmarks/walk_trials.py --split validation --method short
```

Per l'esperimento finale si sostituisce `validation` con `test`
dopo aver fissato le versioni dei motori. Per salvare il CSV basta reindirizzare
stdout. I test unitari usano solo validation e casi costruiti a mano.
`center` funziona autonomamente. `static` e `walk` richiedono
`walk.reconstruct` nel PYTHONPATH. Nessun peso, immagine esterna o download.

| Metodo | Acquisizione | Motore |
|---|---|---|
| `center` | Giro centrale, 16 scatti | `geometry.fuse(meta, observations, guided_openings=True)` |
| `static` | Stessi frame, pose e detection di `center` | `walk.reconstruct(meta, observations, review={})` |
| `walk` | Percorso a 16 posizioni, stessi angoli | `walk.reconstruct` |
| `short` | Due giri distanti 80 cm, 8 scatti a 45° e secondo giro sfalsato di 22,5° | `walk.reconstruct` |
| `paired` | Due giri distanti il 32% del lato lungo | Solo validazione |
| `halves` | Due semigiri verso le estremità opposte | Solo validazione |
| `inward` | Percorso ellittico guardando verso il centro | Solo validazione |
| `extra` | 12 viste centrali, altre quattro da punti decentrati | Solo validazione |

`center` usa il modo `assisted` e la geometria RC3 assume il centro della
stanza a 1,45 m. Gli altri metodi usano il modo `walk` e le pose misurate.
Il campo facoltativo di calibrazione centrale è assente. `static` è un controllo interno per misurare
quanto cambia la ricostruzione con il nuovo motore sullo stesso giro.
Il confronto `walk` contro `static` include l'effetto del movimento sulle
occlusioni e sui riquadri disponibili.

## Protocollo e split

Protocollo registrato il 31 dicembre 2026 prima dell'implementazione. La
verifica di `videoAngle` in `Orientation.kt` e dei vincoli di `Sweep.kt`
ha portato a usare 16 azimut consecutivi a passi di 22,5° con pitch quasi
costante. Questa rettifica ha sostituito l'ipotesi iniziale di otto direzioni
ripetute a due inclinazioni, prima di generare le scene.

| Split | Seed inclusivi | Stanze | Distribuzione |
|---|---|---:|---|
| validation | 19000–19023 | 24 | 6 per famiglia, geometria ordinaria |
| test | 19100–19163 | 64 | 16 per famiglia, 48 con geometrie riservate |

Il seed identifica l'intera stanza e tutti i suoi scatti. Il resto modulo 4
sceglie soggiorno, aula o ufficio, camera e corridoio nell'ordine.
In test ogni blocco di quattro seed percorre le quattro famiglie conservando
la stessa variante geometrica. I blocchi alternano `ordinary`, `elongated`,
`square`, `offset` e `oblique` in quest'ordine. Il ciclo riparte dopo
cinque blocchi. Le varianti riservate allungano la pianta, avvicinano i lati
alla stessa lunghezza, concentrano gli arredi verso due pareti adiacenti
oppure ruotano gli arredi di 12–32° rispetto agli assi.

Le piante sono rettangolari, con orientamento casuale a multipli di 90°.
Le dimensioni ordinarie variano da 4,6 a 11,6 m sul lato lungo e da 3,7
a 8,1 m sul lato corto per le stanze arredate. I corridoi hanno lati di
6–10,5 m e 1,85–2,65 m, con uno o pochi mobili. Porte e finestre variano
per numero, posizione e dimensioni. Il generatore riserva la zona di
passaggio e lo spazio davanti alle porte, poi prova a disporre gli arredi
senza intersezioni. Le misure del catalogo sintetico sono indipendenti da
`geometry.SIZES` e variano per asse. Gruppi di sedute, scrivanie,
comodini, banchi in file con posti vuoti e mobili lungo le pareti producono
densità diverse. La pianta completa resta il riferimento anche quando
un oggetto è invisibile in tutti gli scatti.

## Acquisizione e rumore

Ogni frame ha forma JPEG verticale 1200 × 900 × 3, campo visivo orizzontale
di 54° e centro ottico a metà immagine. `fx` e `cx` sono frazioni della
larghezza, `fy` e `cy` dell'altezza. L'origine è l'angolo W1–W4, X cresce
verso destra, Y verso il basso in pianta, Z verso l'alto. L'azimut parte
da W1 e cresce in senso orario. Il roll positivo alza il bordo destro.
Le dimensioni dichiarate sono esatte per tutti i metodi.

Il giro centrale ha uno scarto fisso fino a 9 cm per asse. Il percorso
mobile aggiunge un'ellisse con semiassi pari al 21% del lato lungo e
all'8% di quello corto, con fase di 110° rispetto all'azimut. La traiettoria
dipende dalle dimensioni della stanza e dal seed, senza selezione delle
viste in base agli oggetti. L'altezza nominale varia fra 1,33 e 1,65 m.
Il pitch iniziale varia fra −16° e −8°. I singoli scatti hanno variazioni
gaussiane di azimut, pitch, roll e altezza.

La proiezione usa le pose fisiche. Le pose comunicate includono un errore
angolare comune al giro e rumore per frame. Il livello di difficoltà
`q` varia uniformemente fra 0,1 e 1 per stanza. Le deviazioni standard
sono 0,6 + q gradi per il bias, 0,45 + q gradi per il singolo angolo e
1,2 + 3,5q cm per ciascuna coordinata della camera. Gli stessi flussi
casuali per stanza, frame e oggetto accoppiano i metodi.

Un raggio per cella da 5 × 5 pixel interseca solidi tridimensionali
orientati. Il primo impatto determina la visibilità. Sedie, divani,
tavoli e banchi usano più volumi per rappresentare schienali, ripiani
e gambe. Il riquadro racchiude i campioni visibili nell'immagine.
Si scartano sagome con meno di 18 campioni, meno del 24% della superficie
proiettata in campo visibile o un lato inferiore a 25 px.

La probabilità di omissione è 0,05 + 0,10q, con incremento di 0,32 per
la frazione occlusa e 0,14 per riquadri con lato minore sotto 75 px.
La probabilità di scambio in un gruppo di classi simili è 0,03 + 0,07q.
I quattro bordi ricevono rumore gaussiano con deviazione standard
3 + 7q px, poi vengono ritagliati ai limiti dell'immagine. Un intruso
casuale per frame compare con probabilità 0,10 + 0,24q. La confidenza
dipende dalla visibilità e da rumore indipendente. Il benchmark simula
questi errori senza stimarne la frequenza su fotografie reali.

Il solutore riceve soltanto metadati e tuple `(frame, shape, detections)`
con oggetti `geometry.Detection` in pixel. La pianta, le pose fisiche,
i seed e gli indici degli oggetti rimangono nel generatore e nel valutatore.

## Lettura del CSV

Unire le righe per `split` e `seed`. Controllare che ogni metodo abbia
16 frame per stanza e che `center` e `static` abbiano lo stesso numero
di detection. Il conteggio `detections` include tutte le osservazioni
per frame. Le metriche usano le proposte finali del motore.

- `furniture_*` e `openings_*` sono calcolate separatamente. Una coppia
  richiede classe identica e distanza euclidea in pianta entro 30 cm.
  Per un'apertura serve anche la stessa parete. Gli offset seguono W1
  da sinistra a destra, W2 dall'alto al basso, W3 da destra a sinistra
  e W4 dal basso all'alto.
- L'assegnazione uno-a-uno massimizza il numero di coppie valide, poi
  minimizza la somma delle distanze. Proposte duplicate restano falsi
  positivi. `tp` conta le coppie, `fp` le proposte senza coppia,
  `fn` gli elementi reali senza coppia. `f1` vale 2TP / (2TP + FP + FN)
  e vale 1 se entrambi gli insiemi sono vuoti.
- Le colonne `*_mae_m` riportano errori assoluti medi in metri sulle
  sole coppie valide. Senza coppie il campo è vuoto. Per i mobili,
  `x_size` e `y_size` misurano gli ingombri lungo gli assi della stanza,
  inclusa la proiezione dei mobili obliqui. `height` misura l'altezza.
  Per le aperture si misura la larghezza lungo la parete.
- `furniture_strong_overlaps` conta le coppie distinte di proposte
  d'arredo con intersezione superiore al 50% dell'area della minore,
  anche tra classi diverse.

Per confrontare i metodi, calcolare la differenza di F1 per stanza e
riportarne la media complessiva e per famiglia. Affiancare i conteggi
dei falsi positivi e delle sovrapposizioni. Per gli errori dimensionali
riportare anche il numero di coppie, perché un metodo con pochi match
può avere errori bassi su un insieme più facile.
