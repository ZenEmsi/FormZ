# FormZ Studio

Open the FormZ menu with **K**, then choose **FormZ Studio**. Studio edits local
packs in `FormZ/pack/` under the Minecraft game directory. Create an item, block
or furniture project, set its namespace, ID and name, and import or assign a
texture or model. Save the project, then use **Reload** in Studio to apply it.
The existing FormZ registry reserves slots for content added during a session.
When slots run out, restart the game. Multiplayer requires the server and
clients to have matching content. Studio reload is limited to singleplayer.

The library supports search, type filters, editing, duplication, deletion and
pack import/export. The asset browser imports, validates, replaces and removes
assets within a namespace. Referenced assets cannot be removed through Studio.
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

## Current limits

- The viewport shows a wireframe of imported geometry and shape overlays. Complex
  models are sampled to keep the GUI responsive.
- The existing Minecraft asset writer renders Java JSON geometry in game.
  Other supported model formats can be validated and previewed in Studio, but
  the runtime currently displays a cube for them.
- Texture assignment currently uses one texture per definition. Per-face
  mapping, arbitrary mesh rendering, a full transform gizmo and drag resizing
  remain unimplemented.
- Registry-level block hardness and resistance are established at registration.
  Restart the game to apply changes to these values. Newly allocated spare slots
  retain their original registry-level properties until restart.
- Studio preserves unknown JSON fields when editing. Fields without runtime
  support have no effect.

## Verification

Run the core tests with `gradle :core:test` from the repository root. Build the
Fabric mod with `gradle -p fabric build compileGametestJava` using Java 25 and
Gradle 9.6.0. The game tests require a Minecraft client environment. Compiling
them does not execute them.
