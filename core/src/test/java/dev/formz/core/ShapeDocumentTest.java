package dev.formz.core;

import com.google.gson.JsonObject;
import dev.formz.core.content.StructureSize;
import dev.formz.core.content.CollisionPreset;
import dev.formz.core.content.CollisionDetection;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.studio.ShapeDocument;
import dev.formz.core.studio.TransformGizmo;
import dev.formz.core.studio.PreviewRenderer;
import org.junit.Test;
import static org.junit.Assert.*;

public class ShapeDocumentTest {
    @Test public void legacyShapesAndSeatsArePreserved() throws Exception {
        JsonObject root=new JsonObject();
        var collisions=new com.google.gson.JsonArray();collisions.add(ShapeDocument.vector(0,0,0,1,.5,1));
        root.add("collision",collisions);root.add("hitbox",ShapeDocument.vector(0,0,0,1,1,1));
        var sit=new JsonObject();sit.addProperty("enabled",true);sit.add("position",ShapeDocument.vector(.5,.5,.5));
        sit.addProperty("rotation",90);root.add("sitting",sit);
        ShapeDocument.prepareBoxes(root);ShapeDocument.prepareSeats(root);
        assertEquals(2,root.getAsJsonArray("hitboxes").size());
        var p=sit.getAsJsonArray("points").get(0).getAsJsonObject();
        assertEquals(90,p.get("rotation").getAsDouble(),0);
        p.add("interaction_box",ShapeDocument.vector(.25,.25,.25,.75,.75,.75));
        ShapeDocument.setSeat(p,new double[]{.75,.5,.5},45,StructureSize.SINGLE);
        assertEquals(.5,p.getAsJsonArray("interaction_box").get(0).getAsDouble(),0);
        assertEquals(1,ShapeDocument.addSeat(root,StructureSize.SINGLE));
        ShapeDocument.makeDefault(sit.getAsJsonArray("points"),1);
        assertFalse(p.get("default").getAsBoolean());
    }
    @Test public void rejectsInvalidRotatedBoxesWithoutChangingThem() throws Exception {
        JsonObject root=new JsonObject();ShapeDocument.prepareBoxes(root);
        var b=root.getAsJsonArray("hitboxes").get(0).getAsJsonObject();
        var before=b.deepCopy();
        try {ShapeDocument.setBox(b,new double[]{0,0,0,1,1,1,45});fail();}
        catch(FormzException expected){assertEquals(before,b);}
        ShapeDocument.setBox(b,new double[]{.25,.25,.25,.5,.5,.5,45});
        assertEquals(45,ShapeDocument.boxTransform(b)[6],0);
    }
    @Test public void gizmoFollowsProjectedAxesAcrossCameraAngles() {
        for(int yaw:new int[]{0,35,90,140,220,315}) {
            var view=PreviewRenderer.view(240,180,new double[]{0,0,0,1,1,1},
                    new PreviewRenderer.Camera(yaw,25,1,0,0));
            var giz=new TransformGizmo(view,.5,.5,.5,40);
            for(int axis=0;axis<3;axis++) {
                var c=giz.center();var end=giz.axis(axis);
                double delta=giz.move(axis,end.x()-c.x(),end.y()-c.y());
                assertEquals(40/view.scale(),delta,1e-8);
                var a=giz.ring(axis,0);var b=giz.ring(axis,Math.PI/2);
                double det=(a.x()-c.x())*(b.y()-c.y())-(a.y()-c.y())*(b.x()-c.x());
                if(Math.abs(det)>1e-5)assertEquals(90,giz.rotation(axis,a.x(),a.y(),b.x(),b.y()),1e-6);
            }
        }
    }
    @Test public void collisionManagerKeepsIndependentNamedBoxesInOneBlockDocument() throws Exception {
        JsonObject root=new JsonObject();root.add("collision",new com.google.gson.JsonArray());
        StructureSize size=new StructureSize(3,2,3);
        ShapeDocument.prepareCollisions(root,size);
        assertEquals(0,root.getAsJsonArray("collisions").size());
        for(int i=0;i<10;i++)ShapeDocument.addCollision(root,size);
        assertEquals(10,root.getAsJsonArray("collisions").size());
        var first=root.getAsJsonArray("collisions").get(0).getAsJsonObject();
        ShapeDocument.setCollision(first,new double[]{2,.5,1,1,.25,1,0},size,size.height());
        assertEquals(3,first.getAsJsonArray("box").get(3).getAsDouble(),0);
        int copy=ShapeDocument.duplicateCollision(root,0);
        assertEquals(11,root.getAsJsonArray("collisions").size());
        var duplicate=root.getAsJsonArray("collisions").get(copy).getAsJsonObject();
        assertNotEquals(first.get("id").getAsString(),duplicate.get("id").getAsString());
        root.getAsJsonArray("collisions").remove(copy);
        assertEquals(10,root.getAsJsonArray("collisions").size());
        assertEquals(2,root.getAsJsonArray("collisions").get(0).getAsJsonObject().getAsJsonArray("box").get(0).getAsDouble(),0);
    }
    @Test public void beginnerCollisionPresetsKeepIndependentShapesAndSeatMetadata() throws Exception {
        JsonObject root=new JsonObject();root.add("collisions",new com.google.gson.JsonArray());
        ShapeDocument.prepareCollisions(root,StructureSize.SINGLE);
        int i=ShapeDocument.addCollision(root,StructureSize.SINGLE);
        var collision=root.getAsJsonArray("collisions").get(i).getAsJsonObject();
        ShapeDocument.setCollisionPreset(collision,CollisionPreset.STAIR,2);
        collision.addProperty("can_sit_on_here",true);collision.addProperty("sit_height",.2);
        collision.addProperty("lock_body",false);
        assertEquals(2,CollisionPreset.STAIR.boxes(2).size());
        assertEquals(.5,CollisionPreset.STAIR.boxes(2).get(0).minY(),0);
        assertEquals(.5,CollisionPreset.SLAB.boxes(1).get(0).maxY(),0);
        assertFalse(collision.has("position"));
        assertEquals(1,collision.getAsJsonArray("grid_size").get(0).getAsInt());
        assertEquals("STAIR",collision.get("preset").getAsString());
        assertTrue(collision.get("can_sit_on_here").getAsBoolean());
        assertEquals(.2,collision.get("sit_height").getAsDouble(),0);
        assertFalse(collision.get("lock_body").getAsBoolean());
    }
    @Test public void parsedPresetCollisionCreatesWorkingCenteredSeat() throws Exception {
        JsonObject root=new JsonObject();root.addProperty("id","seat_block");root.addProperty("name","Seat block");
        root.addProperty("model","models/seat.json");JsonObject collision=new JsonObject();collision.addProperty("id","surface");
        root.addProperty("sound","example:custom_block_sound");
        collision.addProperty("preset","SLAB");collision.addProperty("position",2);collision.addProperty("enabled",true);
        collision.addProperty("can_sit_on_here",true);collision.addProperty("sit_height",.2);collision.addProperty("lock_body",false);
        var list=new com.google.gson.JsonArray();list.add(collision);root.add("collisions",list);
        var parsed=DefinitionParser.block(root);
        assertEquals("example:custom_block_sound",parsed.sound());
        assertEquals(1,parsed.collision().size());assertEquals(.5,parsed.collision().getFirst().minY(),0);
        assertEquals(1,parsed.collision().getFirst().maxY(),0);
        assertTrue(parsed.sitting().enabled());assertEquals(1,parsed.sitting().points().size());
        var seat=parsed.sitting().points().getFirst();assertEquals(.5,seat.position().x(),0);
        assertEquals(1.2,seat.position().y(),0);assertEquals(.5,seat.position().z(),0);
        assertFalse(seat.lockBody());
    }
    @Test public void integerCollisionGridAllowsDecimalSeatHeightAndRejectsDecimalCoordinates() throws Exception {
        JsonObject root=new JsonObject();root.addProperty("id","integer_grid");root.addProperty("name","Integer grid");
        root.addProperty("model","models/grid.json");
        JsonObject collision=new JsonObject();collision.addProperty("id","surface");collision.addProperty("preset","SLAB");
        collision.add("grid_position",vector(0,0,0));collision.add("grid_size",vector(1,1,1));
        collision.addProperty("can_sit_on_here",true);collision.addProperty("sit_height",.25);
        var list=new com.google.gson.JsonArray();list.add(collision);root.add("collisions",list);
        var parsed=DefinitionParser.block(root);
        assertEquals(.75,parsed.sitting().points().getFirst().position().y(),0);
        collision.add("grid_position",vector(0,1.2,0));
        assertThrows(FormzException.class,()->DefinitionParser.block(root));
    }
    @Test public void collisionDetectionFindsMissingDisabledInvalidBoundsAndOverlapsWithoutMutating() {
        JsonObject root=new JsonObject();root.add("collisions",new com.google.gson.JsonArray());
        var missing=CollisionDetection.analyze(root,StructureSize.SINGLE,1);
        assertEquals(CollisionDetection.Code.MISSING,missing.issues().getFirst().code());

        var list=root.getAsJsonArray("collisions");
        JsonObject first=gridCollision("first",0,0,0,2,1,1);
        JsonObject overlap=gridCollision("overlap",1,0,0,1,1,1);
        JsonObject disabled=gridCollision("disabled",0,0,0,1,1,1);disabled.addProperty("enabled",false);
        JsonObject outside=gridCollision("outside",0,0,0,2,1,1);
        outside.add("grid_position",ShapeDocument.vector(2,0,0));
        JsonObject malformed=gridCollision("fraction",0,0,0,1,1,1);
        malformed.add("grid_position",ShapeDocument.vector(.5,0,0));
        list.add(first);list.add(overlap);list.add(disabled);list.add(outside);list.add(malformed);
        String before=root.toString();
        var result=CollisionDetection.analyze(root,new StructureSize(2,1,1),1);
        assertTrue(result.issues().stream().anyMatch(i->i.code()==CollisionDetection.Code.OVERLAP));
        assertTrue(result.issues().stream().anyMatch(i->i.code()==CollisionDetection.Code.DISABLED));
        assertTrue(result.issues().stream().anyMatch(i->i.code()==CollisionDetection.Code.OUT_OF_BOUNDS));
        assertTrue(result.issues().stream().anyMatch(i->i.code()==CollisionDetection.Code.INVALID));
        assertEquals(before,root.toString());
    }
    @Test public void collisionDetectionFlagsDuplicateIdsAndBoxPresetScalesAllAxes() {
        JsonObject root=new JsonObject();var list=new com.google.gson.JsonArray();root.add("collisions",list);
        JsonObject a=gridCollision("same",1,0,1,3,2,2),b=gridCollision("same",0,0,0,1,1,1);
        list.add(a);list.add(b);
        var result=CollisionDetection.analyze(root,new StructureSize(4,2,4),2);
        assertTrue(result.issues().stream().anyMatch(i->i.code()==CollisionDetection.Code.DUPLICATE_ID));
        var boxes=ShapeDocument.collisionBoxes(a);
        assertEquals(1,boxes.size());assertEquals(4,boxes.getFirst().maxX(),0);
        assertEquals(2,boxes.getFirst().maxY(),0);assertEquals(3,boxes.getFirst().maxZ(),0);
    }
    private static JsonObject gridCollision(String id,int x,int y,int z,int sx,int sy,int sz) {
        JsonObject c=new JsonObject();c.addProperty("id",id);c.addProperty("preset","BOX");
        c.add("grid_position",ShapeDocument.vector(x,y,z));c.add("grid_size",ShapeDocument.vector(sx,sy,sz));return c;
    }
    private static com.google.gson.JsonArray vector(double x,double y,double z) {
        var result=new com.google.gson.JsonArray();result.add(x);result.add(y);result.add(z);return result;
    }
}
