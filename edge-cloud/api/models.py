from itertools import pairwise
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, model_validator

Id = Annotated[str, Field(pattern=r"^[a-zA-Z0-9_-]{1,128}$", max_length=128)]
Name = Annotated[str, Field(min_length=1, max_length=128, pattern=r"\S")]
Uid = Annotated[str, Field(min_length=1, max_length=128)]
Length = Annotated[float, Field(gt=0, le=10000)]
Coordinate = Annotated[float, Field(ge=-1000000, le=1000000)]
Version = Annotated[int, Field(ge=0, lt=2**63 - 1)]
WallId = Literal["W1", "W2", "W3", "W4"]


class Model(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True, allow_inf_nan=False)


class BuildingCreate(Model):
    request_id: Id
    name: Name

    @model_validator(mode="after")
    def normalize(self):
        if not self.name.isprintable():
            raise ValueError("Nome edificio non valido")
        self.name = self.name.strip()
        return self


class Wall(Model):
    id: WallId
    start: list[Coordinate] = Field(alias="from", min_length=2, max_length=2)
    to: list[Coordinate] = Field(min_length=2, max_length=2)


class Geometry(Model):
    estimation_mode: Literal["assisted"]
    width_m: Length
    depth_m: Length
    ceiling_height_m: Length
    area_m2: float = Field(gt=0)
    walls: list[Wall] = Field(min_length=4, max_length=4)

    @model_validator(mode="after")
    def check_rectangle(self):
        w, d = self.width_m, self.depth_m
        corners = [[0, 0], [w, 0], [w, d], [0, d]]
        for i, wall in enumerate(self.walls):
            if (
                wall.id != f"W{i + 1}"
                or wall.start != corners[i]
                or wall.to != corners[(i + 1) % 4]
            ):
                raise ValueError("Pareti incoerenti con le dimensioni")
        if abs(self.area_m2 - w * d) > 0.005000001:
            raise ValueError("Area incoerente")
        self.area_m2 = w * d
        return self


class Opening(Model):
    id: Id
    type: Literal["door", "window"]
    # A connection still references a door ID on clients predating open passages.
    profile: Literal["passage", "arch"] | None = None
    wall_id: WallId
    offset_m: Length
    width_m: Length
    confidence: float = Field(ge=0, le=1)
    confirmed: bool
    needs_review: bool = False

    @model_validator(mode="after")
    def check_profile(self):
        if self.profile is not None and self.type != "door":
            raise ValueError("Solo un accesso può essere un varco o un arco")
        return self


class Furniture(Model):
    id: Id
    type: Name
    wall_id: WallId
    x_m: Coordinate
    y_m: Coordinate
    w_m: Length
    d_m: Length
    h_m: Length
    confidence: float = Field(ge=0, le=1)
    needs_review: bool = False


class Telemetry(Model):
    input_bytes: int = Field(ge=0, le=20 * 1024 * 1024)
    cloud_json_bytes: int = Field(ge=0, le=1024 * 1024)
    server_decode_ms: float = Field(ge=0)
    server_inference_ms: float = Field(ge=0)
    server_fusion_ms: float = Field(ge=0)
    server_cloud_sync_ms: float = Field(ge=0)


class RoomFloorplan(Model):
    request_id: Id
    room_id: Id
    building_id: Id
    room_name: Name
    author_uid: Uid
    confirmed: bool
    version: Version
    revision: Version = 0
    processed_on: Literal["edge", "cloud"]
    sync_status: Literal["SYNCED", "PENDING_SYNC"]
    geometry: Geometry
    openings: list[Opening] = Field(max_length=256)
    furniture: list[Furniture] = Field(max_length=512)
    telemetry: Telemetry

    @model_validator(mode="after")
    def check_objects(self):
        for items in (self.openings, self.furniture):
            if len({item.id for item in items}) != len(items):
                raise ValueError("Identificatore duplicato")
        for opening in self.openings:
            length = (
                self.geometry.width_m
                if opening.wall_id in ("W1", "W3")
                else self.geometry.depth_m
            )
            if (
                min(opening.offset_m, length - opening.offset_m) + 1e-8
                < opening.width_m / 2
            ):
                raise ValueError("Apertura fuori parete")
        return self

    def check_confirmation_geometry(self):
        openings = sorted(self.openings, key=lambda item: (item.wall_id, item.offset_m))
        for left, right in pairwise(openings):
            if left.wall_id != right.wall_id:
                continue
            distance = right.offset_m - left.offset_m
            if distance + 1e-9 < (left.width_m + right.width_m) / 2:
                raise ValueError(f"Aperture sovrapposte sulla parete {left.wall_id}")

        tolerance = 0.001 + 1e-9
        for item in self.furniture:
            span_x, span_y = item.w_m, item.d_m
            if item.wall_id in ("W2", "W4"):
                span_x, span_y = span_y, span_x
            clearance_x = min(item.x_m, self.geometry.width_m - item.x_m) - span_x / 2
            clearance_y = min(item.y_m, self.geometry.depth_m - item.y_m) - span_y / 2
            if min(clearance_x, clearance_y) < -tolerance:
                raise ValueError(f"Arredo {item.id} fuori dal perimetro della stanza")


class Placement(Model):
    room_id: Id
    origin_x_m: Coordinate
    origin_y_m: Coordinate
    rotation_deg: Literal[0, 90, 180, 270]


class Connection(Model):
    from_room_id: Id
    from_door_id: Id
    to_room_id: Id
    to_door_id: Id
    to_offset_m: Length | None = None


class Entrance(Model):
    room_id: Id
    door_id: Id


class BuildingLayout(Model):
    building_id: Id
    name: Name
    members: list[Uid] = Field(max_length=256)
    version: Version
    rooms: list[Placement] = Field(max_length=256)
    connections: list[Connection] = Field(max_length=512)
    entrance: Entrance | None = None
    total_area_m2: float = Field(ge=0)


class Confirmation(Model):
    base_version: Version
    room: RoomFloorplan


class RoomChange(Model):
    request_id: Id
    base_version: Version
    base_revision: Version
    action: Literal["rename", "trash", "restore"]
    room_name: Name | None = None
    clear_layout_version: Version | None = None

    @model_validator(mode="after")
    def check_change(self):
        if (self.action == "rename") != (self.room_name is not None):
            raise ValueError("Nome richiesto solo per la rinomina")
        if self.room_name is not None:
            if not self.room_name.isprintable():
                raise ValueError("Nome non valido")
            self.room_name = self.room_name.strip()
        if self.action != "trash" and self.clear_layout_version is not None:
            raise ValueError("Svuotamento non richiesto")
        return self


class LayoutUpdate(Model):
    base_layout_version: Version
    layout: BuildingLayout
