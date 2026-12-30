# Geometria 0.11 · 30 dicembre 2026

La domanda è se conoscere il punto di rotazione e le dimensioni di un esemplare aiuti a collocare banchi e sedie. La [prova 0.10](../vision-10/README.md) aveva isolato un algoritmo offline. Qui tutte le colonne usano la funzione `fuse` di [Vision](../../../edge-cloud/vision/geometry.py) su identiche osservazioni sintetiche. La modalità **Aula** presuppone che le file guardino verso W1. Si attiva esplicitamente in [Android](../../../android/README.md).

## Risultati

Ogni cella indica **centri corretti entro 30 cm / proposte totali**. La colonna Presenti indica quanti mobili sono presenti nella scena simulata. L’[abbinamento](../../centers.py) è uno a uno per tipo e distanza sul pavimento. Una proposta troppo lontana può lasciare un mobile senza corrispondenza.

| Scena | Presenti | Standard | Aula con posa presunta | Aula con posa misurata | Aula con posa e campioni |
|---|---:|---:|---:|---:|---:|
| Aula di riferimento, `down10` | 50 | 3 / 60 | 49 / 52 | 49 / 52 | 49 / 52 |
| Lente a 1,30 m, `low` | 50 | 5 / 58 | 5 / 58 | 49 / 52 | 49 / 51 |
| Lente a 1,60 m, `high` | 50 | 1 / 58 | 2 / 60 | 49 / 51 | 49 / 52 |
| Arredi più alti di 8 cm, `taller` | 50 | 3 / 60 | 13 / 58 | 13 / 58 | 49 / 53 |
| Schienali ed errori combinati, `combined` | 50 | 1 / 54 | 22 / 69 | 39 / 59 | 41 / 63 |
| Altra aula con posti vuoti, `seminar` | 25 | 2 / 29 | 6 / 31 | 16 / 30 | 22 / 29 |

Nella seconda aula con i campioni rimangono **7 proposte senza corrispondenza e 3 riferimenti senza abbinamento** a 30 cm. Tutti i 25 centri hanno un abbinamento a 60 cm. Dei 14 banchi proposti nessuno è trasversale. Nella prova combinata ci sono ancora 22 proposte senza abbinamento a 30 cm e un banco trasversale su 29 proposti. Con più proposte il numero di centri corretti può aumentare insieme al lavoro di pulizia.

## Metodo e limiti

- `standard` omette la calibrazione come nella 0.10. `assumed` attiva Aula con lente presunta a 1,45 m al centro e raggio zero. `guided` usa le coordinate, il raggio e l’altezza effettivi della simulazione. `measured` aggiunge le tre dimensioni del primo banco e della prima sedia. Le ultime due modalità ricevono misure esatte. I nomi `top` e `calibrated` restano riservati al prototipo della 0.10.
- Otto viste a intervalli di 45°, immagini verticali da 900 × 1200 px, campo visivo orizzontale di 54°. La prima aula misura 9 × 8 m. Ci sono 24 banchi, 24 sedie, una cattedra e una poltrona. Inclinazione di −10°, rotazione al centro e lente a 1,45 m salvo variazioni indicate.
- In `combined` la lente è a 1,55 m, l’asse è spostato di 40 cm a destra, il raggio è 28 cm e i mobili sono più alti di 6 cm. La proiezione distingue la seduta dallo schienale. Si perturba ogni bordo fino all’1,5% della dimensione corrispondente dell’immagine.
- In `seminar` la pianta misura 8,2 × 7,1 m. Ci sono 13 banchi e 12 sedie, corridoi asimmetrici, schienali, differenze di altezza fino a 3 cm e rumore fino all’1%. Inclinazione di −12°, lente a 1,38 m, asse 25 cm a sinistra del centro e raggio di 18 cm.
- Le due aule sono casi di sviluppo. Le etichette sono corrette per costruzione e i solidi non si nascondono a vicenda nel generatore. Il rumore usa un solo seme, 42. Nessuna foto passa per YOLO in questa prova. Il test misura la geometria a partire da riquadri disponibili. Rimangono da misurare riconoscimento, aperture e tempi di correzione in [stanze reali](../../../docs/field-demo.md).

## Riproduzione

Dalla radice del progetto con Python 3.11 e le [dipendenze Vision](../../../edge-cloud/vision/README.md) attive, eseguire i comandi seguenti. La pagina HTML è autonoma e confronta Standard, Aula con posa misurata e Aula con campioni. La variante con posa presunta è disponibile nei JSON.

```sh
work=$(mktemp -d)
export PYTHONPATH=edge-cloud/vision
for method in standard assumed guided measured; do
  python benchmarks/room_trials.py --method "$method" > "$work/$method.json"
done
python benchmarks/room_report.py > "$work/aula.html"
python -m unittest discover -s benchmarks
printf '%s\n' "$work"
```
