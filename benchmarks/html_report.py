"""Standalone, anonymized view of the benchmark CSVs."""

from collections import Counter, defaultdict
from html import escape
from statistics import median

from protocol import TARGETS, aliases, audit
from report import (
    MISSING,
    flatten,
    panels,
    public_classes,
    ratio,
    scene_accuracy,
    summarize,
    values,
)

COLORS = ("#00796c", "#405bb2", "#ac512b")
ERRORS = {
    "TimeoutError",
    "ReadTimeout",
    "ConnectTimeout",
    "WriteTimeout",
    "SocketTimeoutException",
    "ConnectError",
    "ConnectionError",
    "IOException",
    "SSLException",
    "ValueError",
    "KeyError",
    "UnknownHostException",
}

STYLE = """
*{box-sizing:border-box}
body{margin:0;background:#f3f5f4;color:#142e38;font:16px/1.55 system-ui,sans-serif}
main,header>div{max-width:1120px;padding:0 4vw;margin:auto}
header{background:#102e38;color:white;padding:3rem 0 2.5rem}
header p{color:#c3dfda}
h1,h2,h3,p{margin:0 0 .7rem}
h1{font-size:clamp(2rem,4vw,3.8rem);letter-spacing:-.05em;line-height:1.1}
h2{font-size:1.6rem;letter-spacing:-.035em}
h3{font-size:1.1rem;margin-top:1.4rem}
small{font-size:.85rem;letter-spacing:.09em;color:#95e6ce;font-weight:bold}
section{margin:1.6rem 0;background:white;border-radius:16px;padding:clamp(1rem,3vw,2rem);border:1px solid #dbe3e1}
p,li{max-width:78ch}
.note,caption{color:#506467;font-size:.92rem}
.stats{display:flex;flex-wrap:wrap;gap:1.3rem 3rem;margin-top:1.8rem}
.stats span{font-size:.9rem;color:#c3dfda}
.stats strong{display:block;color:white;font-size:1.85rem;line-height:1.25}
.scroll{overflow:auto;margin:.8rem 0}
table{width:100%;border-collapse:collapse;font-size:.9rem;font-variant-numeric:tabular-nums}
th,td{text-align:right;white-space:nowrap;border-bottom:1px solid #e0e7e5;padding:.6rem .5rem}
th{color:#38525b;background:#eff4f3;font-weight:600}
td:first-child,th:first-child{text-align:left}
caption{text-align:left;margin-bottom:.5rem}
.ok{color:#007667}.warn{color:#9e401e}
svg{display:block;width:100%;min-width:560px;height:auto;font-size:14px;fill:#27424a}
summary{cursor:pointer;color:#006458;font-weight:600}
ul{padding-left:1.3rem}li{margin:.5rem 0}
@media print{body{background:white;font-size:11pt}header,header p,.stats span,.stats strong,small{color:black;background:white}
section{border:0;padding:0}table{font-size:8pt}th,td{padding:3px}tr,svg{break-inside:avoid}
details>div{display:block!important}main,header>div{padding:0}}
"""


def table(headers, rows, caption=""):
    def line(tag, fields):
        return (
            "<tr>"
            + "".join(f"<{tag}>{escape(str(v))}</{tag}>" for v in fields)
            + "</tr>"
        )

    return (
        '<div class="scroll"><table>'
        + (f"<caption>{caption}</caption>" if caption else "")
        + "<thead>"
        + line("th", headers)
        + "</thead><tbody>"
        + "".join(line("td", row) for row in rows)
        + "</tbody></table></div>"
    )


def protocol_view(grid, eligible, checks, matrix):
    title = "Controlli CSV superati" if eligible else "Prove esplorative"
    result = "Griglia completa" if grid else "Griglia incompleta o incoerente"
    checks_table = table(
        ["Controllo", "Esito", "Riscontro"],
        [
            (name, "OK" if ok else "Da verificare", detail)
            for name, ok, detail in checks
        ],
    )
    slots = table(
        ["Burst / rete", *range(1, 6)],
        [
            (
                f"{burst} / {network or 'assente'}",
                *[
                    " · ".join(f"{ok}/{n}" for ok, n in cells[i : i + 3])
                    for i in range(0, 15, 3)
                ],
            )
            for burst, network, cells in matrix
        ],
        "HTTP 200 / tentativi per serie, nell’ordine Edge · Cloud HD · Cloud ridotto. Atteso 1/1 · 1/1 · 1/1.",
    )
    return f"""<section><h2>{title}</h2>
    <p>{result}. Il disegno prevede 3 stanze × 2 reti × 5 serie × 3 target.</p>
    {checks_table}
    <details open><summary>Copertura per serie</summary>{slots}</details>
    <p class="note">Una prova fallita occupa la sua cella. Il burst identifica la serie di immagini.
    Le impronte identificano gli originali secondo il client. Le etichette CLI da sole lasciano le prove esplorative.
    Verificare a parte le stanze misurate, la stanza difficile, i pesi, le soglie, la rete e gli endpoint effettivi.</p></section>"""


def plot(entries):
    """Show successful observations and medians on a common scale within one panel."""
    series = [
        (target, values([r for r in rows if r["status"] == "200"], "total_ms"))
        for target, rows in entries
        if target in TARGETS
    ]
    maximum = max((v for _, times in series for v in times), default=0)
    if not any(times for _, times in series):
        return ""
    upper = max(1, int(maximum / 4) + 1) * 4
    height = 50 + 42 * len(series)
    parts = [
        f'<svg viewBox="0 0 820 {height}" role="img" aria-label="Tempo totale in millisecondi per prova e mediana">'
    ]
    for i in range(5):
        x = 170 + 145 * i
        parts.append(f'<path d="M{x} 8 V{height - 32}" stroke="#dce5e4"/>')
        parts.append(
            f'<text x="{x}" y="{height - 10}" text-anchor="middle">{upper * i // 4}</text>'
        )
    parts.append(f'<text x="784" y="{height - 10}">ms</text>')
    for i, (target, times) in enumerate(series):
        y = 24 + i * 42
        color = COLORS[list(TARGETS).index(target)]
        parts.append(f'<text x="0" y="{y + 5}">{TARGETS[target]}</text>')
        for j, time in enumerate(times):
            x = 170 + 580 * time / upper
            parts.append(
                f'<circle cx="{x:.2f}" cy="{y - 8 + j % 5 * 4}" r="4" fill="{color}" opacity=".72"><title>{time:.1f} ms</title></circle>'
            )
        if times:
            x = 170 + 580 * median(times) / upper
            parts.append(
                f'<path d="M{x:.2f} {y - 15} v30" stroke="{color}" stroke-width="3"/>'
            )
    return '<div class="scroll">' + "".join(parts) + "</svg></div>"


def comparisons(entries):
    """Compare only successful, unambiguous pairs in the same experimental stratum."""
    trials = defaultdict(list)
    for target, rows in entries:
        for row in rows:
            trials[target, row["repeat"]].append(row)
    notes = []
    for target in ("edge", "cloud_resized"):
        pairs = []
        for repeat in map(str, range(1, 6)):
            left, right = trials[target, repeat], trials["cloud_raw", repeat]
            if (
                len(left) == len(right) == 1
                and left[0]["status"] == right[0]["status"] == "200"
                and left[0].get("capture_sha256") == right[0].get("capture_sha256")
            ):
                pairs.append((left[0], right[0]))
        if not pairs:
            continue
        sentences = []
        for field, unit in (("total_ms", "ms"), ("sent_bytes", "B inviati")):
            if target == "edge" and field == "sent_bytes":
                continue
            if (
                target == "cloud_resized"
                and field == "total_ms"
                and any(not a.get("resize_ms") for a, _ in pairs)
            ):
                sentences.append("Confronto dei tempi sospeso per resize mancante")
                continue
            usable = [(a, b) for a, b in pairs if a.get(field) and b.get(field)]
            if not usable:
                continue
            differences = [
                values([a], field)[0] - values([b], field)[0] for a, b in usable
            ]
            delta = median(differences)
            precision = 1 if field == "total_ms" or delta % 1 else 0
            sentences.append(f"{delta:+.{precision}f} {unit} ({len(usable)} coppie)")
            if field == "total_ms":
                faster = sum(d < 0 for d in differences)
                sentences.append(f"più veloce in {faster}/{len(usable)} serie")
        if sentences:
            notes.append(
                f"<li><strong>{TARGETS[target]}</strong> rispetto a Cloud HD · "
                + " · ".join(sentences)
                + "</li>"
            )
    return (
        "<ul>" + "".join(notes) + "</ul>"
        if notes
        else "<p>Nessun confronto appaiato disponibile.</p>"
    )


def errors(rows):
    codes = Counter()
    for row in rows:
        status = row["status"]
        if status != "200":
            label = (
                status
                if status in ERRORS
                or (len(status) == 3 and status.isascii() and status.isdigit())
                else "Altro errore"
            )
            codes[label] += 1
    return (
        ", ".join(f"{label} × {count}" for label, count in sorted(codes.items()))
        or MISSING
    )


def discussion(series):
    """Summarize detections before any manual corrections."""
    notes = []
    for target, rows in series:
        if target not in TARGETS:
            continue
        scores = list(scene_accuracy(rows))
        if not scores:
            continue
        tp, fp, fn = (sum(row[i] for row in scores) for i in (2, 3, 4))
        notes.append(
            f"<li>{TARGETS[target]} · {tp} centri abbinati, {fn} oggetti di riferimento mancanti e {fp} proposte senza corrispondenza.</li>"
        )
    if not notes:
        return ""
    return (
        "<ul>"
        + "".join(notes)
        + "</ul><p class='note'>Questi scarti descrivono le proposte iniziali. Una posizione fuori tolleranza può produrre sia FP sia FN. Le correzioni effettive richiedono un registro dell’editor.</p>"
    )


def panel(key, entries, bursts, networks, classes):
    source, origin, environment, burst, network, session, backend = key
    backend = backend if backend in ("yolo", "opencv") else "Backend ignoto"
    title = f"Burst {bursts[burst]} · Rete {networks[network]}"
    if session:
        title += f" · Sessione {session}"
    if environment == "Locale":
        environment += " · Cloud simulato"
    subtitle = f"{source} · {origin} · {environment} · {backend}"
    timings, data, scores = [], [], []
    series = defaultdict(list)
    for (target, phase), rows in entries:
        series[target].extend(rows)
        name = TARGETS.get(target, "Altro")
        if phase != "Tutte":
            name += " · " + phase
        ok, first, metrics, spread = summarize(rows)
        timings.append(
            [
                name,
                f"{len(ok)}/{len(rows)}",
                errors(rows),
                first,
                metrics["total_ms"],
                spread,
                metrics["auth_ms"],
                metrics["resize_ms"],
                metrics["body_write_ms"],
                metrics["decode_ms"],
                metrics["inference_ms"],
                metrics["fusion_ms"],
            ]
        )
        data.append(
            [
                name,
                metrics["sent_bytes"],
                metrics["received_bytes"],
                "Non misurati" if target == "edge" else metrics["wan_body_bytes"],
            ]
        )
    for target, rows in series.items():
        for detail in scene_accuracy(rows):
            detail[1] = classes[detail[1]]
            scores.append([TARGETS.get(target, "Altro"), *detail])
    series = sorted(
        series.items(),
        key=lambda entry: list(TARGETS).index(entry[0]) if entry[0] in TARGETS else 3,
    )
    times = table(
        [
            "Target",
            "HTTP 200",
            "Errori",
            "Prime",
            "Totale",
            "IQR",
            "Auth",
            "Resize",
            "Scrittura",
            "Decodifica",
            "Inferenza",
            "Fusione",
        ],
        timings,
        "Tempi mediani in ms e dispersione del totale.",
    )
    bodies = table(
        ["Target", "Inviati", "Ricevuti", "Corpi Cloud"],
        data,
        "Mediane in byte per richiesta. WAN Edge non misurata nel benchmark.",
    )
    quality = (
        table(
            [
                "Target",
                "Annotate",
                "Classe",
                "TP",
                "FP",
                "FN",
                "Precision",
                "Recall",
                "MAE cm",
            ],
            scores,
        )
        if scores
        else "<p>Nessun conteggio per classe disponibile.</p>"
    )
    comparison = (
        comparisons(series)
        if backend != "Backend ignoto"
        else "<p>Backend ignoto. Confronto sospeso.</p>"
    )
    return f"""<section><h2>{title}</h2><p class="note">{subtitle}</p>
    {plot(series)}{times}{bodies}
    <h3>Confronto per serie</h3>{comparison}
    <h3>Accuratezza prima dell’editing</h3>{quality}{discussion(series)}</section>"""


def render(grouped, duplicates, declared=None, networks=None):
    rows = flatten(grouped)
    bursts, nets = aliases(rows)
    ok = [r for r in rows if r["status"] == "200"]
    annotated = sum(bool(r.get("quality")) for r in ok)
    classes = public_classes(rows)
    details = "".join(
        panel(k, entries, bursts, nets, classes)
        for k, entries in panels(grouped).items()
    )
    overview = protocol_view(*audit(rows, duplicates, declared, networks))
    return f"""<!doctype html>
<html lang="it"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>RoomLego · Benchmark</title><style>{STYLE}</style></head>
<body><header><div><small>ROOMLEGO / BENCHMARK LAB</small>
<h1>Ricostruzione delle stanze</h1>
<p>Dalla preparazione del burst alla prima proposta, prima delle correzioni manuali.</p>
<div class="stats"><span><strong>{len(rows)}</strong>Prove uniche</span>
<span><strong>{len(ok)}/{len(rows)}</strong>HTTP 200 · {ratio(len(ok), len(rows) - len(ok))}</span>
<span><strong>{len(rows) - len(ok)}</strong>Errori</span>
<span><strong>{annotated}/{len(ok)}</strong>Successi annotati</span></div></div></header>
<main>{overview}
<section><h2>Come leggere i risultati</h2>
<p>I punti rappresentano singole richieste riuscite. La tacca indica la mediana. La scala varia per gruppo.
IQR indica la distanza tra primo e terzo quartile. Tra parentesi compare la copertura parziale. — indica un dato assente o una statistica indefinita.</p>
<p>Il confronto usa la mediana delle differenze per ripetizione, sullo stesso burst, rete, client e backend.
Un valore negativo indica un risparmio rispetto a Cloud HD. I confronti includono le prime inferenze, segnalate nella tabella.
La prima inferenza del processo e l’avvio dell’istanza richiedono misure distinte.</p>
<p>Il totale comprende la preparazione, la trasmissione e la lettura della proposta. La scrittura misura il lato client.
Auth misura autenticazione e verifica della membership, incluso l’eventuale giro WAN. Con replay e JPEG già ridotti il totale esclude il resize sul telefono.</p>
<p>I corpi Cloud sono byte applicativi, anche per i percorsi simulati. Per Edge si misura separatamente il flusso ordinario.
La prova collaborativa sintetica ha inviato 789 B di JSON per stanza prima delle porte. Il traffico WAN complessivo include anche membership, intestazioni, TLS ed eventuali retry.</p>
<p>Precision e recall usano la prima serie annotata per target. Annotate indica la copertura sui successi. Il MAE è l’errore assoluto medio del centro lungo la parete,
sui soli abbinamenti entro 30 cm. Le quote inserite a mano sono input. Le ripetizioni misurano la stessa scena.</p></section>
{details}</main></body></html>"""
