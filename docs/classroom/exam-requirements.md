# Regole d'Esame e Requisiti del Corso (MECC 2026-2027)

Sintesi delle informazioni ufficiali da Google Classroom (verificato il 29/12/2026, nessun nuovo vincolo), dal catalogo Sapienza 2026/2027 e dalle slide introduttive del corso (`01_INTRODUCTION_27.pdf`, slide 1-8 e 13-24).

- **Corso**: Mobile Edge and Cloud Computing (10620854, 6 CFU)
- **Docente**: Roberto Beraldi (`beraldi@diag.uniroma1.it` / `roberto.beraldi@uniroma1.it`)
- **Gruppo progetto software**: individuale o in gruppo fino a **3 persone** (RoomLego: gruppo da 2).

---

## 1. Componenti dell'esame e formula del voto

Dalle slide introduttive (slide 2 e 4):

```text
Final Score = (Project + Oral + Badge) ∧ Oral
```

- **Progetto software**:
  - **Type A (3-Tier: Mobile <-> Edge <-> Cloud)**: punteggio nel range **`[15, 31]`**.
  - **Type B (2-Tier: Mobile <-> Cloud)**: punteggio nel range **`[15, 27]`** (tetto confermato anche nell'annuncio del 24/11).
  - Un totale **`>= 31`** corrisponde a **30 e lode (30L)**.
- **Badge Google Cloud**: **1 punto per badge**.
  - Nelle slide (slide 2) sono citati: *Google Cloud Computing Foundations: Cloud Computing Fundamentals* e *Google Cloud Fundamentals: Core Infrastructure* su [skills.google](https://www.skills.google/).
  - Il form di autovalutazione del 24/11 distingue **Completion Badges** (`0, 1, 2`) e **Skill Badges** (`0, 1, 2`). Verificare riconoscimento e profilo pubblico per ciascun membro del gruppo.
- **Paper / Flipped Classroom**:
  - L'esame prevede la discussione di un paper scientifico; la **flipped classroom** svolta durante il corso (valutata *Passed Excellent / Satisfactory*) sostituisce **solo** la presentazione individuale del paper all'esame.
  - Verificare lo stato *Passed* per entrambi i membri del gruppo: chi non ha svolto la flipped classroom deve portare la presentazione del paper all'orale.
- **Nota trasparente**: le slide non formalizzano l'operatore `∧` né la scala esatta dell'orale, ma l'orale agisce chiaramente da verifica determinante sul voto finale (non basta spuntare voci sul form).

---

## 2. I 5 Requisiti Tecnici del Progetto (Slide 3)

Per un progetto **Type A (3-Tier)**, in cui il **PC dello studente funge da Edge node** collegato al Cloud:

1. **Mobile sensing**: usare almeno un sensore o una capacità del dispositivo (es. camera, GPS, accelerometro/MEMS, microfono).
2. **Edge computing**: elaborare almeno parte dei dati sull'Edge e **confrontare l'elaborazione local/edge con quella cloud**.
3. **Cloud service**: backend/API nel Cloud con storage e retrieval dei dati.
4. **Communication**: comunicazione reale sia **Mobile <-> Edge** sia **Edge <-> Cloud**.
5. **Evaluation**: risultati sperimentali e discussione critica usando metriche scelte fra **latency, execution time, bandwidth, energy o accuracy** (non è imposto misurarle tutte e cinque, ma servono misure reali e ben discusse).

**Scelta dello stack**. Java, Kotlin e Python figurano tra le conoscenze preferite. I materiali consultati lasciano libera la scelta di provider e framework. Restano vincolanti i cinque requisiti della slide 3. [Catalogo 2026/27](https://corsidilaurea.uniroma1.it/it/course/33515/attendance/lesson/76a6cda9-0d31-4562-a93f-e5f7c429572a/2/1/faa5acee-e732-480f-96d7-cdade9804c7f/291370cf-443d-4a21-a0ae-ce4eec814d7f?channel=0)

### Concetti chiave del corso da richiamare nel design e all'orale (Slide 7, 13-24)

- **Esempio di riferimento del docente (slide 5-8)**: app mobile che acquisisce un'immagine (scacchiera), il PC Edge elabora l'immagine e invia una descrizione strutturata al Cloud.
- **Breakdown della latenza (slide 13-15)**: `T_total = sum(t_prop + t_tx + W_q)` e trade-off di offloading `T_remote = D_vol / BW_network + L_lat + O / (R_peak * eta) <= T_deadline`, evidenziando la variabilità/bufferbloat su WAN rispetto alla stabilità della LAN.
- **Collo di bottiglia del volume dati (slide 16)**: inviare stream/immagini grezze direttamente al Cloud satura la banda WAN; l'aggregazione verticale sull'Edge (slide 19) riduce drasticamente i dati in uscita.
- **Terminologia del continuum (slide 22-24)**: distinguere correttamente **On-device** (smartphone), **On-premises Edge** (PC in LAN, cache temporanea, privacy alta, bassa latenza) e **Cloud** (multi-tenant, elastico, storage persistente globale, latenza più alta e variabile).

---

## 3. Crediti Google Cloud e Servizi (Annunci 10/09, 20/10, 31/10, 19/11)

- I coupon del corso finanziano le risorse **GCP** (es. Cloud Run, Compute Engine) collegate all'account di fatturazione studenti; il coupon della prima tranche (10/09) è richiedibile/riscattabile fino al **21/01/2027**, e una seconda tranche ("pt2") è stata resa disponibile il **19/11/2026**.
- **Firebase** (Authentication, Firestore/Realtime Database) si usa sul **free tier** per gli esercizi e il progetto (attenzione: *Cloud Storage for Firebase* richiede il piano Blaze, pur con quote gratuite, quindi verificare sempre i limiti di spesa/budget alert).
- Esercizi hands-on di riferimento del corso: deck `07_Cloud_hands_on.pdf` (Cloud Run REST API + VM Compute Engine) e deck `09_PAAS.pdf` (Firebase Realtime Database e connessione Android).

---

## 4. Consegna e Svolgimento dell'Orale (Annuncio 24/11)

- **Form di autovalutazione ("Project description")**:
  - Va compilato e inviato **qualche giorno prima dell'appello**.
  - Link aperto (senza login): [Google Form Project Description](https://docs.google.com/forms/d/e/1FAIpQLSd3Hh08KZrw1M3n6VVCxyMyucc9__pYs3v6dWNTHGaufnS1XA/viewform?usp=sharing&ouid=106683079555023604391).
  - Richiede obbligatoriamente: email, nome e matricola (più i dati del compagno), descrizione del progetto, **URL del repository Git** e indicazione **Edge tier (Yes/No)**.
  - Ogni voce del form contribuisce circa per 1 punto (a patto di essere realmente implementata e difendibile).
- **Struttura dell'esame orale**:
  1. **Demo utente**: mostrare l'applicazione funzionante dal punto di vista dell'utente finale.
  2. **Difesa tecnica**: discutere architettura, scelte di design e codice dal punto di vista dello sviluppatore (entrambi i membri devono saper spiegare l'intero flusso 3-tier).
  3. **Teoria della prima parte**: domande sui concetti della prima parte del corso, da preparare sul **summary handout**.
