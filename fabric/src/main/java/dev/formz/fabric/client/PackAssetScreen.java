package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.Mesh;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.content.StructureSize;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.PreviewRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

/** Inspect and replace an asset in its owning pack. */
final class PackAssetScreen extends Screen {
    private final Screen parent;
    private final PackWorkspaceStore packs;
    private final String id,path;
    private final boolean texture;
    private final StudioPreview preview=new StudioPreview();
    private Mesh mesh;
    private BufferedImage image;
    private String message="",revision="";
    private double yaw=35,pitch=25,zoom=1,panX,panY;
    PackAssetScreen(Screen parent,PackWorkspaceStore packs,String id,String path,boolean texture) {
        super(Component.literal("Asset Editor"));this.parent=parent;this.packs=packs;this.id=id;this.path=path;this.texture=texture;
        load();
    }
    private void load() {
        mesh=null;image=null;revision=java.util.UUID.randomUUID().toString();
        try {
            var root=packs.get(id).folder();var file=SafePaths.resolve(root,path);
            packs.projects().validateAsset(id,path,texture);
            if(texture) {image=ImageIO.read(file.toFile());mesh=PreviewRenderer.cube(true);}
            else mesh=ModelLoader.load(file,root);
        } catch(Exception e){message=e.getMessage();}
    }
    private void btn(String s,int x,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,height-26,w,20).build());
    }
    @Override protected void init() {
        btn("Back",8,55,this::onClose);
        btn("Replace",67,70,()->{
            StudioFiles.open(this,"Replace Asset",source->{
                try {packs.projects().replaceAsset(id,path,source,texture);message="Asset replaced.";load();}
                catch(FormzException e){message=e.getMessage();}
            },texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});
        });
        btn("Validate",141,70,()->{
            try {packs.projects().validateAsset(id,path,texture);message="Asset is valid.";}
            catch(FormzException e){message=e.getMessage();}
        });
        btn("Reset",215,55,()->{yaw=35;pitch=25;zoom=1;panX=panY=0;});
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,id+" / "+path,8,8,0xFFE8F0EA,false);
        g.fill(8,24,width-8,height-48,0xFF293138);
        if(mesh!=null) preview.draw(g,8,24,width-16,height-72,mesh.bounds(),
                new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY),mesh,image,StructureSize.SINGLE,revision);
        g.text(font,font.plainSubstrByWidth(message,width-16),8,height-42,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent e,double dx,double dy) {
        if(e.y()>=24 && e.y()<height-48) {
            if(e.button()==1) {panX+=dx;panY+=dy;}
            else {yaw+=dx;pitch=Math.max(-85,Math.min(85,pitch+dy));}
            return true;
        }
        return super.mouseDragged(e,dx,dy);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        zoom=Math.max(.3,Math.min(3,zoom*Math.pow(1.2,sy)));return true;
    }
    @Override public void removed(){preview.close();super.removed();}
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
