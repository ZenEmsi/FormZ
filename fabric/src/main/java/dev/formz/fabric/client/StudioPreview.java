package dev.formz.fabric.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.formz.core.content.StructureSize;
import dev.formz.core.model.Mesh;
import dev.formz.core.studio.PreviewRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import java.awt.image.BufferedImage;
import java.util.UUID;

/** Owns the GPU texture for one editor and uploads only when the scene changes. */
final class StudioPreview implements AutoCloseable {
    private final Identifier id=Identifier.fromNamespaceAndPath("formz","studio_preview/"+UUID.randomUUID());
    private DynamicTexture texture;
    private PreviewRenderer renderer;
    private String revision="";
    private int rw,rh;
    private PreviewRenderer.View view;
    void draw(GuiGraphicsExtractor g,int x,int y,int width,int height,double[] bounds,
              PreviewRenderer.Camera camera,Mesh mesh,BufferedImage image,StructureSize size,String key) {
        if(width<8 || height<8 || mesh==null) return;
        double ratio=Math.min(1,512.0/Math.max(width,height));
        int w=Math.max(1,(int)(width*ratio)), h=Math.max(1,(int)(height*ratio));
        if(texture==null || rw!=w || rh!=h) {
            close();
            rw=w; rh=h;
            texture=new DynamicTexture("FormZ Studio preview",w,h,false);
            Minecraft.getInstance().getTextureManager().register(id,texture);
            renderer=new PreviewRenderer(w,h);
        }
        view=PreviewRenderer.view(width,height,bounds,camera);
        String next=key+"|"+camera+"|"+w+"x"+h+"|"+size+"|"+java.util.Arrays.toString(bounds);
        if(!next.equals(revision)) {
            var scaled=new PreviewRenderer.Camera(camera.yaw(),camera.pitch(),camera.zoom(),camera.panX()*ratio,camera.panY()*ratio);
            renderer.render(PreviewRenderer.view(w,h,bounds,scaled),mesh,image,size);
            int[] pixels=renderer.pixels();
            NativeImage nativeImage=texture.getPixels();
            for(int py=0;py<h;py++) for(int px=0;px<w;px++) {
                int c=pixels[py*w+px];
                nativeImage.setPixelABGR(px,py,(c&0xFF00FF00)|((c>>16)&255)|((c&255)<<16));
            }
            texture.upload();
            revision=next;
        }
        // GuiGraphicsExtractor takes u0, u1, v0, v1.
        g.blit(id,x,y,width,height,0,1,0,1);
    }
    PreviewRenderer.View view() { return view; }
    @Override public void close() {
        if(texture!=null) Minecraft.getInstance().getTextureManager().release(id);
        texture=null; renderer=null; view=null; revision="";
    }
}
