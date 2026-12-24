package dev.formz.core;

import dev.formz.core.content.StructureSize;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.studio.ProjectHistory;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import org.junit.Test;
import static org.junit.Assert.*;

public class PreviewTest {
    @Test public void projectionAndPlaneAgree() {
        var view=PreviewRenderer.view(240,180,new double[]{0,0,0,3,2,4},
                new PreviewRenderer.Camera(47,32,1.4,12,-7));
        var screen=view.project(1.25,.75,2.5);
        var point=view.onPlane(screen.x(),screen.y(),.75);
        assertEquals(1.25,point.x(),1e-8);
        assertEquals(2.5,point.z(),1e-8);
    }
    @Test public void rendersTextureAndHonorsTransparency() {
        var view=PreviewRenderer.view(120,120,new double[]{0,0,0,1,1,1},
                new PreviewRenderer.Camera(35,25,1,0,0));
        var renderer=new PreviewRenderer(120,120);
        var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<2;y++) for(int x=0;x<2;x++) image.setRGB(x,y,0xFFFF0000);
        renderer.render(view,PreviewRenderer.cube(false),image,StructureSize.SINGLE);
        int count=0;
        for(int pixel:renderer.pixels()) if(pixel!=0) {count++; assertEquals(0,pixel&0xFFFF);}
        assertTrue(count>100);
        for(int y=0;y<2;y++) for(int x=0;x<2;x++) image.setRGB(x,y,0);
        renderer.render(view,PreviewRenderer.cube(false),image,StructureSize.SINGLE);
        for(int pixel:renderer.pixels()) assertEquals(0,pixel);
    }
    @Test public void dragIsOneUndoStep() {
        var history=new ProjectHistory(new JsonObject());
        history.beginGesture();
        for(int i=0;i<10;i++) {
            var next=history.current();next.addProperty("x",i);history.updateGesture(next);
        }
        history.endGesture();history.undo();
        assertTrue(history.current().entrySet().isEmpty()); assertFalse(history.canUndo());
        history.redo();assertEquals(9,history.current().get("x").getAsInt());
    }
}
