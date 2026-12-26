package dev.formz.core.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.util.ArrayList;
import java.util.List;

/** Non-destructive validation and pairwise overlap detection for editable collision definitions. */
public final class CollisionDetection {
    private CollisionDetection() {}

    public enum Severity { WARNING, ERROR }
    public enum Code { MISSING, DISABLED, INVALID, OUT_OF_BOUNDS, DUPLICATE_ID, OVERLAP }
    public record Issue(String id,String otherId,Code code,Severity severity,String message) {}
    public record Result(List<Issue> issues,int validShapes,int checkedCollisions) {
        public Result { issues=List.copyOf(issues); }
        public List<Issue> forCollision(String id) {
            return issues.stream().filter(i->i.id().equals(id)||i.otherId().equals(id)).toList();
        }
        public long errors() { return issues.stream().filter(i->i.severity()==Severity.ERROR).count(); }
        public long warnings() { return issues.stream().filter(i->i.severity()==Severity.WARNING).count(); }
    }
    private record Placed(String id,Box box) {}

    public static Result analyze(JsonObject definition,StructureSize size,double maxHeight) {
        List<Issue> issues=new ArrayList<>();List<Placed> placed=new ArrayList<>();
        JsonArray collisions=definition.has("collisions")&&definition.get("collisions").isJsonArray()
                ?definition.getAsJsonArray("collisions"):new JsonArray();
        if(collisions.isEmpty()) {
            issues.add(new Issue("","",Code.MISSING,Severity.WARNING,"No collision definitions are present."));
            return new Result(issues,0,0);
        }
        java.util.Set<String> ids=new java.util.HashSet<>();
        for(int index=0;index<collisions.size();index++) {
            JsonElement value=collisions.get(index);String fallback="Collision "+(index+1);
            if(!value.isJsonObject()) {
                issues.add(new Issue(fallback,"",Code.INVALID,Severity.ERROR,"Collision entry must be an object."));continue;
            }
            JsonObject collision=value.getAsJsonObject();
            String id;
            try {id=collision.has("id")?collision.get("id").getAsString():fallback;}
            catch(RuntimeException ex){id=fallback;}
            if(!collision.has("id")||id.isBlank())
                issues.add(new Issue(id,"",Code.INVALID,Severity.ERROR,"Collision ID is required."));
            if(!ids.add(id))issues.add(new Issue(id,"",Code.DUPLICATE_ID,Severity.ERROR,"Collision IDs must be unique."));
            boolean enabled=true;
            try {if(collision.has("enabled"))enabled=collision.get("enabled").getAsBoolean();}
            catch(RuntimeException ex){issues.add(new Issue(id,"",Code.INVALID,Severity.ERROR,"Enabled must be true or false."));enabled=false;}
            if(enabled) {
                try {
                    List<Box> boxes=boxes(collision,id);
                    if(boxes.isEmpty())throw new FormzException("Collision has no shape.");
                    boolean valid=true;
                    for(Box box:boxes) {
                        if(!ordered(box)) {
                            issues.add(new Issue(id,"",Code.INVALID,Severity.ERROR,"Collision size must be positive on X, Y, and Z."));valid=false;break;
                        }
                        if(!inside(box,size,maxHeight)) {
                            issues.add(new Issue(id,"",Code.OUT_OF_BOUNDS,Severity.ERROR,"Collision crosses the allowed structure bounds."));valid=false;break;
                        }
                    }
                    if(valid)for(Box box:boxes)placed.add(new Placed(id,box));
                } catch(Exception e) {
                    issues.add(new Issue(id,"",Code.INVALID,Severity.ERROR,
                            e.getMessage()==null?"Collision shape or dimensions are invalid.":e.getMessage()));
                }
            } else {
                issues.add(new Issue(id,"",Code.DISABLED,Severity.WARNING,"Collision is disabled and will not be used in game."));
            }
        }
        for(int i=0;i<placed.size();i++)for(int j=i+1;j<placed.size();j++) {
            Placed a=placed.get(i),b=placed.get(j);
            if(!a.id().equals(b.id())&&overlaps(a.box(),b.box())) {
                issues.add(new Issue(a.id(),b.id(),Code.OVERLAP,Severity.WARNING,
                        "Collision overlaps "+b.id()+"."));
                issues.add(new Issue(b.id(),a.id(),Code.OVERLAP,Severity.WARNING,
                        "Collision overlaps "+a.id()+"."));
            }
        }
        return new Result(issues,placed.size(),collisions.size());
    }

    private static List<Box> boxes(JsonObject collision,String id) throws FormzException {
        CollisionPreset preset=CollisionPreset.parse(Json.string(collision,"preset",null));
        if(collision.has("preset")&&preset==null)throw new FormzException("Unknown collision shape.");
        if(preset!=null) {
            if(collision.has("grid_position")||collision.has("grid_size")) {
                if(!collision.has("grid_position")||!collision.has("grid_size"))
                    throw new FormzException("Position and size need all X, Y, and Z values.");
                return preset.boxes(integerVector(collision.get("grid_position"),"Position",-1,7),
                        integerVector(collision.get("grid_size"),"Size",1,8));
            }
            return preset.boxes(Json.integer(collision,"position",1,1,2));
        }
        double[] v=Json.vector(collision.get("box"),6,"collision "+id);
        Box raw=new Box(v[0],v[1],v[2],v[3],v[4],v[5]);
        double rotation=Json.number(collision,"rotation",0,-360,360);
        return List.of(new HitboxConfig(id,HitboxConfig.Kind.COLLISION,raw,rotation,0,0,0,true).bounds());
    }
    private static int[] integerVector(JsonElement element,String label,int min,int max) throws FormzException {
        double[] values=Json.vector(element,3,label);int[] result=new int[3];
        for(int i=0;i<3;i++) {
            if(values[i]!=Math.rint(values[i])||values[i]<min||values[i]>max)
                throw new FormzException(label+" X/Y/Z must use whole numbers.");
            result[i]=(int)values[i];
        }
        return result;
    }
    private static boolean ordered(Box b) {
        return b.minX()<b.maxX()&&b.minY()<b.maxY()&&b.minZ()<b.maxZ();
    }
    private static boolean inside(Box b,StructureSize size,double maxHeight) {
        double side=StructureSize.OVERHANG;
        return b.minX()>=-side&&b.minY()>=0&&b.minZ()>=-side
                &&b.maxX()<=size.width()+side&&b.maxY()<=maxHeight&&b.maxZ()<=size.depth()+side;
    }
    private static boolean overlaps(Box a,Box b) {
        double e=1e-8;
        return Math.min(a.maxX(),b.maxX())-Math.max(a.minX(),b.minX())>e
                &&Math.min(a.maxY(),b.maxY())-Math.max(a.minY(),b.minY())>e
                &&Math.min(a.maxZ(),b.maxZ())-Math.max(a.minZ(),b.minZ())>e;
    }
}
