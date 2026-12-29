# RoomLego 0.9.1 · Aule e geometria

Prova esplorativa del 29 dicembre 2026 su CPU. Confronto tra la [0.8](https://github.com/LucaTamSapienza/roomlego/tree/eca9867) e [Vision 0.9.1](https://github.com/LucaTamSapienza/roomlego/tree/1e0a030). I conteggi indicano quante ipotesi passa il detector. Per stimare precision e recall servono annotazioni indipendenti.

## Foto singole

Ogni foto è stata decodificata con OpenCV ed elaborata una volta per versione con `models.Yolo` e i [pesi locali](../../../edge-cloud/vision/README.md#yolo-world-v2-large-e-depth-anything-v2-metric-indoor-small) della relativa versione. Conteggi prima della fusione. Il confronto delle sedute include sedia, poltroncina da aula e sedia da ufficio. Esclude panche e divani.

| Immagine | Sedute 0.8 | Sedute 0.9.1 | Altre osservazioni |
|---|---:|---:|---|
| [Cornell](https://commons.wikimedia.org/wiki/File:Classroom_with_chairs_and_blackboard_at_Cornell_University.jpg) | 24 | 31 | Compaiono una lavagna e due finestre. Si perde la proposta di scrivania. |
| [File di banchi](https://commons.wikimedia.org/wiki/File:Rows_of_Desks_in_Lecture_Theatre.jpg) | 1 | 8 | Sette poltroncine da aula. Scompare una proposta di divano. |
| [YunTech](https://commons.wikimedia.org/wiki/File:YunTech_Computer_Classroom_20220612.jpg) | 12 | 19 | 44 proposte di monitor da verificare. |
| [York](https://commons.wikimedia.org/wiki/File:Curtis_Lecture_Halls_interior_view2_empty_class.jpg) | 6 | 22 | 15 sedie e 7 poltroncine. Molte sedute lontane rimangono escluse. |

Le prime tre immagini hanno guidato la scelta del modello e del vocabolario. York è rimasta separata durante la scelta. Una sola foto senza pose e senza quote non permette di verificare le distanze in pianta.

## Panorami pubblici

Per rigenerare gli otto JPEG per ambiente seguire la [procedura locale](../local/README.md#ripetere-il-replay). Usare gli stessi scatti HD nelle due versioni. Eseguire `spike.burst_frames`, `models.Yolo` su ogni immagine e poi `geometry.fuse`. I rettangoli dichiarati sono convenzionali. Si conta una coppia se l'intersezione in pianta copre almeno il 50% dell'area minore. L'ultima colonna considera solo coppie dello stesso tipo.

| Scena | Arredi 0.8 → 0.9.1 | Coppie totali | Coppie dello stesso tipo |
|---|---:|---:|---:|
| [Lebombo](https://polyhaven.com/a/lebombo) · 4 × 3 m | 0 → 4 | 0 → 0 | 0 → 0 |
| [Artist Workshop](https://polyhaven.com/a/artist_workshop) · 5 × 3 m | 24 → 21 | 19 → 7 | 3 → 1 |

La 0.9.1 propone quattro finestre e una porta in ciascuna scena. La 0.8 non propone aperture. In entrambe le versioni nessun ingombro resta a più di 5 cm da tutte le pareti. Questi esempi mostrano il limite della stima della profondità. Le sovrapposizioni possono essere corrette per una sedia sotto un tavolo. Artist Workshop è servito per sviluppare il filtro dei conflitti, quindi i conteggi sono diagnostici.

## Controlli sintetici

- [Test geometrici](../../../edge-cloud/vision/test_geometry.py) con proiezione di facce verticali su pavimento piano. Tre file da tre oggetti a 2,6, 3,8 e 5 m, quattro orientamenti e due tipi. Tutti e nove i centri rientrano nella tolleranza di 6 cm per asse. Quote e parametri della fotocamera sono esatti per costruzione. Altri casi verificano scale incompatibili, frammenti al bordo e scarti di azimut.
- [Aula dimostrativa](../../../scripts/demo-classroom.py) con 24 banchi, 24 sedie e altri otto oggetti. La scena è costruita a mano per collaudare editor e 3D. Si avvia solo nel profilo demo locale.
- Per misurare la qualità su stanze reali seguire la [scheda di acquisizione](../../../docs/field-demo.md). Registrare prima dell'editing errori di posizione, falsi positivi, omissioni e tempo di correzione. Ripetere i test di latenza con gli stessi pesi su Mac e Cloud Run. I tempi della 0.8 si riferiscono a un modello più piccolo.
