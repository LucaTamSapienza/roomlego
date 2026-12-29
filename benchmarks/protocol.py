"""Check attempt coverage, HTTP outcomes and evidence recorded by the client."""

import re
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from itertools import product

TARGETS = {"edge": "Edge", "cloud_raw": "Cloud HD", "cloud_resized": "Cloud ridotto"}
REPEATS = range(1, 6)


def deployment(row, declared):
    network = row["network"].strip().casefold()
    if row.get("deployment") == "local" or re.search(
        r"loopback|localhost|locale|local|demo|usb|adb|127\.0\.0\.1|simulat", network
    ):
        return "Locale"
    if row.get("deployment") == "cloud-run":
        return "Cloud Run da CSV"
    if row.get("deployment") == "unknown":
        return "Ambiente ignoto da CSV"
    if declared == "cloud-run":
        return "Cloud Run dichiarato via CLI"
    return "Ambiente ignoto"


def aliases(rows):
    bursts = {key: i for i, key in enumerate(sorted({r["burst_id"] for r in rows}), 1)}
    networks = {key: i for i, key in enumerate(sorted({r["network"] for r in rows}), 1)}
    return bursts, networks


def utc_timestamp(value):
    try:
        timestamp = datetime.fromisoformat(value)
    except ValueError:
        return False
    return timestamp.utcoffset() == timedelta(0)


def valid_metrics(row):
    try:
        total = float(row["total_ms"])
        auth = float(row["auth_ms"])
        resize = float(row["resize_ms"]) if row["target"] == "cloud_resized" else 0
        return (
            0 < total < float("inf")
            and 0 <= auth <= total
            and 0 <= resize <= total
            and int(row["sent_bytes"]) > 0
            and int(row["received_bytes"]) > 0
        )
    except (ValueError, KeyError, TypeError):
        return False


def audit(rows, duplicates, declared=None, networks=None):
    """Check all cells, including failed attempts. A burst is a proxy for a room."""
    bursts, observed = aliases(rows)
    expected = set(networks or observed)
    mismatches = len(set(observed) ^ expected)
    cells = Counter()
    successes = Counter()
    sessions = defaultdict(set)
    conditions = defaultdict(set)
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
        condition = (burst, row["network"])
        session = row.get("session_id", "").strip()
        sessions[session].add(condition)
        conditions[condition].add(session)
        if row["repeat"] not in map(str, REPEATS) or row["target"] not in TARGETS:
            invalid += 1
            continue
        key = (*condition, int(row["repeat"]), row["target"])
        cells[key] += 1
        if row["status"] == "200":
            successes[key] += 1
    if len(expected) == 1:
        expected.add("")
    matrix = []
    missing = 0
    pairs = Counter()
    for burst, network in product(bursts, sorted(expected | observed.keys())):
        keys = [
            (burst, network, repeat, target)
            for repeat, target in product(REPEATS, TARGETS)
        ]
        slots = [(successes[key], cells[key]) for key in keys]
        missing += sum(attempts == 0 for _, attempts in slots)
        for repeat in REPEATS:
            for target in ("edge", "cloud_resized"):
                if all(
                    cells[burst, network, repeat, t]
                    == successes[burst, network, repeat, t]
                    == 1
                    for t in (target, "cloud_raw")
                ):
                    pairs[target] += 1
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
            f"Impronte su {hashed}/{len(rows)} prove · {'conflitto' if conflicts else 'ID coerenti'}",
        ),
    ]
    grid = all(ok for _, ok, _ in checks)
    environments = {deployment(r, declared) for r in rows}
    ok_rows = [r for r in rows if r["status"] == "200"]
    backends = {r.get("backend") or "" for r in ok_rows}
    versions = {r.get("app_version", "").strip() for r in rows}
    timed = sum(utc_timestamp(r.get("captured_at_utc", "")) for r in rows)
    recorded = sum(
        r.get("network_recorded", False) and r["network"] in ("wifi", "hotspot")
        for r in rows
    )
    measured = sum(valid_metrics(r) for r in ok_rows)
    real = sum(r["origin"] == "reale" for r in rows)
    android = sum(r.get("source") == "Android" for r in rows)
    checks.extend(
        [
            (
                "Successi e coppie HTTP",
                len(ok_rows) == 90 and pairs["edge"] == pairs["cloud_resized"] == 30,
                f"{len(ok_rows)} / 90 HTTP 200 · Edge/HD {pairs['edge']}/30 · Ridotto/HD {pairs['cloud_resized']}/30",
            ),
            (
                "Origine",
                real == android == len(rows),
                f"{real} / {len(rows)} prove dichiarate reali · {android} da Android",
            ),
            (
                "Reti nel CSV",
                recorded == len(rows) and set(observed) == {"wifi", "hotspot"},
                f"{recorded}/{len(rows)} righe con wifi o hotspot",
            ),
            (
                "Sessioni e build",
                "" not in sessions
                and "" not in versions
                and len(versions) == 1
                and all(len(s) == 1 for s in (*sessions.values(), *conditions.values()))
                and timed == len(rows),
                f"{len(sessions.keys() - {''})} sessioni · {len(versions - {''})} versioni · {timed}/{len(rows)} avvii UTC"
                " · attese 6 sessioni distinte, una per burst e rete, stessa build",
            ),
            (
                "Impronte",
                hashed == len(rows) and not conflicts,
                f"{hashed}/{len(rows)} prove con impronta",
            ),
            (
                "Ambiente",
                environments == {"Cloud Run da CSV"},
                " · ".join(sorted(environments)),
            ),
            (
                "Backend",
                backends in ({"yolo"}, {"opencv"}),
                f"{len(backends - {''})} backend · {sum(not r.get('backend') for r in ok_rows)} mancanti",
            ),
            (
                "Misure",
                measured == 90,
                f"{measured}/90 con totale, auth, byte e resize quando previsto",
            ),
            (
                "Resize sul telefono",
                resize == {"phone"},
                " · ".join(sorted(resize)) or "—",
            ),
        ]
    )
    return grid, all(ok for _, ok, _ in checks), checks, matrix
