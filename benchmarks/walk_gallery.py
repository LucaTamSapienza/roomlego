"""Rebuild the offline visual comparison from validation rooms only."""

import json
from pathlib import Path

from walk_trials import SEEDS, capture, generate, matches, proposals, solve


def shape(obj):
    return [
        obj.label,
        int(obj.wall),
        *[round(float(v), 3) for v in (obj.x, obj.y, obj.w, obj.d, obj.h, obj.angle)],
    ]


def sample(seed):
    room = generate(seed)
    result = {
        "seed": seed,
        "family": room.family,
        "size": [room.width, room.depth],
        "ref": [shape(obj) for obj in room.items],
    }
    for method in ("center", "static", "walk", "short"):
        meta, frames = capture(room, method)
        _, doors, items = solve(method, meta, frames)
        proposal = proposals(room, doors, items)
        pairs = matches(room.items, proposal)
        linked = {id(b): room.items.index(a) for a, b in pairs}
        result[method] = [[*shape(o), linked.get(id(o), -1)] for o in proposal]
    return result


def main():
    report = Path(__file__).parent / "results/walk/compare.html"
    start = '<script type="application/json" id="samples">'
    front, rest = report.read_text().split(start, 1)
    _, end = rest.split("</script>", 1)
    rows = [
        json.dumps(sample(s), separators=(",", ":"), allow_nan=False)
        for s in SEEDS["validation"]
    ]
    report.write_text(front + start + "[\n" + ",\n".join(rows) + "\n]</script>" + end)


if __name__ == "__main__":
    main()
