# Connecting rooms in RoomLego RC9

The drawing is the door picker. Each marker belongs to a room, even when several doors have the same width or identifier. Selecting an opening highlights its entire span in yellow and opens a card beneath the drawing. The drawing stays in place. The **⋮** menu offers a list for crowded plans and screen reader users.

## From the building to a room

| Building | New room | Selected door in a draft |
| --- | --- | --- |
| ![Building with a primary plan action and a list of rooms](ux-guided/home.png) | ![Name, width, depth and the optional ruler](ux-guided/new.png) | ![Door in blue with the Move action](ux-guided/editorDoor.png) |

**Planimetria 2D** opens the shared layout. **Riprendi bozza 2D** resumes a local draft. Room actions such as rename and trash are in the room menu. In the editor, selecting an item reveals its main action. Use **⋮** for adjustments, rotation or multiple selection. The cube opens the 3D view.

## Reading the building list

| Saved layout | Local changes | Search |
| --- | --- | --- |
| ![A blue line connects Aula and Ingresso](ux-guided/group.png) | ![A third room added to a local draft](ux-guided/draft-group.png) | ![One match in a connected pair](ux-guided/group-search.png) |

RoomLego groups rooms by following the shared doors in both directions. Each connected set appears in one card, starting with the home entrance when available. A blue line connects the rows. If only one member matches a search, a single blue dot remains. Screen readers can announce whether a room belongs to a draft or to the saved plan. The 2D drawing shows actual adjacency. Each room still has a separate tap target and its own menu for the author. Searching filters the rows after the groups are built. A stale local draft leaves the shared grouping visible.

The design trial compared a shared card, separate cards joined by arrows and a shared miniature next to a list. The shared card keeps the existing room thumbnails and actions together. In the synthetic example, joining Studio adds a third row to the group. Detaching Studio returns it to its own card.

## What kind of door is this?

| Shared door | Wall correction | Home entrance |
| --- | --- | --- |
| ![The arrow identifies Aula D2 and Ingresso D3](ux-guided/joint2.png) | ![Preview of a 30 cm adjustment on the right](ux-guided/align.png) | ![Selecting a 1.30 m exterior door](ux-guided/entry.png) |

- **↔** marks an existing connection. Tap it to read the two room names and both door IDs. **Allinea pareti** opens a preview when a safe correction is available.
- **Mostra originale** compares the current layout with the preview. Switch back to **Mostra modifica** and tap **Applica allineamento** to keep it in the local draft. Only align walls known to be continuous. A real recess can look like a measurement error.
- Select an unpaired door and use **Segna come ingresso** to mark it with a house. This reserves it as the entrance without requiring another room or a matching width. Use **⋮ → Ingresso di casa** to move the house to a different door.

## Extend the plan

| Pick a door | Pick its other side | Check the joint | Check the 3D view |
| --- | --- | --- | --- |
| ![Ingresso D2 selected](ux-guided/link.png) | ![Studio D1 selected](ux-guided/other.png) | ![The new connection highlighted in the preview](ux-guided/preview.png) | ![Three rooms in the 3D preview](ux-guided/view3D.png) |

1. Tap a green marker on the assembled plan. Choose a published room with a matching door. The tolerance for the two widths is 2 cm.
2. Tap the corresponding opening on that room's own drawing. **Vedi anteprima** checks orientation and collisions. The cube opens the 3D preview. **Cambia porta** returns to the selection.
3. **Collega** adds the room to the draft. **Salva planimetria** shares a new version. **⋮ → Ripristina ultima versione** discards the local draft after confirmation.

## Geometry and compatibility

The layout can store a single optional `entrance` reference and an optional `to_offset_m` on each connection. This offset is the corrected door centre measured from the start of the target wall in metres. The room document stays unchanged. Both views use the same projected openings. Deploy the updated API before saving either new field and use RC6 or later on devices that edit the same layout.

Android considers moving the target room and all rooms beyond that joint together. It skips cycles and displacements above 50 cm. It rejects room collisions, doors outside the wall and overlaps with neighbouring openings. The API independently validates the resulting geometry. A correction can be reverted via **Ripristina posizione**.

## Design trials and verification

Three layout alternatives were explored per screen or state in temporary interactive prototypes. The first was carried into Android in each group. The counts below refer to prototype states, including dialogs and error states.

| Area | States | Selected structure |
| --- | ---: | --- |
| Login, settings, buildings, rooms, account and diagnostics | 22 | Inline forms and contextual menus |
| Room setup, measurement, photo and video capture | 14 | Preview or form first, primary action below |
| Editing, object selection, catalogues and 3D views | 26 | Contextual controls below the canvas or beside it in short windows |
| Joining rooms | Separate flow | Interactive drawing with a fixed selection area |

The screenshots come from the Android 15 emulator with synthetic rooms. The local demo started with a 4 × 3 m room and a 4 × 2 m room rotated 270°. The second room projected 30 cm beyond the right edge. Applying the correction changed the overall width from 4.30 m to 4.00 m and kept the area at 20 m². The demo API stored the 1.30 m entrance and the corrected centre at 0.80 m. A 3 × 3 m third room brought the total to 29 m². A draft also survived closing and reopening the app.

The Android tests in `PlanBuilderTest.kt` exercise pinch and pan coordinate conversion, door identity, persistence, rotated geometry, downstream rooms, undo and unsafe corrections. API tests exercise layout validation and both persistence backends. Physical capture and touch accuracy still require a handset check.
