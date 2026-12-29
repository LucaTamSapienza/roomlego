"""Rebuild the local replay tables and SVG using only the Python standard library."""

import csv
from pathlib import Path
from statistics import median, quantiles

RESULTS = Path(__file__).parent / "results" / "local"
SCENES = {"lebombo": "Lebombo", "artist_workshop": "Artist Workshop"}
TARGETS = {
    "edge": "Edge locale · HD",
    "cloud_raw": "Cloud simulato · HD",
    "cloud_resized": "Cloud simulato · resize",
}


def summarize(rows):
    ok = [r for r in rows if r["status"] == "200"]
    times = [float(r["total_ms"]) for r in ok]
    q1, _, q3 = quantiles(times, n=4, method="inclusive") if times else (0, 0, 0)
    return {
        "n": len(rows),
        "errors": len(rows) - len(ok),
        "times": times,
        "first": [i for i, row in enumerate(ok) if row["first_inference"] == "1"],
        "iqr": q3 - q1,
        **{
            key: median(float(r[key]) for r in ok) if ok else None
            for key in (
                "total_ms",
                "inference_ms",
                "resize_ms",
                "sent_bytes",
                "received_bytes",
            )
        },
    }


def read_groups(directory):
    groups = {}
    seen = set()
    for scene, title in SCENES.items():
        with (directory / f"{scene}.csv").open(newline="") as stream:
            rows = list(csv.DictReader(stream))
        for row in rows:
            if (
                row["network"] != "loopback"
                or row["backend"] != "yolo"
                or row["target"] not in TARGETS
            ):
                raise ValueError("CSV estraneo alla prova locale YOLO")
            if row["run_id"] in seen:
                raise ValueError("run_id duplicato")
            seen.add(row["run_id"])
        for target, label in TARGETS.items():
            groups[title, label] = summarize([r for r in rows if r["target"] == target])
    return groups


def table(groups):
    lines = [
        "# Telemetria locale · YOLO-World v2 Small",
        "",
        "| Panorama | Target locale | Prove | Errori | Prima inferenza | Totale ms | IQR ms | Inferenza ms | Resize ms | Byte inviati | Byte ricevuti |",
        "| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |",
    ]
    for (scene, target), data in groups.items():
        fields = [
            scene,
            target,
            str(data["n"]),
            str(data["errors"]),
            str(len(data["first"])),
        ]
        for key in (
            "total_ms",
            "iqr",
            "inference_ms",
            "resize_ms",
            "sent_bytes",
            "received_bytes",
        ):
            value = data[key]
            precision = 0 if key.endswith("bytes") else 1
            fields.append(f"{value:.{precision}f}" if data["times"] else "—")
        lines.append("| " + " | ".join(fields) + " |")
    return "\n".join(lines) + "\n"


def chart(groups):
    # One dot per run, with a separate median marker. A fixed scale spans both scenes.
    maximum = max(
        (value for data in groups.values() for value in data["times"]), default=0
    )
    ticks = max(1, int(maximum // 500) + 1)

    def x(ms):
        return 270 + 580 * ms / (500 * ticks)

    svg = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1040" height="570" viewBox="0 0 1040 570" role="img" aria-labelledby="title desc">',
        '<title id="title">Tempo totale di ricostruzione su loopback</title>',
        '<desc id="desc">Cinque richieste per gruppo. I punti mostrano le singole prove, i rombi le mediane e il cerchio arancione la prima inferenza.</desc>',
        '<rect width="1040" height="570" fill="#ffffff"/>',
        '<g font-family="Arial, sans-serif" fill="#15293c" font-size="16">',
        '<text x="32" y="46" font-weight="bold" font-size="26">RoomLego · Ricostruzione locale</text>',
        '<text x="32" y="76" fill="#486078">YOLO-World v2 Small · Docker arm64 · loopback · 8 JPEG per richiesta</text>',
        '<text x="1008" y="115" text-anchor="end" font-weight="bold">Mediana (ms)</text>',
    ]
    for i in range(ticks + 1):
        left = x(i * 500)
        svg.append(f'<path d="M{left:.2f} 129V475" stroke="#dbe4eb"/>')
        svg.append(
            f'<text x="{left:.2f}" y="115" text-anchor="middle" fill="#486078">{i * 500}</text>'
        )
    for i, ((scene, label), data) in enumerate(groups.items()):
        y = 187 + i * 44 + (i // 3) * 55
        if i % 3 == 0:
            svg.append(
                f'<text x="32" y="{y - 32}" font-size="19" font-weight="bold">{scene}</text>'
            )
        svg.append(f'<text x="32" y="{y + 5}">{label}</text>')
        for j, value in enumerate(data["times"]):
            color = "#c55316" if j in data["first"] else "#167c84"
            svg.append(
                f'<circle cx="{x(value):.2f}" cy="{y - 15 + j * 5}" r="4.5" fill="{color}" stroke="white"/>'
            )
        if data["times"]:
            middle = x(data["total_ms"])
            svg.append(
                f'<path d="M{middle:.2f} {y + 6}l7 7 -7 7 -7 -7z" fill="#15293c" stroke="white"/>'
            )
            svg.append(
                f'<text x="1008" y="{y + 5}" text-anchor="end" font-weight="bold">{data["total_ms"]:.1f}</text>'
            )
    svg.extend(
        [
            '<circle cx="40" cy="514" r="5" fill="#167c84"/><text x="54" y="519">Singola prova</text>',
            '<path d="M220 506l7 8 -7 8 -7 -8z"/><text x="236" y="519">Mediana</text>',
            '<circle cx="362" cy="514" r="5" fill="#c55316"/><text x="376" y="519">Prima inferenza del processo</text>',
            '<text x="32" y="551" fill="#486078">Due container sullo stesso Mac. Il tempo include il resize sul Mac per il terzo target.</text>',
            "</g></svg>",
        ]
    )
    return "\n".join(svg) + "\n"


if __name__ == "__main__":
    groups = read_groups(RESULTS)
    (RESULTS / "summary.md").write_text(table(groups), encoding="utf-8")
    (RESULTS / "latency.svg").write_text(chart(groups), encoding="utf-8")
