# Prova di integrazione · 31 dicembre 2026

Il telefono invia le foto al Mac. In uso ordinario il Mac conserva la proposta nella coda SQLite e passa al servizio API solo il JSON della stanza. La prova di rete è distinta e invia a Vision i JPEG sintetici.

## Sincronizzazione reale

Inizialmente il controllo HTTPS sul Mac rispondeva 200 ma segnalava due proposte in attesa sul listener Wi-Fi. Le credenziali utente richiedevano una nuova autenticazione. Dopo il rinnovo nel profilo dedicato abbiamo riprovato la coda e verificato le due proposte in Firestore. Entrambi i listener sono ripartiti con la nuova configurazione. Zero proposte pendenti e zero rifiutate. Nessuna riscrittura delle stanze esistenti per provare le nuove geometrie.

## Misura a parità di modello

Regione europe-west8. API `roomlego-api-00001-4zp`, Vision `roomlego-vision-00008-jlh`. Il [primo tentativo](cloud-initial.csv) ha prodotto 403 nel client di test locale, che non abilitava il percorso benchmark. La correzione abilita quel percorso nel solo test e disattiva il profilo aggiuntivo. [Sei coppie in ordine alternato](cloud-paired.csv) con otto immagini sintetiche 320 × 240, corpo di 18.151 byte. YOLO-World v2 L sui due lati.

| Destinazione | HTTP 200 | Mediana client | Mediana inferenza |
|---|---:|---:|---:|
| Edge in processo sul Mac, ASGI | 6/6 | 3.384 ms | 3.193 ms |
| Vision Cloud Run, HTTPS dal Mac | 6/6 | 16.578 ms | 16.419 ms |

ASGI esclude il trasporto Wi-Fi e la rete dal telefono. La prima inferenza è inclusa, con Vision già sollecitato dalla chiamata di preparazione. Queste misure non stimano i tempi della scansione guidata a 16 viste né la qualità del riconoscimento. Un secondo passaggio di integrazione ha verificato tre account temporanei, due stanze, ritrasmissione dopo interruzione, conferme, layout di 24 m², conflitto 409 e pulizia.

Un terzo passaggio con `ROOMLEGO_GCP_LIMIT=1` ha verificato che Vision Cloud Run accetta il multipart sintetico di 20.971.520 byte (HTTP 200) e rifiuta quello di 20.971.521 byte (HTTP 413). In questa prova le immagini hanno commenti JPEG di riempimento. È esclusa dalle mediane.

Per riprodurre usare la [procedura GCP](../../../infra/terraform/README.md#prova-di-integrazione-gcp) con `ROOMLEGO_GCP_METRICS` impostato a un percorso CSV nuovo. Resta la [matrice fisica](../../README.md) di 3 stanze misurate × 2 reti × 3 destinazioni × 5 ripetizioni, con verifica delle distanze e dei mobili in aula. I precedenti [test Android](../android-cloud/) su emulatore coprono un altro scenario.
