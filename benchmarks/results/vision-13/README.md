# RoomLego 0.13 · 30 dicembre 2026

Il video guidato acquisisce sedici fotogrammi a passo nominale di 22,5°. Le otto foto manuali e i benchmark di rete mantengono il comportamento precedente. La scena 3D usa le stesse geometrie modificabili della pianta 2D. In questa versione il perimetro rettangolare e la scala dipendono ancora dalle misure dichiarate.

## Aule simulate

Abbiamo confrontato 8, 12, 16 e 24 viste in due aule con due livelli di occlusione. Per ogni configurazione e ciascuno dei 30 semi abbiamo ricostruito la stessa sequenza due volte. Il controllo usa il raggruppamento della 0.12. La variante riproietta ciascun solido stimato dal bordo superiore nei fotogrammi vicini e verifica se le sue dimensioni apparenti coincidono con quelle osservate. Una vista ambigua resta separata. Il risultato automatico include al massimo una rilevazione per fotogramma nella stessa traccia.

[960 prove individuali in CSV](rows.csv). Valori medi su 30 semi, con la calibrazione delle misure di banco e sedia. Le coppie di valori indicano i centri abbinati entro 30 cm e il totale delle proposte. L'abbinamento è uno a uno per categoria. Una proposta in più può essere un duplicato, un errore di posizione o una proposta per un altro oggetto.

| Ambiente | Copertura | 8 viste, controllo | 16 viste, controllo | 16 viste, riproiezione |
|---|---|---:|---:|---:|
| Aula, 50 oggetti | Completa | 46,5 / 60,1 | 49,0 / 77,4 | 48,7 / 59,4 |
| Aula, 50 oggetti | Occlusioni | 17,0 / 23,7 | 20,1 / 29,9 | 20,1 / 25,9 |
| Seminario, 25 oggetti | Completa | 22,0 / 29,0 | 23,7 / 36,3 | 23,7 / 28,9 |
| Seminario, 25 oggetti | Occlusioni | 13,2 / 18,2 | 15,1 / 22,5 | 15,1 / 19,4 |

Il guadagno principale a parità di viste riguarda le proposte in eccesso. Si perdono anche alcuni abbinamenti corretti. Nelle file molto coperte restano importanti omissioni. Abbiamo attivato il controllo geometrico solo sui video con modalità Aula. Le dimensioni dei solidi arrivano dalla calibrazione o dal catalogo. Con un banco di forma diversa o una sedia ruotata la proiezione può fallire.

La simulazione ha etichette perfette, con perturbazioni dei bordi fino all'1% della dimensione del fotogramma. Il campo orizzontale, la sua incertezza, l'altezza, l'inclinazione, la posizione e il raggio variano tra i semi. La prova con occlusione usa rettangoli ordinati dal bordo inferiore più basso e scarta quelli visibili per meno del 35%. La colonna `seen` conta gli oggetti nel campo prima dell'occlusione. Questo è uno stress test di geometria. La precisione della rete neurale e l'accuratezza in un'aula reale richiedono dati indipendenti.

Per rigenerare il CSV dal repository usare un ambiente Vision con SciPy, ad esempio quello del profilo qualità.

```sh
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
edge-cloud/vision/.venv-quality/bin/python benchmarks/multiview/rows.py --repeats 30 > /tmp/rows.csv
```
