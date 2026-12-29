# Benchmark Lab su Huawei · 29 dicembre 2026

Il ridimensionamento sul telefono ha ridotto del **45,8%** i byte inviati e aumentato del **18,2%** il tempo totale mediano rispetto agli originali sullo stesso endpoint Cloud simulato. Il confronto riguarda un solo burst sintetico su USB.

## Metodo

Benchmark Lab Android 0.3 debug su Huawei ANE-LX1 con Android 9. La build di sviluppo precedeva l’ultimo rebuild della 0.3 e usava lo stesso codice di benchmark. L’app ha generato otto JPEG sintetici e li ha inviati via USB con `adb reverse` a due istanze locali della stessa immagine Docker arm64 sul Mac. Entrambe eseguivano YOLO-World v2 Small con limite di 4 CPU e 5 GiB per container e `OMP_NUM_THREADS=3`.

Il [CSV](huawei.csv) conserva l’intestazione e le ultime 15 righe dell’esportazione, dopo tre richieste di rodaggio. Una serie di cinque ripetizioni ha usato nell’ordine Edge, Cloud simulato con originali e Cloud simulato con JPEG ridotti sul Huawei. Tutte le righe riportano lo stesso `burst_id`, `synthetic=true`, HTTP 200 e un `run_id` distinto. La prima inferenza dei processi precede la serie.

## Risultati

Tempi in millisecondi e byte dei corpi HTTP per richiesta. Le mediane sono calcolate sulle cinque osservazioni di ciascun percorso. Le variazioni confrontano le mediane con `cloud_raw`, usando i valori prima dell’arrotondamento.

| Percorso | Totale mediano (ms) | Min–max (ms) | Inviati (B) | Ricevuti (B) | Δ tempo | Δ inviati |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Edge · `edge` | 1.892,3 | 1.787,2–2.013,8 | 393.948 | 741 | +0,6% | 0,0% |
| Cloud simulato · `cloud_raw` | 1.881,8 | 1.789,6–2.010,7 | 393.948 | 742 | riferimento | riferimento |
| Cloud simulato · `cloud_resized` | 2.224,4 | 2.145,0–2.358,0 | 213.458 | 742 | +18,2% | −45,8% |

Il resize ha risparmiato **180.490 byte** per richiesta. La scrittura del multipart è passata da 42,0 a 15,8 ms mediani. Il ridimensionamento e la ricodifica sul Huawei hanno richiesto 362,8 ms mediani, inclusi in `total_ms`. Il percorso ridotto è risultato più lento in tutte e cinque le ripetizioni. Con gli originali, Edge e Cloud simulato differiscono di 10,5 ms nelle mediane e gli intervalli si sovrappongono.

## Limiti

I due container condividono il Mac. Il campo `wan_body_bytes` contabilizza i corpi HTTP del percorso simulato. La prova copre il trasporto USB e l’elaborazione locale, con la pubblicazione disabilitata. Restano da misurare WAN, Cloud Run, avvio a freddo e conferma di salvataggio. Gli otto JPEG sintetici servono a verificare il flusso. Per valutare accuratezza e geometria servono stanze reali misurate e annotate.
