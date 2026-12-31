# Percorso AR

Percorso AR è una scansione facoltativa per stanze rettangolari. Richiede un dispositivo compatibile con Google Play Services per AR e il permesso fotocamera. Per inviare serve un Edge che supporti `walk`.

## Dalla misura alla bozza

1. Apri **Nuova stanza → Misura con AR**. Segna il pavimento davanti a sinistra, davanti a destra, dietro a destra e dietro a sinistra. La prima parete è W1. Per una misura approssimativa puoi comunque usare **Usa queste misure**.
2. Quando i quattro angoli formano un rettangolo valido, scegli **Continua con Percorso AR**. Controlla il nome e le dimensioni, poi premi **Inizia a scattare**. La sessione ARCore continua con gli stessi quattro punti.
3. Tieni il telefono verticale. Guarda dove cammini, fermati e premi **Scatta foto**. Inquadra ciascun mobile intero da angoli diversi. Evita persone, documenti e schermi.
4. Punta a 10–14 foto da almeno due posizioni. Il minimo è 6 e il massimo 16. Due scatti devono distare almeno 45 cm sul piano del pavimento. Se il tracciamento si interrompe, inquadra il pavimento già visto e riprova. **Elimina ultima foto** permette di sostituire lo scatto.
5. Premi **Salva foto in bozza** per conservare la scansione sul telefono. Fino a quel momento le immagini restano in memoria e si perdono se l’attività viene chiusa o ricreata. **Esci** permette di abbandonare il percorso e tornare alla misura.

## Invio e recupero

Nell’edificio verifica l’indirizzo dell’Edge e scegli **Invia foto all’Edge** sulla bozza. A ogni tentativo, l’app richiede `GET /health` e verifica una risposta positiva con `X-RoomLego-Walk: 1`. Solo allora invia il multipart ordinario a `POST /v1/reconstruct`. L’Edge può sincronizzare la proposta in JSON con il Cloud. Le foto di Percorso AR sono escluse dal laboratorio, dalle copie private e dalla funzione **Apertura da foto**.

Se l’Edge è indisponibile o rifiuta la scansione, la bozza rimane nell’edificio. Controlla se è già arrivata la proposta prima di riprovare con lo stesso identificativo. Dopo la ricezione l’app elimina le foto di lavoro. Puoi anche scegliere **Elimina bozza**. All’avvio l’app rimuove le cartelle di Percorso AR rimaste senza una bozza registrata.

## Contratto

Il multipart contiene `metadata` con `mode: "walk"` e 6–16 parti `files` JPEG verticali, da `f0.jpg` in poi. Il lato lungo è al massimo 960 pixel. Il campo `calibration` è assente. Le dimensioni dichiarate sono le medie dei lati opposti all’avvio del percorso.

Ogni frame conserva indice, nome, angoli in gradi e `wall_hint`. Il campo `camera` contiene `x_m`, `y_m`, `height_m`, `fx`, `fy`, `cx`, `cy`. La posizione è quella del centro ottico in metri. L’origine è l’angolo davanti a sinistra, x cresce verso destra e y verso il fondo della stanza. La quota rispetto al pavimento è compresa fra 0,4 e 3 m. L’azimut parte da W1 e cresce in senso orario verso W2. Il pitch è positivo verso l’alto e il roll è positivo quando sale il bordo destro del JPEG.

ARCore fornisce i quattro anchor, la posa fisica della camera e gli intrinseci dell’immagine CPU nello stesso aggiornamento. La trasformazione da `IMAGE_PIXELS` a `VIEW` determina il verso della rotazione. Il JPEG, gli assi della posa e gli intrinseci seguono la stessa rotazione. `fx` e `cx` sono frazioni della larghezza, `fy` e `cy` dell’altezza. Il campo `capture_fov_deg` è l’angolo orizzontale del primo JPEG, calcolato come `degrees(2 * atan(0.5 / fx))`.

Riferimenti ARCore per [camera](https://developers.google.com/ar/reference/java/com/google/ar/core/Camera), [frame](https://developers.google.com/ar/reference/java/com/google/ar/core/Frame) e [coordinate](https://developers.google.com/ar/reference/java/com/google/ar/core/Coordinates2d).
