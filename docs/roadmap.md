# Roadmap e Parallelizzazione (Team da 2)

Piano operativo per portare **RoomLego** (Type A, 3-Tier) a una demo solida e a benchmark difendibili all'orale, dividendo il lavoro in modo pulito fra 2 persone.

## Stato al 31/12/2026, Android 1.0-rc3

La [build 22](../benchmarks/results/rc3/README.md) introduce la selezione multipla, i pannelli opachi e lo spostamento in pianta. La [scheda della RC2](../benchmarks/results/rc2/README.md) riporta i replay, i test sul dispositivo e le prove sintetiche. La [visita guidata](../benchmarks/results/rc1/demo.html) funziona offline.

| Ambito | Riscontro | Da completare |
|---|---|---|
| Acquisizione | Quattro punti con anteprima e altezza della lente facoltativa. Una ripresa virtuale da 16 fotogrammi ha raggiunto l’editor. | Confrontare le misure AR con il metro e contare i tocchi rifiutati sul Huawei. |
| Vision | Nel corridoio le coppie di arredi sovrapposte per almeno metà dell’area minore passano da 24 a 20. Nel soggiorno rimangono 21. | Rilevare porte, finestre e mobili in aula e su due altre scene prima di correggere la proposta. Il varco ampio del corridoio e due passaggi del soggiorno mancano ancora. |
| Android | Editor 2D e 3D sulla stessa bozza con correzione da foto, porte e finestre. La rimozione in blocco di arredi e aperture è annullabile. | Verificare su telefono il tempo necessario a correggere i varchi e le file di banchi. |
| Collaborazione | Due utenti di prova, layout di 144 m² su Docker. [Verifica Firebase e Cloud Run](../benchmarks/results/vision-14/cloud.md) su 24 m². | Ripetere con gli account del gruppo e due ambienti reali comunicanti. |
| Resilienza | Prova di recupero con API isolata. Verifiche di accesso dei membri e conflitto 409. | Interrompere fisicamente la WAN su una rete di prova con LAN attiva. Provare hotspot e notifiche sul dispositivo. |
| Benchmark | Laboratorio con mediane per percorso. [Sessioni Android su Cloud Run](../benchmarks/results/android-cloud/README.md) e prove sintetiche distinte. | Applicare il protocollo di 90 prove controllate con tre stanze misurate e due reti. |

Per le prove sul campo usare la [scheda di collaudo](field-demo.md). Il [piano di ricostruzione](reconstruction-plan.md) e le [simulazioni delle aule](../benchmarks/results/vision-11/README.md) spiegano come confrontare le proposte con misure indipendenti.

API e Vision girano su Cloud Run a Milano (`europe-west8`) con immagini Linux amd64 e da zero a due istanze per servizio. La [guida di deploy](../infra/terraform/README.md#prova-di-integrazione-gcp) descrive i controlli. La configurazione delle istanze da sola non dimostra l'autoscaling sotto carico.

## Piano iniziale di divisione del lavoro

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
