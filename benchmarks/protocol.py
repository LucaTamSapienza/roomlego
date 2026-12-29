"""Audit the experimental grid independently of HTTP outcomes."""

from collections import Counter, defaultdict
from itertools import product
import re

TARGETS = {"edge": "Edge", "cloud_raw": "Cloud HD", "cloud_resized": "Cloud ridotto"}
REPEATS = range(1, 6)


def deployment(row, declared):
    network = row["network"].strip().casefold()
    if row.get("deployment") == "local" or re.search(
        r"loopback|localhost|locale|local|demo|usb|adb|127\.0\.0\.1|simulat", network
    ):
        return "Locale"
    if declared == "cloud-run" or row.get("deployment") == "cloud-run":
        return "Cloud Run dichiarato"
    return "Ambiente ignoto"


def aliases(rows):
    bursts = {key: i for i, key in enumerate(sorted({r["burst_id"] for r in rows}), 1)}
    networks = {key: i for i, key in enumerate(sorted({r["network"] for r in rows}), 1)}
    return bursts, networks


def audit(rows, duplicates, declared=None, networks=None):
    """Check all cells, including failed attempts. A burst is a proxy for a room."""
    bursts, observed = aliases(rows)
    expected = set(networks or observed)
    mismatches = len(set(observed) ^ expected)
    cells = Counter()
    invalid = 0
    hashes = defaultdict(set)
    captures = defaultdict(set)
    origins = defaultdict(set)
    for row in rows:
        burst = row["burst_id"]
        origins[burst].add(row["origin"])
        if row.get("capture_sha256"):
            hashes[burst].add(row["capture_sha256"])
            captures[row["capture_sha256"]].add(burst)
        if row["repeat"] not in map(str, REPEATS) or row["target"] not in TARGETS:
            invalid += 1
            continue
        cells[burst, row["network"], int(row["repeat"]), row["target"]] += 1
    if len(expected) == 1:
        expected.add("")
    matrix = []
    missing = 0
    for burst, network in product(bursts, sorted(expected | observed.keys())):
        slots = [
            cells[burst, network, repeat, target]
            for repeat, target in product(REPEATS, TARGETS)
        ]
        missing += slots.count(0)
        matrix.append((bursts[burst], observed.get(network), slots))
    collisions = sum(n - 1 for n in cells.values() if n > 1)
    conflicts = any(len(group) > 1 for group in hashes.values()) or any(
        len(group) > 1 for group in captures.values()
    )
    conflicts |= any(len(group) > 1 for group in origins.values())
    hashed = sum(bool(r.get("capture_sha256")) for r in rows)
    resize = {
        r.get("resize_source") or "ignoto"
        for r in rows
        if r["target"] == "cloud_resized"
    }
    checks = [
        ("Burst distinti", len(bursts) == 3, f"{len(bursts)} / 3"),
        (
            "Reti",
            len(observed) == 2 and not mismatches,
            f"{len(observed)} / 2 · {mismatches} etichette discordanti",
        ),
        (
            "ID prova univoci",
            len(rows) == 90
            and not duplicates
            and len({r["run_id"] for r in rows}) == 90,
            f"{len(rows)} / 90 · {duplicates} copie escluse",
        ),
        (
            "Griglia",
            not (missing or collisions or invalid),
            f"{missing} celle vuote · {collisions} prove in eccesso · {invalid} fuori schema",
        ),
        (
            "Coerenza dei burst",
            not conflicts,
            f"Impronte su {hashed}/{len(rows)} prove · {'conflitto' if conflicts else 'confronto per ID'}",
        ),
    ]
    grid = all(ok for _, ok, _ in checks)
    environments = {deployment(r, declared) for r in rows}
    backends = {
        r.get("backend") for r in rows if r["status"] == "200" and r.get("backend")
    }
    checks.extend(
        [
            (
                "Stanze reali",
                all(r["origin"] == "reale" for r in rows),
                f"{sum(r['origin'] == 'reale' for r in rows)} / {len(rows)} prove dichiarate reali",
            ),
            (
                "Ambiente",
                environments == {"Cloud Run dichiarato"},
                " · ".join(sorted(environments)),
            ),
            ("Backend", len(backends) == 1, f"{len(backends)} backend segnalati"),
            (
                "Resize sul telefono",
                resize == {"phone"},
                " · ".join(sorted(resize)) or "—",
            ),
        ]
    )
    return grid, all(ok for _, ok, _ in checks), checks, matrix
