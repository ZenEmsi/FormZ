"""Writes the three example packs: JSON definitions, cube models and PNG textures."""
import json, random, struct, sys, zlib
from pathlib import Path

OUT = Path(sys.argv[1])
FACES = ("north", "south", "east", "west", "up", "down")


def png(path, base, seed):
    rnd = random.Random(seed)
    rows = b""
    for y in range(16):
        rows += b"\0"
        for x in range(16):
            shade = rnd.randint(-12, 12) - (18 if y % 8 == 0 else 0)
            rows += bytes(max(0, min(255, c + shade)) for c in base)
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 2, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n")


def model(boxes):
    return {"textures": {"0": "texture"}, "elements": [
        {"from": b[:3], "to": b[3:], "faces": {f: {"texture": "#0"} for f in FACES}} for b in boxes]}


def legs(top, inset=2, size=2):
    lo, hi = inset, 16 - inset - size
    return [[x, 0, z, x + size, top, z + size] for x in (lo, hi) for z in (lo, hi)]


def pack(pid, name, description, version="1.1.0"):
    write(OUT / pid / "pack.json", {"id": pid, "name": name, "author": "FormZ", "description": description,
                                    "version": version, "minecraft": "26.3", "formz": "0.1.0",
                                    "dependencies": []})


def entry(pid, kind, cid, name, boxes, color, **extra):
    write(OUT / pid / "models" / f"{cid}.json", model(boxes))
    png(OUT / pid / "textures" / f"{cid}.png", color, cid)
    write(OUT / pid / kind / f"{cid}.json", {"id": cid, "name": name, "model": f"models/{cid}.json",
                                             "texture": f"textures/{cid}.png", **extra})


def seat(*positions):
    return {"enabled": True, "positions": [list(p) for p in positions], "rotation": 0}


LOCK = {"enabled": True, "horizontal_limit": 90, "vertical_limit": 45}
pack("modern_furniture", "Modern Furniture", "Chairs, sofa, table and cabinet")
F = "furniture"
# The model front faces north (-z); backrests sit on the south side.
entry("modern_furniture", F, "wooden_chair", "Wooden Chair",
      legs(7) + [[2, 7, 2, 14, 9, 14], [2, 9, 12, 14, 16, 14]], (150, 105, 60),
      sitting=seat((0.5, 0.5625, 0.5)), body_lock=LOCK)
entry("modern_furniture", F, "modern_chair", "Modern Chair",
      [[7, 0, 7, 9, 6, 9], [3, 0, 3, 13, 1, 13], [2, 6, 2, 14, 8, 14], [2, 8, 12, 14, 16, 14]], (60, 65, 75),
      sitting=seat((0.5, 0.5, 0.5)), body_lock=LOCK)
entry("modern_furniture", F, "sofa", "Sofa",
      [[0, 0, 1, 16, 7, 15], [0, 7, 11, 16, 16, 15], [0, 7, 1, 2, 11, 11], [14, 7, 1, 16, 11, 11]],
      (70, 110, 140), sitting=seat((0.3, 0.4375, 0.4), (0.7, 0.4375, 0.4)), body_lock=LOCK)
entry("modern_furniture", F, "table", "Table", legs(14, 1) + [[0, 14, 0, 16, 16, 16]], (175, 135, 85))
entry("modern_furniture", F, "cabinet", "Cabinet",
      [[0, 0, 2, 16, 16, 16], [7, 6, 1, 8, 10, 2], [9, 6, 1, 10, 10, 2]], (110, 75, 50))

pack("fantasy_items", "Fantasy Items", "Wand, tool and ornament")
entry("fantasy_items", "items", "magic_wand", "Magic Wand",
      [[7, 0, 7, 9, 12, 9], [6, 12, 6, 10, 16, 10]], (150, 90, 200), max_stack_size=1, rarity="rare",
      cooldown_ticks=40, on_use=[
          {"type": "message", "text": "The wand hums. You feel light on your feet."},
          {"type": "sound", "sound": "minecraft:block.amethyst_block.chime", "pitch": 1.4},
          {"type": "effect", "effect": "minecraft:speed", "duration_ticks": 200, "amplifier": 1}])
entry("fantasy_items", "items", "crystal_pick", "Crystal Pick",
      [[7, 0, 7, 9, 13, 9], [1, 13, 7, 15, 15, 9]], (90, 200, 210), max_stack_size=1, durability=500,
      on_attack=[{"type": "sound", "sound": "minecraft:block.amethyst_block.hit"}])
entry("fantasy_items", "items", "crystal_orb", "Crystal Orb",
      [[4, 0, 4, 12, 2, 12], [5, 2, 5, 11, 8, 11]], (200, 220, 250), max_stack_size=16, rarity="uncommon",
      cooldown_ticks=100, on_use=[{"type": "heal", "amount": 4},
                                  {"type": "sound", "sound": "minecraft:entity.experience_orb.pickup"}])

pack("decoration_blocks", "Decoration Blocks", "Full, half-height and shaped blocks")
entry("decoration_blocks", "blocks", "carved_stone", "Carved Stone",
      [[0, 0, 0, 16, 16, 16]], (125, 125, 130), hardness=2.0, resistance=6.0)
entry("decoration_blocks", "blocks", "half_plinth", "Half Plinth",
      [[0, 0, 0, 16, 8, 16]], (190, 180, 160), height="HALF_BLOCK")
entry("decoration_blocks", "blocks", "lantern_post", "Lantern Post",
      [[6, 0, 6, 10, 10, 10], [4, 10, 4, 12, 16, 12]], (220, 180, 80),
      collision=[[0.375, 0, 0.375, 0.625, 0.625, 0.625], [0.25, 0.625, 0.25, 0.75, 1, 0.75]])
entry("decoration_blocks", "blocks", "chime_block", "Chime Block",
      [[1, 0, 1, 15, 14, 15], [5, 14, 5, 11, 16, 11]], (120, 90, 170), sound="amethyst", on_use=[
          {"type": "message", "text": "The block chimes."},
          {"type": "sound", "sound": "minecraft:block.note_block.bell"}])
