"""Report Markdown per esportazioni Benchmark Lab e replay.py. Python 3.11."""

import argparse
import csv
import json
import math
from collections import defaultdict
from pathlib import Path
from statistics import median, quantiles

MISSING = "—"
ORIGINS = {"reale", "sintetico", "panorama", "ignoto"}
REQUIRED = {"burst_id", "run_id", "repeat", "target", "status"}
METRICS = (
    "total_ms",
    "resize_ms",
    "body_write_ms",
    "inference_ms",
    "sent_bytes",
    "received_bytes",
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
                network = row.get("network") or tag
            else:
                origin, network = tag, row["network"]
            if (
                not origin
                or not network.strip()
                or row.get("first_inference", "") not in PHASES
            ):
                raise ValueError(
                    f"{location}: origine, rete o prima inferenza non valida"
                )
            row.update(source=source, origin=origin, network=network)
            yield row


def groups(inputs, split_first):
    seen = {}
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
            phase = PHASES[row.get("first_inference", "")] if split_first else "Tutte"
            key = (
                source,
                row["origin"],
                row["burst_id"],
                row["network"],
                row.get("backend") or MISSING,
                row["target"],
                phase,
            )
            grouped[key].append(row)
    if not seen:
        raise ValueError("Nessuna prova nei CSV")
    return grouped, duplicates


def values(rows, field):
    samples = []
    for row in rows:
        raw = row.get(field, "")
        if raw == "":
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
    return annotated, counts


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


def report(inputs, split_first=False):
    grouped, duplicates = groups(inputs, split_first)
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
            "I byte applicativi non misurano il traffico WAN. Prima indica la prima inferenza del processo."
        ),
    ]
    sections = defaultdict(list)
    for key, rows in sorted(grouped.items()):
        sections[key[:5]].append((key[5:], rows))
    for (source, origin, burst, network, backend), entries in sections.items():
        lines.extend(
            [
                "",
                f"## {source} · {origin} · {network} · {backend}",
                "",
                f"Burst `{burst}`",
                "",
                "| Target | Fase | Prove | Errori | Prime | Totale | IQR | Resize | Scrittura | Inferenza | B inviati | B ricevuti |",
                "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
            ]
        )
        details = []
        for (target, phase), rows in entries:
            ok = [r for r in rows if r["status"] == "200"]
            first = sum(r.get("first_inference") == "1" for r in ok)
            known = sum(bool(r.get("first_inference")) for r in ok)
            first_label = coverage(first, known, len(ok))
            samples = {key: values(ok, key) for key in METRICS}
            times = samples["total_ms"]
            iqr = MISSING
            if len(times) >= 2:
                q1, _, q3 = quantiles(times, n=4, method="inclusive")
                iqr = f"{q3 - q1:.1f}"
            medians = [metric(samples[key], key, len(ok)) for key in METRICS]
            lines.append(
                table_row(
                    [
                        target,
                        phase,
                        len(rows),
                        len(rows) - len(ok),
                        first_label,
                        medians[0],
                        iqr,
                        *medians[1:],
                    ]
                )
            )
            annotated, counts = quality(ok)
            for label, (tp, fp, fn) in sorted(counts.items()):
                details.append(
                    table_row(
                        [
                            target,
                            phase,
                            f"{annotated}/{len(ok)}",
                            label,
                            tp,
                            fp,
                            fn,
                            ratio(tp, fp),
                            ratio(tp, fn),
                        ]
                    )
                )
        if details:
            lines.extend(
                [
                    "",
                    "| Target | Fase | Annotate | Classe | TP | FP | FN | Precision | Recall |",
                    "| --- | --- | ---: | --- | ---: | ---: | ---: | ---: | ---: |",
                    *details,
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
    args = parser.parse_args()
    inputs = [("Android", network, path) for network, path in args.android]
    for origin, path in args.replay:
        if origin not in ORIGINS:
            parser.error(f"Origine non riconosciuta: {origin}")
        inputs.append(("Replay", origin, path))
    try:
        print(report(inputs, args.split_first), end="")
    except (OSError, ValueError, TypeError, csv.Error) as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
