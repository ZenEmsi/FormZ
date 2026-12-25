package dev.formz.core.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.Box;
import dev.formz.core.content.HitboxConfig;
import dev.formz.core.content.CollisionPreset;
import dev.formz.core.content.StructureSize;
import dev.formz.core.io.Json;
import java.util.HashSet;
import java.util.List;

/** Editing helpers for cell-local shapes and independent seat points. */
public final class ShapeDocument {
    private ShapeDocument() {}
    public static JsonArray vector(double... values) {
        JsonArray a=new JsonArray(); for(double v:values)a.add(v); return a;
    }
    private static JsonObject object(JsonObject root,String key) {
        if(!root.has(key))root.add(key,new JsonObject());
        return root.getAsJsonObject(key);
    }
    private static JsonArray array(JsonObject root,String key) {
        if(!root.has(key))root.add(key,new JsonArray());
        return root.getAsJsonArray(key);
    }
    private static String id(JsonArray list,String prefix) {
        var ids=new HashSet<String>();
        for(var e:list) if(e.isJsonObject() && e.getAsJsonObject().has("id"))
            ids.add(e.getAsJsonObject().get("id").getAsString());
        int i=0;while(ids.contains(prefix+i))i++;return prefix+i;
    }
    private static void box(JsonArray list,String type,JsonArray v) {
        JsonObject b=new JsonObject();b.addProperty("id",id(list,"box_"));
        b.addProperty("type",type);b.add("box",v.deepCopy());list.add(b);
    }
    /** Preserve legacy shapes when introducing typed boxes. */
    public static void prepareBoxes(JsonObject root) {
        JsonArray list=array(root,"hitboxes");
        boolean collision=false,selection=false;
        for(var e:list) {
            String t=e.getAsJsonObject().get("type").getAsString();
            collision|=t.equals("COLLISION");selection|=t.equals("SELECTION");
        }
        double height=root.has("height") && root.get("height").getAsString().equals("HALF_BLOCK")?.5:1;
        JsonArray full=vector(0,0,0,1,height,1);
        int collisionCount=root.has("collision")?Math.max(1,root.getAsJsonArray("collision").size()):1;
        if(!collision && list.size()+collisionCount<=32) {
            if(root.has("collision")) {
                for(var v:root.getAsJsonArray("collision"))box(list,"COLLISION",v.getAsJsonArray());
                if(root.getAsJsonArray("collision").isEmpty()) {
                    box(list,"COLLISION",full);list.get(list.size()-1).getAsJsonObject().addProperty("enabled",false);
                }
            } else box(list,"COLLISION",full);
        }
        if(!selection && list.size()<32)box(list,"SELECTION",root.has("hitbox")?root.getAsJsonArray("hitbox"):full);
    }
    /** Migrate legacy collision arrays into a dedicated, named collection. */
    public static void prepareCollisions(JsonObject root,StructureSize size) {
        if(root.has("collisions")) {
            root.remove("collision");
            if(root.has("hitboxes")) {
                JsonArray keep=new JsonArray();
                for(var e:root.getAsJsonArray("hitboxes")) {
                    JsonObject h=e.getAsJsonObject();
                    if(!"COLLISION".equals(h.has("type")?h.get("type").getAsString():""))keep.add(h.deepCopy());
                }
                root.add("hitboxes",keep);
            }
            return;
        }
        JsonArray collisions=new JsonArray();
        boolean hadLegacyCollision=root.has("collision");
        if(root.has("collision")) {
            for(var e:root.getAsJsonArray("collision")) addCollision(collisions,"collision_"+(collisions.size()+1),e.getAsJsonArray(),true);
            root.remove("collision");
        }
        if(root.has("hitboxes")) {
            JsonArray hitboxes=root.getAsJsonArray("hitboxes"),keep=new JsonArray();
            for(var e:hitboxes) {
                JsonObject h=e.getAsJsonObject();
                if("COLLISION".equals(h.has("type")?h.get("type").getAsString():"")) {
                    addCollision(collisions,h.get("id").getAsString(),h.getAsJsonArray("box"),!h.has("enabled")||h.get("enabled").getAsBoolean());
                    JsonObject migrated=collisions.get(collisions.size()-1).getAsJsonObject();
                    if(h.has("rotation"))migrated.add("rotation",h.get("rotation").deepCopy());
                    if(h.has("offset")) {
                        JsonArray b=migrated.getAsJsonArray("box"),off=h.getAsJsonArray("offset");
                        for(int i=0;i<3;i++){double delta=off.get(i).getAsDouble();b.set(i,new com.google.gson.JsonPrimitive(b.get(i).getAsDouble()+delta));b.set(i+3,new com.google.gson.JsonPrimitive(b.get(i+3).getAsDouble()+delta));}
                    }
                } else keep.add(h.deepCopy());
            }
            root.add("hitboxes",keep);
        }
        if(collisions.isEmpty()&&!hadLegacyCollision) {
            JsonArray full=vector(0,0,0,size.width(),collisionHeight(root,size),size.depth());
            addCollision(collisions,"collision_1",full,true);
        }
        root.add("collisions",collisions);
    }
    private static void addCollision(JsonArray list,String name,JsonArray box,boolean enabled) {
        JsonObject c=new JsonObject();c.addProperty("id",uniqueId(list,name));c.add("box",box.deepCopy());
        c.addProperty("enabled",enabled);list.add(c);
    }
    private static String uniqueId(JsonArray list,String base) {
        var ids=new HashSet<String>();for(var e:list)if(e.isJsonObject()&&e.getAsJsonObject().has("id"))ids.add(e.getAsJsonObject().get("id").getAsString());
        if(!ids.contains(base))return base;int i=2;while(ids.contains(base+"_"+i))i++;return base+"_"+i;
    }
    public static int addCollision(JsonObject root,StructureSize size) {
        JsonArray list=root.getAsJsonArray("collisions");
        if(list.size()>=216)throw new IllegalArgumentException("Maximum 216 collision boxes.");
        JsonObject c=new JsonObject();c.addProperty("id",uniqueId(list,"collision"));
        c.addProperty("preset",CollisionPreset.FULL_BLOCK.name());c.addProperty("position",1);
        c.add("grid_position",vector(0,0,0));c.add("grid_size",vector(1,1,1));
        c.addProperty("can_sit_on_here",false);c.addProperty("sit_height",0);c.addProperty("lock_body",true);
        c.add("box",vector(0,0,0,1,1,1));c.addProperty("enabled",true);list.add(c);return list.size()-1;
    }
    /** Legacy free boxes remain intact until edited, then get a nearest beginner preset. */
    public static CollisionPreset collisionPreset(JsonObject collision) {
        CollisionPreset explicit=CollisionPreset.parse(collision.has("preset")?collision.get("preset").getAsString():null);
        if(explicit!=null)return explicit;
        try {
            double[] box=Json.vector(collision.get("box"),6,"collision box");
            return box[4]-box[1]<=.55?CollisionPreset.SLAB:CollisionPreset.FULL_BLOCK;
        } catch(Exception ignored) {return CollisionPreset.FULL_BLOCK;}
    }
    public static int collisionPosition(JsonObject collision) {
        return collision.has("position")&&collision.get("position").getAsInt()==2?2:1;
    }
    public static void setCollisionPreset(JsonObject collision,CollisionPreset preset,int position) {
        int p=position==2?2:1;
        collision.addProperty("preset",preset.name());
        if(collision.has("grid_position")&&collision.has("grid_size")) {
            collision.remove("position");return;
        }
        collision.addProperty("position",p);
        double minY=preset==CollisionPreset.SLAB&&p==2?.5:0;
        double maxY=preset==CollisionPreset.SLAB&&p==1?.5:1;
        collision.add("box",vector(0,minY,0,1,maxY,1));
    }
    public static int[] collisionGrid(JsonObject collision,String key,int[] fallback) {
        if(!collision.has(key)||!collision.get(key).isJsonArray())return fallback.clone();
        try {
            double[] values=Json.vector(collision.get(key),3,key);int[] result=new int[3];
            for(int i=0;i<3;i++)result[i]=(int)Math.rint(values[i]);
            return result;
        } catch(FormzException e){return fallback.clone();}
    }
    public static List<Box> collisionBoxes(JsonObject collision) {
        CollisionPreset preset=collisionPreset(collision);
        if(preset==null)return List.of();
        if(collision.has("grid_position")&&collision.has("grid_size"))
            return preset.boxes(collisionGrid(collision,"grid_position",new int[]{0,0,0}),
                    collisionGrid(collision,"grid_size",new int[]{1,1,1}));
        return preset.boxes(collisionPosition(collision));
    }
    public static void setCollisionGrid(JsonObject collision,int[] position,int[] dimensions,
                                        StructureSize structure,double maxHeight) throws FormzException {
        if(position.length!=3||dimensions.length!=3)throw new FormzException("Position and size need X, Y, and Z values.");
        for(int n:dimensions)if(n<1||n>8)throw new FormzException("Collision size must be a whole number from 1 to 8.");
        Box outer=new Box(position[0],position[1],position[2],position[0]+dimensions[0],
                position[1]+dimensions[1],position[2]+dimensions[2]);
        double side=StructureSize.OVERHANG+1e-9;
        if(outer.minX() < -side||outer.minY()<0||outer.minZ() < -side
                ||outer.maxX()>structure.width()+side||outer.maxY()>maxHeight+1e-9
                ||outer.maxZ()>structure.depth()+side)
            throw new FormzException("Integer collision bounds must fit inside the structure (with 1 block side overhang).");
        collision.add("grid_position",vector(position[0],position[1],position[2]));
        collision.add("grid_size",vector(dimensions[0],dimensions[1],dimensions[2]));
        collision.add("box",vector(outer.minX(),outer.minY(),outer.minZ(),outer.maxX(),outer.maxY(),outer.maxZ()));
    }
    public static int duplicateCollision(JsonObject root,int index) {
        JsonArray list=root.getAsJsonArray("collisions");if(list.size()>=216)throw new IllegalArgumentException("Maximum 216 collision boxes.");
        JsonObject copy=list.get(index).getAsJsonObject().deepCopy();copy.addProperty("id",uniqueId(list,copy.get("id").getAsString()+"_copy"));
        list.add(copy);return list.size()-1;
    }
    public static void setCollision(JsonObject c,double[] t,StructureSize size,double maxHeight) throws FormzException {
        for(double n:t)if(!Double.isFinite(n))throw new FormzException("Enter finite values.");
        if(Math.abs(t[6])>360||t[3]<=0||t[4]<=0||t[5]<=0)throw new FormzException("Size must be positive and rotation within 360 degrees.");
        Box box=new Box(t[0],t[1],t[2],t[0]+t[3],t[1]+t[4],t[2]+t[5]);
        Box bounds=new HitboxConfig("preview",HitboxConfig.Kind.COLLISION,box,t[6],0,0,0,true).bounds();
        double side=StructureSize.OVERHANG+1e-9;
        if(bounds.minX() < -side||bounds.minY() < -1e-9||bounds.minZ() < -side||bounds.maxX()>size.width()+side||bounds.maxY()>maxHeight+1e-9||bounds.maxZ()>size.depth()+side)
            throw new FormzException("Collision may reach at most 1 block past the sides of the structure.");
        c.add("box",vector(t[0],t[1],t[2],t[0]+t[3],t[1]+t[4],t[2]+t[5]));c.addProperty("rotation",t[6]);
    }
    private static double collisionHeight(JsonObject root,StructureSize size) {
        return size.height()*(root.has("height")&&root.get("height").getAsString().equals("HALF_BLOCK")?.5:1);
    }
    public static int addBox(JsonObject root,String type) {
        JsonArray list=array(root,"hitboxes");
        if(list.size()>=32)throw new IllegalArgumentException("Maximum 32 boxes.");
        box(list,type,vector(.25,.25,.25,.75,.75,.75));return list.size()-1;
    }
    public static void prepareSeats(JsonObject root) {
        JsonObject sit=object(root,"sitting");
        if(sit.has("points"))return;
        JsonArray points=new JsonArray();
        if(sit.has("positions"))for(var p:sit.getAsJsonArray("positions"))legacySeat(points,sit,p.getAsJsonArray());
        else if(sit.has("position"))legacySeat(points,sit,sit.getAsJsonArray("position"));
        else if(sit.has("enabled") && sit.get("enabled").getAsBoolean())
            legacySeat(points,sit,vector(.5,sit.has("height")?sit.get("height").getAsDouble():.5,.5));
        sit.add("points",points);
    }
    private static void legacySeat(JsonArray points,JsonObject sit,JsonArray pos) {
        addSeat(points,pos);
        if(sit.has("rotation"))points.get(points.size()-1).getAsJsonObject().add("rotation",sit.get("rotation").deepCopy());
    }
    private static void addSeat(JsonArray points,JsonArray pos) {
        if(points.size()>=8)throw new IllegalArgumentException("Maximum 8 seats.");
        JsonObject p=new JsonObject();p.addProperty("id",id(points,"seat_"));
        p.addProperty("name","Seat "+(points.size()+1));p.add("position",pos.deepCopy());
        p.addProperty("default",points.isEmpty());p.addProperty("enabled",true);points.add(p);
    }
    public static int addSeat(JsonObject root,StructureSize size) {
        JsonObject sit=object(root,"sitting");JsonArray points=array(sit,"points");
        addSeat(points,vector(size.width()/2.0,.5,size.depth()/2.0));sit.addProperty("enabled",true);
        return points.size()-1;
    }
    public static double[] boxTransform(JsonObject b) throws FormzException {
        double[] v=Json.vector(b.get("box"),6,"box");
        double[] off=b.has("offset")?Json.vector(b.get("offset"),3,"offset"):new double[3];
        return new double[]{v[0]+off[0],v[1]+off[1],v[2]+off[2],v[3]-v[0],v[4]-v[1],v[5]-v[2],
                b.has("rotation")?b.get("rotation").getAsDouble():0};
    }
    public static void setBox(JsonObject b,double[] t) throws FormzException {
        for(double n:t)if(!Double.isFinite(n))throw new FormzException("Enter finite values.");
        if(Math.abs(t[6])>360 || t[3]<=0 || t[4]<=0 || t[5]<=0)
            throw new FormzException("Size must be positive and rotation within 360 degrees.");
        Box box=new Box(t[0],t[1],t[2],t[0]+t[3],t[1]+t[4],t[2]+t[5]);
        Box bounds=new HitboxConfig("preview",HitboxConfig.Kind.CUSTOM,box,t[6],0,0,0,true).bounds();
        double eps=1e-9;
        if(bounds.minX() < -eps || bounds.minY() < -eps || bounds.minZ() < -eps ||
                bounds.maxX()>1+eps || bounds.maxY()>1+eps || bounds.maxZ()>1+eps)
            throw new FormzException("Rotated box must fit inside one block.");
        b.add("box",vector(t[0],t[1],t[2],t[0]+t[3],t[1]+t[4],t[2]+t[5]));
        b.remove("offset");b.addProperty("rotation",t[6]);
    }
    public static void setSeat(JsonObject p,double[] pos,double rotation,StructureSize size) throws FormzException {
        for(double n:pos)if(!Double.isFinite(n))throw new FormzException("Enter finite values.");
        if(!Double.isFinite(rotation) || Math.abs(rotation)>360 || pos[0]<0 || pos[0]>size.width()
                || pos[1]<0 || pos[1]>size.height()+.5 || pos[2]<0 || pos[2]>size.depth())
            throw new FormzException("Seat must be inside the structure.");
        if(p.has("interaction_box")) {
            double[] box=Json.vector(p.get("interaction_box"),6,"interaction_box");
            double[] old=Json.vector(p.get("position"),3,"position");
            for(int i=0;i<3;i++) {box[i]+=pos[i]-old[i];box[i+3]+=pos[i]-old[i];}
            if(box[0]<-1 || box[1]<-1 || box[2]<-1 || box[3]>size.width()+1
                    || box[4]>size.height()+1 || box[5]>size.depth()+1)
                throw new FormzException("Seat interaction bounds must stay near the structure.");
            p.add("interaction_box",vector(box));
        }
        p.add("position",vector(pos));p.addProperty("rotation",rotation);
    }
    public static void makeDefault(JsonArray points,int index) {
        for(int i=0;i<points.size();i++)points.get(i).getAsJsonObject().addProperty("default",i==index);
    }
}
