# FormZ 0.1.0: engine core

**Early build.** The Fabric mod in `fabric/` loads the packs in `FormZ/pack/`: furniture, blocks and
items. Needs Fabric API. Press **K** for the FormZ menu, with a button that reloads the pack folder
while you play (singleplayer).

- Right click a chair or sofa to sit; sneak to stand up. Body Lock keeps the body facing the seat and
  limits the camera.
- Items work: 3D model or flat texture, stack size, durability, rarity, cooldown, and actions on right
  or left click. Try the Magic Wand, Crystal Orb, and the Chime Block.

New content added while playing uses one of 128 spare blocks, recorded in `FormZ/slots.json`; keep that
file (and `item-slots.json`), or those placed blocks lose their content. Its hardness and sound stay at defaults until a restart.
The engine in `core/` does not depend on Minecraft.

GitHub Actions builds both; the mod JAR is the `formz-mod` artifact of a successful run.
To build the mod yourself: `cd fabric && gradle build` (Java 25, Gradle 9.6.0).

**Furniture editor (in game):** press **K**, then **Editor**. Build from cubes, pick a material and
seat height, then **Save and use**. It writes to `FormZ/pack/my_furniture/` and reloads; double-click the
new piece in the menu to take it. Select a saved piece and press **Editor** to change it. Singleplayer only.

**Big furniture and seats:** `"size": [width, height, depth]` in blocks, up to 6 per side and 36 blocks
in total. Cubes then use 0 to 16 x size and cannot be rotated; boxes and seat positions are in blocks
from the placed block. `sitting.disabled_seats` lists seats (from 0) that are off. A click uses the
nearest seat, or the first free enabled one if that seat is off or taken.

On first start the mod installs the three example packs into `FormZ/pack/`. It never overwrites a
pack, and `FormZ/examples-installed.txt` stops deleted examples from coming back.

## Status against the brief

| Area | State |
|---|---|
| Pack loading, validation, `.formz` export and import | Tested (engine tests) |
| Placing furniture and blocks with Java JSON models | Tested in the real client |
| Sitting, standing up, seat freed when furniture breaks, Body Lock | Tested in the real client, one player |
| Items: use, cooldown, durability value, potion effect | Tested in the real client |
| `on_attack` actions, durability wear, heal, multiple seats, disconnect | Written, **not tested** |
| Java API (`FormzApi.onUse`, `onAttack`) | `onUse` tested; `onAttack` not |
| Multiplayer on a dedicated server, sharing packs with clients | **Not tested / not done** |
| OBJ, glTF, Blockbench models in game (they show as a plain cube) | **Not done** |
| In-game furniture editor | Save logic tested (engine tests); screen **not tested** |
| Animations, block GUI and states, scripting, importers, pack manager, settings | **Not done** |

The client test runs on GitHub Actions (`fabric/src/gametest/`).

## Build and test the engine

Needs JDK 21 or newer. With network access:

    gradle build

Offline, pointing at a folder holding Gson, JUnit 4 and Hamcrest jars:

    gradle --offline -PlocalLibs=/path/to/jars build

Verified with JDK 21 and Gradle 8.14.3 (offline form). No Gradle wrapper is included.

## Check or package a pack

Gson must be on the classpath (use `;` instead of `:` on Windows):

    java -cp core/build/libs/core-0.1.0.jar:gson.jar dev.formz.core.Cli validate examples
    java -cp ... dev.formz.core.Cli export examples/modern_furniture modern.formz
    java -cp ... dev.formz.core.Cli import modern.formz path/to/FormZ/pack

## Pack format

    my_pack/
      pack.json      id, name, author, description, version, minecraft "26.3",
                     formz, dependencies [{id, min_version}]
      furniture/*.json
      blocks/*.json
      items/*.json
      models/  textures/

IDs use `a-z 0-9 _`. Content is addressed as `pack_id:content_id`.

| Field | Applies to | Notes |
|---|---|---|
| `id`, `name` | all | required |
| `model`, `texture` | all | pack-relative paths; items need at least one |
| `height` | furniture, blocks | `FULL_BLOCK` (default) or `HALF_BLOCK` |
| `collision`, `hitbox` | furniture, blocks | `[minX,minY,minZ,maxX,maxY,maxZ]` in blocks; collision is a list |
| `sitting` | furniture | `enabled`, `position` or `positions`, `rotation`, `max_occupants` |
| `body_lock` | furniture | `horizontal_limit`, `left_limit`, `right_limit`, `vertical_limit`, `allow_back_look`, ... |
| `hardness`, `resistance` | blocks | |
| `sound` | furniture, blocks | `wood`, `stone`, `metal`, `wool`, `glass`, `sand`, `gravel`, `grass`, `amethyst` |
| `on_use` | all | list of actions, run on right click |
| `on_attack` | items | list of actions, run on left click on a block or entity |
| `max_stack_size`, `durability`, `rarity`, `cooldown_ticks` | items | |

Unknown fields are ignored, so check spelling. Animation fields are not read.

Actions are a fixed list, so a pack cannot run commands or code:

    {"type": "message", "text": "Hello"}
    {"type": "sound", "sound": "minecraft:block.note_block.bell", "volume": 1, "pitch": 1}
    {"type": "effect", "effect": "minecraft:speed", "duration_ticks": 200, "amplifier": 0}
    {"type": "heal", "amount": 4}

Upgrading from an earlier build: unchanged example packs are replaced by the new ones, and the old
folder is kept as `.backup-<pack>-<version>`. Edits to an example are moved there too.

## Limits of the model loaders

- Java JSON: needs `elements` (no parent-only models) and no rotation `rescale`.
- Blockbench: cubes only; rotated groups are rejected; animations are not imported.
- OBJ: one unit is one block; `.mtl` files are ignored.
- glTF/GLB: static triangle lists; no sparse accessors, skins, animations or embedded textures.
- One texture per definition; per-face material names are kept but not yet mapped.
