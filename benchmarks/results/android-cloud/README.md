# Android 0.8, Edge sul Mac e Vision su Cloud Run

Il 29 dicembre 2026 abbiamo eseguito due sessioni da 15 richieste ciascuna. In ciascuna sessione l'emulatore Android 15 ha generato un burst sintetico di otto JPEG da 1280 × 1600 px. Il primo percorso usa HTTPS diretto verso il Mac senza ADB reverse. Il secondo e il terzo usano HTTPS verso Cloud Run a Milano. Il telefono esegue il resize a 960 px con OpenCV prima del terzo invio. L'Edge nativo e il container Linux amd64 eseguono il codice Vision di `db4a875` con YOLO-World e gli stessi pesi. Questi risultati descrivono il percorso di rete dell'emulatore sul Mac.

## Sessione con una nuova connessione per ogni invio

[CSV con le 15 richieste](fresh.csv) · [Report HTML autonomo con grafici](report.html)

| Destinazione | HTTP 200 | Mediana totale | IQR | Mediana inferenza | Corpo inviato |
|---|---:|---:|---:|---:|---:|
| Edge sul Mac | 5/5 | 783,6 ms | 7,3 ms | 504,4 ms | 397.798 B |
| Cloud Run, originali | 5/5 | 3.780,8 ms | 377,8 ms | 2.402,8 ms | 397.798 B |
| Cloud Run, ridotte | 5/5 | 3.154,4 ms | 322,6 ms | 2.245,4 ms | 213.610 B |

La riduzione ha richiesto una mediana di 89,3 ms, già inclusa nel totale. Il corpo della richiesta è diminuito del 46,3%. Il tempo minore sul Mac include il vantaggio dell'inferenza più rapida su questa macchina. La sola differenza dei tempi totali non isola l'effetto della rete. Tutte le inferenze della seconda sessione seguono la prima inferenza dei rispettivi processi.

## Cosa è cambiato dopo la prima sessione

Il [CSV iniziale](initial.csv) contiene 3 successi e 2 errori su 5 tentativi Edge. Per visualizzare questa sessione separatamente, sostituire `fresh.csv` con `initial.csv` nel comando seguente e scegliere un altro file di output. Il client riutilizzava le connessioni fra richieste. Due invii all'Edge hanno restituito `IOException` e `SSLException` entro 11 ms dopo le prove Cloud. La sequenza è compatibile con la chiusura del socket inattivo da parte del server. Per rendere confrontabili i tentativi il laboratorio ora apre una connessione nuova per ogni richiesta verso tutti e tre i target e disabilita la ritrasmissione automatica del multipart. Il costo di connessione rientra nei tempi. I burst sono stati generati separatamente. La prima sessione include anche le prime inferenze. Tenere separate le due sessioni.

## Avvio e uso delle risorse

La revisione Cloud Run `roomlego-vision-00003-l96` ha 4 vCPU e 8 GiB. Cloud Monitoring ha registrato un campione di avvio da 13.930 ms nella finestra terminata alle 17:12 UTC. Il controllo di salute della revisione è avvenuto prima del benchmark. Il campo `first_inference` segnala la prima inferenza di un processo e non misura il tempo di avvio dell'istanza. Nei quattro campioni al minuto fra le 17:12 e le 17:15 UTC, inclusa la prova del limite multipart, il valore medio più alto osservato è stato 18,17% per la CPU e 6,61% per la RAM. La risoluzione di un minuto non consente di ricavare i picchi di una singola richiesta.

In una prova separata su questa revisione, otto JPEG di test con segmenti di commento hanno raggiunto esattamente il limite di 20 MiB per l'intero multipart. Il servizio ha accettato 20.971.520 byte e rifiutato 20.971.521 con HTTP 413. Lo stesso controllo è passato su entrambi i container locali. [Procedura](../../../infra/terraform/README.md#prova-di-integrazione-gcp).

## Riproducibilità e limiti

Dalla radice del progetto si rigenera il report con Python 3.11.

```sh
python3.11 benchmarks/report.py --deployment cloud-run --android emulatore \
  benchmarks/results/android-cloud/fresh.csv --html > benchmarks/results/android-cloud/report.html
```

WAN Edge non misurata nel benchmark. Lo zero storico di `wan_body_bytes` per Edge viene omesso dai report. La modalità benchmark esclude la pubblicazione della stanza e i retry della coda. I byte nel CSV descrivono i corpi HTTP. Per il traffico WAN servono anche verifica dei membri, connessioni, intestazioni, TLS ed eventuali retry. Nel flusso ordinario con gli stessi servizi, ogni stanza sintetica del test collaborativo ha generato 789 byte di JSON verso l'API, prima dell'aggiunta manuale delle porte. Il confronto di accuratezza, l'ACK di pubblicazione e le [90 prove su tre stanze misurate e due reti](../../README.md#controllo-del-protocollo) restano separati. Aggiungendo `--check-protocol` a questa prova sintetica si ottiene intenzionalmente il codice 1.
