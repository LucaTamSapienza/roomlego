# RoomLego Casa · Android RC10

These are Android screenshots from a 1080 × 2280 emulator with a synthetic apartment. The furniture and walls in each preview come from the room data. The camera view uses the Android emulator's virtual scene.

## Browse the building

| Edifici | Floor plan | Isometric view |
| --- | --- | --- |
| ![Centered arrow on the building card](casa/nativeHome.png) | ![Five rooms with a blue line connecting the list entries](casa/nativePlan.png) | ![The same five rooms in 3D](casa/native3d.png) |

Open a building and tap a room label or a row. Drag the handle to see more of the drawing or to expand the list. A tap cycles through the three panel heights. The chain button opens the layout editor.

The card uses a snapshot scoped to the signed-in user and server. An unopened building can show its members until the first download. A valid local layout draft takes precedence over the shared drawing. The count and area cover visible rooms. Without a layout, the card shows one room until the user positions the others. All rooms remain in the list.

## Scan and check

| New room | Guided capture | Local review |
| --- | --- | --- |
| ![Room dimensions and ruler](casa/nativeNew.png) | ![The camera dial after the first frame](casa/scanvid31c.png) | ![Review of an eight-frame test scan](casa/nativeReview.png) |

Choose **Aggiungi stanza** and enter the dimensions or use **Misura con il telefono**. The capture menu lets you switch between a guided sweep and manual photos. After the closure check, tap a thumbnail in **Controlla il giro**. **Conserva una copia** asks for confirmation before keeping a private copy. If you also need a video sensor log, enable that option before starting the sweep.

## Edit, connect and publish

| Furniture | Door selection | 3D room |
| --- | --- | --- |
| ![Six quick choices in the catalog](casa/nativeCatalog.png) | ![An exterior door selected in blue](casa/nativeEntrance.png) | ![Interactive room with opaque controls](casa/nativeRoom.png) |

Tap an object in a draft, choose **Sposta**, then drag in 2D. An overlap message identifies the other item. **Annulla** restores the previous position. In the layout editor a plus marks a free doorway, a check marks a joint and a house marks the entrance. Tap a door to see its room, side and width.

| Sending | Review before sharing | Saved |
| --- | --- | --- |
| ![One progress indicator](casa/nativeSending.png) | ![Preview before publication](casa/nativePublish.png) | ![Publication confirmed by the local API](casa/nativeShared.png) |

**Rivedi e pubblica** shows the edited room. Only **Conferma e pubblica** sends the confirmation to the API. After publication the room can be renamed, but its geometry and furniture are locked.

## Verification on 2 January 2027

- Ran the same 180 JVM tests in both debug and release. Android lint reported zero errors for both variants.
- Exercised the camera with a virtual scene, including the first accepted frame, the guidance dial and cancellation. The four-point ruler still needs a physical ARCore test.
- Used a synthetic eight-frame draft to test local previews, opt-in retention and retry after a connection failure. A loopback test endpoint returned a fixed proposal. A separate local instance of the building API confirmed publication. This exercise measures UI behavior only.
- Opened a five-room layout, checked both projections and tested entrance selection. A stored wall using the field name `start` exposed a crash when the door picker hashed room objects. RC10 accepts that spelling and still serializes coordinates as `from`. See [the regression tests](../android/app/src/test/java/it/roomlego/CasaOverviewTest.kt).
