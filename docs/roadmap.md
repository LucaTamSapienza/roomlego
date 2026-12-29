# Roadmap e Parallelizzazione (Team da 2)

Piano operativo per portare **RoomLego** (Type A, 3-Tier) a una demo solida e a benchmark difendibili all'orale, dividendo il lavoro in modo pulito fra 2 persone.

## Stato al 29/12/2026 su main `3c46e13`

Sul Huawei abbiamo installato la **0.7 via Wi-Fi** e verificato l’accesso Firebase del primo membro. La scansione reale del salotto ha prodotto una **proposta v0 su Firestore** da confermare. Al primo invio il cold start di Cloud Run ha causato un HTTP 503 durante la verifica dei membri. Il secondo tentativo ha sincronizzato 3.241 byte di JSON con una sola proposta. Sul Mac abbiamo aumentato il timeout di lettura per questa verifica.

| Ambito | Riscontro | Da completare |
|---|---|---|
| Android | Dalla 0.4 su USB e Wi-Fi alla 0.5 con revisione dei doppioni e annullamento delle rimozioni. La 0.6 ha conservato la sessione Firebase. Sull’emulatore Android 15 con la 0.7 abbiamo verificato il recupero delle bozze e il controllo di nitidezza con anteprima e scelta tra **Ripeti** e **Usa comunque**. | Provare l’hotspot in aula. |
| Collaborazione | Demo 0.3 con due account sullo stesso Huawei. Studio e Salotto, due stanze sintetiche da 4 × 3 m, formano un layout v1 da 24 m² verificato anche dopo il riavvio dei servizi. In una prova separata con la 0.4, una scrivania spostata da W2 a W1 nell’editor è stata confermata e riletta dall’altro account. Creati i due account del gruppo e l’edificio condiviso. | Verificare il login del secondo membro e la collaborazione su due stanze reali. |
| Test | Con la 0.7 sono passati 40 test JVM per variante, 26 Vision con i pesi e 6 sui report. Nelle prime prove locali sono passati anche 17 test tra API, emulatori Auth e Firestore e Compose. | Ripetere le suite sulla versione finale e provare le notifiche sul Huawei. |
| Vision | YOLO e Depth misurati sui due panorami pubblici. Provata localmente anche l’immagine `linux/amd64`. Dopo il ripristino USB, gli otto scatti della prima stanza reale sono arrivati a YOLO sul Mac. La proposta conteneva arredi ripetuti e porte mancanti. | Due stanze misurate per decidere sulla geometria automatica. Per ora si usano quote assistite. |
| Esperimenti | [30 richieste su Mac](../benchmarks/results/local/README.md) e [15 dal Huawei via USB](../benchmarks/results/huawei-local/README.md) con Android 0.3 e resize sul telefono. [Aggregazione dei CSV](../benchmarks/report.py). | Confronto su WAN e Cloud Run, tempi di pubblicazione e accuratezza su stanze annotate. |

Durante il passaggio alla 0.5, dopo l’interruzione dell’invio USB standard, abbiamo limitato il trasferimento a 3,8 MB/s e verificato lo SHA-256 dell’APK prima di eseguire `pm install -r`. Vedi la [guida Android](../android/README.md).

Il 29/12 sull’emulatore Android 15 due utenti provvisori hanno effettuato l’accesso con Firebase e letto un edificio temporaneo. Un evento simulato ha attivato il listener Firestore e una notifica Android. Una caduta di ADB ha lasciato intatta la bozza. Alla ripetizione l’app ha inviato 8 JPEG sintetici a YOLO sul Mac via HTTPS e ADB reverse. L’Edge ha sincronizzato un JSON da 790 byte tramite Cloud Run su Firestore. Il primo utente ha confermato la stanza nell’app e il secondo l’ha riletta. Dati e account temporanei sono stati rimossi.

Applicato Terraform seguendo la [guida di deploy](../infra/terraform/README.md). API e Vision con YOLO girano su Cloud Run a Milano (`europe-west8`) con immagini `linux/amd64` e da zero a due istanze per servizio. Firebase Auth usa email e password. Firestore applica le regole di accesso.

Il test di integrazione dal Mac ha coinvolto due membri Firebase temporanei e un utente esterno. Il POST di benchmark a Vision Cloud con otto JPEG sintetici ha restituito HTTP 200. In una prova separata l’outbox Edge ha inviato due JSON di test tramite ADC senza chiavi. I membri hanno confermato le stanze e assemblato un layout v1 da 24 m², riletto dall’altro utente. API e Firestore hanno negato l’accesso all’utente esterno con HTTP 403. Un aggiornamento con versione obsoleta ha restituito HTTP 409. Dati e account temporanei sono stati rimossi.

Una seconda prova dal Mac ha usato Vision YOLO nativa nel TestClient FastAPI, due membri Firebase temporanei e un estraneo. Per ciascuna stanza sono stati generati otto JPEG sintetici. Dopo la verifica della membership, il blocco del solo client HTTP dell’Edge verso l’API su Cloud Run ha prodotto `PENDING_SYNC`. Al ripristino il worker ha riprovato automaticamente. Il replay con lo stesso ID ha lasciato due proposte e due stanze in Firestore. Dopo l’inserimento manuale delle porte e le due conferme, il layout v1 da 24 m² ha restituito HTTP 409 su un aggiornamento obsoleto. Tutte le risorse di prova sono state rimosse.

La [guida di deploy](../infra/terraform/README.md#prova-di-integrazione-gcp) descrive come ripetere la prova. Restano lo stacco WAN reale in aula, le acquisizioni misurate e le ripetizioni controllate del benchmark.

## Priorità operative

1. **Due stanze reali e due account.** Misurare le stanze, una ingombra, e annotare le pose. Confrontare le proposte con le misure prima delle correzioni. Ogni membro corregge e conferma la propria stanza. Agganciare le porte e verificare che l’altro account rilegga il layout.
2. **Rete e notifiche.** Provare Wi-Fi e hotspot sul Huawei. Verificare l’IP del Mac e adeguare il certificato TLS dell’Edge se cambia. Interrompere la WAN mantenendo la LAN, controllare `PENDING_SYNC`, ripresa automatica e assenza di duplicati. Provare anche il recupero della bozza con Edge irraggiungibile e le notifiche di nuova stanza e sync.
3. **3D facoltativo.** La vista estrusa è ancora da implementare. È un extra del progetto, fuori dai requisiti del docente. Procedere solo con 2D, sync e misure stabili, a partire dalla pianta 2D validata.
4. **Benchmark e verifica finale.** Completare le 90 prove della fase 4 oltre alle 45 locali già svolte. Preparare i burst durante le acquisizioni reali.
5. **UI/UX e orale.** Solo dopo le prove pratiche rendere più intuitivo l’editor, poi verificare la demo finale e preparare l’orale.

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
- [ ] Verificare il limite di **20 MiB** per l’upload multipart binario (limite HTTP/1 32 MiB), il consumo RAM/CPU e i tempi di cold/warm start.
- [ ] **Decisione sulla geometria**:
  - Verificare le quote assistite col metro e valutare Depth come diagnostica. Considerare la stima automatica solo con errori accettabili e stabili in entrambe le stanze.
  - Se la geometria automatica è instabile: si congela subito la **modalità pianta assistita** (l'utente inserisce/conferma larghezza e lunghezza stanza, l'Edge rileva e posiziona aperture e mobili per parete con conferma umana).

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
- [ ] **Integrazione end-to-end**: test completo con **2 account** (2 stanze scansionate separatamente, sincronizzate via Cloud, agganciate a Lego).
- [ ] **Test di resilienza**:
  - Stacco WAN mantenendo LAN attiva (Edge funziona, sync differito senza duplicati).
  - Stacco Edge (app salva bozza locale in Room).
- [ ] **Unit test**: suite su snap Lego, collisioni rettangoli, rotazioni 90°, transizioni offline/retry idempotente, parsing JSON e ViewModel. I test JVM di geometria e workflow e i test API sono già disponibili.
- [ ] **Extra (solo se 2D, sync e misure sono stabili)**: toggle **Vista 3D estrusa** dal JSON 2D validato della casa o stanza (altezze convenzionali dichiarate, es. Three.js in WebView).

### Fase 4: Benchmark, Documentazione & Preparazione Orale (Giorni 16-20)
- [ ] Selezionare le foto per il benchmark **prima dell’upload ordinario**. Preparare burst autorizzati senza persone fuori dal repository. Verificare la disponibilità degli scatti e ripeterli se necessario. Inviare JPEG al cloud solo con consenso esplicito.
- [ ] Eseguire il [protocollo sperimentale](../benchmarks/README.md) con gli stessi burst su Wi-Fi e hotspot. Tre stanze misurate × tre target (Edge, Cloud Run originale e ridimensionato sul telefono) × cinque ripetizioni × due reti = **90 prove** con ID distinti. Separare cold e warm start, inferenza e conferma di pubblicazione. Misurare il traffico WAN effettivo separatamente dai byte HTTP.
- [ ] Generare CSV aggregati e grafici chiari in `benchmarks/` (latenza scomposta, byte WAN, precision/recall per classe, errore assoluto in cm prima dell'editing, confronto casi in cui conviene Edge vs Cloud).
- [ ] Aggiornare `README.md` con comandi esatti di avvio e risultati sperimentali. Sono già documentati avvio locale e risultati su Mac e Huawei. Aggiungere i risultati del protocollo completo.
- [ ] Dopo le prove, semplificare la selezione delle pareti, la correzione di porte e arredi e la conferma della stanza. Ripetere il flusso con entrambi gli account.
- [ ] Preparare demo live + fallback video/replay dichiarato, verificare l’accesso del docente al repository GitHub, compilare e inviare il **form di autovalutazione** qualche giorno prima dell'appello.
- [ ] **Individuale (entrambi)**: completare i **badge Google Cloud** su `skills.google`, verificare l’esito della flipped classroom, preparare il paper se necessario e studiare il **summary handout**.
