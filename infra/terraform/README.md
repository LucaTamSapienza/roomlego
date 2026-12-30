# RoomLego su GCP

Il modulo usa Terraform 1.6+ e `google-beta` 6.50.x. Da questa cartella puoi verificare la configurazione prima del provisioning.

```sh
terraform init -backend=false
terraform fmt -check -recursive
terraform validate
```

## Provisioning

1. Scegli un progetto GCP dedicato con fatturazione attiva e avviso di budget. Abilita Service Usage e prepara le autorizzazioni per gestire API, IAM, Firebase, Firestore, Artifact Registry e Cloud Run. La configurazione presuppone che Firebase, Auth e il database predefinito siano da creare. Per risorse già presenti prepara gli import prima del piano. La regione predefinita è `europe-west8`. Scegli la posizione Firestore prima della creazione. Proteggi lo stato Terraform, che può contenere dati sensibili di Identity Platform.
2. Inizializza il backend scelto con `terraform init`. Fornisci `project_id`, `region`, `api_image` e `vision_image` con variabili Terraform. Per il primo piano usa gli URI previsti secondo il formato `REGION-docker.pkg.dev/PROJECT_ID/roomlego/api:TAG` e `REGION-docker.pkg.dev/PROJECT_ID/roomlego/vision:TAG`. Per creare prima il registro esamina `terraform plan -target=google_artifact_registry_repository.images` e applica solo quel piano.
3. Dalla radice del progetto pubblica entrambe le immagini Linux amd64 nel registro dopo aver configurato l’accesso Docker. Le variabili shell `API_IMAGE` e `VISION_IMAGE` contengono gli URI completi con tag.

```sh
docker buildx build --platform linux/amd64 --push -t "$API_IMAGE" edge-cloud/api
docker buildx build --platform linux/amd64 --build-arg VISION_BACKEND="${VISION_BACKEND:-opencv}" --push -t "$VISION_IMAGE" edge-cloud/vision
```

4. Torna in `infra/terraform` e imposta le variabili Terraform con gli URI pubblicati, preferibilmente con digest immutabili. Per il benchmark usa lo stesso backend e gli stessi pesi su Edge e Cloud. Il valore predefinito di `vision_backend` è `opencv`. Prima del provisioning Firebase, verifica nella console Firebase che l’account utente usato da Terraform abbia accettato i termini di servizio. Se la verifica è in corso, puoi [provare i soli servizi Cloud Run](#prova-dei-servizi-cloud-run). Per rendere operativo il progetto, esamina il piano completo con `terraform plan` e applicalo con `terraform apply` senza target. Il piano completo include Firebase, Auth, Firestore e le regole di accesso.
5. Registra l’app Android in Firebase e crea i due account del gruppo tramite email e password. Esegui il [seed dell’edificio](#edificio-iniziale) con i due UID Firebase. Tieni l’utente di prova estraneo fuori dall’array.
6. Usa `api_url` per l’API delle planimetrie e `vision_url` per il benchmark Cloud. Configura il servizio locale come descritto in [Edge in produzione](#edge-in-produzione).

## Prova dei servizi Cloud Run

Con le immagini già pubblicate, `terraform plan -target=google_cloud_run_v2_service_iam_member.invoke` seleziona i due servizi e i rispettivi invoker. Verifica nel piano anche le dipendenze necessarie, tra cui le API di progetto, gli account di servizio e i ruoli database. Dopo l’applicazione del piano mirato puoi verificare l’avvio e il controllo degli accessi prima del provisioning Firebase.

Su entrambi gli URL HTTPS verifica che `GET /health` restituisca 200. Senza header `Authorization` e senza corpo, verifica che entrambe le richieste seguenti restituiscano 401.

- API su `api_url` con `GET /v1/buildings`.
- Vision su `vision_url` con `POST /v1/reconstruct` e header `X-RoomLego-Benchmark: 1`.

Per usare l’app con dati reali, completa il piano e l’applicazione senza target e prosegui con la registrazione degli utenti e il seed dell’edificio.

## Edge in produzione

Per predisporre l’accesso senza chiavi, imposta `edge_operator_email` con l’indirizzo dell’account utente dell’operatore. Terraform assegna a quell’utente il ruolo `roles/iam.serviceAccountOpenIdTokenCreator` sul solo service account Edge, così può richiedere ID token OpenID Connect per conto dell’Edge. Il valore predefinito `null` omette il binding.

### Avvio nativo su Mac con ADC

Con le Application Default Credentials dell’operatore già attive, segui [l’avvio nativo con uv](../../edge-cloud/vision/README.md#edge-in-produzione-su-mac-senza-chiavi-statiche). Esporta `EDGE_SERVICE_ACCOUNT` con l’email dell’output `edge_service_account`, distinta dall’email utente `edge_operator_email`. Imposta anche `FIREBASE_PROJECT_ID` e `CLOUD_API_URL` con il progetto Firebase e l’output HTTPS `api_url`. L’Edge usa l’impersonificazione per ottenere l’ID token senza chiavi statiche. Non montare mai le ADC utente in Docker e non includerle nell’immagine.

### Avvio con file del service account

Terraform crea il service account indicato da `edge_service_account` senza generare chiavi. Se `EDGE_SERVICE_ACCOUNT` è assente, l’Edge usa `IDTokenCredentials.from_service_account_file` con un file JSON del service account già disponibile tramite il processo autorizzato del progetto. Conserva il file fuori dal repository e dall’immagine, montandolo in sola lettura.

Da `edge-cloud/vision` usa l’immagine locale con backend e pesi corrispondenti al servizio Cloud. Imposta `PROJECT_ID` al progetto Firebase, `API_URL` all’output HTTPS `api_url` senza slash finale e `EDGE_ACCOUNT_FILE` al percorso assoluto del file sul PC. Usa un volume dedicato per l’outbox di produzione.

```sh
docker build --build-arg VISION_BACKEND="${VISION_BACKEND:-opencv}" -t roomlego-vision:edge .
docker run -d --name roomlego-edge -p 127.0.0.1:8000:8000 \
  --mount type=volume,source=roomlego-edge-data,target=/data \
  --mount type=bind,source="$EDGE_ACCOUNT_FILE",target=/run/roomlego/edge.json,readonly \
  -e DEPLOY_MODE=edge -e FIREBASE_PROJECT_ID="$PROJECT_ID" \
  -e CLOUD_API_URL="$API_URL" -e GOOGLE_APPLICATION_CREDENTIALS=/run/roomlego/edge.json \
  -e OUTBOX_PATH=/data/outbox.db roomlego-vision:edge
```

### Collegamento all’app

In entrambi i casi Vision ascolta in HTTP su loopback. Pubblica Vision tramite un proxy HTTPS con certificato attendibile dal dispositivo e imposta l’URL HTTPS del proxy come Edge nell’app release. L’Edge verifica il token Firebase dell’utente e la membership tramite l’API, poi usa un Google ID token con audience `CLOUD_API_URL` per la proposta. Il Compose locale abilita la demo e usa un’API HTTP interna.

## Prova di integrazione GCP

Su servizi già distribuiti a Milano, prepara [l’ambiente YOLO nativo](../../edge-cloud/vision/README.md#edge-in-produzione-su-mac-senza-chiavi-statiche) con i pesi e le ADC utente attive. Servono permessi per leggere i servizi Cloud Run e la configurazione Firebase di `it.roomlego`, gestire utenti Auth e documenti Firestore e richiedere ID token per Edge. Esporta `FIREBASE_PROJECT_ID`, `CLOUD_API_URL`, `VISION_URL` ed `EDGE_SERVICE_ACCOUNT` con il progetto e i tre output Terraform corrispondenti. Da `edge-cloud/vision` esegui in un processo separato.

```sh
ROOMLEGO_GCP_E2E=1 UV_PROJECT_ENVIRONMENT=.venv-yolo uv run --no-sync python ../tests/gcp_smoke.py
```

Se dopo il login le ADC utente non hanno un progetto di quota, il test usa `FIREBASE_PROJECT_ID` come progetto di quota nel processo di prova, anche per Firebase Admin. Un progetto di quota esplicito ha la precedenza. La configurazione globale di gcloud resta invariata.

Lo script verifica gli URL con Cloud Run nella regione `REGION` (predefinita `europe-west8`) e legge la configurazione pubblica dell’app in memoria. Crea tre utenti temporanei e un edificio univoco. Dopo una prima lettura dall’API, invia otto JPEG sintetici a Vision Cloud in modalità benchmark e verifica che l’edificio resti vuoto. Vision elabora poi due stanze nel TestClient. Lo script interrompe solo il client HTTP dell’Edge dopo la verifica della membership. Controlla retry automatico, replay, due conferme, layout v1 da 24 m² e conflitto 409. All’uscita tenta la pulizia dei soli documenti e account creati, anche in caso di errore. In caso di interruzione forzata verifica le risorse temporanee prima di ripetere la prova.

Per verificare anche la dimensione massima, aggiungi `ROOMLEGO_GCP_LIMIT=1` al comando precedente. Questo invia altri due multipart di circa 20 MiB ciascuno al servizio Cloud Run. Il test usa otto JPEG sintetici da 1920 × 1280 pixel e segmenti di commento JPEG per raggiungere esattamente il limite, intestazioni multipart incluse. Si aspetta HTTP 200 a 20.971.520 byte e HTTP 413 a 20.971.521. Entrambe le richieste sono di benchmark e l'edificio deve restare vuoto. La verifica riguarda la dimensione del corpo HTTP. I commenti sintetici rendono questi tempi inadatti al confronto tra Edge e Cloud.

## Edificio iniziale

Esegui questi comandi da `infra/terraform` in un ambiente Python 3.11 con Application Default Credentials di un operatore autorizzato a leggere e creare documenti Firestore nel progetto. Imposta `PROJECT_ID`, `UID_LUCA` e `UID_GIOVANNI` con l’ID del progetto e gli UID di Firebase Auth. Per usare il database reale lascia `FIRESTORE_EMULATOR_HOST` assente.

```sh
python -m pip install 'google-cloud-firestore>=2.20,<3'
python seed.py --project "$PROJECT_ID" --members "$UID_LUCA" "$UID_GIOVANNI"
```

Il comando crea `buildings/bldg_casa_demo` con nome `Appartamento Demo`, i due membri e layout nullo. Puoi scegliere un altro ID e nome con `--building` e `--name`. Un nuovo avvio con gli stessi dati conserva il layout corrente. Se i dati differiscono il comando termina con errore e lascia il documento intatto. L’API crea le sottocollezioni `rooms` e `proposals` al primo invio.

## Accessi e verifica

Cloud Run usa HTTPS e accetta richieste pubbliche a livello di invocazione per permettere l’uso dei Firebase ID token. I container devono verificare i token applicativi. L’API usa l’header di protocollo del proxy Cloud Run tramite `FORWARDED_ALLOW_IPS=*`. L’account API può scrivere in Firestore, Vision ha accesso in lettura. Le regole in `firestore.rules` consentono ai membri di leggere edificio e stanze e negano le scritture client. Per elencare gli edifici con il listener usa il filtro `members array-contains UID`.

Entrambi i servizi scalano da zero a due istanze. L’API usa 1 vCPU e 512 MiB. Vision usa 4 vCPU, 8 GiB, una richiesta per istanza e timeout di 120 secondi. Vision gira con `DEPLOY_MODE=cloud`, `FIREBASE_PROJECT_ID` uguale al progetto e `ROOMLEGO_BENCHMARK=1`. Per `POST /v1/reconstruct` invia il Firebase ID token e `X-RoomLego-Benchmark: 1`. Vision controlla l’appartenenza tramite `CLOUD_API_URL`. Terraform verifica che l’URL condiviso con l’audience Edge e l’output `api_url` sia tra gli URL pubblicati dall’API.

Dopo il provisioning verifica `GET /health` su entrambi gli URL. Prova la lettura con entrambi i membri e con l’estraneo, il rifiuto dei token demo, il blocco di scritture Firestore dirette e il retry di una proposta Edge. Controlla che la conferma sia riservata all’autore e che un aggiornamento concorrente del layout restituisca 409.
