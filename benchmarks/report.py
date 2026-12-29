"""Report Markdown e HTML per esportazioni Benchmark Lab e replay.py. Python 3.11."""

import argparse
import csv
import json
import math
import re
from collections import defaultdict
from pathlib import Path
from statistics import median, quantiles

from protocol import TARGETS, aliases, audit, deployment

MISSING = "—"
ORIGINS = {"reale", "sintetico", "panorama", "ignoto"}
REQUIRED = {"burst_id", "run_id", "repeat", "target", "status"}
METRICS = (
    "total_ms",
    "auth_ms",
    "resize_ms",
    "body_write_ms",
    "decode_ms",
    "inference_ms",
    "fusion_ms",
    "sent_bytes",
    "received_bytes",
    "wan_body_bytes",
)
PHASES = {"1": "Prima", "0": "Successiva", "": "Ignota"}


def read_csv(path, source, tag):
    """Retain the network from replay and the per-row origin from Android."""
    with Path(path).open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream, strict=True)
        headers = set(reader.fieldnames or [])
        expected = REQUIRED | {"synthetic" if source == "Android" else "network"}
        if not expected <= headers or len(headers) != len(reader.fieldnames):
            raise ValueError(f"{path}: intestazione {source} non valida")
        for row in reader:
            location = f"{path}:{reader.line_num}"
            if (
                None in row
                or None in row.values()
                or any(not row[key].strip() for key in REQUIRED)
            ):
                raise ValueError(f"{location}: riga incompleta")
            if source == "Android":
                origin = {"true": "sintetico", "false": "reale"}.get(
                    row["synthetic"].lower()
                )
                network = row.get("network", "").strip() or tag
            else:
                origin, network = tag, row["network"]
                if row.get("synthetic", "").lower() == "true":
                    origin = "sintetico"
            row["network_recorded"] = bool(row.get("network", "").strip())
            if row.get("deployment", "") not in ("", "local", "cloud-run", "unknown"):
                raise ValueError(f"{location}: ambiente non valido")
            if row.get("synthetic", "").lower() not in ("", "true", "false"):
                raise ValueError(f"{location}: origine non valida")
            if row.get("capture_sha256") and not re.fullmatch(
                r"[a-f0-9]{64}", row["capture_sha256"]
            ):
                raise ValueError(f"{location}: impronta non valida")
            if row.get("resize_source", "") not in ("", "pc", "phone"):
                raise ValueError(f"{location}: origine resize non valida")
            if (
                not origin
                or not network.strip()
                or row.get("first_inference", "") not in PHASES
            ):
                raise ValueError(
                    f"{location}: origine, rete o prima inferenza non valida"
                )
            for key in REQUIRED:
                row[key] = row[key].strip()
            row.update(source=source, origin=origin, network=network.strip())
            if source == "Android" and row["target"] == "cloud_resized":
                row["resize_source"] = "phone"
            yield row


def groups(inputs, split_first, declared=None):
    seen = {}
    strata = defaultdict(list)
    grouped = defaultdict(list)
    duplicates = 0
    for source, tag, path in inputs:
        for row in read_csv(path, source, tag):
            run = row["run_id"]
            if run in seen:
                if seen[run] != row:
                    raise ValueError(f"run_id {run} con dati o etichette discordanti")
                duplicates += 1
                continue
            seen[run] = row
            key = (
                source,
                row["origin"],
                deployment(row, declared),
                row["burst_id"],
                row["network"],
                row.get("session_id", ""),
                row.get("app_version", ""),
            )
            strata[key].append(row)
    for key, rows in strata.items():
        backends = defaultdict(set)
        for row in rows:
            if row["status"] == "200" and row.get("backend"):
                backends[row["target"]].add(row["backend"])
        known_backends = set().union(*backends.values())
        for row in rows:
            backend = row.get("backend") or MISSING
            candidates = backends[row["target"]] or known_backends
            if row["status"] != "200" and backend == MISSING and len(candidates) == 1:
                backend = next(iter(candidates))
            phase = PHASES[row.get("first_inference", "")] if split_first else "Tutte"
            grouped[(*key, backend, row["target"], phase)].append(row)
    if not seen:
        raise ValueError("Nessuna prova nei CSV")
    return grouped, duplicates


def values(rows, field):
    samples = []
    for row in rows:
        raw = row.get(field, "")
        if raw == "" or (field == "wan_body_bytes" and row.get("target") == "edge"):
            continue
        value = int(raw) if field.endswith("_bytes") else float(raw)
        if value < 0 or not math.isfinite(value):
            raise ValueError(f"{row['run_id']}: {field} non valido")
        samples.append(value)
    return samples


def coverage(label, available, count):
    if not available:
        return MISSING
    return label if available == count else f"{label} ({available}/{count})"


def metric(samples, field, count):
    if not samples:
        return MISSING
    value = median(samples)
    label = f"{value:.1f}"
    if field.endswith("_bytes"):
        label = label.removesuffix(".0")
    return coverage(label, len(samples), count)


def quality(rows):
    counts = defaultdict(lambda: [0, 0, 0])
    errors = defaultdict(lambda: [0, 0])
    annotated = 0
    for row in rows:
        if not row.get("quality"):
            continue
        labels = json.loads(row["quality"])
        if not isinstance(labels, dict):
            raise TypeError("quality deve essere un oggetto JSON")
        annotated += 1
        for label, data in labels.items():
            if not isinstance(data, dict):
                raise TypeError(f"quality non valida per {label}")
            for i, key in enumerate(("tp", "fp", "fn")):
                n = data.get(key)
                if type(n) is not int or n < 0:
                    raise ValueError(f"quality non valida per {label}: {key}")
                counts[label][i] += n
            if "offset_abs_cm_sum" in data:
                error = data["offset_abs_cm_sum"]
                if type(error) not in (int, float) or not 0 <= error <= 30 * data["tp"]:
                    raise ValueError("Errore di offset non valido")
                errors[label][0] += error
                errors[label][1] += data["tp"]
    return annotated, counts, errors


def accuracy(rows):
    annotated, counts, errors = quality(rows)
    for label, (tp, fp, fn) in sorted(counts.items()):
        total, matched = errors[label]
        mae = coverage(f"{total / matched:.2f}", matched, tp) if matched else MISSING
        yield [
            f"{annotated}/{len(rows)}",
            label,
            tp,
            fp,
            fn,
            ratio(tp, fp),
            ratio(tp, fn),
            mae,
        ]


def scene_accuracy(rows):
    """Use one annotated proposal per target, independent of phase splitting."""
    annotated = [r for r in rows if r["status"] == "200" and r.get("quality")]
    if annotated:
        first = min(
            annotated,
            key=lambda r: (
                int(r["repeat"]) if r["repeat"].isdigit() else math.inf,
                r["run_id"],
            ),
        )
        for detail in accuracy([first]):
            detail[0] = f"{len(annotated)}/{sum(r['status'] == '200' for r in rows)}"
            yield detail


def iqr(times):
    if len(times) < 2:
        return MISSING
    q1, _, q3 = quantiles(times, n=4, method="inclusive")
    return f"{q3 - q1:.1f}"


def summarize(rows):
    ok = [r for r in rows if r["status"] == "200"]
    first = sum(r.get("first_inference") == "1" for r in ok)
    known = sum(bool(r.get("first_inference")) for r in ok)
    samples = {key: values(ok, key) for key in METRICS}
    medians = {k: metric(v, k, len(ok)) for k, v in samples.items()}
    return ok, coverage(first, known, len(ok)), medians, iqr(samples["total_ms"])


def flatten(grouped):
    return [row for rows in grouped.values() for row in rows]


def public_classes(rows):
    known = {
        "door",
        "window",
        "desk",
        "chair",
        "table",
        "sofa",
        "bed",
        "bookshelf",
        "cabinet",
        "student_desk",
        "lecture_seat",
        "bench",
        "lectern",
        "teacher_desk",
        "whiteboard",
        "blackboard",
        "projection_screen",
        "monitor",
        "computer",
        "stool",
        "office_chair",
        "armchair",
        "coffee_table",
        "nightstand",
        "wardrobe",
        "dresser",
        "tv",
        "fridge",
        "sink",
        "oven",
        "washing_machine",
        "radiator",
        "plant",
        "trash_bin",
        "floor_lamp",
        "printer",
        "locker",
        "bookcase_low",
        "piano",
        "counter",
        "coat_rack",
        "water_dispenser",
        "person",
    }
    labels = sorted(
        {detail[1] for detail in accuracy([r for r in rows if r["status"] == "200"])}
    )
    return {
        label: label if label in known else f"Classe {i}"
        for i, label in enumerate(labels, 1)
    }


def panels(grouped):
    sections = defaultdict(list)
    sessions = {}
    for key, rows in sorted(grouped.items()):
        (
            source,
            origin,
            environment,
            burst,
            network,
            session,
            version,
            backend,
            target,
            phase,
        ) = key
        if session or version:
            session = sessions.setdefault((source, session, version), len(sessions) + 1)
        panel = (source, origin, environment, burst, network, session, backend)
        sections[panel].append(((target, phase), rows))
    return sections


def ratio(tp, other):
    return f"{100 * tp / (tp + other):.1f}%" if tp + other else MISSING


def table_row(fields):
    return (
        "| "
        + " | ".join(
            str(value).replace("|", r"\|").replace("\n", " ") for value in fields
        )
        + " |"
    )


def report(inputs, split_first=False, declared=None, networks=None):
    grouped, duplicates = groups(inputs, split_first, declared)
    return markdown(grouped, duplicates, declared, networks)


def markdown(grouped, duplicates, declared, networks):
    rows = flatten(grouped)
    bursts, nets = aliases(rows)
    _, eligible, checks, _ = audit(rows, duplicates, declared, networks)
    count = sum(map(len, grouped.values()))
    lines = [
        "# RoomLego · Report delle prove",
        "",
        f"**{count} prove uniche** · {duplicates} duplicati identici esclusi.",
        "",
        (
            "Tempi in ms e byte dei corpi HTTP per richiesta, mediane sui soli HTTP 200. "
            "IQR del totale con quartili inclusivi. Tra parentesi i campioni disponibili sui successi. "
            "— indica un dato assente o una statistica non calcolabile."
        ),
        "",
        (
            "La rete è l'etichetta della prova. I target cloud possono essere simulati localmente. "
            "WAN Edge non misurata nel benchmark. Misurare separatamente il flusso ordinario. "
            "Prima indica la prima inferenza del processo. Auth include la verifica della membership."
        ),
    ]
    lines.extend(
        [
            "",
            (
                "Le impronte identificano gli originali secondo il client. Verificare a parte stanze, endpoint e condizioni. "
                "L’accuratezza usa la prima serie annotata per target. Il MAE riguarda i soli abbinamenti prima dell’editing. "
                "Con replay e JPEG già ridotti il totale esclude il resize sul telefono."
            ),
        ]
    )
    lines.extend(
        [
            "",
            "## Protocollo · "
            + ("Controlli CSV superati" if eligible else "Prove esplorative"),
            "",
        ]
    )
    lines.extend(
        f"- {name} · {'OK' if ok else 'Da verificare'} · {detail}"
        for name, ok, detail in checks
    )
    sections = panels(grouped)
    classes = public_classes(rows)
    for (
        source,
        origin,
        environment,
        burst,
        network,
        session,
        backend,
    ), entries in sections.items():
        if network not in ("wifi", "hotspot", "loopback", "usb-locale"):
            network = f"Rete {nets[network]}"
        if backend not in ("yolo", "opencv"):
            backend = MISSING
        lines.extend(
            [
                "",
                f"## {source} · {origin} · {network} · {backend}",
                "",
                f"Burst {bursts[burst]} · {environment}"
                + (f" · Sessione {session}" if session else ""),
                "",
                "| Target | Fase | Prove | Errori | Prime | Totale | IQR | Resize | Scrittura | Inferenza | B inviati | B ricevuti | Auth | HTTP 200 |",
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
            ]
        )
        details = []
        series = defaultdict(list)
        for (target, phase), rows in entries:
            series[target].extend(rows)
            ok, first_label, medians, spread = summarize(rows)
            fields = (
                "resize_ms",
                "body_write_ms",
                "inference_ms",
                "sent_bytes",
                "received_bytes",
            )
            if target not in TARGETS:
                target = "Altro"
            lines.append(
                table_row(
                    [
                        target,
                        phase,
                        len(rows),
                        len(rows) - len(ok),
                        first_label,
                        medians["total_ms"],
                        spread,
                        *(medians[key] for key in fields),
                        medians["auth_ms"],
                        f"{len(ok)}/{len(rows)}",
                    ]
                )
            )
        for target, rows in series.items():
            for detail in scene_accuracy(rows):
                detail[1] = classes[detail[1]]
                details.append(
                    [target if target in TARGETS else "Altro", "Tutte", *detail]
                )
        if details:
            has_mae = any(row[-1] != MISSING for row in details)
            lines.extend(
                [
                    "",
                    "| Target | Fase | Annotate | Classe | TP | FP | FN | Precision | Recall |"
                    + (" MAE cm |" if has_mae else ""),
                    "| --- | --- | ---: | --- | ---: | ---: | ---: | ---: | ---: |"
                    + (" ---: |" if has_mae else ""),
                    *(table_row(row if has_mae else row[:-1]) for row in details),
                ]
            )
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--android", nargs=2, action="append", default=[], metavar=("RETE", "CSV")
    )
    parser.add_argument(
        "--replay",
        nargs=2,
        action="append",
        default=[],
        metavar=("ORIGINE", "CSV"),
        help="origine reale, sintetico, panorama o ignoto",
    )
    parser.add_argument(
        "--split-first",
        action="store_true",
        help="separa prima inferenza, successive e ignote",
    )
    parser.add_argument("--html", action="store_true", help="HTML autonomo su stdout")
    parser.add_argument(
        "--check-protocol",
        action="store_true",
        help="esci con 1 se i requisiti CSV falliscono",
    )
    parser.add_argument("--networks", nargs=2, metavar=("RETE1", "RETE2"))
    parser.add_argument(
        "--deployment",
        choices=["cloud-run"],
        help="dichiara Cloud Run per i target Cloud",
    )
    args = parser.parse_args()
    if args.networks and (
        len(set(args.networks)) != 2 or not all(n.strip() for n in args.networks)
    ):
        parser.error("Servono due etichette di rete diverse")
    inputs = [("Android", network, path) for network, path in args.android]
    for origin, path in args.replay:
        if origin not in ORIGINS:
            parser.error(f"Origine non riconosciuta: {origin}")
        inputs.append(("Replay", origin, path))
    try:
        grouped, duplicates = groups(inputs, args.split_first, args.deployment)
        options = (grouped, duplicates, args.deployment, args.networks)
        if args.html:
            from html_report import render

            print(render(*options))
        else:
            print(markdown(*options), end="")
        if (
            args.check_protocol
            and not audit(flatten(grouped), duplicates, args.deployment, args.networks)[
                1
            ]
        ):
            raise SystemExit(1)
    except (OSError, ValueError, TypeError, csv.Error) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
