from itertools import combinations
from math import dist, fsum

from fastapi import HTTPException
from models import BuildingLayout, Placement, RoomFloorplan


def transform(place: Placement, x: float, y: float):
    vectors = [(x, y), (-y, x), (-x, -y), (y, -x)]
    dx, dy = vectors[place.rotation_deg // 90]
    return place.origin_x_m + dx, place.origin_y_m + dy


def validate_layout(layout: BuildingLayout, rooms: dict[str, RoomFloorplan]):
    bounds = []
    doors = {}
    areas = []
    corrections = {
        (link.to_room_id, link.to_door_id): link.to_offset_m
        for link in layout.connections
        if link.to_offset_m is not None
    }
    for place in layout.rooms:
        room = rooms.get(place.room_id)
        if not room or not room.confirmed or room.version != 1:
            raise HTTPException(422, "Stanza assente o non confermata")
        w, d = room.geometry.width_m, room.geometry.depth_m
        areas.append(w * d)
        corners = [(0, 0), (w, 0), (w, d), (0, d)]
        xs, ys = zip(*(transform(place, *corner) for corner in corners))
        bounds.append((min(xs), min(ys), max(xs), max(ys)))
        adjusted = []
        for door in room.openings:
            offset = corrections.get((place.room_id, door.id), door.offset_m)
            if abs(offset - door.offset_m) > 0.500000001:
                raise HTTPException(422, "Correzione della porta oltre 50 cm")
            adjusted.append(door.model_copy(update={"offset_m": offset}))
            if door.type != "door" or not door.confirmed:
                continue
            centers = [(offset, 0), (w, offset), (w - offset, d), (0, d - offset)]
            wall = int(door.wall_id[1]) - 1
            normal = (wall + place.rotation_deg // 90) % 4
            doors[place.room_id, door.id] = (
                transform(place, *centers[wall]),
                normal,
                door.width_m,
            )

        if room.openings != adjusted:
            # Validate the layout projection without changing a published room.
            try:
                projected = room.model_copy(update={"openings": adjusted})
                projected.check_objects()
                projected.check_confirmation_geometry()
            except ValueError as error:
                raise HTTPException(422, str(error)) from error

    for a, b in combinations(bounds, 2):
        overlap_x = min(a[2], b[2]) - max(a[0], b[0])
        overlap_y = min(a[3], b[3]) - max(a[1], b[1])
        if min(overlap_x, overlap_y) > 0.001000001:
            raise HTTPException(422, "Stanze sovrapposte")

    for link in layout.connections:
        if link.from_room_id == link.to_room_id:
            raise HTTPException(422, "Collegamento alla stessa stanza")
        first = doors.pop((link.from_room_id, link.from_door_id), None)
        second = doors.pop((link.to_room_id, link.to_door_id), None)
        if not first or not second:
            raise HTTPException(422, "Porta assente, non confermata o già utilizzata")
        center_a, normal_a, width_a = first
        center_b, normal_b, width_b = second
        if (normal_a - normal_b) % 4 != 2 or dist(center_a, center_b) > 0.001000001:
            raise HTTPException(422, "Porte non allineate")
        if abs(width_a - width_b) > 0.020000001:
            raise HTTPException(422, "Larghezze incompatibili")

    entrance = layout.entrance
    if entrance and (entrance.room_id, entrance.door_id) not in doors:
        raise HTTPException(422, "L’ingresso richiede una porta libera e confermata")
    layout.total_area_m2 = fsum(areas)
