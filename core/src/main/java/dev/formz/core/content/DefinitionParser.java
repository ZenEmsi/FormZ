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
        requireVisual(o);
        HeightMode height = height(o);
        StructureSize size=size(o);
        SittingConfig sitting = sitting(o,size);
        return new ContentDefinition.Furniture(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), Json.string(o, "model", null), Json.string(o, "texture", null),
                height, collision(o, height, size), hitbox(o, height), sitting, bodyLock(o, sitting.enabled()),
                sound(o, "wood"), actions(o, "on_use"), size, hitboxes(o));
    }

    public static ContentDefinition.Block block(JsonObject o) throws FormzException {
        requireVisual(o);
        HeightMode height = height(o);
        StructureSize size=size(o);
        SittingConfig sitting = sitting(o,size);
        return new ContentDefinition.Block(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), Json.string(o, "model", null), Json.string(o, "texture", null),
                height, collision(o, height, size), hitbox(o, height),
                Json.number(o, "hardness", 1.5, -1, 1000), Json.number(o, "resistance", 6, 0, 3_600_000),
                sound(o, "stone"), actions(o, "on_use"), sitting, bodyLock(o, sitting.enabled()), size, hitboxes(o));
    }

    private static void requireVisual(JsonObject o) throws FormzException {
        if (Json.string(o,"model",null)==null && Json.string(o,"texture",null)==null)
            throw new FormzException("A block or furniture needs a model or texture");
    }

    private static StructureSize size(JsonObject o) throws FormzException {
        JsonObject d=Json.object(o,"dimensions");
        return new StructureSize(Json.integer(d,"width",1,1,6),Json.integer(d,"height",1,1,6),
                Json.integer(d,"depth",1,1,6));
    }

    private static List<HitboxConfig> hitboxes(JsonObject o) throws FormzException {
        JsonArray array=Json.array(o,"hitboxes");
        if(array.size()>32) throw new FormzException("At most 32 hitboxes are allowed");
        List<HitboxConfig> result=new ArrayList<>();
        Set<String> ids=new java.util.HashSet<>();
        for(JsonElement e:array) {
            if(!e.isJsonObject()) throw new FormzException("Each hitbox must be an object");
            JsonObject h=e.getAsJsonObject();
            String id=requireId(Json.string(h,"id"));
            if(!ids.add(id)) throw new FormzException("Duplicate hitbox ID: "+id);
            HitboxConfig.Kind kind;
            try { kind=HitboxConfig.Kind.valueOf(Json.string(h,"type")); }
            catch(IllegalArgumentException invalid) { throw new FormzException("Unknown hitbox type for "+id); }
            if(o.has("collisions")&&kind==HitboxConfig.Kind.COLLISION)continue;
            Box b=box(h.get("box"),HeightMode.FULL_BLOCK,"hitbox "+id);
            double[] offset=h.has("offset")?Json.vector(h.get("offset"),3,"offset"):new double[3];
            HitboxConfig config=new HitboxConfig(id,kind,b,Json.number(h,"rotation",0,-360,360),
                    offset[0],offset[1],offset[2],Json.bool(h,"enabled",true));
            Box bounds=config.bounds();
            double eps=1e-9;
            if(bounds.minX() < -eps || bounds.minY() < -eps || bounds.minZ() < -eps
                    || bounds.maxX()>1+eps || bounds.maxY()>1+eps || bounds.maxZ()>1+eps)
                throw new FormzException("Rotated hitbox must remain inside its cell: "+id);
            result.add(config);
        }
        return List.copyOf(result);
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
        JsonObject food=Json.object(o,"food");
        ItemOptions options=new ItemOptions(Json.bool(o,"fire_resistant",false),Json.bool(o,"glint",false),
                Json.integer(o,"enchantability",0,0,100),Json.integer(food,"nutrition",0,0,20),
                Json.number(food,"saturation",0.6,0,20),Json.bool(food,"always_edible",false),
                Json.number(food,"consume_seconds",1.6,0.1,60),Json.number(o,"mining_speed",0,0,1000));
        return new ContentDefinition.Item(requireId(Json.string(o, "id")), Json.string(o, "name"),
                Json.string(o, "description", ""), model, texture, stack, durability, rarity,
                Json.integer(o, "cooldown_ticks", 0, 0, 72_000), actions(o, "on_use"), actions(o, "on_attack"),options);
    }

    private static String sound(JsonObject o, String fallback) throws FormzException {
        String value = Json.string(o, "sound", fallback);
        if (!SOUNDS.contains(value) && (value.length()>128||!RESOURCE.matcher(value).matches()))
            throw new FormzException("Unknown block sound: " + value);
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

    private static List<Box> collision(JsonObject o, HeightMode height, StructureSize size) throws FormzException {
        if(o.has("collisions")) {
            JsonArray named=Json.array(o,"collisions");
            if(named.size()>216)throw new FormzException("At most 216 collision boxes are allowed");
            List<Box> result=new ArrayList<>();Set<String> ids=new java.util.HashSet<>();
            for(JsonElement element:named) {
                if(!element.isJsonObject())throw new FormzException("Each collision must be an object");
                JsonObject c=element.getAsJsonObject();String id=requireId(Json.string(c,"id"));
                if(!ids.add(id))throw new FormzException("Duplicate collision ID: "+id);
                if(!Json.bool(c,"enabled",true))continue;
                CollisionPreset preset=CollisionPreset.parse(Json.string(c,"preset",null));
                if(c.has("preset")&&preset==null)throw new FormzException("Unknown collision preset for "+id);
                if(preset!=null) {
                    List<Box> presetBoxes;
                    if(c.has("grid_position")||c.has("grid_size")) {
                        if(!c.has("grid_position")||!c.has("grid_size"))
                            throw new FormzException("Collision "+id+" needs both grid_position and grid_size.");
                        int[] position=integerVector(c.get("grid_position"),"collision "+id+" grid_position",-1,7);
                        int[] dimensions=integerVector(c.get("grid_size"),"collision "+id+" grid_size",1,8);
                        presetBoxes=preset.boxes(position,dimensions);
                    } else {
                        int position=Json.integer(c,"position",1,1,2);
                        presetBoxes=preset.boxes(position);
                    }
                    for(Box box:presetBoxes) {
                        if(!collisionInside(box,height,size))
                            throw new FormzException("Collision "+id+" must fit inside the declared structure dimensions");
                        result.add(box);
                    }
                    continue;
                }
                double[] v=Json.vector(c.get("box"),6,"collision "+id);
                boolean ordered=v[0]<v[3]&&v[1]<v[4]&&v[2]<v[5];
                Box raw=new Box(v[0],v[1],v[2],v[3],v[4],v[5]);
                HitboxConfig rotated=new HitboxConfig(id,HitboxConfig.Kind.COLLISION,raw,
                        Json.number(c,"rotation",0,-360,360),0,0,0,true);
                Box bounds=rotated.bounds();
                boolean inside=collisionInside(bounds,height,size);
                if(!ordered||!inside)throw new FormzException("Collision "+id+" must fit inside the declared structure dimensions");
                result.add(bounds);
            }
            return List.copyOf(result);
        }
        if (!o.has("collision")) return List.of(new Box(0, 0, 0, size.width(), size.height() * height.height(), size.depth()));
        JsonArray array = Json.array(o, "collision");
        if (array.size() > 216) throw new FormzException("At most 216 collision boxes are allowed");
        List<Box> boxes = new ArrayList<>();
        for (JsonElement element : array) {
            double[] v = Json.vector(element, 6, "collision");
            boolean ordered = v[0] < v[3] && v[1] < v[4] && v[2] < v[5];
            boolean inside = collisionInside(new Box(v[0], v[1], v[2], v[3], v[4], v[5]), height, size);
            if (!ordered || !inside) throw new FormzException("A collision box may reach at most 1 block past the sides of the content dimensions, and not above or below them");
            boxes.add(new Box(v[0], v[1], v[2], v[3], v[4], v[5]));
        }
        return boxes; // An empty list means the object can be walked through.
    }

    private static boolean collisionInside(Box b, HeightMode height, StructureSize size) {
        double side = StructureSize.OVERHANG;
        return b.minX() >= -side && b.minY() >= 0 && b.minZ() >= -side && b.maxX() <= size.width() + side
                && b.maxY() <= size.height() * height.height() && b.maxZ() <= size.depth() + side;
    }

    private static int[] integerVector(JsonElement element,String what,int min,int max) throws FormzException {
        double[] values=Json.vector(element,3,what);int[] result=new int[3];
        for(int i=0;i<3;i++) {
            if(values[i]!=Math.rint(values[i])||values[i]<min||values[i]>max)
                throw new FormzException("\""+what+"\" values must be whole numbers from "+min+" to "+max);
            result[i]=(int)values[i];
        }
        return result;
    }

    private static Box hitbox(JsonObject o, HeightMode height) throws FormzException {
        return o.has("hitbox") ? box(o.get("hitbox"), height, "hitbox") : Box.footprint(height);
    }

    private static Box box(JsonElement element, HeightMode height, String what) throws FormzException {
        double[] v = Json.vector(element, 6, what);
        boolean ordered = v[0] < v[3] && v[1] < v[4] && v[2] < v[5];
        boolean inside = v[0] >= 0 && v[1] >= 0 && v[2] >= 0 && v[3] <= 1 && v[5] <= 1 && v[4] <= height.height();
        if (!ordered || !inside) {
            throw new FormzException("A " + what + " box must be [minX,minY,minZ,maxX,maxY,maxZ] inside 1 x "
                    + height.height() + " x 1");
        }
        return new Box(v[0], v[1], v[2], v[3], v[4], v[5]);
    }

    private static SittingConfig sitting(JsonObject furniture, StructureSize size) throws FormzException {
        JsonObject o=Json.object(furniture,"sitting");
        SittingConfig legacy=sittingData(o,size);
        JsonArray collisions=Json.array(furniture,"collisions");
        if(collisions.isEmpty())return legacy;
        List<SittingConfig.Position> positions=new ArrayList<>(legacy.positions());
        List<SittingConfig.SeatPoint> points=new ArrayList<>(legacy.points());
        Set<String> ids=new java.util.HashSet<>();for(var p:points)ids.add(p.id());
        boolean collisionSeat=false;
        for(JsonElement e:collisions) {
            if(!e.isJsonObject())continue;
            JsonObject c=e.getAsJsonObject();
            if(!Json.bool(c,"can_sit_on_here",false)||!Json.bool(c,"enabled",true))continue;
            if(points.size()>=8)throw new FormzException("At most 8 sit points are allowed");
            String collisionId=Json.string(c,"id");String id="seat_collision_"+points.size();
            while(!ids.add(id))id+="_2";
            CollisionPreset preset=CollisionPreset.parse(Json.string(c,"preset",null));
            if(c.has("preset")&&preset==null)throw new FormzException("Unknown collision preset for "+collisionId);
            List<Box> boxes;
            if(preset!=null) {
                if(c.has("grid_position")||c.has("grid_size")) {
                    if(!c.has("grid_position")||!c.has("grid_size"))
                        throw new FormzException("Collision "+collisionId+" needs both grid_position and grid_size.");
                    int[] at=integerVector(c.get("grid_position"),"collision "+collisionId+" grid_position",-1,7);
                    int[] dimensions=integerVector(c.get("grid_size"),"collision "+collisionId+" grid_size",1,8);
                    boxes=preset.boxes(at,dimensions);
                } else boxes=preset.boxes(Json.integer(c,"position",1,1,2));
            }
            else {
                double[] v=Json.vector(c.get("box"),6,"collision "+id);
                boxes=List.of(new Box(v[0],v[1],v[2],v[3],v[4],v[5]));
            }
            Box top=boxes.stream().max(java.util.Comparator.comparingDouble(Box::maxY)).orElseThrow();
            double sitY=top.maxY()+Json.number(c,"sit_height",0,0,.5);
            SittingConfig.Position at=new SittingConfig.Position((top.minX()+top.maxX())/2,sitY,(top.minZ()+top.maxZ())/2);
            Box interaction=new Box(top.minX(),Math.max(0,top.maxY()-.08),top.minZ(),top.maxX(),top.maxY()+.08,top.maxZ());
            points.add(new SittingConfig.SeatPoint(id,Json.string(c,"name",collisionId),at,interaction,0,3,true,1,-points.size(),points.isEmpty(),Json.bool(c,"lock_body",true)));
            positions.add(at);collisionSeat=true;
        }
        return new SittingConfig(legacy.enabled()||collisionSeat,positions,legacy.rotation(),points);
    }

    private static SittingConfig sittingData(JsonObject o, StructureSize size) throws FormzException {
        if (o.has("points")) {
            JsonArray array = Json.array(o, "points");
            if (array.size() > 8) throw new FormzException("At most 8 sit points are allowed");
            List<SittingConfig.Position> positions = new ArrayList<>();
            List<SittingConfig.SeatPoint> points = new ArrayList<>();
            Set<String> ids = new java.util.HashSet<>();
            boolean hasDefault = false;
            for (JsonElement e : array) {
                if (!e.isJsonObject()) throw new FormzException("Each sit point must be an object");
                JsonObject p = e.getAsJsonObject();
                String id = requireId(Json.string(p, "id"));
                if (!ids.add(id)) throw new FormzException("Duplicate sit point ID: " + id);
                SittingConfig.Position at = position(p.get("position"),size);
                Box interaction = new Box(at.x()-.25,at.y()-.25,at.z()-.25,at.x()+.25,at.y()+.25,at.z()+.25);
                if (p.has("interaction_box")) {
                    double[] v = Json.vector(p.get("interaction_box"), 6, "interaction_box");
                    if (v[0]>=v[3] || v[1]>=v[4] || v[2]>=v[5] || v[0]<-1 || v[1]<-1 || v[2]<-1
                            || v[3]>size.width()+1 || v[4]>size.height()+1 || v[5]>size.depth()+1)
                        throw new FormzException("Invalid seat interaction_box: " + id);
                    interaction = new Box(v[0],v[1],v[2],v[3],v[4],v[5]);
                }
                boolean preferred = Json.bool(p, "default", false);
                if (preferred && hasDefault) throw new FormzException("Only one default seat is allowed");
                hasDefault |= preferred;
                points.add(new SittingConfig.SeatPoint(id, Json.string(p,"name",id), at, interaction,
                        Json.number(p,"rotation",0,-360,360), Json.number(p,"range",3,0.1,16),
                        Json.bool(p,"enabled",true), Json.integer(p,"occupancy_limit",1,1,8),
                        Json.integer(p,"priority",0,-1000,1000), preferred,p.has("lock_body")?Json.bool(p,"lock_body",true):null));
                positions.add(at);
            }
            return new SittingConfig(Json.bool(o,"enabled",false), positions, 0, points);
        }
        if (!Json.bool(o, "enabled", false)) return SittingConfig.DISABLED;
        List<SittingConfig.Position> positions = new ArrayList<>();
        if (o.has("positions")) {
            for (JsonElement e : Json.array(o, "positions")) positions.add(position(e,size));
        } else if (o.has("position")) {
            positions.add(position(o.get("position"),size));
        } else {
            positions.add(new SittingConfig.Position(0.5, Json.number(o, "height", 0.5, 0, 1.5), 0.5));
        }
        if (positions.isEmpty() || positions.size() > 8) {
            throw new FormzException("Sitting needs 1 to 8 positions");
        }
        int max = Json.integer(o, "max_occupants", positions.size(), 1, 8);
        if (max > positions.size()) {
            throw new FormzException("max_occupants is " + max + " but only " + positions.size()
                    + " seat position(s) are defined");
        }
        return new SittingConfig(true, positions.subList(0, max), Json.number(o, "rotation", 0, -360, 360));
    }

    private static SittingConfig.Position position(JsonElement element, StructureSize size) throws FormzException {
        double[] v = Json.vector(element, 3, "position");
        if (v[0] < 0 || v[0] > size.width() || v[2] < 0 || v[2] > size.depth() || v[1] < 0 || v[1] > size.height()+.5) {
            throw new FormzException("Seat position must be inside the structure");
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
