# FormZ Studio

## Pack workspaces

Open **K → FormZ Studio** to see recent packs and the pack library. Select a
pack to inspect its details and use Open, Edit Settings, Duplicate, Export or
Delete. Delete moves the pack to `.studio-trash`. Open Existing lists packs
and can browse for a local folder. External folders are validated and copied
into the workspace without overwriting an existing pack.

Import Pack validates a .formz or supported archive before installation and
shows its contents. A namespace conflict can be resolved by importing under
a new namespace. Missing resources and dependencies are reported before import.

Import, Browse Folder, Export, and asset selection use the in-game file browser.
Enter a full path and choose Go, or select a drive and navigate folders. Use
Open to enter a selected folder or open an archive. In folder mode, Use Folder
selects the highlighted folder or the current location. Export asks before
replacing an existing file.

Each workspace has an overview and separate Items, Blocks, Furniture and Assets
views. Create New opens the Content Editor with the current pack selected.
Search, sort and multi-select operate within that pack. Asset Editor supports
preview, validation and replacement. Renaming an asset updates direct content
references. Renames that may affect references from other models are refused.
Deleting referenced assets is blocked.

Pack Settings edits metadata and the optional pack.png icon. Save writes the
current pack metadata. Content and asset changes are saved by their editors.
Export Pack validates the selected pack and writes its folder to a .formz
archive. Existing pack IDs and relative asset paths are preserved. Use Reload
Runtime on the dashboard to apply changes to a singleplayer world.

## Guided workspace

Basic opens by default. Follow the five steps to name content, import assets,
edit appearance, configure behavior, and test or apply it. A matching sibling
texture or model is imported automatically when there is exactly one match.
Model imports can generate a local bounding collision box when none is set.
Use Advanced for shapes, seats and dimensions, or Expert for the full JSON and
technical properties. Settings in these modes can be collapsed.

The textured 3D preview supports left-drag to orbit, right-drag to pan and the
mouse wheel to zoom. Reset restores the camera. In the seat step, choose Add
Seat and click the preview. Select and drag a seat to move it. Shift-drag changes
its height. The visual box editor supports dragging the center or corner and
Shift-dragging the corner for height. Rotate acts on the selected object.
Ctrl+Z, Ctrl+Y and Ctrl+S provide undo, redo and save.

Choose **Model Editor** above the preview to open the cube workspace. The
outliner selects individual cubes, including cubes that share vertices. Move,
Size and Rotate provide axis handles for direct editing. The transform panel
also accepts numeric values. UV opens per-face texture coordinates, with the
selected region shown in the texture panel when the window is tall enough.
G, S and R select the transform tools. Drag empty space to orbit, right-drag
to pan, and use Frame to fit the model. Save copy creates a new asset and
attaches it to the content draft. The original asset remains unchanged.

The cube workspace edits Java JSON and Blockbench cube models. Other model
formats remain available in the preview. Minecraft's Java model format allows
one rotation axis per cube, so multi-axis Blockbench rotations and non-cube
elements cannot be exported to the game. FormZ currently assigns one texture
per content definition.

The selection bar identifies the active object. Use Parts to select preview
geometry, or click seats and shapes in the viewport. Selected geometry is
highlighted. Edit opens the selection inspector and Clear removes selection.
Mesh parts are viewable in the inspector; their baked geometry remains in the
source model. Numeric controls support dragging, exact input, arrow keys and
the R button to reset to the default. Hover over a slider for its range and step.

Test in World saves and reloads the project and gives the content to the
Creative player in singleplayer. Save & Apply reloads without giving an item.
The top Save button saves the project without reloading.

Studio edits local packs in `FormZ/pack/` under the Minecraft game directory.
Open a pack before creating an item, block or furniture project. The Content
Editor retains its Basic, Advanced and Expert modes.
The existing FormZ registry reserves slots for content added during a session.
When slots run out, restart the game. Multiplayer requires the server and
clients to have matching content. Studio reload is limited to singleplayer.

Referenced assets cannot be removed through Studio.
An active editor periodically writes a recovery journal. Recover or discard it
from the dashboard after an interrupted session.

## Structure and seats

The `dimensions` object specifies width, height and depth in blocks, each from
1 to 6. Placement checks the complete rectangular footprint before placing
secondary cells. Every cell stores the structure identity, origin and size.
Removing a cell removes matching loaded members. Members in unloaded chunks
are checked when they tick again. A structure currently repeats the same block
model and local shapes in each cell.

Example furniture configuration:

```json
{
  "dimensions": { "width": 3, "height": 1, "depth": 1 },
  "sitting": {
    "enabled": true,
    "points": [
      { "id": "left", "position": [0.5, 0.5, 0.5], "default": true },
      { "id": "right", "position": [2.5, 0.5, 0.5], "priority": 10,
        "enabled": true, "rotation": 0, "range": 3, "occupancy_limit": 1 }
    ]
  }
}
```

The clicked seat is preferred when available. Otherwise selection tries the
default seat, then other enabled seats in priority order. Changing a definition
does not move existing riders. The older `sitting.positions` format remains
supported when `points` is absent. Seats can also be configured on blocks.

## Hitboxes

The optional `hitboxes` list contains named cell-local boxes. Types are
`COLLISION`, `INTERACTION`, `SELECTION` and `CUSTOM`. A configured type replaces
the legacy shape of that type, including when all its boxes are disabled.
Rotation is yaw in degrees. Minecraft uses axis-aligned voxel shapes, so a
rotated box uses its enclosing bounds. The rotated and offset bounds must fit
inside one cell. Custom boxes are stored in the definition for API consumers.

```json
{
  "hitboxes": [
    { "id": "solid", "type": "COLLISION", "box": [0,0,0,1,0.5,1] },
    { "id": "select", "type": "SELECTION", "box": [0,0,0,1,1,1] }
  ]
}
```

## Visual transforms and shape inspection

Open **Model Editor** from the content viewport to edit cubes. Select a cube
in the outliner or viewport. The Transform panel exposes Position, Size,
Pivot Point and Rotation in model units. Use Move, Size, Pivot and Rotate
to drag the colored handles. G, S and R switch to the corresponding tools.
Drag empty space to orbit, right-drag to pan and scroll to zoom. Save copy
creates a separate model asset.
For blocks and furniture, the Shapes toggle overlays collision, selection
and seat guides while moving model cubes.

For blocks and furniture, **Collision manager** opens a dedicated collision
workspace from the Basic appearance step or Advanced properties. Add, remove,
duplicate, rename, enable or disable independent collision definitions. The
list scrolls with the mouse wheel; select a row to edit position and size, or
use Move, Size and Rotate in the preview. Coordinates are relative to the
whole declared structure, up to 6 × 6 × 6. A box may reach up to 1 block past
its sides, so it can follow a model that does. **Detect collision** fits one box
to the model where it is drawn and leaves the dimensions unchanged. Enabled boxes are combined into one
runtime block collision shape; they do not add blocks or visual models.
Older `collision` arrays and collision entries in `hitboxes` are migrated
when the manager opens. The preview draws up to 64 cells of a large structure.

Use **Edit seats in 3D** to add and position independent seats, set their
rotation and range, enable or disable them, and choose the default. The
selected seat's interaction bounds are shown in amber. Seat details retain
access to occupancy, priority and custom interaction bounds. Apply returns
the edits to the content editor. Undo and Redo work inside the workspace.

## Current limits

- The viewport renders textured, depth-tested geometry and optional shape
  overlays. Very large scenes are sampled to limit preview cost.
- The Minecraft asset writer renders Java JSON geometry and converts supported
  Blockbench cubes. Other model formats remain preview-only and use a cube in
  game. Blockbench cubes with multi-axis rotation or rotated groups cannot be
  converted to Java models.
- Texture assignment currently uses one texture per definition. When no texture
  is assigned, the first embedded Blockbench texture is used. Per-face texture
  assignment and arbitrary mesh rendering in the world remain unimplemented.
  The viewport supports direct seat movement and hitbox resizing.
- Registry-level block hardness and resistance are established at registration.
  Restart the game to apply changes to these values. Newly allocated spare slots
  retain their original registry-level properties until restart.
- Studio preserves unknown JSON fields when editing. Fields without runtime
  support have no effect.

## Verification

Run the core tests with `gradle :core:test` from the repository root. Build the
Fabric mod with `gradle -p fabric build compileGametestJava` using Java 25 and
Gradle 9.6.0. Run the client tests with `gradle -p fabric runClientGameTest`.
The game tests require a Minecraft client environment and graphics support.
