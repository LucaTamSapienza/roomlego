# Confronto locale 0.12 · 30 dicembre 2026

Per ogni ambiente abbiamo elaborato gli stessi otto JPEG, con le stesse pose e dimensioni dichiarate. I file e le annotazioni restano sul Mac. I pesi sono preaddestrati. Queste due scene sono state viste durante lo sviluppo e non costituiscono un test indipendente.

| Scena | Profilo | Aperture | Arredi | Coppie sovrapposte | Posizioni da profondità | Possibile altra stanza |
|---|---|---:|---:|---:|---:|---:|
| A | Base | 5 | 25 | 26 | 0 | 0 |
| A | Qualità | 5 | 24 | 14 | 4 | 6 |
| B | Base | 5 | 19 | 20 | 0 | 0 |
| B | Qualità | 5 | 19 | 17 | 3 | 0 |

Una coppia entra nel conteggio quando l’area di intersezione in pianta è almeno il 50% dell’area dell’ingombro minore. È un indicatore di affollamento. Una sedia sotto un tavolo può sovrapporsi correttamente, e perdere un oggetto può migliorare il conteggio. Le sei proposte segnalate sono incluse nel risultato automatico. Se l’autore le esclude tutte, la scena A scende a 18 arredi e 8 coppie. La soglia dell’avviso nell’editor è invece l’80% fra categorie diverse.

In A, due porzioni dello stesso tavolo classificate diversamente ora producono una proposta. Un divano angolare resta rappresentato da un rettangolo. Nella stessa scena il passaggio da YOLO-World v2 L a X con il profilo di qualità ha prodotto 3 aperture, 30 arredi e 22 coppie, perdendo una porta visibile. In B, X ha prodotto 7 aperture, 16 arredi e 11 coppie. Servono annotazioni complete prima di attribuire un vantaggio generale a uno dei due detector. Per ora resta L. I modelli aggiuntivi intervengono nella classificazione dei ritagli e nel posizionamento.

## Ripetere la prova

Da `edge-cloud/vision`, dopo la [preparazione del profilo](../../../edge-cloud/vision/README.md#profilo-locale-012), usa una o più cartelle esportate volontariamente. La CLI confronta i due profili con lo stesso detector L e stampa una lista di conteggi nello stesso ordine degli argomenti.

```sh
HF_HUB_OFFLINE=1 YOLO_OFFLINE=true OMP_NUM_THREADS=3 .venv-quality/bin/python compare_quality.py /percorso/copia-a /percorso/copia-b
```

L’ambiente usa il lock del progetto e OpenCV headless 4.14.0. La CLI non richiede account, non avvia il server e non salva proposte. Il confronto esplorativo con X è separato. I test sintetici in [test_quality.py](../../../edge-cloud/vision/test_quality.py) coprono anche occlusioni, oggetti distinti, scale incompatibili e classi in disaccordo.

Per la validazione successiva, bloccare i parametri prima della raccolta e usare una stanza mai vista. Annotare classi, oggetti presenti, centri e orientamenti. Misurare precisione, richiamo, errore dei centri a 30, 60 e 100 cm e tempo di correzione. Confrontare separatamente video e foto manuali. Il [protocollo sul campo](../../../docs/field-demo.md) distingue le verifiche di geometria dai test di rete. I risultati qui sopra riguardano il motore sugli scatti precedenti.
