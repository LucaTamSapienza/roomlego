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

4. Torna in `infra/terraform`, imposta le variabili Terraform con gli URI pubblicati, preferibilmente con digest immutabili, e verifica `terraform plan` prima di `terraform apply`. Per il benchmark usa lo stesso backend e gli stessi pesi su Edge e Cloud. Il valore predefinito di `vision_backend` è `opencv`.
5. Registra l’app Android in Firebase e crea i due account del gruppo tramite email e password. Esegui il [seed dell’edificio](#edificio-iniziale) con i due UID Firebase. Tieni l’utente di prova estraneo fuori dall’array.
6. Usa gli output `api_url` e `vision_url` per i client. Configura l’Edge per ottenere un Google ID token come `edge_service_account` con audience esattamente `api_url`, senza slash finale. L’account Edge ha solo il ruolo di identità per le proposte. Per l’impersonificazione assegna all’operatore autorizzato `roles/iam.serviceAccountOpenIdTokenCreator` sul solo account Edge.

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
