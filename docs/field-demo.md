# RoomLego 1.0-rc9 sul campo

**Prima di pubblicare** controllate le dimensioni, la porta di collegamento e gli arredi. **Salva** mantiene modificabile la bozza sul dispositivo. **Pubblica** blocca geometria e arredi anche per l'autore. Il nome rimane modificabile.

La [visita guidata offline](../benchmarks/results/rc1/demo.html) usa esempi sintetici. Per esercitarsi aprite il file dal checkout con la cartella delle schermate accanto. Le [schermate della RC3](../benchmarks/results/rc3/README.md) mostrano il nuovo editor. I [risultati della RC2](../benchmarks/results/rc2/README.md) separano le prove di interfaccia e di riconoscimento.

## Controllo dell’anteprima video

Prima del giro avviate una scansione di prova. Toccate **Avvia video senza audio** e attendete il quadrante e **Foto 2 di 16**. Annullate la ripresa, confermate e riavviatela. Ripetete passando prima alle otto foto manuali e poi al video. Ogni volta l’anteprima deve restare attiva e il contatore deve ripartire.

Il 2 gennaio 2027 sull’emulatore Android API 35 con fotocamera virtuale, la RC8 ha riprodotto il crash del Huawei al passaggio al quadrante. La RC9 ha superato i tre avvii. Questo controllo copre l’interfaccia e il ciclo di vita della preview. Per verificare l’intero giro e i tempi dei sensori serve il telefono.

## Prova breve sul telefono

1. Misurate i lati con un metro e contate porte, passaggi e finestre. Ripetete la stima AR due volte partendo dall’angolo anteriore sinistro. Annotate punti rifiutati, modalità di rilevamento, misura dei due lati ed errore assoluto in cm. Quando la lente ha un’altezza nota provate anche **Altezza lente**.
2. Tornate al centro, usate le quote verificate e fate un giro senza Aula, tenendo l’inclinazione fra −10° e 0°. Seguite il punto sul quadrante fino al settore verde e fermatevi quando compare la pausa. Conservate la copia privata prima dell’invio. Verificate i varchi prima di correggere i mobili. Se possibile ripetete la prova in aula con **Aula** e un banco campione.
3. Contate separatamente le aperture mancanti, duplicate o attribuite a un’altra stanza. Correggete la prima mancanza con **Aggiungi → Apertura da foto**. Confrontate la larghezza suggerita con il metro e annotate il tempo di correzione. Controllate il passaggio in **Vista 3D → Dall’alto** con **Arredi** spento.

## Collegamento in aula

Prima di partire prova il [collegamento via hotspot o USB](../android/README.md#edge-su-hotspot-o-usb-con-lo-stesso-apk-debug). Porta un cavo dati già verificato. Se la rete dell’aula isola i client, usa un hotspot privato con dati mobili o la connessione USB. Verifica i tre servizi nell’app e tieni pronta una pianta già acquisita da mostrare se manca Internet.

## 1. Preparare la prova

- Scegliete tre stanze misurabili, di cui due comunicanti e una ingombra. Ciascun membro acquisisce almeno una delle stanze comunicanti con il proprio account. Tenete le prove sintetiche nell'edificio demo.
- Preparate metro, telefono, Mac alimentato e due condizioni di rete. Seguite la [guida Wi-Fi](../android/README.md#edge-via-wi-fi-senza-cavo-debug). Con ogni rete aprite **Impostazioni → Server** e usate **Verifica connessione**. Controllate che il telefono raggiunga direttamente il Mac e che API e Vision puntino a Cloud Run. Se cambia l'IP del Mac, verificate indirizzo e certificato prima di raccogliere i dati.
- Aprite lo stesso edificio con entrambi gli account. Consentite le notifiche. Tenete aperto l'edificio sul dispositivo che deve osservare gli aggiornamenti. Il listener Firestore genera avvisi locali mentre è attivo.
- Per ogni stanza copiate questa scheda in un file privato. Usate un codice anonimo. Conservate separatamente misure, dati della proposta originale e modifiche manuali.

| Campo | Valore da registrare |
|---|---|
| Ambiente | Codice stanza, autore, data, condizioni di luce e ingombro |
| Geometria in metri | Larghezza, profondità e distanza del punto di scatto da ciascuna parete, altezza della lente e distanza dall’asse di rotazione |
| Ogni apertura o arredo | Tipo, parete, distanza del centro dall'inizio della parete, larghezza ed eventuale profondità. Per i mobili annotate anche centro X/Y e orientamento. Per banco e sedia campione misurate l’altezza |
| Acquisizione | Modello, versione dell'app, scarto di chiusura, eventuale ripresa del giro |
| Rete e calcolo | Wi-Fi o hotspot, endpoint verificati, macchina Edge, backend e pesi, revisione Cloud, orari di prova |
| Risultato | Proposta prima delle correzioni, oggetti mancanti o in eccesso, correzioni, conferma e versione riletta dal secondo utente |

Il primo scatto punta verso W1. Misurate in senso orario. W1 in alto parte da sinistra, W2 a destra dall'alto, W3 in basso da destra e W4 a sinistra dal basso. La dimensione immessa a mano è un dato di ingresso. Per valutare il modello usate le posizioni degli oggetti prima dell'editing.

Prima dell’editing misurate gli errori sui centri con il [protocollo di confronto](../benchmarks/results/vision-11/README.md). Usate in locale gli stessi otto scatti per la prova standard e quella calibrata. Tenete le foto private fuori dalla prova Cloud.

Per la prova calibrata, da **Nuova stanza** toccate **Regola posizione e altezza**. Misurate l'altezza dell’obiettivo e la distanza orizzontale dall’asse del corpo alla lente. Selezionate **Al centro** o **Altro punto** e in quest’ultimo caso inserite le distanze dell’asse da W4 e W1. Per file rivolte verso la lavagna attivate **Aula** e misurate un banco e una sedia, schienale incluso. In casa lasciate **Aula** disattivata.

## 2. Acquisire e conservare gli originali

1. Inserite le dimensioni misurate. Tenete il telefono in formato ritratto all’altezza dichiarata, ruotando intorno al punto scelto. Con le impostazioni standard partite dal centro a circa 1,45 m da terra. Iniziate perpendicolarmente a W1. Seguite le indicazioni di inclinazione per includere la base dei mobili. Annotate se perdete la parte alta delle porte. In video, abilitate il salvataggio dei sensori solo per una prova autorizzata. Toccate **Avvia video senza audio**, aspettate da fermi il primo scatto **1/16** e ruotate lentamente verso destra fino a **16/16**. Puntate a circa 35 secondi per giro continuo. Su una parete uniforme fermatevi un secondo finché si riempie la seconda barra. Se compare **Con pause**, fermatevi su ogni bersaglio finché avanza il contatore. Annotate la modalità effettiva nella scheda. Se la guida segnala una direzione saltata, tornate lentamente indietro fino al bersaglio. In modalità manuale ruotate sul posto verso destra di circa 45° a scatto. Se l'anteprima è mossa, usate **Ripeti**. Per una parete uniforme a fuoco potete scegliere **Usa comunque**.
2. A fine video o dopo l’ottava foto manuale tornate alla direzione iniziale e scegliete **Misura lo scarto**. Il controllo riutilizza la prima foto. Dopo una ripresa dello scatto il riferimento è quello del riallineamento.
3. Per il benchmark di rete acquisite un giro manuale separato e lasciate la bozza a 8/8. Il video va all’Edge ordinario. **L'invio ordinario elimina i JPEG della bozza di lavoro quando l'Edge accetta la proposta**, anche se la sincronizzazione Cloud è ancora in attesa. Per conservare una copia scegliete **Conserva una copia per le prove → Salva copia** prima dell’invio. Seguite la [procedura di export locale](../android/README.md#copie-private-per-le-prove) per il replay con annotazioni. Tenete fuori da Git JPEG, manifest e annotazioni.
4. Per una stanza già sincronizzata senza originali, usate una nuova acquisizione misurata per il benchmark. Mantenete separata la vecchia proposta.

Conservate la proposta automatica prima delle modifiche. In **Arredi** verificate i riquadri disponibili e quali mobili appartengono alla stanza. Se compare una lista di possibili arredi fuori stanza, selezionate solo quelli di un altro ambiente. **Controlla i bordi** elenca gli oggetti tagliati visibili in una sola foto. Spuntate solo quelli da scartare. **Annulla** ripristina il gruppo. Verificate anche l’orientamento con **Vista 3D**. Per confrontare i modelli in locale usate il [replay 0.12](../benchmarks/results/vision-12/README.md). Il benchmark di rete usa il medesimo profilo di base su entrambi i servizi.

## 3. Confrontare Edge e Cloud

Il flusso ordinario invia fotografie al Mac e la proposta JSON al Cloud. **Prove di prestazioni** invia fotografie anche a Vision su Cloud Run. Usate solo scatti senza persone autorizzati per entrambe le destinazioni. In assenza di consenso, provate con immagini sintetiche dichiarandolo nel report.

- Per ciascuna delle tre bozze scegliete **Prove di prestazioni**, la rete effettiva, cinque serie e **Invia e misura**. Ripetete sull'altra rete con gli stessi originali prima di inviarli all'Edge per l'editing. Una serie misura Edge, Cloud con originali e Cloud con resize Android. L'ordine cambia a rotazione.
- Usate **Esporta tutte le misure · CSV**. L'export è cumulativo per utente, modalità e URL Cloud. Conservate ogni tentativo, inclusi gli errori. Selezionate una sessione completa per stanza e rete, senza duplicare le righe esportate in precedenza. Non sostituite singole richieste fallite con successi di altre sessioni.
- Eseguite il [controllo del protocollo](../benchmarks/README.md#controllo-del-protocollo). Sono 3 stanze × 2 reti × 5 serie × 3 destinazioni = 90 richieste. Confrontate mediane, dispersione, fallimenti e riduzione del corpo HTTP. Il tempo di avvio dell'istanza richiede dati di Cloud Monitoring separati dalla prima inferenza. Per i byte WAN effettivi usate contatori su una rete di prova isolata, annotando intervallo e traffico di fondo.
- Valutate separatamente l'[accuratezza con annotazioni](../benchmarks/README.md#eseguire-il-replay). Tutti i replay che inviano foto a server esterni richiedono la relativa autorizzazione. Cronometrate a parte la conferma v1 e la lettura dall'altro dispositivo.

## 4. Dal progetto di stanza al 3D

1. **Invia 16 foto** o **Invia 8 foto** avvia il percorso ordinario. In caso di errore riaprite la stessa bozza e riprovate. Con **Aggiorna stato** controllate una proposta già ricevuta in attesa del Cloud.
2. Verificate le quote in **Misure**. Toccate una parete o sceglietela in **Elenco**. Aggiungete la porta mancante con **Aggiungi → Porta**. Selezionate l'apertura e correggete centro e larghezza in **Misure**. Usate la stessa misura della porta sui due lati.
3. Selezionate prima l'arredo, poi trascinatelo anche al centro oppure usate **Misure**. In aula, **+ Arredo → Aula** apre banchi e sedute. **Duplica** continua una fila e **⋮ → Ruota di 90°** orienta la copia. Controllate gli elementi ambra, le sovrapposizioni e **Doppioni**. **Annulla** recupera una modifica nella sessione. **Salva** conserva anche una correzione incompleta. Salvate prima di mettere l'app in background.
4. Provate **Vista 3D**. In una bozza toccate la parete e scegliete **Aggiungi apertura → Porta**. Per un passaggio aperto usate **Modifica → Porte → Cambia → Porta senza anta**. Toccate una sedia, verificate che diventi blu per intero e scegliete **⋮ → Ruota di 90°**. Con **Sposta** trascinate da una zona libera della pianta e toccate **Fine**. Usate **⋮ → Seleziona più elementi**, aggiungete un banco, scegliete **Elimina (2)** e confermate. Verificate che **Annulla** recuperi entrambi anche cambiando vista. Salvate la bozza. Trascinate per ruotare e inclinare, pizzicate per lo zoom. Pareti e aperture derivano dalla pianta. Le altezze sono convenzionali e gli arredi sono rappresentazioni schematiche.
5. Ciascun autore verifica la propria pianta sincronizzata e sceglie **Pubblica** e conferma. In **Planimetria 2D** scegliete la prima stanza. Toccate una porta sulla pianta e controllate che diventi gialla. Scegliete l’altra stanza, toccate la porta corrispondente e scegliete **Vedi anteprima → Collega**. Toccate **↔** per identificare la coppia. Per la porta esterna scegliete **Segna come ingresso**. Verificate l'area, poi scegliete **Salva planimetria**. Con l'altro account aggiornate l'edificio e riaprite la stessa versione in 2D e 3D.

## 5. Provare le interruzioni su una rete dedicata

- **Edge irraggiungibile**. Con una bozza di prova completa spegnete solo il servizio Edge. Controllate che dopo l'errore restino tutti gli scatti anche alla riapertura. Ripristinate il servizio e ritentate sulla stessa bozza.
- **WAN assente con LAN attiva**. Prima della prova fate verificare allo stesso processo Edge lo stesso utente e lo stesso edificio con una richiesta online. Il token deve restare valido e verificabile e la verifica di appartenenza deve risalire a meno di un'ora. Mantenete il processo attivo. Interrompete solo l'accesso a Internet della rete di prova, evitando il passaggio ai dati mobili. Inviate un'altra bozza. Con accesso valido attendete `PENDING_SYNC`, correggete una porta e salvate. Se la verifica fallisce, conservate il codice di errore e riprovate online.
- **Rientro**. Ripristinate la WAN, attendete il worker, scegliete **Aggiorna stato**. Verificate singola proposta in Cloud, correzione locale intatta e successiva conferma da parte dell'autore. Annotate ritardo, eventuali retry ed esito.

## 6. Orale e piano di riserva

Mostrate prima acquisizione e offloading, poi una correzione, la pubblicazione, l'aggancio e la lettura dall'altro account. Spiegate i limiti delle misure con il report. Per la riserva usate la [demo Docker](../README.md#local-demo) con stanze sintetiche da 4 × 3 m e area finale 24 m², oppure una registrazione dichiarata come tale. Prima dell'appello verificate accesso del docente, [form di autovalutazione e badge](classroom/self-assessment-checklist.md).

Per mostrare il catalogo in una demo locale già attiva eseguite `python3 scripts/demo-classroom.py` dalla radice. In **Appartamento Demo**, come Luca, scegliete **Aggiorna** e aprite **Aula · esempio sintetico**. È una pianta di prova costruita a mano, con 24 banchi e 24 sedie. Lo script usa solo l'API di demo su loopback e un ID fisso per evitare copie ripetute. Lasciatela in v0 per usare l'editor.

## Verifica RC5 · 31 dicembre 2026

Prova con dati sintetici su emulatore Android 15 e API locale isolata. La pianta v1 conteneva una stanza senza porte. L’autore ha rinominato una proposta, l’ha pubblicata, poi ha spostato la prima stanza nel cestino confermando lo svuotamento della pianta. Dalla v2 vuota ha unito due stanze di 4 × 3 m con porte da 90 cm. L’anteprima e il salvataggio hanno prodotto la v3 con 24 m², due stanze raggiungibili e un collegamento.

Il ripristino della vecchia stanza e la rinomina di quella collegata hanno conservato la v3 anche dopo **Aggiorna**. Una seconda prova ha scollegato una stanza in bozza, cambiato la stanza iniziale e ripristinato la v3. La vista 3D ha mostrato entrambe le stanze con il passaggio allineato.

Su RC5 sono passati 164 test JVM per variante e 22 test API, inclusa la prova con Auth e Firestore emulati. I test di regressione si trovano in [RoomManagementTest](../android/app/src/test/java/it/roomlego/RoomManagementTest.kt), [test_api](../edge-cloud/api/test_api.py) e [test_firebase_emulators](../edge-cloud/api/test_firebase_emulators.py).
