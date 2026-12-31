# Percorso AR · verifica del motore

**Decisione.** Tenere la modalità sperimentale accanto al giro classico. Tra i percorsi mobili provati in simulazione, due giri sfalsati da otto foto hanno dato il risultato migliore. La verifica con RGB reali mostra ancora molti oggetti mancanti. Per una dimostrazione conviene tenere disponibili l’editor e la modalità classica.

[Confronto interattivo delle 24 stanze di validazione](compare.html) · [Guida sul telefono](../../../android/WALK.md) · [Protocollo](protocol.md) · [Simulatore](../../WALK.md)

Aprire `compare.html` dal checkout in un browser. Tutto funziona offline. Le frecce cambiano stanza, il menu cambia percorso e **Solo aperture** isola porte e finestre. Le sagome tratteggiate mostrano il riferimento. La prima stanza corrisponde al primo seme. Per vedere gli errori nelle stanze lunghe scegliere anche un corridoio.

## Dal metro alla pianta

1. Il telefono conserva i quattro angoli del pavimento nella stessa sessione ARCore. L’asse fra il primo e il secondo punto definisce W1. Per ogni scatto invia centro ottico in metri, tre angoli, intrinseci normalizzati e JPEG con la stessa rotazione. Due anelli sulla bussola suggeriscono 8 direzioni e altre 8 sfalsate di 22,5°. Il movimento minimo è 45 cm fra due scatti qualsiasi. La sequenza è libera da 6 a 16 foto.
2. L’Edge usa gli stessi modelli locali di rilevamento, riconoscimento e profondità. Ogni bordo di un riquadro definisce un piano passante per la fotocamera. Per gli arredi il motore cerca posizione, dimensioni e altezza di un parallelepipedo in due orientamenti. Tiene conto di tagli ai bordi e di punti sulla superficie stimati dalla rete di profondità. Per le aperture proietta gli stipiti sulla parete e usa soglia e architrave per distinguere classi discordanti.
3. Per lo stesso oggetto osservato da più punti ricalcola l’ingombro usando tutti i riquadri associati. Due rilevamenti simultanei di sedie vicine restano separati. Le proposte isolate e tagliate richiedono evidenza più forte. La pianta 2D e la scena 3D condividono la stessa geometria modificabile. L’ingombro resta rettangolare, il verso di un mobile può richiedere una rotazione e il soffitto è convenzionale a 2,8 m.
4. Il server accetta `mode=walk` solo sul percorso Edge ordinario. La bozza resta sul telefono fino all’invio riuscito o all’eliminazione. Il Cloud riceve la pianta con il contratto `assisted` già esistente. Immagini, pose e riquadri di revisione rimangono esclusi dalla sincronizzazione. La modalità sperimentale non offre archivio privato e rielaborazione da foto.

## Verifica sintetica su 64 stanze nuove

Riferimento RC3 `e4fc15d`, separazione dei gruppi `f98294a`, modello e protocollo congelati in `2daf226`. Il simulatore produce riquadri rumorosi con occlusioni e omissioni. La dimensione della stanza è nota. I risultati misurano il solutore a valle del rilevatore. Non misurano l’accuratezza del metro, dell’app completa, del rendering 3D o della stanza dopo l’editing.

Abbinamento uno a uno per classe e distanza del centro entro 30 cm, sulla stessa parete per le aperture. F1 aggregato = 2 TP / (2 TP + FP + FN). La sovrapposizione forte supera il 50% dell’area dell’arredo minore. È un segnale di possibile conflitto anche quando si tratta di due oggetti diversi.

| Metodo | F1 arredi | TP / FP / FN arredi | Coppie sovrapposte | F1 aperture | TP / FP / FN aperture |
|---|---:|---|---:|---:|---|
| RC3 al centro | 0,354 | 336 / 866 / 363 | 362 | 0,754 | 198 / 100 / 29 |
| Nuovo motore al centro, controllo interno | 0,703 | 488 / 202 / 211 | 5 | 0,826 | 200 / 57 / 27 |
| Camminata su ellisse | 0,694 | 504 / 250 / 195 | 9 | 0,816 | 198 / 60 / 29 |
| Due giri distanti 80 cm | **0,760** | **536 / 176 / 163** | **4** | 0,796 | 195 / 68 / 32 |

L’effetto maggiore sugli arredi viene già dalla geometria con pose metriche. Aggiungere il secondo punto rispetto al controllo centrale dà +0,057 F1, con intervallo al 95% da +0,019 a +0,096. Rispetto alla RC3 gli arredi migliorano in 61 stanze, pareggiano in una e peggiorano in due, entrambe corridoi. Sui soli abbinamenti corretti l’errore medio del centro scende da 16,3 a 12,4 cm. I gruppi di oggetti abbinati dai due metodi differiscono.

**Aperture.** Rispetto alla RC3, 25 stanze migliorano, 22 pareggiano e 17 peggiorano. L’incremento aggregato di 0,042 ha intervallo al 95% da −0,006 a +0,092. Non emerge un vantaggio netto. Le aperture mancate salgono da 29 a 32 e l’errore medio della larghezza sui casi abbinati sale da 15,6 a 22,5 cm. La vista radente nei corridoi e i bordi nascosti restano problemi concreti. Controllare le porte di collegamento prima di pubblicare.

| Due giri, 16 ambienti per gruppo | F1 arredi | F1 aperture | Sovrapposizioni |
|---|---:|---:|---:|
| Soggiorni | 0,833 | 0,821 | 0 |
| Aule e uffici | 0,732 | 0,835 | 2 |
| Camere | 0,781 | 0,774 | 2 |
| Corridoi | 0,865 | 0,757 | 0 |

La famiglia aule e uffici pesa molto sui conteggi aggregati, con 474 dei 699 arredi. I corridoi ne contengono solo 37. Tutte le 256 proposte rispettano il formato e i controlli geometrici di conferma dell’API. Il controllo non richiede una corrispondenza con la stanza reale.

[Conteggi ed errori per famiglia](test-summary.csv) · [Differenze aggregate e bootstrap appaiato](differences.csv) · [Confronti stanza per stanza](by-room.csv) · Dati per [RC3](test-center.csv), [controllo centrale](test-static.csv), [camminata](test-walk.csv) e [due giri](test-short.csv).

## Controllo esterno con immagini reali

Le sei visite di [ARKitScenes](https://github.com/apple/ARKitScenes/blob/main/DATA.md) hanno fornito 96 immagini RGB con pose note, distinte dalle tre visite di sviluppo. Il rettangolo e il pavimento provengono dal rilievo. Il rilevatore ha ricevuto immagini a bassa risoluzione e la pipeline ha usato la modalità locale di qualità. I movimenti di queste scansioni non seguono il percorso guidato. Non è disponibile un giro RC3 della stessa stanza nelle stesse condizioni.

| Diagnostica | Oggetti |
|---|---:|
| Annotati nelle classi confrontabili | 47 |
| Centro in almeno un’inquadratura | 40 |
| Centro in almeno un riquadro di classe compatibile | 28 |
| Proposte nelle classi valutate | 20 |
| Abbinamenti entro 30 cm | 10 |
| Abbinamenti entro 60 cm | 13 |

A 30 cm la precisione è 50%, il richiamo 21,3% e F1 0,299. A 60 cm F1 è 0,388. Altre 10 proposte di classi non confrontabili sono escluse. Le prime due diagnostiche contano anche occlusioni e coincidenze. Non si possono attribuire tutte le differenze alla sola geometria. Le annotazioni qui valutate riguardano gli arredi. Manca una misura reale di porte e finestre. Le sei proposte superano il controllo dell’API.

[Esiti per scansione](recorded.csv) · [Controlli durante lo sviluppo](development.csv) · [Codice e mappa delle classi](../../walk_recorded.py) · [Licenza del dataset](https://github.com/apple/ARKitScenes/blob/main/LICENSE)

## Registro delle iterazioni

[78 confronti di validazione](validation.csv) comprendono tutti i percorsi provati, anche quelli scartati. Ogni riga aggrega le stesse 24 stanze. Per gli aggiustamenti dei parametri si sono riutilizzati gli stessi riquadri. I punteggi per le tre visite reali di sviluppo usano le stesse osservazioni del rilevatore da V2 a V22. I CSV permettono di consultare le prove intermedie. Il codice nel branch riproduce direttamente la variante finale. I passaggi principali sono anche nella cronologia Git.

| Variante | Cambiamento valutato |
|---|---|
| 1 | Solutore multi-vista iniziale, giro centrale, camminata, due punti distanti, due semigiri e viste verso il centro |
| 2 | Filtro delle osservazioni isolate e dei duplicati, recupero dei bordi da più viste. Aggiunti due punti vicini e quattro foto supplementari |
| 3 | Voto sulla classe delle aperture con altezza di soglia e architrave, arrotondamento delle distanze |
| 4–7 | Vincoli dalla profondità, rango del sistema, peso del bordo a pavimento, recupero dei ritagli e soglia di fiducia. V7 conserva rango e profondità |
| 8–12 | Incidenza radente, raggio di associazione, dimensioni delle sedute, altezza degli arredi alti e taglio al bordo inferiore. Allargare le associazioni ha aumentato alcune sovrapposizioni |
| 13–17 | Peso degli stipiti secondo incidenza, secondo calcolo della posizione dopo il vincolo sulle dimensioni, pesi per affidabilità, recupero da profondità |
| 18–21 | Rimozione separata del secondo calcolo, del recupero delle proposte deboli e del filtro sul bordo inferiore |
| 22 | A parità di F1 sui due giri, scelta della combinazione semplice. V7 con filtro di incidenza, regolarizzazione delle sedute e scarto delle proposte isolate tagliate in basso con fiducia sotto 0,75 e prive di profondità |

La V21 recuperava un oggetto reale in più entro 30 cm nelle tre visite di sviluppo, con sette proposte in più. Il passaggio da V2 a V22 mantiene 8 abbinamenti entro 30 cm e riduce le proposte da 31 a 26. Entro 60 cm gli abbinamenti scendono da 14 a 13. Nessun esempio domestico del gruppo è stato usato per scegliere la variante.

## Riproduzione

Dalla radice del progetto con Python 3.11, dipendenze Vision, SciPy e modelli locali già predisposti. Per le riprese reali usare gli ZIP ufficiali 3DOD indicati nel [protocollo](protocol.md), in una cartella esterna al repository. L’opzione `--check-input` verifica le pose e i formati. `--development` seleziona le tre sequenze di Training.

```sh
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
export HF_HUB_OFFLINE=1 YOLO_OFFLINE=true OMP_NUM_THREADS=3 OPENBLAS_NUM_THREADS=1
PY="$PWD/edge-cloud/vision/.venv-quality/bin/python"
OUT=benchmarks/results/walk
for method in center static walk short; do
  "$PY" benchmarks/walk_trials.py --method "$method" --split test > "$OUT/test-$method.csv"
done
"$PY" benchmarks/walk_summary.py
"$PY" benchmarks/walk_gallery.py
"$PY" benchmarks/walk_recorded.py "$ARKIT_ZIPS" --check-input
"$PY" benchmarks/walk_recorded.py "$ARKIT_ZIPS"
```

Per l’integrazione vedere la [prova del client Android](../../../android/WALK.md#verifica-locale-da-android-allapi). Debug e release hanno superato 172 test ciascuno, inclusa la prova facoltativa. Lint riporta 24 avvisi e zero errori per profilo. Vision con pesi locali supera 371 test. La suite dei benchmark supera 52 test con 24 sottoverifiche. La prova in Docker usa immagini sintetiche. Resta da verificare la sessione AR su un telefono reale e misurare in aula il numero e il tempo delle correzioni necessarie.
