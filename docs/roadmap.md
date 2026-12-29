# Roadmap e Parallelizzazione (Team da 2)

Piano operativo per portare **RoomLego** (Type A, 3-Tier) a una demo solida e a benchmark difendibili all'orale, dividendo il lavoro in modo pulito fra 2 persone.

## Stato al 29/12/2026

| Ambito | Riscontro | Da completare |
|---|---|---|
| Android | APK 0.4 installato sul Huawei ANE-LX1 con Android 9. App provata via USB e Wi-Fi locale. L’editor gestisce finestre e arredi. | Hotspot, acquisizione privata di stanze reali e verifica di pose e nitidezza. |
| Collaborazione | Demo 0.3 con due account sullo stesso Huawei. Studio e Salotto, due stanze sintetiche da 4 × 3 m, formano un layout v1 da 24 m² verificato anche dopo il riavvio dei servizi. In una prova separata con la 0.4, una scrivania spostata da W2 a W1 nell’editor è stata confermata e riletta dall’altro account. | Account reali, servizi Cloud, listener e notifiche con Firebase configurato. |
| Test | Build debug e release riuscite, 23 test JVM superati per variante, lint con 0 errori e 19 avvisi per variante. Superati 17 test tra API, emulatori Auth e Firestore e Compose, 8 Vision e 6 sull’aggregazione dei report. | Verifiche sul deployment reale. |
| Vision | YOLO e Depth misurati sui due panorami pubblici. Provata localmente anche l’immagine `linux/amd64`. | Due stanze misurate per decidere sulla geometria automatica. Per ora si usano quote assistite. |
| Esperimenti | [30 richieste su Mac](../benchmarks/results/local/README.md) e [15 dal Huawei via USB](../benchmarks/results/huawei-local/README.md) con Android 0.3 e resize sul telefono. [Aggregazione dei CSV](../benchmarks/report.py). | Confronto su WAN e Cloud Run, tempi di pubblicazione e accuratezza su stanze annotate. |

Le prove hanno usato immagini sintetiche o panorami pubblici e servizi locali. Restano da provare le acquisizioni private, la WAN e GCP. Le caselle aperte includono le attività verificate solo in parte.

## Regola d'oro sul tempo

- **Prime 2 giornate**: spike tecnico reale su geometria, modelli vision e limiti Cloud Run, prima di scrivere l'intera app.
- **Primi 2/3 del tempo**: MVP 3-Tier funzionante (Mobile <-> Edge <-> Cloud + Lego 2D a due stanze + resilienza WAN spenta).
- **Ultimo 1/3 del tempo**: benchmark ripetibili, unit test, rifinitura demo, preparazione orale, badge GCP e ripasso *summary handout*.
- **Vista 3D estrusa**: extra ad alto impatto da fare **solo dopo** che 2D, sync e misure sono stabili.

---

## Divisione in 2 Track Paralleli

> **Prerequisito hardware**: serve almeno **1 smartphone Android fisico** disponibile fin dal giorno 1 (per CameraX, sensori MEMS reali, LAN telefono <-> PC e misure autentiche). Chi ha l'Android fisico prende idealmente **Track A**; l'altro usa l'emulatore Android Studio per testare UI/sync con un secondo account e guida **Track B**. A fine progetto entrambi studiano tutto il codice per difendere ogni modulo all'orale.

| Track | Proprietario | Aree di responsabilità |
|---|---|---|
| **Track A: Mobile Android** | _TBD (chi ha Android fisico)_ | App Kotlin (MVVM, Coroutines/Flow), acquisizione guidata CameraX + MEMS 360°, OpenCV anti-blur, Room (bozze + coda offline), editor/visualizzatore 2D + Lego Builder, Firebase Auth/Firestore client, Notifications, Unit test geometria/snap/offline |
| **Track B: Edge, ML & Cloud** | _TBD_ | Container Docker FastAPI condiviso (Edge PC & Cloud Run), integrazione YOLO-World + Depth Anything V2 (e fallback assistito), fusione parete/stanza -> JSON, API Cloud + sync Edge -> Cloud, Terraform su GCP, suite benchmark & grafici |

---

## Fasi e Milestone

### Fase 0: Spike di Fattibilità (Giorni 1-2) [Insieme]
Obiettivo: verificare subito i 3 rischi critici prima di investire settimane.

- [x] Confermare disponibilità di almeno un Android fisico e connettività LAN diretta telefono <-> PC.
- [ ] Provare anche l’hotspot del telefono per l'aula.
- [ ] Raccogliere 2 burst reali di 6-8 foto (una stanza facile e una stanza difficile/ingombra) annotando dimensioni reali col metro e angoli dei sensori.
- [x] Testare sul PC Edge **YOLO-World** (`yolov8s-worldv2`) sulle classi congelate (`door`, `window`, `desk`, `chair`, `table`, `sofa`, `bed`, `bookshelf`, `cabinet`, `person`) e **Depth Anything V2 Metric Indoor** sui panorami pubblici.
- [ ] Deployare il container reale (`roomlego-vision`, `linux/amd64`, `min_instances = 0`) su **GCP Cloud Run** e verificare: upload multipart binario sotto il tetto di **20 MiB** (limite HTTP/1 32 MiB), consumo RAM/CPU e tempi di cold/warm start.
- [ ] **Decision Gate (fine Giorno 2)**:
  - Se Depth + fusione automatica tiene l'errore sulle pareti accettabile e stabile su entrambe le stanze: si mantiene la stima automatica con conferma umana.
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
- [ ] **Track A (Mobile)**: editor, modifica degli arredi e assemblaggio 2D provati in demo. Restano da verificare gli aggiornamenti con Firebase reale.
  - Visualizzatore ed editor **2D** della singola stanza (conferma/correzione pareti, porte, mobili).
  - **Lego Builder 2D**: aggancio magnetico porta-su-porta (rotazioni 0°/90°/180°/270°, controllo non-sovrapposizione a **1 mm**, larghezza porta coerente, area totale, grafo di connettività tra stanze).
  - Storage locale in **Room** (bozze `DRAFT` + cache) e listener Firestore in sola lettura + **Notifications** locali Android su sync/nuova stanza (FCM resta opzionale post-MVP).
  - Eventuale bozza leggera on-device (task comune isolato con TFLite/NN leggera, se inclusa nel benchmark).
- [ ] **Track B (Edge + Cloud)**: sincronizzazione e retry provati con API locale. Restano le prove con servizi Cloud reali.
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
- [ ] **Extra (solo se 2D e sync sono già stabili)**: toggle **Vista 3D estrusa** dal JSON della casa/stanza (altezze convenzionali dichiarate, es. Three.js in WebView).

### Fase 4: Benchmark, Documentazione & Preparazione Orale (Giorni 16-20)
- [ ] Eseguire il **protocollo sperimentale completo** (3 stanze reali misurate col metro, 5 ripetizioni automatizzate su 2 condizioni di rete, cold vs warm start, baseline JPEG ridimensionati sul telefono, separazione inferenza pura vs commit Cloud).
- [ ] Generare CSV aggregati e grafici chiari in `benchmarks/` (latenza scomposta, byte WAN, precision/recall per classe, errore assoluto in cm prima dell'editing, confronto casi in cui conviene Edge vs Cloud).
- [ ] Aggiornare `README.md` con comandi esatti di avvio e risultati sperimentali. Sono già documentati avvio locale e risultati su Mac e Huawei. Aggiungere i risultati del protocollo completo.
- [ ] Preparare demo live + fallback video/replay dichiarato, verificare accesso al repo GitHub, compilare e inviare il **form di autovalutazione** qualche giorno prima dell'appello.
- [ ] **Individuale (entrambi)**: completare i **badge Google Cloud** su `skills.google`, verificare stato della flipped classroom e studiare il **summary handout**.
