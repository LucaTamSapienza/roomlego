# RoomLego Casa · Android RC13

These are Android screenshots from a 1080 × 2280 emulator with a synthetic apartment. The furniture and walls in each preview come from the room data. The home, building creation, archive and benchmark screens are from RC12. The building actions, room viewer and opening selection are from RC13. The building plan, list, selected room and building overview are from RC11. The scan, editor and publication examples are from RC10. The camera view uses the Android emulator's virtual scene.

## Room navigation

| Building actions | Interactive room | Inspecting a door |
| --- | --- | --- |
| ![Four actions for the current building](casa/nativeActions.png) | ![The room fills the canvas behind both rows of controls](casa/nativeRoom.png) | ![Selected door, width and type controls](casa/nativeDoor.png) |

Open **⋯** beside the building name to connect rooms, view saved scans, refresh or run performance tests. Search and trash are at the end of the room list when available. Notification preferences are under account settings.

Choose a room and tap **3D** or **Esplora in 3D**. The room viewer replaces the map in the activity. **Pianta** opens the 2D plan, **Arredi** filters the element list and **Aperture** selects a door or window. On a published room, tap a type to cycle through existing openings. On a draft you own, tapping a type converts the selection. If there are no openings, only an editable draft offers to add one.

## Browse the building

| Edifici | Floor plan | Isometric view |
| --- | --- | --- |
| ![Centered arrow on the building card](casa/nativeHome.png) | ![Five rooms with a blue line connecting the list entries](casa/nativePlan.png) | ![The same five rooms in 3D](casa/native3d.png) |

| Saved scans | Performance | New building |
| --- | --- | --- |
| ![Saved scans grouped by building](casa/nativeArchive.png) | ![Benchmark setup opened from the home screen](casa/nativeLab.png) | ![The newly created Campus building ready for its first scan](casa/nativeEmpty.png) |

**RC12.** Open **Scansioni salvate** to replay a private copy in its original building. **Prestazioni** lists eligible eight-photo drafts across the current account and service. The per-building menu still limits both actions to one building. **Nuovo edificio** sends an authenticated creation request. Only the creator is a member initially.

Open a building and tap a room label or a row. Drag the handle to see more of the drawing or to expand the list. A tap cycles through the three panel heights. The chain button opens the layout editor.

| Expanded list | Scrolled list | Selected room |
| --- | --- | --- |
| ![Five rooms with individual icons and one blue line](casa/nativeList.png) | ![Kitchen, bedroom and bathroom with the area below each name](casa/nativeScroll.png) | ![Living room highlighted on the plan with access to measurements and connections](casa/nativeFocus.png) |

**RC11.** Each connected group has one continuous line, even when search leaves a single match. Room names determine the icon. Unknown names get a neutral floor plan symbol. Tap a row to see the room on the plan. **Collegamenti** counts adjacent rooms once per room, even if they share several doors. The owner can open **⋯** by the room name to rename it or move it to the trash. Linked rooms must be detached first. Returning to the list restores its scroll position.

The card uses a snapshot scoped to the signed-in user and server. An unopened building can show its members until the first download. A valid local layout draft takes precedence over the shared drawing. The count and area cover visible rooms. Without a layout, the card shows one room until the user positions the others. All rooms remain in the list.

## Scan and check

| New room | Guided capture | Local review |
| --- | --- | --- |
| ![Room dimensions and ruler](casa/nativeNew.png) | ![The camera dial after the first frame](casa/scanvid31c.png) | ![Review of an eight-frame test scan](casa/nativeReview.png) |

Choose **Aggiungi stanza** and enter the dimensions or use **Misura con il telefono**. The capture menu lets you switch between a guided sweep and manual photos. After the closure check, tap a thumbnail in **Controlla il giro**. **Conserva una copia** asks for confirmation before keeping a private copy. If you also need a video sensor log, enable that option before starting the sweep.

## Edit, connect and publish

| Furniture | Entrance selection |
| --- | --- |
| ![Six quick choices in the catalog](casa/nativeCatalog.png) | ![An exterior door selected in blue](casa/nativeEntrance.png) |

Tap an object in a draft, choose **Sposta**, then drag in 2D. An overlap message identifies the other item. **Annulla** restores the previous position. In the layout editor a plus marks a free doorway, a check marks a joint and a house marks the entrance. Tap a door to see its room, side and width.

| Sending | Review before sharing | Saved |
| --- | --- | --- |
| ![One progress indicator](casa/nativeSending.png) | ![Preview before publication](casa/nativePublish.png) | ![Publication confirmed by the local API](casa/nativeShared.png) |

**Rivedi e pubblica** shows the edited room. Only **Conferma e pubblica** sends the confirmation to the API. After publication the room can be renamed, but its geometry and furniture are locked.

## Verification on 2 January 2027

- RC13 passed 190 JVM tests in each of debug and release. Android lint reported 0 errors and 12 warnings per variant.
- On the Android 15 emulator, using the same synthetic five-room building, the screenshots from **3D** and **Esplora in 3D** were pixel-identical. Checked the menu actions, room search, furniture filter, door and window selection, measurement dialog, draft type change and undo. Also checked the viewer at 1080 × 2280 and 480 dpi. The original translucent strips were reported on Android 9 and did not reproduce on the emulator, even in RC12.
- For a local startup check, force-stop the demo between launches and run `adb shell am start -S -W -n it.roomlego/.MainActivity` with the building cached. Three debug runs on the same emulator gave a median `TotalTime` of 1317 ms for RC12 (1588, 1317, 1189) and 1193 ms for the RC13 preview changes (1183, 1193, 1208). This measures the first displayed activity frame. The preview finishes asynchronously. These samples do not establish device performance.
- RC13 decodes the card data off the main thread, draws the miniature on a worker and reuses an in-memory bitmap across selection and sheet resizing. Labels and touch targets use the current projection. The cache holds up to 10 MiB of bitmaps and is replaced on account or server changes.

- RC12 passed 187 JVM tests in both variants. In the demo, two saved scans appeared under their respective buildings. A third copy from another account stayed hidden. Replaying a copy created a draft in its original building and exposed it to the benchmark selector. Creating Campus opened the empty building, and reopening it after restarting Android preserved the building. The local Edge accepted the creator and rejected another user. SQLite and the Firestore emulator covered creation retries.

### Earlier RC11 checks

- RC11 passed all 184 JVM tests in debug and release. Both lint runs reported 0 errors and 12 warnings.
- Compared RC10 and RC11 against the HTML reference using a synthetic five-room plan of 75.9 m². Checked room selection from the plan and list, scroll restoration, renaming with the local API, the linked-room trash guard, measurements and the 3D view. Checked a 320 dp wide display at 1.4× font scale. Screen captures show the real Android renderer. Furniture shapes and placement differ from the illustrative HTML scenes.

### Earlier RC10 checks
- Exercised the camera with a virtual scene, including the first accepted frame, the guidance dial and cancellation. The four-point ruler still needs a physical ARCore test.
- Used a synthetic eight-frame draft to test local previews, opt-in retention and retry after a connection failure. A loopback test endpoint returned a fixed proposal. A separate local instance of the building API confirmed publication. This exercise measures UI behavior only.
- Opened a five-room layout, checked both projections and tested entrance selection. A stored wall using the field name `start` exposed a crash when the door picker hashed room objects. RC10 accepts that spelling and still serializes coordinates as `from`. See [the regression tests](../android/app/src/test/java/it/roomlego/CasaOverviewTest.kt).
