# Editor di stanza e arredi

In 2D la barra superiore raccoglie elenco, visibilità degli arredi e passaggio al 3D. In 3D la stessa zona ospita l’orientamento della vista, gli arredi e il ripristino dell’inquadratura. Il pannello opaco accanto alla scena mostra il nome dell’elemento, i valori correnti e i comandi pertinenti. **Sposta**, **90°**, **Duplica** e **Misure** restano in prima linea per un arredo in pianta. Il menu con i tre punti raccoglie le azioni secondarie, fra cui la pubblicazione e le rimozioni con conferma.

A 320 dp i margini esterni di 16 dp lasciano 288 dp alla pianta. Nel pannello, altri 12 dp per lato lasciano 264 dp per i comandi. I pulsanti hanno un’altezza minima di 48 dp. Le righe passano a due colonne sotto 260 dp di spazio utile, con soglia proporzionale alla scala del testo. Su schermi larghi e bassi il pannello affianca la scena. I valori usano cifre tabulari da 13 sp, le azioni 14 sp e i titoli 17 sp.

La griglia del catalogo usa gli stessi simboli della pianta. L’elenco mantiene la selezione anche cambiando filtro. Le misure raggruppano centro e dimensioni, con conferma sempre disponibile a fondo pagina. Durante lo spostamento le coordinate seguono l’anteprima. **Fine** applica l’intero spostamento in una sola operazione annullabile.

## Contrasti

Rapporti calcolati sui colori sRGB opachi di `RoomLegoTheme.kt` e `EditorCanvas.kt` con la luminanza relativa WCAG. Valori arrotondati a due decimali.

| Uso | Chiaro | Scuro |
| --- | ---: | ---: |
| Testo sul pannello | 16,05:1 | 14,29:1 |
| Dettagli sul pannello | 7,59:1 | 9,38:1 |
| Pulsante neutro | 13,44:1 | 10,66:1 |
| Pulsante primario | 6,96:1 | 8,22:1 |
| Scheda selezionata | 8,64:1 | 8,33:1 |
| Avviso sulla scheda selezionata | 5,25:1 | 6,10:1 |
| Quote sulla griglia | 14,06:1 | 11,49:1 |
| Porta sulla pianta | 4,58:1 | 9,70:1 |
| Finestra sulla pianta | 4,68:1 | 8,29:1 |

Le prove di struttura su prototipi HTML hanno coperto 320 e 390 px, entrambi i temi e le due direzioni di lettura. Il collaudo visivo di Compose e della scena OpenGL richiede una prova sul dispositivo.
