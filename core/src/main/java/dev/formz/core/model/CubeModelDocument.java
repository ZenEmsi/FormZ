package dev.formz.core.model;

import com.google.gson.*;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import java.util.*;

/** Edits cube elements while retaining the rest of the source model verbatim as JSON. */
public final class CubeModelDocument {
    public record Scene(Mesh mesh,int[] elementIds) {}
    public record Transform(double[] position,double[] size,double[] rotation) {}
    private final boolean blockbench;
    public CubeModelDocument(boolean blockbench) {this.blockbench=blockbench;}
    public static JsonObject starter() {
        JsonObject root=new JsonObject();root.add("elements",new JsonArray());
        root.getAsJsonArray("elements").add(cube(false));return root;
    }
    private static JsonArray vector(double... v) {JsonArray a=new JsonArray();for(double n:v)a.add(n);return a;}
    private static JsonObject cube(boolean bb) {
        JsonObject e=new JsonObject();e.add("from",vector(0,0,0));e.add("to",vector(16,16,16));
        if(bb) {e.addProperty("type","cube");e.addProperty("name","Cube");e.addProperty("uuid",UUID.randomUUID().toString());}
        JsonObject faces=new JsonObject();
        for(String side:List.of("north","south","east","west","up","down")) {
            JsonObject face=new JsonObject();face.add("uv",vector(0,0,16,16));face.addProperty("texture",bb?"0":"#0");faces.add(side,face);
        }
        e.add("faces",faces);return e;
    }
    private JsonArray elements(JsonObject root) throws FormzException {return Json.array(root,"elements");}
    public List<Integer> cubes(JsonObject root) throws FormzException {
        var result=new ArrayList<Integer>();var a=elements(root);
        for(int i=0;i<a.size();i++) if(a.get(i).isJsonObject() &&
                (!blockbench || Json.string(a.get(i).getAsJsonObject(),"type","cube").equals("cube"))) result.add(i);
        return result;
    }
    public String name(JsonObject root,int index) throws FormzException {
        JsonObject e=elements(root).get(index).getAsJsonObject();return Json.string(e,"name","Cube "+(index+1));
    }
    public double[] uvSize(JsonObject root) throws FormzException {
        if(!blockbench)return new double[]{16,16};
        JsonObject r=Json.object(root,"resolution");
        return new double[]{Json.number(r,"width",16,1,8192),Json.number(r,"height",16,1,8192)};
    }
    public List<String> faces(JsonObject root,int index) throws FormzException {
        return new ArrayList<>(Json.object(elements(root).get(index).getAsJsonObject(),"faces").keySet());
    }
    public double[] uv(JsonObject root,int index,String side) throws FormzException {
        JsonObject e=elements(root).get(index).getAsJsonObject();
        JsonObject face=Json.object(Json.object(e,"faces"),side);
        if(face.has("uv"))return Json.vector(face.get("uv"),4,"uv");
        double[] f=Json.vector(e.get("from"),3,"from"),t=Json.vector(e.get("to"),3,"to");
        return switch(side) {
            case "north" -> new double[]{16-t[0],16-t[1],16-f[0],16-f[1]};
            case "south" -> new double[]{f[0],16-t[1],t[0],16-f[1]};
            case "west" -> new double[]{f[2],16-t[1],t[2],16-f[1]};
            case "east" -> new double[]{16-t[2],16-t[1],16-f[2],16-f[1]};
            case "up" -> new double[]{f[0],f[2],t[0],t[2]};
            default -> new double[]{f[0],16-t[2],t[0],16-f[2]};
        };
    }
    public void uv(JsonObject root,int index,String side,double[] uv) throws FormzException {
        double[] size=uvSize(root);
        for(int i=0;i<4;i++)if(!Double.isFinite(uv[i]) || uv[i]<0 || uv[i]>size[i%2])throw new FormzException("UV must fit inside the texture");
        JsonObject face=Json.object(Json.object(elements(root).get(index).getAsJsonObject(),"faces"),side);
        face.add("uv",vector(uv));
    }
    public Transform transform(JsonObject root,int index) throws FormzException {
        JsonObject e=elements(root).get(index).getAsJsonObject();
        double[] from=Json.vector(e.get("from"),3,"from"),to=Json.vector(e.get("to"),3,"to"),size=new double[3],rotation=new double[3];
        for(int i=0;i<3;i++)size[i]=to[i]-from[i];
        if(e.has("rotation")) {
            if(blockbench) rotation=Json.vector(e.get("rotation"),3,"rotation");
            else {var r=Json.object(e,"rotation");int axis="xyz".indexOf(Json.string(r,"axis"));
                if(axis>=0 && axis<3)rotation[axis]=Json.number(r,"angle",0,-360,360);}
        }
        return new Transform(from,size,rotation);
    }
    public double[] pivot(JsonObject root,int index) throws FormzException {
        JsonObject e=elements(root).get(index).getAsJsonObject();
        if(blockbench && e.has("origin"))return Json.vector(e.get("origin"),3,"origin");
        if(!blockbench && e.has("rotation"))return Json.vector(Json.object(e,"rotation").get("origin"),3,"origin");
        if(e.has("formz_pivot"))return Json.vector(e.get("formz_pivot"),3,"pivot");
        Transform t=transform(root,index);double[] p=t.position().clone();
        for(int i=0;i<3;i++)p[i]+=t.size()[i]/2;return p;
    }
    public void pivot(JsonObject root,int index,double[] p) throws FormzException {
        for(double n:p)if(!Double.isFinite(n) || Math.abs(n)>1024)throw new FormzException("Invalid pivot");
        JsonObject e=elements(root).get(index).getAsJsonObject();
        if(blockbench)e.add("origin",vector(p));
        else if(e.has("rotation"))e.getAsJsonObject("rotation").add("origin",vector(p));
        else e.add("formz_pivot",vector(p));
    }
    public void transform(JsonObject root,int index,Transform t) throws FormzException {
        JsonObject e=elements(root).get(index).getAsJsonObject();int axis=-1;
        for(int i=0;i<3;i++) {
            if(!Double.isFinite(t.position[i]) || Math.abs(t.position[i])>1024 || !Double.isFinite(t.size[i]) || t.size[i]<=0 || t.size[i]>1024
                    || !Double.isFinite(t.rotation[i]) || Math.abs(t.rotation[i])>360) throw new FormzException("Invalid cube transform");
            if(t.rotation[i]!=0) {if(!blockbench && axis!=-1)throw new FormzException("Java models support one rotation axis per cube");axis=i;}
        }
        double[] old=Json.vector(e.get("from"),3,"from"),to=new double[3],origin=new double[3];
        JsonObject oldRotation=!blockbench && e.has("rotation")?Json.object(e,"rotation"):null;
        double[] oldOrigin=blockbench && e.has("origin")?Json.vector(e.get("origin"),3,"origin"):
                oldRotation!=null && oldRotation.has("origin")?Json.vector(oldRotation.get("origin"),3,"origin"):
                        e.has("formz_pivot")?Json.vector(e.get("formz_pivot"),3,"pivot"):null;
        for(int i=0;i<3;i++) {to[i]=t.position[i]+t.size[i];origin[i]=oldOrigin==null?t.position[i]+t.size[i]/2:oldOrigin[i]+t.position[i]-old[i];}
        e.add("from",vector(t.position));e.add("to",vector(to));
        if(blockbench) {e.add("rotation",vector(t.rotation));e.add("origin",vector(origin));}
        else if(axis<0) {e.remove("rotation");e.add("formz_pivot",vector(origin));}
        else {JsonObject r=oldRotation==null?new JsonObject():oldRotation.deepCopy();r.addProperty("axis","xyz".substring(axis,axis+1));
            r.addProperty("angle",t.rotation[axis]);r.add("origin",vector(origin));e.add("rotation",r);}
    }
    public int add(JsonObject root) throws FormzException {
        var a=elements(root);a.add(cube(blockbench));int i=a.size()-1;
        if(blockbench && root.has("outliner"))root.getAsJsonArray("outliner").add(a.get(i).getAsJsonObject().get("uuid").getAsString());
        return i;
    }
    public int duplicate(JsonObject root,int index) throws FormzException {
        var a=elements(root);JsonObject copy=a.get(index).getAsJsonObject().deepCopy();
        if(blockbench) {copy.addProperty("uuid",UUID.randomUUID().toString());if(root.has("outliner"))root.getAsJsonArray("outliner").add(copy.get("uuid").getAsString());}
        if(copy.has("name"))copy.addProperty("name",copy.get("name").getAsString()+" Copy");a.add(copy);return a.size()-1;
    }
    public void remove(JsonObject root,int index) throws FormzException {
        var a=elements(root);var e=a.get(index).getAsJsonObject();
        if(blockbench && e.has("uuid") && root.has("outliner")) removeReference(root.getAsJsonArray("outliner"),e.get("uuid").getAsString());
        a.remove(index);
    }
    private void removeReference(JsonArray a,String uuid) {
        for(int i=a.size()-1;i>=0;i--) {var e=a.get(i);
            if(e.isJsonPrimitive() && e.getAsString().equals(uuid))a.remove(i);
            else if(e.isJsonObject() && e.getAsJsonObject().has("children"))removeReference(e.getAsJsonObject().getAsJsonArray("children"),uuid);
        }
    }
    /** Keep element IDs distinct even when cubes share vertices. */
    public Scene scene(JsonObject root) throws FormzException {
        if(blockbench) CubeModelLoader.blockbench(root); else CubeModelLoader.javaJson(root);
        var triangles=new ArrayList<Mesh.Triangle>();var ids=new ArrayList<Integer>();var a=elements(root);
        for(int i:cubes(root)) {
            JsonObject single=new JsonObject();JsonArray one=new JsonArray();one.add(a.get(i).deepCopy());single.add("elements",one);
            if(blockbench)single.add("resolution",root.get("resolution").deepCopy());
            Mesh part=blockbench?CubeModelLoader.blockbench(single):CubeModelLoader.javaJson(single);
            triangles.addAll(part.triangles());for(int j=0;j<part.triangles().size();j++)ids.add(i);
        }
        return new Scene(new Mesh(triangles,List.of()),ids.stream().mapToInt(Integer::intValue).toArray());
    }
    /** Convert supported Blockbench cubes to the Java model format used by Minecraft. */
    public static JsonObject toJava(JsonObject root) throws FormzException {
        CubeModelLoader.blockbench(root); // also validates group transforms
        JsonObject resolution=Json.object(root,"resolution");
        double w=Json.number(resolution,"width",16,1,8192),h=Json.number(resolution,"height",16,1,8192);
        JsonObject result=new JsonObject();JsonArray out=new JsonArray();
        for(var entry:Json.array(root,"elements")) {
            JsonObject source=entry.getAsJsonObject();
            if(!Json.string(source,"type","cube").equals("cube"))throw new FormzException("Only cubes can be exported to Java models");
            JsonObject e=new JsonObject();e.add("from",source.get("from").deepCopy());e.add("to",source.get("to").deepCopy());
            if(source.has("rotation")) {
                double[] r=Json.vector(source.get("rotation"),3,"rotation");int axis=-1;
                for(int i=0;i<3;i++)if(r[i]!=0){if(axis>=0)throw new FormzException("Java models support one rotation axis per cube");axis=i;}
                if(axis>=0) {JsonObject rotation=new JsonObject();rotation.addProperty("axis","xyz".substring(axis,axis+1));
                    rotation.addProperty("angle",r[axis]);rotation.add("origin",source.has("origin")?source.get("origin").deepCopy():vector(0,0,0));e.add("rotation",rotation);}
            }
            JsonObject faces=new JsonObject();
            for(var f:Json.object(source,"faces").entrySet()) {
                JsonObject face=f.getValue().getAsJsonObject().deepCopy();
                if(face.has("texture") && face.get("texture").isJsonNull())continue;
                if(face.has("uv")) {double[] uv=Json.vector(face.get("uv"),4,"uv");
                    face.add("uv",vector(uv[0]*16/w,uv[1]*16/h,uv[2]*16/w,uv[3]*16/h));}
                face.addProperty("texture","#0");faces.add(f.getKey(),face);
            }
            e.add("faces",faces);out.add(e);
        }
        result.add("elements",out);return result;
    }
}
