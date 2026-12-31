# RoomLego 0.15 · 31 dicembre 2026

Il video guidato propone porte e finestre anche quando manca qualsiasi arredo. La modifica riduce soprattutto i falsi positivi. Nel campione con la fotocamera orizzontale rimane una porta mancata. Con la fotocamera puntata molto in basso la nuova versione trova meno aperture della precedente.

## Misure sulle stesse viste

Cinque panorami di locali vuoti o in allestimento, con otto aperture visibili annotate a mano. Ogni riga confronta le stesse immagini. Le colonne riportano le aperture abbinate per tipo e direzione, le proposte in eccesso e le omissioni.

| Inclinazione | 0.14 trovate | In più | Mancanti | 0.15 trovate | In più | Mancanti |
|---|---:|---:|---:|---:|---:|---:|
| [0°](openings-level.csv) | 7/8 | 7 | 1 | 7/8 | 0 | 1 |
| [−10°](openings.csv) | 7/8 | 11 | 1 | 7/8 | 1 | 1 |
| [−30°](openings-down.csv) | 4/8 | 7 | 4 | 3/8 | 1 | 5 |

Con la lente orizzontale la 0.15 trova tutte le aperture annotate senza aggiunte in quattro panorami su cinque. In [Small Empty Room 2](https://polyhaven.com/a/small_empty_room_2) entrambe le versioni perdono la porta chiusa, a filo e con la stessa finitura della parete, a tutte le inclinazioni. A −10° la 0.15 propone una porta in più in [Unfinished Office](https://polyhaven.com/a/unfinished_office). A −30° in [Small Empty Room 1](https://polyhaven.com/a/small_empty_room_1) classifica la vetrata come porta e perde la porta sul lato opposto. Completano il campione [Small Empty Room 3](https://polyhaven.com/a/small_empty_room_3) e [Small Empty Room 4](https://polyhaven.com/a/small_empty_room_4).

La sesta scena [Small Empty House](https://polyhaven.com/a/small_empty_house) contiene più ambienti, elementi di cucina e altre otto aperture annotate. Il riferimento comprende i varchi visibili, anche lontani. Si valuta separatamente perché attribuirli tutti alle pareti di un unico locale sarebbe scorretto.

| Inclinazione | 0.14 trovate | In più | Mancanti | 0.15 trovate | In più | Mancanti |
|---|---:|---:|---:|---:|---:|---:|
| 0° | 5/8 | 1 | 3 | 8/8 | 0 | 0 |
| −10° | 5/8 | 2 | 3 | 6/8 | 0 | 2 |
| −30° | 6/8 | 3 | 2 | 4/8 | 0 | 4 |

### Cosa misura il confronto

- Da ciascun panorama HDR 4K di Poly Haven si ricavano 16 viste da 720 × 960 px a intervalli di 22,5°, campo orizzontale 54°. Si varia solo il pitch. La posizione rimane fissa. Il rettangolo convenzionale di 5 × 3,5 m serve a riproiettare le direzioni, senza rilievo metrico.
- I riferimenti sono stati stimati visivamente sui pannelli prima dell’inferenza. Una vetrata ambigua conta come una finestra. Si escludono aperture interamente nascoste da tende chiuse. Gli stessi riferimenti valgono a tutte le inclinazioni, anche quando il taglio rende il bersaglio poco visibile. Questo misura anche l’effetto dell’inquadratura.
- In [openings.py](../../multiview/openings.py), `d` indica una porta o un passaggio e `w` una finestra. Il numero è l’azimut in gradi. Ogni predizione può coprire un solo riferimento della stessa classe entro 15° sul cerchio. L’abbinamento massimizza il numero di coppie prima di arrotondare i valori nel CSV. I duplicati contano come proposte in eccesso.
- Si confrontano i percorsi di rilevamento e fusione a posa nota. Restano esclusi errore del sensore, ricerca delle pose, parallasse, controllo di scala, profondità degli arredi, latenza di rete e attribuzione alla parete corretta. Non si può dedurre un errore in centimetri da questi risultati.
- I panorami 1, 3, 4 e la casa sono stati consultati durante lo sviluppo. Sono seguiti il 2 e l’ufficio. Alcune scene sembrano varianti degli stessi locali. Il campione è esplorativo, le tre inclinazioni ripetono gli stessi bersagli e manca ancora una prova in aula reale.
- Sui panorami aggiuntivi senza annotazioni, a −10°, i conteggi sono rimasti a 0 nella [sala scolastica](https://polyhaven.com/a/school_hall), sono passati da 10 a 6 nella [sala riunioni](https://polyhaven.com/a/church_meeting_room) e da 2 a 1 al [Blender Institute](https://polyhaven.com/a/blender_institute). Da questi conteggi non si può dedurre se le proposte eliminate fossero errate.

## Due riprese reali ricalcolate in locale

Nel corridoio la ripresa guidata da 16 fotogrammi era inclinata fra 27° e 35° verso il basso. Solo quattro coppie adiacenti su sedici avevano punti comuni SIFT affidabili. La parte alta dei passaggi era spesso fuori campo. La riproduzione del risultato precedente ha dato una porta, sette finestre e 25 arredi. Tra le finestre c’erano un quadro, aperture visibili attraverso altre stanze e due proposte larghe circa 12 cm.

| Ripresa | Aperture precedenti | Aperture 0.15 | Arredi 0.15 | Limite principale |
|---|---:|---:|---:|---|
| Corridoio | 8 | 2 porte | 25 | Il varco più ampio resta assente |
| Soggiorno | 6 | 2 porte e 2 finestre | 36 | Manca un rilievo per controllare i centri e le larghezze |

I due accessi proposti nel corridoio sono plausibili all’ispezione delle immagini. Le stime di 0,47 m e 1,27 m richiedono entrambe verifica. Sono ancora presenti arredi erronei o appartenenti ad altri locali. Il filtro **Solo aperture** agisce unicamente sulla visualizzazione. La ripresa del soggiorno mantiene le due sezioni del divano. Il confronto usa le vecchie proposte archiviate e un nuovo giro di inferenza locale, senza sovrascrivere le stanze sincronizzate.

Nel replay completo di Vision, a macchina senza altre prove pesanti, il corridoio ha richiesto circa 21 s e il soggiorno 33 s. Con il confronto sui panorami in parallelo i tempi sono saliti a 31 e 46 s. Sono singole misure di processo a modelli caricati. I due nuovi risultati sono stati validati localmente con lo schema dell’API. Il controllo ha fatto emergere una larghezza arrotondata di 0,5469 m oltre l’estremo consentito di 0,5468 m. Il vincolo ora si applica dopo aver arrotondato il centro.

### Varianti esplorate

Il detector di base e il passaggio specchiato restano invariati. In una prova diagnostica a soglia bassa si sono confrontati vocabolari aggiuntivi a 832 px sulle stesse immagini. I punteggi sono indicazioni relative al vocabolario della prova, senza calibrazione probabilistica.

| Prova | Riscontro | Decisione |
|---|---|---|
| 12 termini generici con arredi, quadri e specchi | Il quadro emerge chiaramente, ma il secondo passaggio riceve solo 0,10 come `doorway` | Mantenere i termini per le decorazioni |
| 6 termini essenziali | Circa 0,20 sul primo accesso, secondo sotto soglia | Scartata |
| 14 termini con porte bianche, vetrate e ingressi | Ulteriori falsi positivi e poco supporto da viste consecutive | Scartata |
| 10 termini con `open doorway` e `open passage to another room` | Circa 0,28 e 0,35 per i due accessi. Il quadro prevale sull’ipotesi finestra | Usata con controlli geometrici |

[La nuova fusione](../../../edge-cloud/vision/README.md#aperture-nel-video-guidato-015) unisce osservazioni parziali, controlla il contesto di decorazioni e finestre interne e segnala i tagli verticali. Nessun identificativo di stanza, nome utente o riferimento del benchmark è usato nella ricostruzione.

## Riproduzione

Dalla radice del progetto, con i [pesi del profilo locale](../../../edge-cloud/vision/README.md#profilo-locale-012) preparati. Si scaricano solo i sei panorami pubblici. I file grezzi restano nella directory temporanea.

```bash
set -e
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
export HF_HUB_OFFLINE=1 OMP_NUM_THREADS=3 YOLO_OFFLINE=true
qa="$PWD/edge-cloud/vision/.venv-quality/bin/python"
run=$(mktemp -d)
results="$PWD/benchmarks/results/vision-15"
for id in small_empty_room_{1,2,3,4} unfinished_office small_empty_house; do
  curl -fsSL "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/4k/${id}_4k.hdr" -o "$run/$id.hdr"
  for angle in -10 -30 0; do
    "$qa" benchmarks/multiview/panorama.py "$run/$id.hdr" "$run/$angle/$id" --pitch "$angle"
  done
done
(cd "$run" && shasum -a 256 -c "$results/panoramas.sha256")
for angle in -10 -30 0; do
  "$qa" benchmarks/multiview/openings.py "$run/$angle" "$run/$angle.csv"
done
diff -u "$results/openings.csv" "$run/-10.csv"
diff -u "$results/openings-down.csv" "$run/-30.csv"
diff -u "$results/openings-level.csv" "$run/0.csv"
```

## Verifiche sul dispositivo

Android 0.15, build 19, installata come aggiornamento della 0.14 su Huawei ANE-LX1. Dal telefono, risposte HTTPS 200 dall’Edge Wi-Fi con 16 viste abilitate, dall’API e da Vision su Cloud Run. Le code del Mac erano vuote, senza rifiuti. Nessun nuovo invio di foto al cloud. Il benchmark cloud a otto foto rimane quello [già misurato](../vision-14/cloud.md).

Vision ha superato 325 test con i pesi opzionali e il controllo Ruff. Android ha superato 130 test JVM per variante, debug e release. Build e lint completati, con 24 avvisi e un’informazione per variante. I test coprono raggi, contorni, punti fuori campo e chiusura del quadrilatero. La [misurazione AR](../../../android/README.md#misurazione-opzionale) resta da verificare fisicamente. Per la prossima prova conviene segnare quattro angoli visibili, ripetere da un altro punto e confrontare almeno un lato con un metro. Nel video successivo mantenere il telefono verticale e la lente all’incirca orizzontale.
