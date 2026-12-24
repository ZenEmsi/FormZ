package dev.formz.core.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Turns content JSON into validated definitions. */
public final class DefinitionParser {
    private static final Pattern ID = Pattern.compile("[a-z0-9_]{1,64}");
    public static final Set<String> SOUNDS = Set.of("wood", "stone", "metal", "wool", "glass", "sand",
            "gravel", "grass", "amethyst");
    private static final Pattern RESOURCE = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");
    private static final Set<String> RARITIES = Set.of("common", "uncommon", "rare", "epic");

    private DefinitionParser() {}

    public static String requireId(String id) throws FormzException {
        if (id == null || !ID.matcher(id).matches()) {
            throw new FormzException("Invalid ID \"" + id + "\": use 1-64 of a-z, 0-9 and _");
        }
        return id;
    }

    public static ContentDefinition.Furniture furniture(JsonObject o) throws FormzException {
        HeightMode height = height(o);
        Size size = size(o);
        if (height == HeightMode.HALF_BLOCK && size.height() > 1) {
            throw new FormzException("HALF_BLOCK furniture cannot be more than one block tall");
        }
        SittingConfig sitting = sitting(Json.object(o, "sitting"), size);
        return new ContentDefinition.Furniture(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), Json.string(o, "model"), Json.string(o, "texture"),
                height, collision(o, height, size), hitbox(o, height, size), sitting, bodyLock(o, sitting.enabled()),
                sound(o, "wood"), actions(o, "on_use"), size);
    }

    public static ContentDefinition.Block block(JsonObject o) throws FormzException {
        HeightMode height = height(o);
        return new ContentDefinition.Block(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), Json.string(o, "model"), Json.string(o, "texture"),
                height, collision(o, height, Size.ONE), hitbox(o, height, Size.ONE),
                Json.number(o, "hardness", 1.5, -1, 1000), Json.number(o, "resistance", 6, 0, 3_600_000), sound(o, "stone"), actions(o, "on_use"));
    }

    public static ContentDefinition.Item item(JsonObject o) throws FormzException {
        String model = Json.string(o, "model", null);
        String texture = Json.string(o, "texture", null);
        if (model == null && texture == null) throw new FormzException("An item needs a model or a texture");
        String rarity = Json.string(o, "rarity", "common");
        if (!RARITIES.contains(rarity)) throw new FormzException("Unknown rarity: " + rarity);
        int stack = Json.integer(o, "max_stack_size", 64, 1, 99);
        int durability = Json.integer(o, "durability", 0, 0, 1_000_000);
        if (durability > 0 && stack != 1) {
            throw new FormzException("An item with durability must have max_stack_size 1");
        }
        return new ContentDefinition.Item(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), model, texture, stack, durability, rarity,
                Json.integer(o, "cooldown_ticks", 0, 0, 72_000), actions(o, "on_use"), actions(o, "on_attack"));
    }

    private static String sound(JsonObject o, String fallback) throws FormzException {
        String value = Json.string(o, "sound", fallback);
        if (!SOUNDS.contains(value)) throw new FormzException("Unknown block sound: " + value);
        return value;
    }

    private static List<Action> actions(JsonObject o, String key) throws FormzException {
        JsonArray array = Json.array(o, key);
        if (array.size() > 16) throw new FormzException("At most 16 actions are allowed in " + key);
        List<Action> actions = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) throw new FormzException("Each action must be an object");
            actions.add(action(element.getAsJsonObject()));
        }
        return actions;
    }

    private static Action action(JsonObject o) throws FormzException {
        String type = Json.string(o, "type");
        return switch (type) {
            case "message" -> {
                String text = Json.string(o, "text");
                if (text.length() > 256) throw new FormzException("A message is at most 256 characters");
                yield new Action(Action.Type.MESSAGE, text, 0, 0);
            }
            case "sound" -> new Action(Action.Type.SOUND, resource(o, "sound"),
                    Json.number(o, "volume", 1, 0, 4), Json.number(o, "pitch", 1, 0.5, 2));
            case "effect" -> new Action(Action.Type.EFFECT, resource(o, "effect"),
                    Json.integer(o, "duration_ticks", 200, 1, 72_000), Json.integer(o, "amplifier", 0, 0, 9));
            case "heal" -> new Action(Action.Type.HEAL, "", Json.number(o, "amount", 2, 0, 100), 0);
            default -> throw new FormzException("Unknown action type: " + type);
        };
    }

    private static String resource(JsonObject o, String key) throws FormzException {
        String value = Json.string(o, key);
        if (value.length() > 128 || !RESOURCE.matcher(value).matches()) {
            throw new FormzException("Invalid " + key + " ID: " + value);
        }
        return value;
    }

    private static HeightMode height(JsonObject o) throws FormzException {
        String value = Json.string(o, "height", "FULL_BLOCK");
        for (HeightMode mode : HeightMode.values()) {
            if (mode.name().equals(value)) return mode;
        }
        throw new FormzException("\"height\" must be FULL_BLOCK or HALF_BLOCK, not " + value);
    }

    private static Size size(JsonObject o) throws FormzException {
        if (!o.has("size")) return Size.ONE;
        double[] v = Json.vector(o.get("size"), 3, "size");
        for (double side : v) {
            if (side != Math.rint(side) || side < 1 || side > Size.MAX_SIDE) {
                throw new FormzException("\"size\" sides must be whole numbers from 1 to " + Size.MAX_SIDE);
            }
        }
        Size size = new Size((int) v[0], (int) v[1], (int) v[2]);
        if (size.cells() > Size.MAX_CELLS) {
            throw new FormzException("\"size\" may cover at most " + Size.MAX_CELLS + " blocks");
        }
        return size;
    }

    private static List<Box> collision(JsonObject o, HeightMode height, Size size) throws FormzException {
        if (!o.has("collision")) return List.of(footprint(height, size));
        JsonArray array = Json.array(o, "collision");
        if (array.size() > 32) throw new FormzException("At most 32 collision boxes are allowed");
        List<Box> boxes = new ArrayList<>();
        for (JsonElement element : array) boxes.add(box(element, height, size, "collision"));
        return boxes; // An empty list means the object can be walked through.
    }

    private static Box hitbox(JsonObject o, HeightMode height, Size size) throws FormzException {
        return o.has("hitbox") ? box(o.get("hitbox"), height, size, "hitbox") : footprint(height, size);
    }

    private static Box footprint(HeightMode height, Size size) {
        return new Box(0, 0, 0, size.width(), size.height() - 1 + height.height(), size.depth());
    }

    private static Box box(JsonElement element, HeightMode height, Size size, String what) throws FormzException {
        double[] v = Json.vector(element, 6, what);
        Box max = footprint(height, size);
        boolean ordered = v[0] < v[3] && v[1] < v[4] && v[2] < v[5];
        boolean inside = v[0] >= 0 && v[1] >= 0 && v[2] >= 0
                && v[3] <= max.maxX() && v[4] <= max.maxY() && v[5] <= max.maxZ();
        if (!ordered || !inside) {
            throw new FormzException("A " + what + " box must be [minX,minY,minZ,maxX,maxY,maxZ] inside "
                    + max.maxX() + " x " + max.maxY() + " x " + max.maxZ());
        }
        return new Box(v[0], v[1], v[2], v[3], v[4], v[5]);
    }

    private static SittingConfig sitting(JsonObject o, Size size) throws FormzException {
        if (!Json.bool(o, "enabled", false)) return SittingConfig.DISABLED;
        List<SittingConfig.Position> positions = new ArrayList<>();
        if (o.has("positions")) {
            for (JsonElement e : Json.array(o, "positions")) positions.add(position(e, size));
        } else if (o.has("position")) {
            positions.add(position(o.get("position"), size));
        } else {
            positions.add(new SittingConfig.Position(0.5, Json.number(o, "height", 0.5, 0, 1.5), 0.5));
        }
        if (positions.isEmpty() || positions.size() > Size.MAX_CELLS) {
            throw new FormzException("Sitting needs 1 to " + Size.MAX_CELLS + " positions");
        }
        int max = Json.integer(o, "max_occupants", positions.size(), 1, Size.MAX_CELLS);
        if (max > positions.size()) {
            throw new FormzException("max_occupants is " + max + " but only " + positions.size()
                    + " seat position(s) are defined");
        }
        Set<Integer> disabled = new java.util.HashSet<>();
        for (JsonElement e : Json.array(o, "disabled_seats")) {
            double seat = Json.asNumber(e, "disabled_seats");
            if (seat != Math.rint(seat) || seat < 0 || seat >= positions.size()) {
                throw new FormzException("\"disabled_seats\" lists seat numbers, starting at 0");
            }
            if (seat < max) disabled.add((int) seat);
        }
        if (disabled.size() >= max) throw new FormzException("At least one seat must stay enabled");
        return new SittingConfig(true, positions.subList(0, max), disabled, Json.number(o, "rotation", 0, -360, 360));
    }

    private static SittingConfig.Position position(JsonElement element, Size size) throws FormzException {
        double[] v = Json.vector(element, 3, "position");
        double top = size.height() + 0.5;
        if (v[0] < 0 || v[0] > size.width() || v[2] < 0 || v[2] > size.depth() || v[1] < 0 || v[1] > top) {
            throw new FormzException("Seat positions need x in 0.." + size.width() + ", y in 0.." + top
                    + " and z in 0.." + size.depth());
        }
        return new SittingConfig.Position(v[0], v[1], v[2]);
    }

    private static BodyLockConfig bodyLock(JsonObject furniture, boolean sittable) throws FormzException {
        JsonObject o = Json.object(furniture, "body_lock");
        // Older sitting-only look flags act as defaults for the Body Lock limits.
        JsonObject sit = Json.object(furniture, "sitting");
        BodyLockConfig d = BodyLockConfig.DEFAULT;
        double horizontal = Json.number(o, "horizontal_limit", 90, 0, 180);
        double left = Json.number(o, "left_limit", Json.bool(sit, "allow_left_look", true) ? horizontal : 0, 0, 180);
        double right = Json.number(o, "right_limit", Json.bool(sit, "allow_right_look", true) ? horizontal : 0, 0, 180);
        return new BodyLockConfig(sittable && Json.bool(o, "enabled", true), left, right,
                Json.number(o, "vertical_limit", d.verticalLimit(), 0, 90),
                Json.bool(o, "lock_body_rotation", true),
                Json.bool(o, "allow_head_rotation", Json.bool(sit, "allow_head_rotation", true)),
                Json.bool(o, "smooth_camera", true),
                Json.bool(o, "allow_back_look", Json.bool(sit, "allow_back_look", false)));
    }
}
