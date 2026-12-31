# RoomLego 1.0-rc3 · 31 dicembre 2026

[Guida Android](../../../android/README.md) · [Prova sul campo](../../../docs/field-demo.md) · [Risultati precedenti](../rc2/README.md)

La build 22 modifica l’editor Android. Il riconoscimento automatico delle aperture e degli arredi resta quello della RC2. Tutte le schermate provengono dall’aula sintetica di prova su emulatore Android 15.

| Banco selezionato | Selezione multipla | Riepilogo |
|---|---|---|
| ![Il banco intero diventa blu](schermate/banco.png) | ![Due banchi, una sedia e una porta](schermate/gruppo.png) | ![Conferma per tipo e quantità](schermate/conferma.png) |

| Spostamento in pianta | Pannello in tema scuro | Tipi di porta |
|---|---|---|
| ![Sedia spostata vicino alla cattedra](schermate/sposta.png) | ![Comandi su fondo pieno](schermate/scuro.png) | ![Porta con anta, senza anta o ad arco](schermate/porte.png) |

## Prove di interazione

Per i comandi 3D abbiamo confrontato tre disposizioni a 360 dp. La prima, con pannello fisso opaco e azioni raggruppate sotto i controlli della vista, tiene i comandi di modifica vicino al pollice. Le altre due portavano le azioni subito sotto la scena oppure in una griglia di due righe. La verifica della prima disposizione ha incluso il tema chiaro e scuro a 360 dp e lo scuro a 320 dp. A 320 dp il nome lungo della stanza si abbrevia e il conteggio può andare a capo.

| Operazione nella bozza | Esito osservato |
|---|---|
| Selezionare due banchi, una sedia e una porta e toccare anche il muro | Quattro elementi nel riepilogo. La parete resta protetta. |
| Confermare e annullare in 3D dopo aver aggiunto una porta | Da 56 arredi e 5 aperture a 53 e 4. Un Annulla ripristina 56 e 5. |
| Selezionare una porta, aggiungere due arredi da Elenco e altri due dalla pianta | Il contatore passa da 1 a 5 e rimane a 5 aprendo Vista 3D. |
| Trascinare una sedia da un punto libero dello schermo e scegliere Fine | Da (3,15 m, 3,52 m) a (4,19 m, 1,03 m). Rientro in 3D e ripristino delle coordinate iniziali con Annulla. |
| Inserire una porta a destra, convertirla in porta ad arco e trascinarla in basso | Annulla nello spostamento conserva la parete destra. Dopo il salvataggio e la riapertura, il profilo resta ad arco. |
| Passare a Dall’alto e disattivare Arredi | Restano visibili pavimento e aperture. |

## Verifiche automatiche

- Gradle ha completato entrambe le build. Sia debug sia release hanno superato 158 test JVM. Lint riporta 24 avvisi e nessun errore per variante, come nella RC2.
- Huawei ANE-LX1, Android 9. I 31 test con input sintetici di acquisizione e misura sono passati. Le verifiche HTTP dal dispositivo hanno ottenuto 200 da Edge, API e Vision Cloud. Edge ha riportato un massimo di 16 fotogrammi.
- La prova OpenGL ES 2.0 ha usato il renderer di produzione con tre blocchi sintetici su una superficie fuori schermo di 128 × 128 pixel. Il primo oggetto occupa due blocchi e il secondo uno. La lettura al centro dei tre blocchi ha dato gli stessi colori su Mali-T830 e sull’emulatore. La prova verifica i colori della scena. La leggibilità dei pannelli Compose e i gesti sul Huawei richiedono una prova a schermo acceso.

| Selezione | Primo pezzo A | Secondo pezzo A | Oggetto B |
|---|---|---|---|
| Vuota | D79932 | D79932 | D79932 |
| A | 6185FF | 6185FF | D79932 |
| A e B | 6185FF | 6185FF | 6185FF |
| Rimossa | D79932 | D79932 | D79932 |

Per ripetere le verifiche locali dalla radice con JDK 21, Android SDK 35 e un dispositivo autorizzato in ADB basta impostare ANDROID_SERIAL e lanciare i comandi seguenti.

```sh
(cd android && ./gradlew testDebugUnitTest testReleaseUnitTest assembleDebug assembleRelease lintDebug lintRelease)
benchmarks/device/selection.sh "$ANDROID_SERIAL"
benchmarks/device/sweep.sh "$ANDROID_SERIAL"
```

D8 ha segnalato una versione dei metadati Kotlin superiore a quella supportata dal lettore. Entrambi i programmi di prova sono stati generati ed eseguiti. Le prove sul dispositivo usano file temporanei ed escludono fotocamera e dati delle stanze.
