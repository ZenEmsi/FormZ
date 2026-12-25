# FormZ

![FormZ project icon](fabric/src/main/resources/assets/formz/icon.png)

**A data-driven Minecraft mod for creating and managing custom items, blocks, and furniture.**

[![Minecraft 26.3](https://img.shields.io/badge/Minecraft-26.3-58a64a)](https://www.minecraft.net/)
[![Fabric](https://img.shields.io/badge/Mod%20loader-Fabric-dbd0a4)](https://fabricmc.net/)
[![Build](https://github.com/ZenEmsi/FormZ/actions/workflows/build.yml/badge.svg)](https://github.com/ZenEmsi/FormZ/actions/workflows/build.yml)

FormZ loads content packs from the Minecraft game directory and provides an in-game browser and Studio for working with them. Pack definitions are JSON; models and textures are regular files inside each pack. FormZ includes a small Java engine, a Fabric integration, three example packs, and an in-game editor for supported content.

> **Project status:** FormZ is an early build targeting Minecraft 26.3 on Fabric. Check the [build workflow](https://github.com/ZenEmsi/FormZ/actions/workflows/build.yml) for the current CI result. Dedicated-server and multiplayer workflows have not been fully verified.

## Contents

- [About](#about)
- [Features](#features)
- [Screenshots](#screenshots)
- [Requirements and installation](#requirements-and-installation)
- [Getting started](#getting-started)
- [Pack format](#pack-format)
- [Local files and configuration](#local-files-and-configuration)
- [Compatibility and current limits](#compatibility-and-current-limits)
- [Development](#development)
- [Troubleshooting](#troubleshooting)
- [Roadmap and contributing](#roadmap-and-contributing)
- [License and credits](#license-and-credits)

## About

FormZ is for Minecraft players and pack authors who want to make custom content through editable definitions rather than hand-writing every generated game asset. It provides a workflow for organizing packs, defining items, blocks, and furniture, previewing supported models, and editing content in Minecraft.

The Studio model tools cover cube-based edits and common pack tasks. They do not replace Blender or another full 3D application: FormZ does not provide arbitrary mesh authoring, animation authoring, or a general-purpose material workflow.

## Features

### Content creation

- **Items:** model or texture, stack size, durability, rarity, cooldown, food options, and supported use or attack actions.
- **Blocks:** model or texture, hardness, resistance, selectable Minecraft sounds, collision presets, and supported use actions.
- **Furniture:** block-like content with multi-block dimensions, collision presets, per-collision seats, and optional Body Lock behavior.
- Content definitions use stable `pack_id:content_id` identifiers.
- Three example packs ship in the mod: `modern_furniture`, `fantasy_items`, and `decoration_blocks`.

### In-game menu and Studio

- Open the FormZ browser with **K** by default. The key can be changed in Minecraft Controls.
- Browse all packs or a selected pack; filter by All, Furniture, Blocks, Items, Favorites, or Recent; search by name, ID, or pack.
- Take one item or a stack from the browser in Creative mode. Shift-clicking a placeable item takes one stack. Right-click an entry to toggle its favorite.
- Press **F1** in the browser to show its tutorial.
- Studio provides a pack gallery, pack overview, pack settings, content lists, asset lists, validation, import, and export.
- Pack workspaces support search, sorting, multi-selection, and asset inspection. Referenced assets cannot be deleted through Studio.
- Changes to an open pack can be reloaded in a singleplayer world. Reload is not an in-place registry update for an online server.

### Editors

- **Content Editor:** one scrollable properties panel groups identity, assets, sound, collision, and use behavior. Name and description stay alongside the ID.
- **3D preview:** orbit with left-drag, pan with right-drag, and zoom with the wheel.
- **Collision editor:** add or remove named collisions, choose Stair, Slab, or Full Block, and set integer Position X/Y/Z and Size X/Y/Z values. Decimal coordinates and sizes are rejected; sitting height remains decimal. Sitting and Lock Body settings live on each collision; the preview highlights each collision and marks sitting surfaces.
- **Collision detection:** estimates a supported preset from the imported model height.
- **Sound selector:** search, preview, and select registered Minecraft or mod sound events without typing an identifier.
- **Use actions:** a dedicated editor configures messages, sounds, status effects, and healing for use or attack actions.
- **Model Editor:** edit supported cube models with an outliner, Select/Move/Size/Pivot/Rotate tools, Grid/Frame/UV/Shapes controls, and numeric transform fields. UV mode edits face UV coordinates.
- Undo and Redo are available in the editors. Model Editor’s **Save Copy** writes a new model asset so the source model is left in place.
- Parts selection can inspect model parts and select seats or hitboxes. Editing a mesh part’s baked geometry remains a source-model task.

### Runtime behavior

- Furniture supports seats, multiple seat points, occupancy limits, and optional Body Lock camera behavior. A collision can independently become a centered sitting surface with adjustable vertical sit height.
- Items support configured `on_use` and `on_attack` actions and cooldowns.
- Blocks and furniture can use dimensions from 1 to 6 blocks on each axis. Placement checks the structure footprint. A structure repeats the same local model and shapes in each cell.
- Preset collisions are independently saved under one block definition and converted to Minecraft voxel collision volumes. Stair uses two volumes; Slab and Full Block use one. No collision creates another block or visual model. The runtime still reads legacy `box` collision data so existing packs continue to load; that legacy format remains available in JSON.

### Integration and permissions

- The mod declares Fabric Loader and Fabric API dependencies and has main and client entry points.
- The content browser’s Studio and Reload controls are available in singleplayer. On a multiplayer connection, Studio is shown to players whose command tree includes `gamemode` (operator-level access).
- Taking content from the menu requires Creative mode.
- Pack files are read from each game instance’s local game directory. FormZ does not synchronize pack files between server and clients.

## Screenshots

No in-game screenshots are currently checked into this repository. The project icon above is an icon, not a screenshot. Concept images are intentionally not presented as captures of the shipped interface. Add verified captures here when they are committed.

## Requirements and installation

### Requirements

- Minecraft **26.3**
- Fabric Loader **0.19.5 or newer**
- Fabric API **0.170.0+26.3**
- Java **25**

### Install a built mod

1. Install Minecraft 26.3 with a compatible Fabric Loader profile.
2. Install the matching Fabric API build.
3. Download the `formz-mod` artifact from a successful [GitHub Actions build](https://github.com/ZenEmsi/FormZ/actions/workflows/build.yml). The repository does not currently document a separate release download.
4. Put the FormZ JAR and Fabric API JAR in that profile’s `mods` folder.
5. Start the game. FormZ creates `<game-directory>/FormZ/pack/` and installs the bundled example packs the first time.

The game directory depends on the launcher and instance. For Prism Launcher, use that instance’s game directory. Do not put packs in the repository’s `examples/` folder expecting a running game to load them automatically; that directory contains the source examples used by the build.

## Getting started

1. Start a singleplayer world and press **K** to open FormZ. The menu opens on the pack selection page; select a pack to browse its content.
2. Open **Studio** from the menu. Choose an existing pack or create/import one. Open the pack to see its overview and Items, Blocks, Furniture, and Assets views.
3. Choose the content type and create a new entry. The Content Editor opens with the pack namespace selected.
4. Enter the ID, display name, and description in the properties panel, then choose or import a model or texture. FormZ can pair a same-named model and texture when it finds exactly one match.
5. Choose a block sound, configure collision presets and sitting, and set use behavior in the same scrollable panel. Use Model Editor for supported cube-model edits.
6. Save the content. Use **Save & Apply** or **Test in World** in the singleplayer workflow to reload it; **Test in World** also gives the player the content item.
7. In the FormZ browser, select the content and choose **Take 1** or **Take 64**. The player must be in Creative mode. Place blocks and furniture in the world to inspect them.

Studio works on the local pack files in the current game directory. Export a `.formz` archive to share a pack file; recipients need their own compatible FormZ installation and must install the pack on the game instance that loads it.

## Pack format

A pack is a directory with `pack.json`, one or more content directories, and optional model and texture files. `id` values use 1–64 lowercase letters, digits, or underscores. Pack IDs and content IDs must be unique in their respective scope.

```text
my_pack/
├── pack.json
├── items/
│   └── example_item.json
├── blocks/
│   └── example_block.json
├── furniture/
│   └── example_chair.json
├── models/
│   └── example_chair.json
└── textures/
    └── example_chair.png
```

`items/`, `blocks/`, and `furniture/` are optional; use the directories for the content types the pack contains. Model and texture paths in definitions are relative to the pack root and should point inside that pack.

### `pack.json`

```json
{
  "id": "my_pack",
  "name": "My Pack",
  "author": "Pack Author",
  "description": "A short description.",
  "version": "1.0.0",
  "minecraft": "26.3",
  "formz": "0.1.0",
  "dependencies": []
}
```

`id`, `name`, `version`, `minecraft`, and `formz` are required. `author` and `description` are optional. Dependencies use `{ "id": "other_pack", "min_version": "1.0.0" }`. Packs with validation errors are rejected as a whole; other valid packs can still load.

### Content definitions

Every content file has an `id` and `name`. Items, blocks, and furniture require at least one of `model` or `texture`. The model and texture are referenced by pack-relative paths.

Example furniture definition for a three-cell-wide piece:

```json
{
  "id": "example_chair",
  "name": "Example Chair",
  "model": "models/example_chair.json",
  "texture": "textures/example_chair.png",
  "collisions": [
    { "id": "seat", "preset": "SLAB", "position": 2, "enabled": true,
      "can_sit_on_here": true, "sit_height": 0, "lock_body": true },
    { "id": "back", "preset": "STAIR", "position": 1, "enabled": true }
  ],
  "sound": "wood"
}
```

Legacy `position` is restricted to `1` or `2` for lower/upper stair or slab shapes. New editor entries use integer `grid_position` and `grid_size` vectors in whole block units. `sit_height` remains a vertical offset above the selected collision surface and can be fractional.

Supported definition fields include:

| Field | Applies to | Notes |
| --- | --- | --- |
| `description` | All | Optional text shown by Studio/browser metadata. |
| `model`, `texture` | All | Relative paths. At least one is required. |
| `dimensions` | Blocks, furniture | `width`, `height`, `depth`; each is 1–6 and defaults to 1. |
| `height` | Blocks, furniture | Legacy-compatible `FULL_BLOCK` or `HALF_BLOCK` field. The current editor does not expose a separate Block Height control. |
| `collision` | Blocks, furniture | Legacy array of `[minX,minY,minZ,maxX,maxY,maxZ]` boxes. Existing definitions continue to load. |
| `collisions` | Blocks, furniture | Up to 216 independent definitions. New editor entries use `{ "id", "preset", "grid_position": [x,y,z], "grid_size": [x,y,z], "enabled", "can_sit_on_here", "sit_height", "lock_body" }`. Grid position and size use whole block units; `sit_height` may be fractional. Legacy entries with `position` 1/2 or `box` and optional `rotation` remain supported. Disabled collisions are saved but not registered at runtime. |
| `hitbox` | Blocks, furniture | Legacy single interaction/selection box. |
| `hitboxes` | Blocks, furniture | Up to 32 named per-cell boxes with `id`, `type`, `box`, and optional `rotation`, `offset`, and `enabled`. Types: `COLLISION`, `INTERACTION`, `SELECTION`, `CUSTOM`. Rotated bounds must remain inside one cell. |
| `sitting` | Blocks, furniture | Legacy `points`, `positions`/`position`, and `max_occupants` remain supported. New editor seats are generated from collisions with `can_sit_on_here`. |
| `body_lock` | Blocks, furniture | Optional seat camera limits and look behavior. A collision's `lock_body` overrides body rotation for its generated seat. |
| `sound` | Blocks, furniture | Existing material aliases (`wood`, `stone`, `metal`, `wool`, `glass`, `sand`, `gravel`, `grass`, `amethyst`) or a registered sound event ID such as `minecraft:block.note_block.bell`. Defaults to wood for furniture and stone for blocks. |
| `hardness`, `resistance` | Blocks | Registry-level block properties. Restart is needed for changes to take effect after registration. |
| `on_use` | All | Up to 16 fixed actions, run on use/right-click where supported. |
| `on_attack` | Items | Up to 16 fixed actions, run on left-click attack. |
| `max_stack_size`, `durability`, `rarity`, `cooldown_ticks` | Items | Rarity is `common`, `uncommon`, `rare`, or `epic`. Durable items must have stack size 1. |
| `food` | Items | Optional `nutrition`, `saturation`, `always_edible`, and `consume_seconds`. |
| `fire_resistant`, `glint`, `enchantability`, `mining_speed` | Items | Optional item properties. |

The pack format still accepts existing `dimensions` and `height` values. The simplified editor leaves these stored values untouched and no longer exposes separate Structure Size or Block Height controls.

Supported data-driven action types are `message`, `sound`, `effect`, and `heal`. For example:

```json
"on_use": [
  { "type": "message", "text": "Hello from FormZ." },
  { "type": "sound", "sound": "minecraft:block.note_block.bell", "volume": 1, "pitch": 1 },
  { "type": "effect", "effect": "minecraft:speed", "duration_ticks": 200, "amplifier": 0 },
  { "type": "heal", "amount": 4 }
]
```

Actions are data, not arbitrary scripts or commands. For full examples, inspect the packs in [`examples/`](examples/).

### Model and texture support

- **Java JSON:** cube elements are supported. Parent-only models and rotation `rescale` are not supported by the FormZ loader.
- **Blockbench `.bbmodel`:** cube elements are supported. Rotated groups, non-cube elements, and animation data are not converted for world rendering.
- **OBJ:** static geometry is previewed; one model unit is treated as one block. `.mtl` files are ignored.
- **glTF/GLB:** static triangle lists are supported for preview. Skins, animations, sparse accessors, and embedded textures are not supported by the current loader.
- The world asset writer targets Java JSON geometry and supported Blockbench cubes. Other formats remain preview-only and can render as a cube in game.
- A content definition uses one texture. Per-face material or texture assignment is not implemented.

## Local files and configuration

FormZ does not expose a separate user-facing settings file. It uses these files under the game directory:

| Path | Purpose |
| --- | --- |
| `FormZ/pack/` | Local content packs. Studio creates and edits packs here. |
| `FormZ/slots.json` | Persistent assignments for up to 128 spare block registry slots. |
| `FormZ/item-slots.json` | Persistent assignments for up to 128 spare item registry slots. |
| `FormZ/examples-installed.txt` | Records which bundled examples have been installed; deleting an example does not cause it to be reinstalled on every launch. |
| `FormZ/pack/.studio-draft.json` | Recovery journal for an interrupted content-editor session. Studio can offer recovery from the dashboard. |

Keep `slots.json` and `item-slots.json` with the world/game instance. Removing or replacing these assignments can make previously allocated runtime registry IDs unavailable to saved content. New content uses a spare slot when needed; after the 128 slots of a category are used, restart the game to rebuild registrations with newly available IDs.

On first launch, FormZ installs the three bundled example packs if they are not recorded as installed. It does not overwrite packs. If you remove an example pack, it stays removed unless you explicitly restore it.

## Compatibility and current limits

| Area | Current support |
| --- | --- |
| Minecraft | 26.3 only; pack metadata is checked against this version. |
| Loader | Fabric Loader 0.19.5 or newer. |
| Dependency | Fabric API 0.170.0+26.3. |
| Dedicated server | FormZ has a main/server entry point and loads local packs at startup. The repository’s server smoke test is optional and runs only when the `MINECRAFT_EULA` repository variable is set to `true`; dedicated-server behavior is not claimed as fully verified here. |
| Multiplayer | Pack files are not synchronized by FormZ. Install matching packs and keep registry slot files consistent for each server/client environment. End-to-end multiplayer has not been fully tested. |
| Studio permissions | Studio/Reload controls are available in singleplayer; in multiplayer, Studio is restricted to players with `gamemode` permission. Runtime reload is singleplayer-only. |
| Models | Cube-oriented world output; unsupported model formats can still be preview-only. No animation authoring or arbitrary in-game mesh editing. |
| Blocks | Registry-level properties such as hardness and resistance are established at registration. A game restart is required to apply changes to them. |
| Actions | Only the documented fixed action types run. There is no general scripting engine. |

## Development

### Requirements

- JDK 25 for the Fabric mod and client GameTests.
- Gradle 9.6.0. No Gradle wrapper is currently included.
- Network access on the first build so Gradle can resolve Minecraft, Fabric, and test dependencies.

### Build and test

From the repository root:

```sh
# Build the core engine and run its unit tests.
gradle :core:build

# Build the Fabric mod and compile the client GameTest source set.
gradle -p fabric build compileGametestJava

# Launch the Minecraft client workflow tests (requires graphics support).
gradle -p fabric runClientGameTest
```

GitHub Actions also builds and tests the engine, builds the mod, checks that all three example archives are packaged, uploads the `formz-mod` artifact, and runs client GameTests using a virtual display. The dedicated-server smoke test is conditional on `MINECRAFT_EULA=true`.

### Repository layout

```text
core/       Minecraft-independent pack, validation, model, asset, and Studio logic
fabric/     Fabric registration, runtime behavior, menu, Studio UI, and client GameTests
examples/   Source content packs bundled into the mod
.github/    GitHub Actions build workflow
STUDIO.md   Additional Studio and editor workflow notes
```

Useful implementation locations:

- `core/src/main/java/dev/formz/core/pack/` — metadata, pack loading, validation, and `.formz` archives.
- `core/src/main/java/dev/formz/core/content/` — content definitions, dimensions, hitboxes, and slot allocation.
- `core/src/main/java/dev/formz/core/model/` — model loading and cube document operations.
- `fabric/src/main/java/dev/formz/fabric/FormzContent.java` — registry allocation and runtime content catalogue.
- `fabric/src/main/java/dev/formz/fabric/client/FormzScreen.java` — content browser.
- `fabric/src/main/java/dev/formz/fabric/client/StudioScreen.java` and `PackWorkspaceScreen.java` — gallery and pack workspace.
- `fabric/src/main/java/dev/formz/fabric/client/StudioEditor.java`, `ModelWorkspace.java`, and `ShapeWorkspace.java` — content, cube, and shape editors.
- `fabric/src/gametest/java/dev/formz/gametest/` — Minecraft client workflow tests.

### Standalone pack CLI

The core CLI supports validation and `.formz` import/export:

```sh
java -cp "core/build/libs/core-0.1.0.jar;gson.jar" dev.formz.core.Cli validate examples/modern_furniture
java -cp "core/build/libs/core-0.1.0.jar;gson.jar" dev.formz.core.Cli export examples/modern_furniture modern_furniture.formz
java -cp "core/build/libs/core-0.1.0.jar;gson.jar" dev.formz.core.Cli import modern_furniture.formz path/to/FormZ/pack
```

On Linux and macOS, replace the classpath semicolon with a colon. The standalone CLI needs Gson on its runtime classpath; Minecraft supplies Gson when FormZ runs as a mod.

## Troubleshooting

| Symptom | Checks |
| --- | --- |
| FormZ menu does not open | Confirm FormZ, Fabric Loader, and Fabric API are installed in the same Minecraft 26.3 instance. Check Controls for the FormZ key mapping; it is **K** by default. |
| A pack is missing | Confirm it is a directory directly inside `<game-directory>/FormZ/pack/` and contains a valid `pack.json`. Read the FormZ startup log for pack validation errors. |
| Pack or content is rejected | Check the startup/Studio validation message, required metadata, ID spelling, dependency versions, and JSON syntax. A pack with errors is rejected as a whole. |
| Model or texture is missing | Confirm the referenced path is relative to the pack root, the file exists, and its spelling/case matches. For world rendering, prefer supported Java JSON or cube-based Blockbench assets. |
| Model is visible in Studio but appears as a cube in game | The source format or geometry may be preview-only or outside the supported Java JSON/Blockbench cube subset. Check the model support list above. |
| Reload does not apply changes | Runtime reload is singleplayer-only. Restart the game to apply registry-level block hardness/resistance changes or to rebuild registrations after slot exhaustion. |
| Cannot take an item from the browser | Enter a world, switch to Creative mode, select a placeable entry, and ensure inventory space is available. Some preview-only content has no registered item. |
| Studio is not available on a multiplayer server | Studio is restricted to singleplayer or players whose command tree includes `gamemode`. Pack files themselves are local and are not synchronized by FormZ. |
| Dedicated server fails during startup | Check the server log for the first FormZ pack validation or asset error. Verify the server has Fabric API and Java 25, and that pack paths and registry slot files are readable. Dedicated-server support has not been fully verified. |
| Content looks different after changing dimensions or a model | FormZ currently repeats the same local model and shapes in every cell of a multi-block structure. It does not author separate per-cell models. |

## Roadmap and contributing

There is no maintained roadmap or formal contribution policy in this repository. The feature lists and limits above describe the current implementation, not a promise about future work.

To report a bug or propose a change, use the repository’s [GitHub Issues](https://github.com/ZenEmsi/FormZ/issues). For code contributions, open a pull request against `main` and include a clear description plus relevant build/test results. Run the core tests and Fabric build for changes that affect those areas. No additional code style guide is currently published.

## License and credits

No repository `LICENSE` file is currently present, so this README does not assign a project license. Check with the project owner before redistributing or re-licensing the project.

The Fabric mod uses Fabric Loader and Fabric API. The `core` module uses Gson; its tests use JUnit 4. Minecraft provides Gson in the mod runtime. Dependency versions and declarations are maintained in `fabric/build.gradle` and `core/build.gradle`.
