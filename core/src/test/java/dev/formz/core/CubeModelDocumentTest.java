package dev.formz.core;

import com.google.gson.*;
import dev.formz.core.model.CubeModelDocument;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.content.StructureSize;
import org.junit.Test;
import static org.junit.Assert.*;

public class CubeModelDocumentTest {
    @Test public void pivotSurvivesMoveAndRotation() throws Exception {
        var doc=new CubeModelDocument(false);var root=CubeModelDocument.starter();
        doc.pivot(root,0,new double[]{2,3,4});
        doc.transform(root,0,new CubeModelDocument.Transform(new double[]{8,0,0},new double[]{16,16,16},new double[]{0,45,0}));
        assertArrayEquals(new double[]{10,3,4},doc.pivot(root,0),0);
        doc.pivot(root,0,new double[]{1,2,3});
        assertArrayEquals(new double[]{1,2,3},doc.pivot(root,0),0);
    }
    @Test public void touchingCubesRemainIndependentlySelectableAndEditable() throws Exception {
        var doc=new CubeModelDocument(false);var root=CubeModelDocument.starter();
        int second=doc.duplicate(root,0);
        doc.transform(root,second,new CubeModelDocument.Transform(new double[]{16,0,0},new double[]{8,16,16},new double[]{0,0,0}));
        assertEquals(0,doc.transform(root,0).position()[0],0);
        assertEquals(16,doc.transform(root,second).position()[0],0);
        var scene=doc.scene(root);assertEquals(24,scene.elementIds().length);
        assertEquals(0,scene.elementIds()[0]);assertEquals(second,scene.elementIds()[12]);
        var view=PreviewRenderer.view(180,140,scene.mesh().bounds(),new PreviewRenderer.Camera(35,25,1,0,0));
        var renderer=new PreviewRenderer(180,140);
        renderer.render(view,scene.mesh(),null,StructureSize.SINGLE,scene.elementIds(),second,true);
        boolean first=false,other=false,background=false;
        for(int y=0;y<140;y++)for(int x=0;x<180;x++) {
            int id=renderer.pick(x,y);first|=id==0;other|=id==second;
            background|=id<0 && (renderer.pixels()[y*180+x]>>>24)==255;
        }
        assertTrue(first);assertTrue(other);assertTrue(background);
        doc.remove(root,second);assertEquals(1,doc.cubes(root).size());
    }
    @Test public void blockbenchCubesExportWithNormalizedUv() throws Exception {
        JsonObject bb=CubeModelDocument.starter();JsonObject cube=bb.getAsJsonArray("elements").get(0).getAsJsonObject();
        cube.addProperty("type","cube");
        JsonObject resolution=new JsonObject();resolution.addProperty("width",32);resolution.addProperty("height",32);bb.add("resolution",resolution);
        var out=CubeModelDocument.toJava(bb);
        var uv=out.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").getAsJsonObject("north").getAsJsonArray("uv");
        assertEquals(8,uv.get(2).getAsDouble(),0);
        assertEquals(12,new CubeModelDocument(false).scene(out).mesh().triangles().size());
    }
    @Test public void rejectsMultiAxisJavaRotationWithoutChangingDocument() throws Exception {
        var doc=new CubeModelDocument(false);var root=CubeModelDocument.starter();var before=root.deepCopy();
        try {doc.transform(root,0,new CubeModelDocument.Transform(new double[]{0,0,0},new double[]{16,16,16},new double[]{10,20,0}));fail();}
        catch(FormzException expected){assertEquals(before,root);}
    }
    @Test public void readsEmbeddedBlockbenchTexture() throws Exception {
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(1,1,0xFF12AB34);var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",bytes);
        var root=new JsonObject();var textures=new JsonArray();var texture=new JsonObject();
        texture.addProperty("source","data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()));
        textures.add(texture);root.add("textures",textures);
        assertEquals(0xFF12AB34,dev.formz.core.model.EmbeddedTexture.read(root).getRGB(1,1));
    }
}
