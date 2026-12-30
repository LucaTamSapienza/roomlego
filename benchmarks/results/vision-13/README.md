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

## Mac e Google Cloud

Il test GCP del 30 dicembre ha usato il progetto per studenti a Milano, con le revisioni Cloud Run `roomlego-api-00001-4zp` e `roomlego-vision-00008-jlh`. Dopo una chiamata di preparazione su Vision abbiamo alternato l'ordine di due destinazioni per sei coppie. I due percorsi eseguono il profilo base YOLO-World v2 L sugli stessi otto JPEG sintetici da 320 × 240, con una forma scura su sfondo bianco. Corpi multipart da 18.151 byte. Le [12 misure](cloud-run.csv) includono la prima inferenza sull'Edge.

| Percorso | HTTP 200 | Mediana dell'inferenza sul server |
|---|---:|---:|
| Edge sul Mac, client ASGI nel processo | 6/6 | 3.141 ms |
| Vision su Cloud Run, HTTPS dal Mac | 6/6 | 16.289 ms |

La colonna `client_ms` registra due trasporti diversi. Per il confronto consideriamo la sola inferenza. Il Mac faceva anche altro lavoro. Le latenze del telefono su due reti, i byte WAN effettivi e l'accuratezza su vere planimetrie sono oggetto di prove distinte. La rete di casa e i dati sintetici limitano la generalizzabilità.

Il [primo tentativo](incomplete.csv) si è interrotto per `RequestNotRead` nel programma di misura, dopo il primo risultato Edge. Il client HTTP invia il multipart in streaming. Ora la misura legge Content-Length. La seconda sessione riparte dalla prima coppia. La prima riga del tentativo interrotto resta esclusa dalle mediane.

Il controllo di integrazione ha inoltre creato utenti ed edificio temporanei, verificato l'assenza di stanze dopo il benchmark, inviato una stanza sintetica da 16 viste all'Edge e una da otto con indisponibilità simulata dell'API. Il retry, la conferma di due stanze, la composizione di un layout v1 da 24 m² e la pulizia sono riusciti. Il servizio Cloud riceve JSON nel percorso ordinario. La simulazione di guasto riguarda il client nel processo di test.

Per replicare, seguire la [procedura di integrazione](../../../infra/terraform/README.md#prova-di-integrazione-gcp) con `ROOMLEGO_BENCHMARK=1`, `OMP_NUM_THREADS=3` e `ROOMLEGO_GCP_METRICS` che indica un nuovo file CSV. Il test richiede un account autorizzato nel progetto GCP e traffico verso i servizi reali.

## Huawei ANE-LX1

Compilata la 0.13 debug, build 14, ed eseguito l'aggiornamento in-place via ADB Wi-Fi dalla 0.12 build 13. Identificativo di pacchetto e versione letti di nuovo sul telefono. Due controlli HTTPS dal dispositivo hanno ottenuto HTTP 200 su Edge, API e Vision. L'Edge dichiara un limite di 16 frame. Nella prima prova il runtime Android ha lasciato una cartella di file ottimizzati sul dispositivo. Rimossa e corretta la pulizia nel secondo tentativo.

Per ripetere da macOS con JDK 21, SDK 35 e ADB già autorizzato, usare [la sonda](../../device/run.sh) con seriale, IP privato del Mac, certificato Wi-Fi pubblico, origine API e origine Vision. Il comando esegue un piccolo client HTTPS nella shell Android e cancella i propri file. Verifica gli endpoint, senza login né accesso ai dati dell'app. Resta necessario provare una ripresa fisica sul Huawei.
