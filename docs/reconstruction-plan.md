# Piano di ricostruzione · 0.13.1

L’obiettivo è ridurre le correzioni necessarie prima di pubblicare una stanza. Per l’aula contano il numero di posti, la distanza dalla parete, la direzione dei banchi e i corridoi. La vista 3D usa le stesse coordinate della pianta. Una posizione errata si vede in entrambe le viste.

## Scelte della 0.13.1

Il video campiona 16 direzioni. L’Edge verifica la rotazione sulle sovrapposizioni e usa più osservazioni per stimare un unico volume modificabile. Restano le otto foto manuali per il confronto di rete. Il [registro delle prove](../benchmarks/results/vision-13/README.md) comprende anche le ipotesi scartate, le condizioni di ripiego e le misure di Google Cloud. La priorità sul campo è confrontare i centri automatici prima dell’editing con centri misurati in un’aula e in stanze diverse, registrando anche il tempo di correzione.

## Aggiornamento 0.12

Il [profilo di qualità sul Mac](../edge-cloud/vision/README.md#profilo-locale-012) usa ora il modello Indoor Base. Il piccolo prototipo precedente resta separato. Il [confronto fra profili](../benchmarks/results/vision-12/README.md) valuta gli stessi JPEG prima dell’editing. Il test di acquisizione usa una sequenza continua con selezione sul telefono. Una rotazione da un punto fisso migliora la scelta delle immagini senza fornire la traslazione necessaria per triangolare distanze metriche. Il prossimo test deve separare l’effetto dell’acquisizione da quello del motore.

## Decisioni della 0.11

La prima ipotesi era combinare foto contigue, profondità monoculare e controlli sugli ingombri. Il [confronto controllato](../benchmarks/results/vision-10/README.md) ha cambiato l’ordine delle priorità. Anche con i tipi corretti e tutte le scatole proiettate, la stima ordinaria in un’aula piena porta solo 3 centri su 50 entro 30 cm nello scenario di riferimento. Misurare il punto di scatto e recuperare le distanze dalle superfici visibili viene prima di aggiungere classi.

| Scelta | Evidenza e decisione |
|---|---|
| Guida e rollio | In 0.10 il segno del rollio rispetta la matrice del sensore Android. La guida adatta l’inclinazione suggerita al ritaglio e alle dimensioni della stanza. L’indicazione di direzione accetta ±3°. Nessun nuovo blocco dello scatto. |
| Mobili larghi | Unire due ritagli complementari univoci quando hanno una base coerente. Se mancano entrambe le basi, unire solo il contorno compatibile di due o tre viste. La posizione a parete resta da controllare. Banchi da studente e sedie sono esclusi. Il confronto con `join_fragments=False` isola il contributo di questo passo. |
| Margine sui bordi | Sperimentare l’1,5% separatamente. Nell’aula di riferimento i centri entro 30 cm passano da 3 a 1. In produzione rimangono i 3 pixel per riconoscere un vero taglio. |
| Distanza dal bordo alto | Nella 0.11 si può provare selezionando Aula. La direzione comune è esplicita, le dimensioni campione sono facoltative. Se il bordo superiore e almeno un lato non bastano a produrre un ingombro coerente, si mantiene la stima ordinaria con la posa dichiarata. |
| Depth Anything | I controlli di scala attuali non hanno fornito nuove distanze utili nei replay pubblici. Tenerlo offline. Prima di riconsiderarlo, confrontare sulle stesse osservazioni con la stima dal bordo alto e con la base visibile. |
| Coerenza | Contare doppioni, mobili mancanti e conflitti, separando supporti, arredi sospesi e sedie sotto i tavoli. Una sovrapposizione da sola non giustifica cancellazioni. Nessuna griglia di posti generata. |

## Esito della simulazione

Nelle [due aule simulate](../benchmarks/results/vision-11/README.md) la posa misurata e le dimensioni campione portano 49 centri su 50 e 22 su 25 entro 30 cm. Restano rispettivamente 52 e 29 proposte. Nella prima aula, con la lente a 1,60 m e la modalità Aula impostata per errore a 1,45 m, i centri corretti scendono a 2. La calibrazione rimane facoltativa. Il beneficio su immagini reali è da misurare.

## Prossime prove in ordine

1. **Misurare l’acquisizione.** Seguire la [scheda di campo](field-demo.md). Scegliere una stanza piccola e un’aula con file. Segnare a terra il punto di rotazione e misurare altezza della lente, distanza dall’asse, posizione rispetto alle pareti e dimensioni di banco e sedia campione. Verificare il campo visivo sul JPEG salvato con due riferimenti a distanza nota. Una rotazione attorno allo stesso punto non basta a triangolare le distanze.
2. **Confrontare le stesse immagini.** Salvare gli otto scatti prima dell’invio. Provare tre inclinazioni, 0°, −10° e −20°, a punto fisso. Contare le basi utilizzabili, le porte e finestre ritrovate e il tempo di acquisizione. Confrontare offline metodo ordinario, bordo alto con posizione presunta e bordo alto calibrato. Il protocollo Android resta a otto foto. Dodici scatti sono solo una prova sintetica.
3. **Verificare il beneficio sull’aula.** Misurare i centri a 30, 60 e 100 cm, gli assi errati, le sedie confuse con banchi, le file perse e le proposte in eccesso. Conteggiare separatamente aggiunte, rimozioni, spostamenti, rotazioni e secondi di editing. Confrontare su un’altra stanza tenuta fuori dalle scelte di soglia. Raccomandare Aula per la demo solo se riduce gli interventi senza perdere posti o aperture nelle stanze di verifica.
4. **Misurare il costo della calibrazione.** Cronometrare l’inserimento della posizione, dell’altezza e dei due campioni. Verificare quanto cambia la pianta sbagliando il punto di rotazione o la direzione iniziale W1. Valutare correzioni della deriva solo se lo scarto di chiusura misurato lo giustifica.
5. **Isolare il riconoscimento.** Su immagini annotate misurare il richiamo di porte, finestre, sedie e banchi prima della fusione. Studiare separatamente aperture tagliate fra due foto. Confrontare un nuovo modello solo dopo aver distinto le mancate rilevazioni dagli errori di posizione.

## Vincoli della prova

Il metodo ordinario conserva le quote dichiarate e il contratto JSON. I confronti offline non modificano le bozze o le stanze pubblicate. Le foto di ambienti privati e le annotazioni restano sul dispositivo o sulla macchina di prova, fuori da Git. I dati sintetici verificano la geometria. Le prove del progetto su latenza, rete e sincronizzazione restano un [protocollo separato](../benchmarks/README.md#controllo-del-protocollo).
