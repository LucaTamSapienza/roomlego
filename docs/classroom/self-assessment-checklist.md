# Checklist Form di Autovalutazione ("Project description")

Elenco delle voci del modulo ufficiale pubblicato il **24/11/2026** su Google Classroom ([link aperto](https://docs.google.com/forms/d/e/1FAIpQLSd3Hh08KZrw1M3n6VVCxyMyucc9__pYs3v6dWNTHGaufnS1XA/viewform?usp=sharing&ouid=106683079555023604391)), mappato sulle scelte reali di **RoomLego**.

> **Principio di onestà**: spuntare sul form **solo** le voci effettivamente implementate nel repository e dimostrabili con una prova concreta all'orale. Evitare di dichiarare feature decorative o di contare due volte la stessa libreria.

---

## 1. Dati obbligatori e bonus generali

| Voce del form | Stato in RoomLego | Prova / Azione richiesta |
|---|---|---|
| Email, nomi e matricole del gruppo | Obbligatorio | Compilare per entrambi i membri del gruppo |
| Descrizione del progetto | Obbligatorio | Sintesi chiara dell'architettura 3-tier RoomLego |
| **URL repository Git** | Obbligatorio | `https://github.com/LucaTamSapienza/roomlego` (verificare visibilità/accesso prima dell'invio) |
| **Edge tier (Yes / No)** | **Yes (Core)** | PC locale con Docker + FastAPI che riceve foto in LAN, genera JSON e sincronizza verso il Cloud |
| **Flipped classroom (Yes / No)** | **Yes (entrambi)** | Svolta insieme sul paper 23 (Qiu et al., EuroMLSys 2022); verificare esito *Passed* |
| **Completion Badges (0 / 1 / 2)** | Individuale | Completare su `skills.google` e verificare prova pubblica |
| **Skill Badges (0 / 1 / 2)** | Individuale | Completare su `skills.google` e verificare prova pubblica |

---

## 2. App Mobile Android

| Voce del form | Piano RoomLego | Prova concreta da preparare |
|---|---|---|
| **CameraX** | **Sì (Core)** | Acquisizione guidata multi-angolo dei frame della stanza |
| **MEMS sensors** | **Sì (Core)** | Rotazione relativa (`ROTATION_VECTOR` / giroscopio) e inclinazione per guidare la copertura 360° e verificare la deriva |
| **2D graphics** | **Sì (Core)** | Radar di cattura 360°, editor planimetria 2D della stanza e Lego Builder 2D multi-stanza |
| **Notifications** | **Sì (Core)** | Notifica reale quando il secondo account aggiunge/aggiorna una stanza dell'edificio (anche con app in background) |
| **Coroutines / Flow** | **Sì (Core)** | Pipeline sensori, chiamate di rete asincrone, sync offline e aggiornamento reattivo UI (`StateFlow`) |
| **REST API (o simili)** | **Sì (Core)** | Client HTTP multipart verso PC Edge e Cloud Run + chiamate JSON di versioning/sync |
| **GPS** | **No (tagliato)** | Evitato di proposito: poco utile indoor e fonte di dati sensibili superflui sulla pianta |

---

## 3. Processing e Librerie

| Voce del form | Piano RoomLego | Prova concreta da preparare |
|---|---|---|
| **OpenCV / image processing** | **Sì (Core)** | Controllo nitidezza anti-blur (varianza del Laplaciano) lato mobile per bloccare e ripetere scatti mossi prima dell'upload |
| **Modello NN on-device** | **Opzionale (solo se dimostrato)** | Da spuntare **solo** se implementiamo un detector TFLite realmente eseguito sul telefono per la bozza locale / benchmark (i modelli sul PC Edge **non** contano come on-device) |
| **ML Kit** | **No (salvo uso reale)** | Non inserito come OCR decorativo; usare solo se emerge un'esigenza reale |
| **Altre librerie / altro** | **Sì (opzionale 3D)** | Rendering 3D estruso dal JSON (es. Three.js in WebView) se completato in Fase 3 |

---

## 4. Storage

| Voce del form | Piano RoomLego | Prova concreta da preparare |
|---|---|---|
| **DB locale (Room, file)** | **Sì (Core)** | Room per bozze locali, cache delle planimetrie e coda di sincronizzazione offline (`PENDING_SYNC`) |
| **Cloud storage esterno** | **Valutare** | Firestore copre già i JSON leggeri delle planimetrie; spuntare solo se si integra effettivamente GCS/Firebase Storage per artefatti esterni |

---

## 5. Architettura e Qualità

| Voce del form | Piano RoomLego | Prova concreta da preparare |
|---|---|---|
| **MVVM** | **Sì (Core)** | Separazione netta UI / ViewModel / Repository / DataSource (local Room vs Edge vs Cloud) |
| **Unit test** | **Sì (Core)** | Test automatizzati su snap Lego (rotazioni 90°, collisioni), grafo porte/area, transizioni offline e retry idempotente senza duplicati |

---

## 6. Servizi Cloud (GCP & Firebase)

| Voce del form | Piano RoomLego | Prova concreta da preparare |
|---|---|---|
| **Firebase** | **Sì (Core)** | Progetto Firebase collegato all'app Android (Auth + Firestore + FCM se usato per notifiche) |
| **Authentication** | **Sì (Core)** | Login con due account reali + verifica che un account estraneo non possa accedere all'edificio |
| **Database** | **Sì (Core)** | Firestore per edifici condivisi, stanze, connessioni Lego e versioning |
| **Serverless** | **Sì (Core)** | Servizio API + container di ricostruzione su **GCP Cloud Run** |
| **VM / Container** | **Cautela (no doppio conteggio)** | Il servizio è containerizzato in Docker su Edge e Cloud Run; verificare se dichiararlo insieme a Serverless senza sovrastimare |
| **Autoscaling** | **Sì (se dimostrato)** | Configurazione istanze min/max su Cloud Run e prova sotto carico nei benchmark |
| **Terraform** | **Sì (Core)** | Cartella `infra/terraform/` riproducibile che crea effettivamente Cloud Run, IAM e risorse GCP |
| **Load Balancer** | **No (tagliato salvo bisogno reale)** | Con un solo servizio Cloud Run si evita un External LB decorativo; spuntare solo se realmente configurato e testato |

---

## 7. Checklist Pre-Orale (da chiudere 4-5 giorni prima dell'appello)

- [ ] Almeno 3-4 stanze misurate col metro, benchmark ripetuti su 2 condizioni di rete (inclusa baseline JPEG ridimensionati lato client e cold/warm start).
- [ ] Demo live provata: 2 account + Lego 2 stanze + stacco WAN (LAN attiva, Edge risponde, sync automatico al ritorno WAN) + replay dichiarato di riserva.
- [ ] Tutti gli unit test verdi e `README.md` aggiornato con istruzioni di avvio e grafici.
- [ ] Form di autovalutazione inviato con link al repository accessibile.
- [ ] Badge Google Cloud completati e *summary handout* studiato da entrambi.
