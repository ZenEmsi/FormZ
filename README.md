# FormZ 0.1.0: engine core

**Early build.** The Fabric mod in `fabric/` loads the packs in `FormZ/pack/` and lets you place their
furniture and blocks. Needs Fabric API. Press **K** for the FormZ menu: a tab per pack, and a button
that reloads the pack folder while you play (singleplayer). Sitting, items and the editor are not in yet.

New content added while playing uses one of 128 spare blocks, recorded in `FormZ/slots.json`; keep that
file, or those placed blocks lose their content. Its hardness and sound stay at defaults until a restart.
The engine in `core/` does not depend on Minecraft.

GitHub Actions builds both; the mod JAR is the `formz-mod` artifact of a successful run.
To build the mod yourself: `cd fabric && gradle build` (Java 25, Gradle 9.6.0).

On first start the mod installs the three example packs into `FormZ/pack/`. It never overwrites a
pack, and `FormZ/examples-installed.txt` stops deleted examples from coming back.

## Status against the brief

| Area | State |
|---|---|
| Pack discovery, metadata, dependencies, duplicate IDs, error reports | Done, tested |
| Furniture, block and item definitions; FULL_BLOCK / HALF_BLOCK | Done, tested in part |
| `.formz` export and import with traversal protection | Done, tested |
| Model loading: Java JSON, .bbmodel, OBJ, glTF/GLB | Static geometry only; see limits |
| Texture validation (PNG, JPEG) | Done; header checks only, no in-game loading |
| Body Lock math and seat occupancy | Logic done and tested; not connected to players |
| Three example packs | Load and validate; never seen in game |
| Fabric mod startup: create `FormZ/pack`, load packs, log results | Written |
| Placing furniture and blocks with Java JSON models | Written |
| Items, other model formats in game, sitting entity, camera hook, packets | **Not started** |
| In-game editor, importers' UI, pack manager UI, preview | **Not started** |
| Behaviors, scripting, developer API with callbacks | **Not started** |
| Multiplayer asset sync, settings screen | **Not started** |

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
| `max_stack_size`, `durability`, `rarity`, `cooldown_ticks` | items | |

Unknown fields are ignored, so check spelling. Sound, animation and behavior fields are not read yet.

## Limits of the model loaders

- Java JSON: needs `elements` (no parent-only models) and no rotation `rescale`.
- Blockbench: cubes only; rotated groups are rejected; animations are not imported.
- OBJ: one unit is one block; `.mtl` files are ignored.
- glTF/GLB: static triangle lists; no sparse accessors, skins, animations or embedded textures.
- One texture per definition; per-face material names are kept but not yet mapped.
