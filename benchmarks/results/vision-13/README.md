# RoomLego 0.13.3 · 30 e 31 dicembre 2026

Il video guidato acquisisce sedici fotogrammi a passo nominale di 22,5°. Le otto foto manuali e i benchmark di rete mantengono il comportamento precedente. La scena 3D usa le stesse geometrie modificabili della pianta 2D. In questa versione il perimetro rettangolare e la scala dipendono ancora dalle misure dichiarate.

**[Confronto interattivo delle piante simulate](report.html)**. Scaricare il file e aprirlo nel browser, anche senza rete. Si può cambiare ambiente, attivare le occlusioni e confrontare otto o sedici viste con la riproiezione. Sono 18 ricostruzioni esemplificative con seme distinto dalle serie statistiche. I contorni grigi sono i riferimenti. Il confronto non usa acquisizioni private.

**[Pareti uniformi e primo fotogramma nella 0.13.3](walls-133.md)**. Riproduzione del blocco da fermo, controlli sull'esposizione e test del selettore sul telefono.

**[Prove della 0.13.2 sul telefono e in emulazione](phone-132.md)**. Tempi di fotocamera e rotazione, recupero con pause e sovrapposizioni su tre acquisizioni manuali.

## Aule simulate

Abbiamo confrontato 8, 12, 16 e 24 viste in due aule con due livelli di occlusione. Per ogni configurazione e ciascuno dei 30 semi abbiamo ricostruito la stessa sequenza due volte. Il controllo usa il raggruppamento della 0.12. La variante riproietta ciascun solido stimato dal bordo superiore nei fotogrammi vicini e verifica se le sue dimensioni apparenti coincidono con quelle osservate. Una vista ambigua resta separata. Il risultato automatico include al massimo una rilevazione per fotogramma nella stessa traccia.

[960 prove individuali in CSV](rows.csv). Valori medi su 30 semi, con la calibrazione delle misure di banco e sedia. Le coppie di valori indicano i centri abbinati entro 30 cm e il totale delle proposte. L'abbinamento è uno a uno per categoria. Una proposta in più può essere un duplicato, un errore di posizione o una proposta per un altro oggetto.

| Ambiente | Copertura | 8 viste, controllo | 16 viste, controllo | 16 viste, riproiezione |
|---|---|---:|---:|---:|
| Aula, 50 oggetti | Completa | 46,5 / 60,1 | 49,0 / 77,4 | 48,7 / 59,4 |
| Aula, 50 oggetti | Occlusioni | 17,0 / 23,7 | 20,1 / 29,9 | 20,1 / 25,9 |
| Seminario, 25 oggetti | Completa | 22,0 / 29,0 | 23,7 / 36,3 | 23,7 / 28,9 |
| Seminario, 25 oggetti | Occlusioni | 13,2 / 18,2 | 15,1 / 22,5 | 15,1 / 19,4 |

Il guadagno principale a parità di viste riguarda le proposte in eccesso. Si perdono anche alcuni abbinamenti corretti. Nelle file molto coperte restano importanti omissioni. Abbiamo attivato il controllo geometrico solo sui video con modalità Aula. Le dimensioni dei solidi arrivano dalla calibrazione o dal catalogo. Con un banco di forma diversa o una sedia ruotata la proiezione può fallire.

La simulazione ha etichette perfette, con perturbazioni dei bordi fino all'1% della dimensione del fotogramma. Il campo orizzontale, la sua incertezza, l'altezza, l'inclinazione, la posizione e il raggio variano tra i semi. La prova con occlusione usa rettangoli ordinati dal bordo inferiore più basso e scarta quelli visibili per meno del 35%. La colonna `seen` conta gli oggetti nel campo prima dell'occlusione. Questo è uno stress test di geometria. La precisione della rete neurale e l'accuratezza in un'aula reale richiedono dati indipendenti.

Per rigenerare il CSV dal repository usare un ambiente Vision con SciPy, ad esempio quello del profilo qualità.

```sh
export PYTHONPATH="$PWD/edge-cloud/vision:$PWD/benchmarks"
edge-cloud/vision/.venv-quality/bin/python benchmarks/multiview/rows.py --repeats 30 > /tmp/rows.csv
```

## Mac e Google Cloud

Il test GCP del 30 dicembre ha usato il progetto per studenti a Milano, con le revisioni Cloud Run `roomlego-api-00001-4zp` e `roomlego-vision-00008-jlh`. Dopo una chiamata di preparazione su Vision abbiamo alternato l'ordine di due destinazioni per sei coppie. I due percorsi eseguono il profilo base YOLO-World v2 L sugli stessi otto JPEG sintetici da 320 × 240, con una forma scura su sfondo bianco. Corpi multipart da 18.151 byte. Le [12 misure](cloud-run.csv) includono la prima inferenza sull'Edge.

| Percorso | HTTP 200 | Mediana dell'inferenza sul server |
|---|---:|---:|
| Edge sul Mac, client ASGI nel processo | 6/6 | 3.141 ms |
| Vision su Cloud Run, HTTPS dal Mac | 6/6 | 16.289 ms |

La colonna `client_ms` registra due trasporti diversi. Per il confronto consideriamo la sola inferenza. Il Mac faceva anche altro lavoro. Le latenze del telefono su due reti, i byte WAN effettivi e l'accuratezza su vere planimetrie sono oggetto di prove distinte. La rete di casa e i dati sintetici limitano la generalizzabilità.

Il [primo tentativo](incomplete.csv) si è interrotto per `RequestNotRead` nel programma di misura, dopo il primo risultato Edge. Il client HTTP invia il multipart in streaming. Ora la misura legge Content-Length. La seconda sessione riparte dalla prima coppia. La prima riga del tentativo interrotto resta esclusa dalle mediane.

Il controllo di integrazione ha inoltre creato utenti ed edificio temporanei, verificato l'assenza di stanze dopo il benchmark, inviato una stanza sintetica da 16 viste all'Edge e una da otto con indisponibilità simulata dell'API. Il retry, la conferma di due stanze, la composizione di un layout v1 da 24 m² e la pulizia sono riusciti. Il servizio Cloud riceve JSON nel percorso ordinario. La simulazione di guasto riguarda il client nel processo di test.

Per replicare, seguire la [procedura di integrazione](../../../infra/terraform/README.md#prova-di-integrazione-gcp) con `ROOMLEGO_BENCHMARK=1`, `OMP_NUM_THREADS=3` e `ROOMLEGO_GCP_METRICS` che indica un nuovo file CSV. Il test richiede un account autorizzato nel progetto GCP e traffico verso i servizi reali.

## Huawei ANE-LX1

Compilata la 0.13 debug, build 14, ed eseguito l'aggiornamento in-place via ADB Wi-Fi dalla 0.12 build 13. Identificativo di pacchetto e versione letti di nuovo sul telefono. Due controlli HTTPS dal dispositivo hanno ottenuto HTTP 200 su Edge, API e Vision. L'Edge dichiara un limite di 16 frame. Nella prima prova il runtime Android ha lasciato una cartella di file ottimizzati sul dispositivo. Rimossa e corretta la pulizia nel secondo tentativo.

Per ripetere da macOS con JDK 21, SDK 35 e ADB già autorizzato, usare [la sonda](../../device/run.sh) con seriale, IP privato del Mac, certificato Wi-Fi pubblico, origine API e origine Vision. Il comando esegue un piccolo client HTTPS nella shell Android e cancella i propri file. Verifica gli endpoint, senza login né accesso ai dati dell'app. Resta necessario provare una ripresa fisica sul Huawei.

### Test della 0.13.1 · 30 e 31 dicembre

La build 15 limita la velocità durante la selezione dei fotogrammi e offre una revisione dei ritagli. La nuova installazione in-place via Wi-Fi è riuscita. Sul dispositivo il pacchetto restituisce `versionName=0.13.1` e `versionCode=15`. La sonda Android ha ottenuto di nuovo HTTP 200 da tutti e tre i servizi dopo il riavvio controllato di entrambi gli Edge, Wi-Fi e loopback. Outbox in attesa e rifiutati entrambi a zero. La sonda verifica HTTPS e disponibilità. Restano da verificare la sincronizzazione fra fotocamera e MEMS del telefono fisico, l’upload autenticato dal nuovo client e la qualità della proposta reale.

Due giri su emulatore Android 15, fotocamera virtuale e rotazione simulata tramite giroscopio. Nel primo giro la velocità nominale era circa 13°/s, con pausa e ripartenza finale. Controllo di chiusura premuto in anticipo, scarto segnalato di 14,2°. La build 14 ha salvato 16 foto e un CSV di 7.561 righe compresa l’intestazione. Il backend OpenCV ha restituito una stanza da 5 × 4 m priva di arredi. Verificate le viste 2D e 3D. Nel secondo giro la build 15 ha impiegato circa 35 secondi. Dopo l’invio sono rimasti 16 JPEG e 5.249 righe del log privato. Il [rilevatore di prova](../../device/review_demo.py) ha prodotto tre ritagli di sedia. Nella schermata **Arredi → Controlla i bordi** le tre selezioni erano inizialmente disattivate. Escludendone due restava una sedia. **Annulla** le ha riportate a tre, visibili anche in 3D. Il test copre l’interfaccia, senza attribuire al modello le rilevazioni simulate.

Per replicare, avviare l’API demo su loopback con una base dati di prova sulla porta 19880 e `PYTHONPATH=edge-cloud/vision edge-cloud/vision/.venv/bin/python benchmarks/device/review_demo.py` sulla porta 19800. Nell’emulatore inoltrare con ADB le porte 8080 e 8000 rispettivamente. Usare un AVD separato con fotocamera posteriore virtuale. Dopo l’avvio della scansione impostare sia `gyroscope` sia `gyroscope-uncalibrated` a `0:-0.18:-0.015` per circa 35 s con `adb -s SERIAL emu sensor set`, poi riportarli a zero. La prova non attiva la fotocamera del dispositivo fisico.

## Dal rilevamento alla pianta

Nel confronto tecnico con Fable e Gemini sono emersi tre rischi. Il primo è usare la rotazione stimata da un modello senza controllarla sui dettagli comuni alle immagini. Il secondo è confondere il movimento della lente con la deriva del sensore. Il terzo è contare più volte i mobili quando si raddoppiano le viste. Abbiamo quindi provato separatamente rotazioni, profondità e associazione degli arredi. Nessuna regola dipende dal nome delle stanze o dalla posizione di un mobile nelle acquisizioni private.

### Riconoscimento e rotazione

- [SAM 3.1 e YOLO](../../sam31/README.md). Su 16 viste e sei categorie comuni, 56 maschere contro 26 rilevazioni. Fra le maschere ci sono 14 coppie di categorie diverse con IoU almeno 0,50 nella stessa vista. Mediane a caldo di 5.506 e 413 ms per immagine. Il tracking su due panorami ha dato IoU 0,946 e 0,125 al primo passo. I conteggi non dimostrano maggiore richiamo. SAM resta una prova offline.
- [VGGT-Omega a 384](omega-384.jsonl) e [a 512](omega-512.jsonl). Dodici inferenze MLX. Sulle sequenze da 16 immagini la misura di inferenza è di 8,0–8,9 s a 384 e 16,9–25,5 s a 512. Picco MLX massimo 6,109 GB. `rotation_mean_deg` confronta le rotazioni relative complete. La misura `heading_mae_deg` riferita al primo asse ottico risente del pitch. Per la correzione orizzontale si usa l’asse verticale ricavato da pitch e roll.
- [Traiettorie](trajectory.jsonl). L’ultima vista della sequenza A si discosta dal sensore di +8,04° a 384 e +7,33° a 512. Nella sequenza B gli scarti sono +4,45° e +4,76°. Il rapporto fra raggio mediano dei centri camera e profondità mediana varia da 0,102 a 0,162 nei dati reali, da 0,004 a 0,015 nei panorami a rotazione pura. Il modello stima del movimento. Non abbiamo una misura fisica indipendente che stabilisca chi sbagli.
- [Confronto delle varianti](variants.jsonl). Indici 0 e 1 per due acquisizioni private A e B da otto foto. Indici 2 e 3 per Lebombo a 8 e 16 viste, 4 e 5 per Artist Workshop a 8 e 16. Ogni cella indica arredi e coppie sovrapposte per almeno metà della superficie del più piccolo. Due oggetti sovrapposti possono essere reali, per esempio una sedia e un tavolo.

| Archivio | Profilo base | Profilo qualità | Solo correzione di posa a 384 | Posa e profondità relativa a 384 |
|---|---:|---:|---:|---:|
| A | 25 / 26 | 24 / 14 | 24 / 15 | 25 / 15 |
| B | 19 / 20 | 19 / 17 | 19 / 16 | 19 / 15 |

La stima di profondità relativa usa l’altezza della lente per provare a recuperare la scala. L’effetto cambia tra le scene. Abbiamo mantenuto il profilo qualità esistente per la profondità e usato il modello aggiuntivo per le camere solo quando necessario.

### Correzione del giro

Prima prova su sequenze di 8 e 16 scatti con deriva lineare imposta di −12°, −6°, 0°, +6° e +12° su panorami pubblici. I file [384](drift-384.jsonl) e [512](drift-512.jsonl) contengono anche i due controlli reali, senza deriva aggiunta. Per questi ultimi il riferimento è il telefono stesso, quindi uno zero non misura l’accuratezza del sensore. Sul video guidato si cercano corrispondenze SIFT reciproche, si controllano la distribuzione e l’accordo delle direzioni e si chiude il giro fra ultima e prima vista. Quando manca parte dell’anello si valuta il modello da 384 solo con almeno otto giunzioni affidabili e uno scarto di chiusura di almeno 3°. La proposta deve concordare con gravità, campo visivo, sensore e giunzioni. Se il lavoro MLX è indisponibile o c’è pressione di memoria si mantengono le pose del telefono.

[Prima integrazione HTTP](guided.jsonl) e [ripetizione sulla 0.13.1](guided131.jsonl). Otto risposte 200 in totale. Il riferimento è l’orientamento noto del rendering. Su Lebombo con 12° di deriva finale, l’errore assoluto medio orizzontale passa da 6° a 1,927° con VGGT-Omega. Su Artist Workshop passa da 6° a 0,001° con SIFT. Nei controlli a deriva nulla entrambi conservano i dati inerziali. La ripetizione ha impiegato da 12,269 a 24,549 secondi per richiesta locale. I tempi comprendono i modelli e il lavoro di fusione.

La prova successiva usa una superficie chiusa di 5 × 4 oppure 9 × 3 m con altezza 2,9 m. La lente si sposta su un arco di raggio 0, 5, 10, 20 o 30 cm. La texture resta sulle pareti anche quando rappresenta mobili. La simulazione isola così la parallasse delle pareti. Sono variabili anche rollio, inclinazione e direzione effettiva. [60 serie di scarti misurati](parallax.jsonl) e [risultati per serie](parallax.csv).

Con una lente davanti al corpo, la componente comune degli scarti può avere sempre lo stesso segno. Il primo metodo rifiutava quasi tutti questi anelli. La 0.13.1 distingue la componente comune e distribuisce sul giro solo una chiusura significativa. Sui 40 casi con deriva di ±9° l’errore medio prima dell’eventuale worker scende da 4,05° a 2,50°. Sui 20 controlli resta zero e i possibili avvii superflui del worker passano da 3 a 0. In questo confronto il worker è simulato come indisponibile. Dove mancano i dettagli visivi rimangono errori.

### Arredi fuori dalla modalità Aula

Il controllo usa l’aggregazione angolare. Il primo candidato trasferisce soltanto i rettangoli secondo la rotazione. Il secondo risolve le equazioni delle facce tangenti ai bordi visibili del mobile, assumendo altezza e profondità di catalogo. Il centro e la larghezza sono incogniti. Per accettare il volume occorre un’altra vista coerente dello stesso tipo, con margine rispetto ai vicini. Le altre proposte mantengono la stima precedente. [1.600 prove](general.csv) su quattro condizioni, 100 semi ciascuna. Le modalità 0, 1 e 2 indicano controllo, trasferimento dei riquadri e volumi.

| Simulazione | 8 viste | 16 controllo | 16 riquadri | 16 volumi |
|---|---:|---:|---:|---:|
| Ambiente misto, 10 oggetti | 2,58 / 15,74 | 3,21 / 21,76 | 2,93 / 18,76 | 5,35 / 18,72 |
| Misto con occlusioni | 2,44 / 14,12 | 3,24 / 19,03 | 2,92 / 16,45 | 5,18 / 16,32 |
| File, 25 oggetti | 2,90 / 30,16 | 4,66 / 37,05 | 4,62 / 33,37 | 9,05 / 33,43 |
| File con occlusioni | 3,68 / 19,73 | 5,25 / 24,73 | 5,24 / 22,36 | 9,21 / 22,04 |

Ogni cella riporta centri abbinati entro 30 cm e proposte totali. Le file qui sono elaborate senza la calibrazione Aula. Il passaggio da 8 a 16 scatti include nuove osservazioni e nuove perturbazioni. Il confronto a parità di 16 scatti isola meglio il metodo. Il [secondo campione di 1.200 prove](holdout.csv) usa altri semi, dimensioni dei solidi perturbate, 20% di probabilità di perdere una rilevazione, 10% di probabilità di sostituirne la classe dove prevista e rumore angolare. Nel misto con occlusioni si passa da 2,26 / 16,68 a 3,04 / 15,59. Nella sala con 50 oggetti coperti parzialmente da 5,31 / 33,67 a 6,30 / 32,08. Conosciamo le posizioni simulate. Questi risultati lasciano molta strada da fare per una pianta precisa.

Gli [800 confronti sui ritagli](fragments.csv) misurano il costo di eliminare le proposte laterali senza una distanza verificata. Nel misto senza occlusioni la rimozione generalizzata riduce le proposte da 17,80 a 13,63 e gli abbinamenti da 3,30 a 3,15. Il filtro selettivo porta a 16,80 e 3,28. La scelta resta nell’editor.

### Controllo sui panorami

[Prime due scene](pairs.jsonl) e [tre ambienti aggiuntivi](independent.jsonl). Le otto viste usano esattamente i fotogrammi pari del video. Ogni cella indica arredi e coppie sovrapposte. Le quote convenzionali sono 5 × 3,5 m per le prime due e 9 × 8 m per le altre. Le aperture sono contate separatamente nei file. Il filtro dell’ultima colonna è soltanto sperimentale.

| Panorama | Otto viste | Sedici, controllo | Sedici, volumi | Rimozione automatica dei ritagli |
|---|---:|---:|---:|---:|
| Lebombo | 3 / 0 | 4 / 0 | 4 / 0 | 4 / 0 |
| Artist Workshop | 30 / 21 | 39 / 30 | 39 / 31 | 31 / 23 |
| School Hall | 20 / 1 | 32 / 8 | 32 / 8 | 28 / 3 |
| Church Meeting Room | 41 / 15 | 50 / 15 | 47 / 13 | 39 / 10 |
| Blender Institute | 47 / 69 | 55 / 99 | 55 / 96 | 47 / 67 |

I casi più affollati mostrano ancora molte collisioni e possibili falsi positivi. L’effetto della riproiezione varia tra ambienti. La scelta dei solidi si basa sul miglioramento dei centri in simulazione. Resta necessaria una verifica con misure indipendenti.

### Altezza della ripresa in aula

[1.800 simulazioni](height.csv), 30 semi con due aule, due inclinazioni, tre altezze e cinque errori di misura. La colonna `visible` conta gli oggetti per cui resta visibile almeno il 35% di un riquadro in almeno un’immagine. Nell’aula da 50 oggetti a −10° con altezza esatta i centri entro 30 cm passano da 19,7 a 26,2 portando la lente da 1,45 a 1,80 m. Gli oggetti visibili passano da 21,7 a 29,4. A 1,80 m, dichiarando 10 cm in meno, si scende a 20,2 centri corretti. Il caso a 2,10 m e −20° raggiunge 32,3 centri con 47,0 proposte. È una simulazione con rilevazioni ideali su un piano, non una raccomandazione di tenere il telefono sopra la testa. Conviene misurare la lente e usare un punto stabile.

### Registro e limiti

Le sei serie principali comprendono 6.360 righe di confronto geometrico e 60 giri per la parallasse. Molte righe riusano la stessa osservazione con algoritmi diversi. I [piloti](pilot/) sono esclusi da questi totali. Comprendono quattro semi per le file, il confronto dei rettangoli, l’introduzione del volume e due replay dei panorami precedenti alla prova sui ritagli. Una prima esplorazione senza occlusioni a 8, 12, 16 e 24 viste aveva prodotto 59, 69, 81 e 91 proposte su 50 oggetti, e 29, 32, 35 e 48 su 25. Questo aumento ha motivato il controllo tra viste.

Fra gli avvii falliti, il primo ambiente Android ha richiesto il passaggio a JDK 21 per Gradle. Firebase CLI ha richiesto il JDK 25 per avviare gli emulatori. Tre test degli archivi usavano ancora la sola sequenza a otto foto. Aggiornati per verificare 8, 16 e il rifiuto delle sequenze incomplete. Il [registro SAM](../../sam31/README.md) riporta i tentativi di download e di tracking interrotti per memoria. Il modello originale VGGT richiedeva accesso autorizzato. La prova ha usato il checkpoint pubblico di terzi e il relativo port MLX, con verifica degli hash.

[Script e istruzioni di riproduzione](../../multiview/README.md). Nessun fotogramma, identificativo utente, manifest di stanza, sensore grezzo o peso di modello è incluso nei risultati. I [requisiti del progetto](../../../docs/classroom/exam-requirements.md) richiedono un confronto con il Cloud e una discussione delle misure. Le 90 richieste con tre stanze, due reti, cinque ripetizioni e tre destinazioni fanno parte del [protocollo del gruppo](../../../docs/field-demo.md). Le prove sintetiche su GCP documentano l’integrazione. Mancano ancora la matrice sul campo, i centri misurati e i tempi di editing.

### Verifiche finali

| Componente | Esito |
|---|---|
| Android 0.13.1 | 108 test JVM su debug e 108 su release. Lint con 0 errori e 22 avvisi per variante. APK debug installato e versione riletta dal Huawei |
| Vision | 308 test superati con pesi locali, incluso il controllo di conservazione della proposta durante la revisione dei bordi |
| Benchmark | 36 test e 24 sottotest superati |
| API | 16 test superati con emulatori Auth e Firestore, regole del progetto attive |
| Docker Compose | Una prova integrata superata con porte e volumi isolati |
| Rapporto interattivo | Chrome offline a 375 e 1260 px di larghezza. Provate tutte e 12 le combinazioni per larghezza, senza errori JavaScript o scorrimento orizzontale |

Le suite Python segnalano un avviso di deprecazione del TestClient con httpx. Gli script di confronto con CLIP segnalano la dipendenza da pkg_resources. I test automatizzati non sostituiscono le verifiche di campo.
