"""Reconcile competing YOLO labels within a frame before multi-view fusion."""

from dataclasses import replace
from math import isfinite

from geometry import Detection

SEATING = {"chair", "office_chair", "lecture_seat", "armchair", "stool", "bench"}
SURFACES = {"table", "desk", "student_desk", "teacher_desk", "coffee_table", "counter"}
DISPLAYS = {"tv", "monitor"}
BOARDS = {"blackboard", "whiteboard", "projection_screen"}
STORAGE = {
    "cabinet",
    "wardrobe",
    "locker",
    "bookcase_low",
    "bookshelf",
    "dresser",
    "nightstand",
}
OPENINGS = {"door", "window"}
FAMILY = {
    label: i
    for i, labels in enumerate((SEATING, SURFACES, DISPLAYS, BOARDS, STORAGE, OPENINGS))
    for label in labels
}


def _area(box):
    return (box[2] - box[0]) * (box[3] - box[1])


def _same_object(first, second):
    a, b = first.box, second.box
    w = min(a[2], b[2]) - max(a[0], b[0])
    h = min(a[3], b[3]) - max(a[1], b[1])
    if w <= 0 or h <= 0:
        return False
    shared = w * h
    union = _area(a) + _area(b) - shared
    # Keep nested objects (e.g. monitor on a desk) and separate rows of seats.
    if first.label == second.label or (
        first.label in FAMILY and FAMILY[first.label] == FAMILY.get(second.label)
    ):
        return shared >= 0.56 * union
    if {first.label, second.label} & SEATING and {first.label, second.label} & SURFACES:
        return False
    return shared >= 0.78 * union


def _qualifies(det):
    x1, y1, x2, y2 = det.box
    if not all(map(isfinite, det.box)) or not x1 < x2 or not y1 < y2:
        return False
    if det.label in OPENINGS:
        return det.confidence >= 0.17
    if det.label in SEATING | SURFACES:
        return det.confidence >= 0.20
    return det.confidence >= 0.25


def reconcile(candidates: list[Detection]) -> list[Detection]:
    accepted = []
    for det in sorted(candidates, key=lambda d: (-d.confidence, d.label, d.box)):
        if not _qualifies(det):
            continue
        if not any(_same_object(det, earlier) for earlier in accepted):
            accepted.append(det)

    # Repeated, similarly sized screens on workstations are much more
    # likely to be computer monitors than TVs. Keep a large front TV distinct.
    displays = [d for d in accepted if d.label in DISPLAYS]
    if len(displays) >= 4:
        for i, det in enumerate(accepted):
            if det.label != "tv":
                continue
            size = _area(det.box)
            peers = [d for d in displays if size / 3 <= _area(d.box) <= 3 * size]
            if len(peers) >= 4 and any(d.label == "monitor" for d in displays):
                accepted[i] = replace(det, label="monitor")
    # Roles such as "teacher" are hard to infer from an isolated desk. In
    # the absence of a classroom cue keep the broader type in the plan.
    classroom = any(d.label in BOARDS | {"lectern", "student_desk"} for d in accepted)
    repeated = sum(d.label == "lecture_seat" for d in accepted) >= 3
    if not classroom and not repeated:
        fallback = {"teacher_desk": "desk", "lecture_seat": "chair"}
        accepted = [
            replace(d, label=fallback[d.label]) if d.label in fallback else d
            for d in accepted
        ]
    return accepted
