# Percorso AR

Percorso AR è una scansione facoltativa per stanze rettangolari. Richiede un dispositivo compatibile con Google Play Services per AR e il permesso fotocamera. Per inviare serve un Edge che supporti `walk`.

## Dalla misura alla bozza

1. Apri **Nuova stanza → Misura con AR**. Segna il pavimento davanti a sinistra, davanti a destra, dietro a destra e dietro a sinistra. La prima parete è W1. Per una misura approssimativa puoi comunque usare **Usa queste misure**.
2. Quando i quattro angoli formano un rettangolo valido, scegli **Continua con Percorso AR**. Controlla il nome e le dimensioni, poi premi **Inizia a scattare**. La sessione ARCore continua con gli stessi quattro punti.
3. Tieni il telefono verticale, leggermente inclinato verso il basso. Quando la direzione è giusta, la guida suggerisce di alzare o abbassare la lente se rischi di tagliare le porte o il pavimento. Guarda dove cammini, fermati e premi **Scatta foto**. Inquadra ciascun mobile intero da angoli diversi. Evita persone, documenti e schermi.
4. Prova due giri da 8 foto. Dal primo punto inizia verso W1 e ruota di circa 45° tra gli scatti. Dopo l’ottava foto, se hai spazio, spostati di 70–100 cm. Dal secondo punto inizia a 22,5° e scatta di nuovo ogni 45°, a metà tra le prime direzioni.
5. Premi **Salva foto in bozza** per conservare la scansione sul telefono. Fino a quel momento le immagini restano in memoria e si perdono se l’attività viene chiusa o ricreata. **Esci** permette di abbandonare il percorso e tornare alla misura.

## Guida e scatto libero

La bussola mostra l’azimut della fotocamera e la direzione suggerita. L’anello esterno rappresenta il primo giro, quello interno il secondo. I settori verdi indicano le direzioni già fotografate e quello giallo suggerisce la prossima. Se lo spazio sulla preview è ridotto, leggi la direzione e lo stato del tracciamento sotto l’immagine.

Puoi scattare in qualunque direzione. La guida segnala una vista simile quando la posizione è a meno di 25 cm da uno scatto precedente e la direzione differisce al massimo di 10°. Il suggerimento lascia disponibile lo scatto. **Elimina ultima foto** aggiorna anche i settori. Se il tracciamento si interrompe, inquadra il pavimento già visto e riprova.

Tocca **Scatto libero** per nascondere la bussola e **Mostra guida** per riattivarla. Le foto restano disponibili in entrambe le modalità. Per salvare bastano 6 foto e due posizioni distanti almeno 45 cm sul piano del pavimento. Il massimo è 16 foto.

## Invio e recupero

Nell’edificio verifica l’indirizzo dell’Edge e scegli **Invia foto all’Edge** sulla bozza. A ogni tentativo, l’app richiede `GET /health` e verifica una risposta positiva con `X-RoomLego-Walk: 1`. Solo allora invia il multipart ordinario a `POST /v1/reconstruct`. L’Edge può sincronizzare la proposta in JSON con il Cloud. Le foto di Percorso AR sono escluse dal laboratorio, dalle copie private e dalla funzione **Apertura da foto**.

Se l’Edge è indisponibile o rifiuta la scansione, la bozza rimane nell’edificio. Controlla se è già arrivata la proposta prima di riprovare con lo stesso identificativo. Dopo la ricezione l’app elimina le foto di lavoro. Puoi anche scegliere **Elimina bozza**. All’avvio l’app rimuove le cartelle di Percorso AR rimaste senza una bozza registrata.

## Contratto

Il multipart contiene `metadata` con `mode: "walk"` e 6–16 parti `files` JPEG verticali, da `f0.jpg` in poi. Il lato lungo è al massimo 960 pixel. Il campo `calibration` è assente. Le dimensioni dichiarate sono le medie dei lati opposti all’avvio del percorso.

Ogni frame conserva indice, nome, angoli in gradi e `wall_hint`. Il campo `camera` contiene `x_m`, `y_m`, `height_m`, `fx`, `fy`, `cx`, `cy`. La posizione è quella del centro ottico in metri. L’origine è l’angolo davanti a sinistra, x cresce verso destra e y verso il fondo della stanza. La quota rispetto al pavimento è compresa fra 0,4 e 3 m. L’azimut parte da W1 e cresce in senso orario verso W2. Il pitch è positivo verso l’alto e il roll è positivo quando sale il bordo destro del JPEG.

ARCore fornisce i quattro anchor, la posa fisica della camera e gli intrinseci dell’immagine CPU nello stesso aggiornamento. La trasformazione da `IMAGE_PIXELS` a `VIEW` determina il verso della rotazione. Il JPEG, gli assi della posa e gli intrinseci seguono la stessa rotazione. `fx` e `cx` sono frazioni della larghezza, `fy` e `cy` dell’altezza. I valori di `fx` e `fy` devono essere compresi fra 0,1 e 10 inclusi. `cx` e `cy` devono essere strettamente fra 0 e 1. Il campo `capture_fov_deg` è l’angolo orizzontale del primo JPEG, calcolato come `degrees(2 * atan(0.5 / fx))`.

Riferimenti ARCore per [camera](https://developers.google.com/ar/reference/java/com/google/ar/core/Camera), [frame](https://developers.google.com/ar/reference/java/com/google/ar/core/Frame) e [coordinate](https://developers.google.com/ar/reference/java/com/google/ar/core/Coordinates2d).

## Verifica locale da Android all’API

Il test JVM facoltativo usa il client HTTP Android e dieci JPEG sintetici con una porta da 90 cm. Verifica la risposta di compatibilità, la sincronizzazione, la posizione e la larghezza della porta su W1 entro 3 cm nel caso ideale, la rilettura dall’API e un secondo invio idempotente. Il backend OpenCV serve a isolare il trasporto e la geometria. Il risultato non stima la precisione della fotocamera reale.

Dalla radice del checkout, con le dipendenze disponibili localmente, avvia un progetto Compose dedicato su porte libere.

```sh
export ROOMLEGO_API_PORT=19880 ROOMLEGO_EDGE_PORT=19800 VISION_BACKEND=opencv
docker compose -p walk-integration -f edge-cloud/compose.yaml up -d --wait --build api vision
curl -fsS http://127.0.0.1:19800/health
edge-cloud/vision/.venv/bin/python benchmarks/walk_mobile.py
cd android
ROOMLEGO_WALK_INTEGRATION=1 ./gradlew --offline testDebugUnitTest --tests '*WalkIntegrationTest' --rerun-tasks
cd ..
docker compose -p walk-integration -f edge-cloud/compose.yaml down
```

Durante lo sviluppo si è usata l’API in Docker e Vision sul Mac in ascolto su 127.0.0.1, sulle stesse porte di prova. Il test è passato anche con entrambi i servizi in Docker. Il test aggiunge una bozza sintetica nell’edificio demo locale. Non usare dati personali. Il normale test unitario senza la variabile d’ambiente salta questa singola prova. Le immagini generate vivono in `android/app/build/walk-smoke`.
