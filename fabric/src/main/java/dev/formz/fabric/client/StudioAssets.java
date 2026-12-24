package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.texture.TextureInspector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Namespace-scoped asset browser and validator. */
final class StudioAssets extends Screen {
    private final ProjectStore store;
    private String namespace, selected="", message="";
    private boolean textures=true, armed;
    private int page;
    private BufferedImage image;
    private String details="";
    private List<String> files=List.of();
    StudioAssets(ProjectStore store,String namespace) {
        super(Component.literal("Studio assets")); this.store=store; this.namespace=namespace;
    }
    private void btn(String name,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(name),b->r.run()).bounds(x,y,w,20).build());
    }
    private int x(){return Math.max(8,(width-360)/2);}
    private int w(){return Math.min(360,width-16);}
    private void refresh(){clearWidgets(); init();}
    private void inspect() {
        image=null; details="";
        if(selected.isEmpty()) return;
        try {
            var root=store.packRoot(namespace); var file=SafePaths.resolve(root,selected);
            if(textures) {
                var info=TextureInspector.inspect(file);
                details=info.width()+" × "+info.height()+"  "+info.format();
                image=ImageIO.read(file.toFile());
            } else {
                var mesh=ModelLoader.load(file,root);
                details=mesh.triangles().size()+" triangles";
            }
        } catch(Exception e){ message=e.getMessage(); }
    }
    @Override protected void init() {
        int x=x(),w=w();
        EditBox ns=new EditBox(font,x,28,w-60,20,Component.literal("Namespace"));
        ns.setValue(namespace); ns.setResponder(v->{namespace=v; selected=""; image=null;}); addRenderableWidget(ns);
        btn("Scan",x+w-56,28,56,this::refresh);
        btn("Textures",x,52,72,()->{textures=true; selected=""; page=0; refresh();});
        btn("Models",x+76,52,72,()->{textures=false; selected=""; page=0; refresh();});
        try { files=store.assets(namespace,textures); }
        catch(FormzException e){files=List.of(); message=e.getMessage();}
        page=Math.min(page,Math.max(0,(files.size()-1)/4));
        for(int i=0;i<4 && page*4+i<files.size();i++) {
            String file=files.get(page*4+i);
            btn((file.equals(selected)?"> ":"")+file,x,78+i*22,w,()->{selected=file; armed=false; inspect(); refresh();});
        }
        btn("Prev",x,168,48,()->{page=Math.max(0,page-1); refresh();});
        btn("Next",x+52,168,48,()->{page++; refresh();});
        btn("Import",x+104,168,58,()->{
            boolean texture=textures;
            StudioFiles.open(this,"Import Asset",source->{
                try {selected=store.importAsset(namespace,source,texture); message="Imported "+selected; inspect();}
                catch(FormzException e){message=e.getMessage();}
            },texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});
        });
        btn("Replace",x+166,168,64,()->{
            if(selected.isEmpty())return;
            boolean texture=textures;
            StudioFiles.open(this,"Replace Asset",source->{
                try {store.replaceAsset(namespace,selected,source,texture); message="Asset replaced"; inspect();}
                catch(FormzException e){message=e.getMessage();}
            },texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});
        });
        btn(armed?"Confirm":"Remove",x+234,168,66,()->{
            if(selected.isEmpty())return;
            if(!armed){armed=true; message="Press Confirm to remove the asset."; refresh(); return;}
            try{store.removeAsset(namespace,selected); selected=""; image=null; message="Asset removed.";}
            catch(FormzException e){message=e.getMessage();} armed=false; refresh();
        });
        btn("Back",x,height-24,60,()->minecraft.gui.setScreen(new StudioScreen()));
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        int x=x(); g.text(font,textures?"Texture Manager":"Model Manager",x,8,0xFFE8F0EA,false);
        g.text(font,font.plainSubstrByWidth(details,w()),x,194,0xFFB9C8C1,false);
        if(image!=null && height>245) {
            int size=Math.min(48,height-230);
            for(int y=0;y<16;y++) for(int z=0;z<16;z++) {
                int color=image.getRGB(z*image.getWidth()/16,y*image.getHeight()/16);
                g.fill(x+z*size/16,205+y*size/16,x+(z+1)*size/16,205+(y+1)*size/16,color);
            }
        }
        g.text(font,font.plainSubstrByWidth(message,Math.max(1,w()-70)),x+66,height-18,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(new StudioScreen());}
    @Override public boolean isPauseScreen(){return false;}
}
