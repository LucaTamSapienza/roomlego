# RoomLego 1.0-rc2 · 31 dicembre 2026

[Guida Android](../../../android/README.md) · [Protocollo sul campo](../../../docs/field-demo.md) · [Visita della RC1](../rc1/demo.html)

La build 21 permette di correggere la proposta v0 in entrambe le viste. Il motore attivo sul Mac continua a produrre la stessa proposta iniziale. Il nuovo controllo sperimentale dei varchi rimane disattivato.

## Dal giro alle correzioni

Le schermate provengono dall'emulatore Android 15 a 360 dp di larghezza. La stanza della fotocamera virtuale e l'aula di prova sono due scene indipendenti.

| Posizione e tolleranza | Invio all'Edge | Scelta sulla parete |
|---|---|---|
| ![Quadrante al settimo fotogramma](schermate/quadrante.png) | ![Una sola barra nel dialogo](schermate/inviofinale.png) | ![Porta, varco, arco e finestra](schermate/parete.png) |

| Spostamento e rotazione | Modifica di un arco | Stessa bozza in pianta |
|---|---|---|
| ![Sedia ruotata e spostata](schermate/sedia.png) | ![Arco selezionato](schermate/arco.png) | ![Aula dopo la correzione](schermate/pianta.png) |

- Due giri con fotocamera virtuale e rotazione simulata sono arrivati a 16/16, con ritorno all’editor tramite Edge e API locali. Il secondo invio è stato ritardato di 9 secondi per osservare la finestra di attesa. La scena virtuale ha prodotto una pianta di 20 m² senza aperture né arredi con il backend OpenCV. Questa prova verifica il flusso di acquisizione e invio.
- Nell’[aula sintetica](../../../scripts/demo-classroom.py) una sedia è passata da 180° a 270° ed è stata spostata nel corridoio. Sulla parete destra sono stati inseriti un varco e un arco. Abbiamo convertito l’arco in finestra, eliminato la finestra e annullato entrambe le operazioni. Salvataggio, chiusura e riapertura hanno conservato le modifiche. Un ulteriore spostamento dell’arco è stato annullato prima della pubblicazione.
- Dopo la pubblicazione v1 nel progetto Docker isolato, il secondo utente ha letto 56 arredi, 1 porta, 1 varco, 1 arco e 3 finestre. La vista 3D della stanza pubblicata ha mostrato i soli comandi di navigazione. Nessuna pianta di prova è stata pubblicata nel progetto GCP.

## Rilevamento dei passaggi

La [variante sperimentale](../../../edge-cloud/vision/passage_recovery.py) usa un vocabolario YOLO-World dedicato alle aperture senza anta. Scarta i riquadri ambigui e cerca un salto di profondità fra parete e interno del passaggio. Per proporre un varco richiede due viste compatibili e una posizione per ciascuno stipite. Il [replay](../../multiview/README.md#varchi-aperti) usa il profilo qualità a 16 viste fuori da Aula. Tutte le elaborazioni sono locali. Nel repository rimangono i conteggi aggregati.

| Scena | Riquadri iniziali | Selezionati | Varchi recuperati | Aperture finali | Arredi | Standard | Variante |
|---|---:|---:|---:|---:|---:|---:|---:|
| Soggiorno | 2 | 0 | 0 | 4 | 35 | 41,22 s | 39,45 s |
| Corridoio | 3 | 0 | 0 | 2 | 24 | 21,07 s | 25,41 s |
| [Small Empty Room 1](https://polyhaven.com/a/small_empty_room_1) a −10° | 2 | 0 | 0 | 2 | 1 | 13,20 s | 17,50 s |

Gli stessi byte hanno prodotto geometria, aperture e arredi identici fra i due percorsi in ciascuna scena. Nel soggiorno la proposta contiene due porte e due finestre. Restano assenti i due passaggi aperti segnalati dall’utilizzatore. I due riquadri iniziali sono osservazioni su singole immagini e potrebbero rappresentare lo stesso oggetto. Nessuna osservazione ha superato i filtri di confidenza, forma e conflitto con altre classi. Di conseguenza il controllo di profondità sui nuovi candidati non è entrato in funzione. La prova non misura la sua efficacia su immagini reali. I [15 casi controllati](../../../edge-cloud/vision/test_passage_recovery.py) includono stipiti parziali, specchi e gruppi di viste incompatibili.

I tempi coprono una sola esecuzione per condizione a modelli caricati, esclusa la rete. Nel corridoio l’ordine è invertito. Il primo tentativo in parallelo riutilizzava il dizionario dei file già consumato da Vision, causando un errore al secondo passaggio. I tempi della tabella provengono dalle ripetizioni in serie con copie indipendenti ed emulatore spento. Per il controllo pubblico è stata usata la sequenza della [campagna 0.15](../vision-15/README.md) con dimensioni simulate di 5 × 3,5 m. Tre scene non bastano per stimare l’accuratezza in aula.

## Verifiche della build 21

| Ambito | Esito |
|---|---|
| Android | 154 test superati sia in debug sia in release. Entrambi gli APK compilati. Lint senza errori, 24 avvisi e 1 nota per variante. |
| Huawei Android 9 | Aggiornamento dalla build 20 alla 21 con conservazione dei dati. 31 test Kotlin sul dispositivo con input sintetici, inclusi direzione e tolleranza del quadrante. |
| Rete dal Huawei | HTTP 200 da Edge Wi-Fi, API Cloud Run e Vision Cloud Run. Edge dichiara il limite di 16 fotogrammi. |
| Cloud | 19 test API con emulatori Firebase. Aggiornata solo l’immagine API in Cloud Run. Verificato lo schema dei profili pubblicato dal servizio. |
| Vision | 353 test superati con pesi locali, inclusi i 15 casi della variante. Un avviso Starlette sul client di test. |
| Benchmark | 36 test superati. Il replay riguarda la qualità della proposta locale. La [campagna di rete sul campo](../../../docs/field-demo.md) resta separata. |

Resta da provare il giro fisico con la nuova guida e misurare il tempo di correzione in aula. La nuova interfaccia è stata verificata sull’emulatore. La fotocamera del telefono non è stata attivata durante questi controlli.
