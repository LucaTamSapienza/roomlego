# Dalle immagini alla pianta arredata

Ricerca comparativa del 31 dicembre 2026. Due ricerche in parallelo hanno esaminato prodotti per il rilievo e modelli di ricostruzione. Questa sintesi separa le funzioni documentate dai risultati degli autori e dalle [prove sul nostro sistema](README.md). Il campione privilegia strumenti con una pipeline o un formato di uscita confrontabile. Non abbiamo svolto una prova comparativa sullo stesso locale con le app commerciali.

## Cosa deve riuscire a fare RoomLego

Una stanza acquisita su Android deve produrre pareti, porte, finestre e arredi modificabili, coerenti tra 2D e 3D. Le proposte automatiche devono essere correggibili, con provenienza delle osservazioni. La conferma è collaborativa, con una pianta di più stanze e allineamento tra porte. La demo ripartisce i compiti tra telefono, Mac e API. La sfida specifica dell’aula è contare e localizzare file di arredi ripetuti, anche con occlusioni.

Un buon tour panoramico, una mesh fotorealistica e un rilievo dei muri sono tre risultati diversi. Per esempio, un perimetro di 5 × 3,5 m può essere disegnato esattamente come inserito anche quando le dimensioni reali, il numero di banchi e i loro centri sono tutti sbagliati.

## Metodi dei prodotti

| Prodotto e fonte | Acquisizione e risultato | Cosa trasferire alla demo |
|---|---|---|
| [Apple RoomPlan](https://developer.apple.com/documentation/roomplan) | Fotocamera, LiDAR e ARKit su dispositivi compatibili. Geometria parametrica, categorie e oggetti. | Condividere la stessa rappresentazione tra editor e 3D. Mancano il LiDAR e lo stack Apple sul Huawei. |
| [CubiCasa](https://help.cubi.casa/en/articles/3352314-frequently-asked-questions-scanning-and-floor-plans) | Percorso guidato con raccolta di dati spaziali nell’app e revisione umana. Dichiara un margine di errore di circa 3–5% sulla pianta. | Chiedere di controllare misure e ambiguità prima della conferma. La percentuale non misura la precisione degli arredi. |
| [Planner 5D Home Scan](https://support.planner5d.com/en/articles/16109431-about-home-scan) | Scansione da dispositivo compatibile, video processato dopo l’invio. Output con elementi generici o di catalogo. | Guidare distanza e copertura. Verificare la compatibilità dell’app sul singolo dispositivo. |
| [CamPlan](https://camplan.ai/help/make-a-floor-plan-from-a-video) | Ripresa camminando su dispositivi Apple o video importato. Correzione della scala tramite una parete nota. | Una misura reale come verifica rapida anche quando il rilievo AR è possibile. |
| [magicplan per Android](https://help.magicplan.app/creating-floor-plans-in-magicplan-on-your-android-device) | Disegno, modelli di stanze, importazione e ricalco. | Mantenere misure e correzioni manuali accessibili su tutti i telefoni. |
| [Polycam](https://learn.poly.cam/hc/en-us/articles/48565771018772-Which-Capture-Mode-Should-I-Use) | La generazione di piante in Space Mode richiede LiDAR. Una mesh è un output separato. | Rendere riconoscibili le misure stimate e quelle confermate. |
| [RoomScan Pro](https://www.locometric.com/lidar-faq) | Rilievo LiDAR con possibilità di usare un distanziometro Bluetooth per pareti e aperture. | Confrontare con misure indipendenti, soprattutto in aula. |
| [Matterport](https://matterport.com/cameras/360-cameras) | Acquisizioni a 360° per tour, modelli e piante. | Cambiare punto di vista per vedere entrambi i lati degli ostacoli. |
| [Zillow 3D Home](https://www.zillow.com/3d-home/faq/) | Serie di panorami, tour e piante interattive per immobili. | Controllare le viste mancanti prima di lasciare la stanza. |
| [ImageMeter](https://imagemeter.com/manual/measuring/basics/) | Misura fotografica con un riferimento sul piano o distanziometro. | Una distanza nota calibra il piano pertinente. Una foto sola non misura tutti i piani della scena. |

Gli algoritmi interni di questi prodotti non si deducono dalle loro interfacce. Non abbiamo trovato un errore confrontabile per il posizionamento di divani tagliati o banchi identici su ANE-LX1. Una percentuale sull’area non si può convertire in errore del centro di un mobile.

## Percorso per misurare la stanza

Il [tracciamento ARCore](https://developers.google.com/ar/develop/fundamentals) unisce dettagli visivi e movimento inerziale. I [punti di intersezione con i piani](https://developers.google.com/ar/develop/java/hit-test/developer-guide) localizzano gli angoli. Gli [ancoraggi](https://developers.google.com/ar/develop/anchors) si aggiornano quando il sistema migliora la stima. Il telefono va traslato leggermente per osservare parallasse. Il numero di passi da solo non dà la distanza tra le pareti e la doppia integrazione dell’accelerometro accumula errore.

La 0.14 usa una sessione AR locale separata che passa solo due numeri al modulo stanza. Per ora l’origine della ripresa successiva si assume al centro, a meno di una calibrazione manuale. Un obiettivo ulteriore è conservare nella stessa sessione AR le pose di due giri effettuati da punti diversi, per unire le osservazioni nello stesso riferimento. La separazione attuale tra fotocamera AR e CameraX impedisce di trasferire direttamente le pose. Il percorso deve restare opzionale e rispettare le [indicazioni Google sulla privacy](https://developers.google.com/ar/develop/privacy-requirements).

Per una pipeline propria, [OpenVINS](https://github.com/rpng/open_vins) implementa odometria visivo-inerziale con codice GPL-3.0. Richiede immagini frequenti, calibrazione tra camera e IMU e sincronizzazione. I sedici JPEG distribuiti su un giro e i soli valori di orientamento non costituiscono questo input. Anche un log locale ad alta frequenza non può ricreare i fotogrammi mancanti.

## Modelli e componenti pubblici

| Priorità | Metodo e risorse | Decisione e vincoli |
|---|---|---|
| Attiva | SIFT, campo visivo, inclinazione, contorni e profondità | Riutilizziamo gli abbinamenti locali già calcolati nel servizio. L’associazione è implementata nel progetto. Con un giro quasi sul posto si stimano bene le direzioni, molto meno le distanze. |
| Prova maschere | [EdgeTAM](https://github.com/facebookresearch/EdgeTAM) con codice Apache-2.0 e [SAM 3.1](https://github.com/facebookresearch/sam3/blob/main/RELEASE_SAM3p1.md) | Usare la porzione comune tra viste per verificare l’identità. Una maschera seguita dal tracker può migrare sul vicino. Controllare anche geometria e punti in comune. [Prove precedenti su Mac](../../sam31/README.md). |
| Prova di profondità | [DA3Metric-Large](https://huggingface.co/depth-anything/DA3METRIC-LARGE) e [MapAnything Apache](https://huggingface.co/facebook/map-anything-apache) | Entrambi i checkpoint indicati riportano Apache-2.0. Il primo è una stima monoculare. Il secondo permette di valutare più viste con dati di camera. Misurare prima la scala su distanze note, poi il guadagno finale sui centri. |
| Prova 3D | [Boxer](https://github.com/facebookresearch/boxer), [fusione dei volumi](https://github.com/facebookresearch/boxer/blob/main/utils/fuse_3d_boxes.py), [licenza BOXER](https://github.com/facebookresearch/boxer/blob/main/LICENSE_CHANGE_NOTICE.md) | Parte da rilevamenti 2D e li eleva a volumi orientati. Richiede un riferimento di camera coerente. Valutare dapprima RGB, poi profondità e punti reali. Termini specifici del modello e delle dipendenze. |
| Controllo 3D | [Apple CuTR](https://github.com/apple-aiml-research/ml-cubifyanything) | Variante RGB senza LiDAR, confronto con RGB-D. [Pesi per ricerca](https://github.com/apple-aiml-research/ml-cubifyanything/blob/main/LICENSE_MODEL), termini del codice separati. |
| Perimetro | [HorizonNet](https://github.com/sunset1995/HorizonNet), [RoomFormer](https://github.com/ywyue/RoomFormer) | Codice MIT in entrambi i progetti. Il primo lavora su panorami rettificati. Il secondo richiede una mappa di densità da una nuvola di punti. I relativi ingressi devono essere costruiti e validati. |
| Rappresentazione generativa | [SpatialLM](https://github.com/manycore-research/SpatialLM) e [SceneScript](https://github.com/facebookresearch/scenescript) | Generano una rappresentazione strutturata a partire da geometria 3D. Possibile uso futuro per proporre correzioni esplicite. Un banco nascosto ipotizzato deve restare separato dalle osservazioni. |

La pubblicazione del codice non equivale al permesso di ridistribuire tutti i pesi e dataset. Prima di ogni integrazione fissare revisione, termini e attribuzioni. Nessun codice o checkpoint dei prodotti confrontati è stato incorporato in questa modifica. Il nuovo componente Android usa l’SDK ufficiale ARCore.

### Qualità pubblicata e limiti di confronto

- La [tabella 2 di Boxer](https://arxiv.org/html/2604.05212v1) confronta la mAP 3D per frame senza distinguere le classi. Su CA-1M con OWLv2, CuTR RGB raggiunge 0,064, Boxer RGB 0,081 e Boxer con profondità 0,204. La differenza suggerisce una prova con una fonte di profondità affidabile. Non misura il beneficio atteso da una stima monoculare su questo Huawei.
- [Seeing Rooms as Lines](https://arxiv.org/abs/2612.26163) ricostruisce layout da sequenze RGB. Gli autori riportano IoU 3D dell’85,7% su ASE e del 61,8% su ScanNet++, con altezze reali fornite in valutazione. Si tratta dell’involucro della stanza. La continuità del divano è un problema distinto.

## Esperimento discriminante per l’aula

1. Prima della ripresa annotare dimensioni vere, posizioni dei centri rispetto a due pareti, numero di file, posti e varchi. Separare le stanze di sviluppo da almeno una stanza mai usata per regolare i parametri.
2. Confrontare sulla stessa scena misure manuali e AR, due misure AR indipendenti, poi giro singolo e secondo punto di vista registrato. Tracciare l’errore relativo di larghezza e profondità, lo scarto fra ripetizioni e il numero di misure rifiutate.
3. Congelare i JPEG e cambiare una sola variabile alla volta. Prima associazione, poi profondità, poi segmentazione o volumi orientati. Per le file contare divisioni, fusioni errate e oggetti omessi. Per il divano controllare sagoma e copertura di ciascun lato.
4. Abbinare una sola proposta a ciascun riferimento per classe. Pubblicare precisione e richiamo entro 30 e 60 cm, errore dei centri e IoU in pianta, oltre a tempo, memoria, byte e numero di correzioni. Un modello va promosso solo se migliora le stanze indipendenti senza cancellare i vicini in aula.
