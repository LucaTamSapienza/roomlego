# Roadmap e Parallelizzazione (Team da 2)

Piano operativo per portare **RoomLego** (Type A, 3-Tier) a una demo solida e a benchmark difendibili all'orale, dividendo il lavoro in modo pulito fra 2 persone.

## Stato al 30/12/2026, Android 0.12

La 0.12 aggiunge il video guidato, la verifica sugli scatti conservati, il tema chiaro e un [confronto locale](../benchmarks/results/vision-12/README.md) con CLIP e profondità. La prova fisica del video sul Huawei e una verifica indipendente su stanze misurate restano aperte.

Il [piano di ricostruzione](reconstruction-plan.md) descrive i limiti delle misure dal pavimento e i prossimi test in aula. La [prova 0.11](../benchmarks/results/vision-11/README.md) confronta due aule simulate con e senza calibrazione. La verifica su fotografie reali con misure indipendenti resta aperta.

Il flusso a tre livelli è stato verificato con dati di prova. Per le misure e la demo dal vivo seguire la [scheda di collaudo](field-demo.md).

| Ambito | Riscontro | Da completare |
|---|---|---|
| Acquisizione | Sul Huawei con 0.7, il secondo invio del salotto ha sincronizzato 3.241 B di JSON e una sola v0. Il primo aveva restituito 503 durante la verifica degli accessi. Sul Mac è stato esteso il timeout. In 0.8 la chiusura del giro misura lo scarto rispetto alla prima inquadratura. | Confrontare con misure fisiche. Verificare porta e proposte duplicate prima della v1. |
| Vision | [YOLO-World v2 Large](../benchmarks/results/vision-09/README.md) sul Mac e su Cloud Run a Milano. Quote assistite e stima della posizione sul pavimento per 40 tipi di arredo. Con Aula attiva, stima da bordo alto e lati per i banchi e le sedie compatibili. Profondità opzionale sul Mac per le stanze ordinarie. | Annotare le scene e misurare gli errori prima delle correzioni. |
| Android | Posizione e altezza della lente facoltative con misure campione per Aula. Editor su pianta con rotazione e duplicazione, gruppo Aula nel catalogo e archiviazione privata facoltativa degli scatti. Vista 3D OpenGL ES in editor e assemblaggio. | Verificare l'usabilità con entrambi i membri su telefono. |
| Collaborazione | Due account Firebase temporanei sull'emulatore Android 15. Due burst sintetici via HTTPS senza ADB reverse, due porte aggiunte nell'editor, 24 m² pubblicati e riletti in 3D. Notifica locale generata da un evento di test. | Ripetere con gli account del gruppo e due ambienti reali comunicanti. |
| Resilienza | Con Edge spento restano otto foto. Con API isolata si può salvare una correzione locale e sincronizzare al ripristino. La prova GCP separata ha verificato retry, accesso negato a un estraneo e conflitto 409. | Interrompere fisicamente la WAN su una rete di prova con LAN attiva. Provare hotspot e notifiche sul dispositivo. |
| Benchmark | 45 richieste locali e [tre sessioni da 15 sull'emulatore](../benchmarks/results/android-cloud/README.md). La prima ha due errori. Le due successive hanno 15 successi ciascuna. | Le 90 prove controllate richiedono tre stanze misurate e due reti. Le prove esplorative restano separate. |
| Test | 88 test JVM per variante Android, lint con 0 errori e 22 avvisi per variante, 281 Vision con pesi, 1 Compose e 34 test offline. | Ripetere dopo altre modifiche. |

API e Vision girano su Cloud Run a Milano (`europe-west8`) con immagini Linux amd64 e da zero a due istanze per servizio. La [guida di deploy](../infra/terraform/README.md#prova-di-integrazione-gcp) descrive i controlli. La configurazione delle istanze da sola non dimostra l'autoscaling sotto carico.

## Divisione in 2 Track Paralleli

> **Prerequisito hardware**: serve almeno **1 smartphone Android fisico** disponibile fin dal giorno 1 (per CameraX, sensori MEMS reali, LAN telefono <-> PC e misure autentiche). Chi ha l'Android fisico prende idealmente **Track A**; l'altro usa l'emulatore Android Studio per testare UI/sync con un secondo account e guida **Track B**. A fine progetto entrambi studiano tutto il codice per difendere ogni modulo all'orale.

| Track | Proprietario | Aree di responsabilità |
|---|---|---|
| **Track A: Mobile Android** | _TBD (chi ha Android fisico)_ | App Kotlin (MVVM, Coroutines/Flow), acquisizione guidata CameraX + MEMS 360°, OpenCV anti-blur, Room (bozze + coda offline), editor/visualizzatore 2D + Lego Builder, Firebase Auth/Firestore client, Notifications, Unit test geometria/snap/offline |
| **Track B: Edge, ML & Cloud** | _TBD_ | Container Docker FastAPI condiviso (Edge PC & Cloud Run), integrazione YOLO-World + Depth Anything V2 (e fallback assistito), fusione parete/stanza -> JSON, API Cloud + sync Edge -> Cloud, Terraform su GCP, suite benchmark & grafici |

---

## Fasi e Milestone

I giorni indicati sono le stime del [piano iniziale](implementation-plan.md). Per le attività ancora aperte seguire le priorità operative sopra.

### Fase 0: Spike di Fattibilità (Giorni 1-2) [Insieme]

- [x] Confermare disponibilità di almeno un Android fisico e connettività LAN diretta telefono <-> PC.
- [ ] Provare anche l’hotspot del telefono per l'aula.
- [ ] Raccogliere 2 burst reali di 6-8 foto (una stanza facile e una stanza difficile/ingombra) annotando dimensioni reali col metro e angoli dei sensori.
- [x] Testare sul PC Edge **YOLO-World** (`yolov8s-worldv2`) sulle classi congelate (`door`, `window`, `desk`, `chair`, `table`, `sofa`, `bed`, `bookshelf`, `cabinet`, `person`) e **Depth Anything V2 Metric Indoor** sui panorami pubblici.
- [x] Distribuire `roomlego-vision` su **GCP Cloud Run** e verificare un upload multipart con otto JPEG sintetici.
- [x] Verificato il limite di **20 MiB** sul multipart. Registrati campioni CPU, RAM e avvio su Cloud Monitoring. I tempi della prima inferenza e delle successive sono separabili nei CSV.
- [x] **Geometria assistita**. L'utente fornisce larghezza e profondità. Vision stima aperture e arredi. I confronti con il metro restano da fare.

### Fase 1: Fondamenta & Contratto (Giorni 3-5) [Parallelo]
- [ ] **Insieme (2 ore)**: congelare il contratto JSON in `docs/technical-spec.md` (`POST /v1/reconstruct`, `RoomFloorplan`, `BuildingLayout`) e conservare 2 burst di replay per test indipendenti. In `benchmarks/` si conservano procedure e risultati. I JPEG privati restano fuori dal repository.
- [x] **Track A (Mobile)**: implementazione e build Android.
  - Scaffold Android Kotlin con **MVVM**, **Coroutines/Flow**, **Room** e **Firebase Auth**.
  - Schermata di acquisizione guidata: **CameraX** + **MEMS** (rotazione relativa + inclinazione) + radar **2D graphics** + check anti-blur **OpenCV**.
- [x] **Track B (Edge + Cloud)**: implementazione dei servizi e configurazione infrastrutturale.
  - Servizio FastAPI containerizzato (`edge-cloud/`) con endpoint multipart `/v1/reconstruct` (stesso codice per Edge PC e Cloud Run).
  - Pipeline vision (detection + aggregazione per parete + generazione JSON + eliminazione immediata foto raw sul PC).
  - Progetto **Terraform** minimale in `infra/terraform/` per Cloud Run + IAM/servizi GCP e setup Firestore.

### Fase 2: Flusso 3-Tier Completo & Lego Builder 2D (Giorni 6-11) [Parallelo -> Integrazione]
- [ ] **Track A (Mobile)**: editor, modifica degli arredi e assemblaggio 2D provati in demo. Listener Firestore e notifica verificati su emulatore Android 15. Sul Huawei restano da verificare il secondo login e le notifiche.
  - Visualizzatore ed editor **2D** della singola stanza (conferma/correzione pareti, porte, mobili).
  - **Lego Builder 2D**: aggancio magnetico porta-su-porta (rotazioni 0°/90°/180°/270°, controllo non-sovrapposizione a **1 mm**, larghezza porta coerente, area totale, grafo di connettività tra stanze).
  - Storage locale in **Room** (bozze `DRAFT` + cache) e listener Firestore in sola lettura + **Notifications** locali Android su sync/nuova stanza (FCM resta opzionale post-MVP).
  - Eventuale bozza leggera on-device (task comune isolato con TFLite/NN leggera, se inclusa nel benchmark).
- [ ] **Track B (Edge + Cloud)**: sincronizzazione e retry verificati con API locale e su GCP con distacco simulato del client Edge. Resta la prova con stacco WAN reale.
  - Collegamento reale **Edge -> Cloud**: dopo l'elaborazione locale, il PC invia il JSON validato all'API Cloud / Firestore con versioning e restituisce al telefono risultato + stato sync.
  - Gestione **WAN spenta**: se il Cloud non risponde, l'Edge restituisce comunque la pianta al telefono con stato `PENDING_SYNC` e gestisce la riconciliazione al rientro della rete.
  - Modalità **Cloud direct** (solo per il dataset di benchmark) sullo stesso container Cloud Run.

### Fase 3: Integrazione, Test & Extra 3D (Giorni 12-15)
- [x] **Integrazione locale**: test API e composizione 2D con utenti demo.
- [x] **Integrazione end-to-end con immagini sintetiche**. Due account Firebase, due burst, pubblicazione, aggancio, salvataggio e rilettura.
- [ ] **Verifica reale**. Ripetere con i due membri e le rispettive scansioni.
- [ ] **Test di resilienza**:
  - Stacco WAN mantenendo LAN attiva (Edge funziona, sync differito senza duplicati).
  - Stacco Edge (app salva bozza locale in Room).
- [x] **Unit test** su geometria, rotazioni, snap, collisioni, parsing, stati di sincronizzazione e retry.
- [x] **Vista 3D** di stanza e casa dal modello 2D. OpenGL ES, rotazione, inclinazione, zoom e altezze convenzionali dichiarate.

### Fase 4: Benchmark, Documentazione & Preparazione Orale (Giorni 16-20)
- [ ] Selezionare le foto per il benchmark **prima dell’upload ordinario**. Preparare burst autorizzati senza persone fuori dal repository. Verificare la disponibilità degli scatti e ripeterli se necessario. Inviare JPEG al cloud solo con consenso esplicito.
- [ ] Eseguire il [protocollo sperimentale](../benchmarks/README.md) con gli stessi burst su Wi-Fi e hotspot. Tre stanze misurate × tre target (Edge, Cloud Run originale e ridimensionato sul telefono) × cinque ripetizioni × due reti = **90 prove** con ID distinti. Separare cold e warm start, inferenza e conferma di pubblicazione. Misurare il traffico WAN effettivo separatamente dai byte HTTP.
- [ ] Generare CSV aggregati e grafici chiari in `benchmarks/` (latenza scomposta, byte WAN, precision/recall per classe, errore assoluto in cm prima dell'editing, confronto casi in cui conviene Edge vs Cloud).
- [ ] Aggiornare `README.md` con comandi esatti di avvio e risultati sperimentali. Sono già documentati avvio locale e risultati su Mac e Huawei. Aggiungere i risultati del protocollo completo.
- [x] Semplificata la selezione con tocco o elenco. Salvataggio locale e pubblicazione separati. Ripetuto il flusso con due account temporanei.
- [ ] Preparare demo live + fallback video/replay dichiarato, verificare l’accesso del docente al repository GitHub, compilare e inviare il **form di autovalutazione** qualche giorno prima dell'appello.
- [ ] **Individuale (entrambi)**: completare i **badge Google Cloud** su `skills.google`, verificare l’esito della flipped classroom, preparare il paper se necessario e studiare il **summary handout**.
