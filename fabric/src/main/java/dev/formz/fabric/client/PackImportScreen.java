package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.studio.PackWorkspaceStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.Path;

/** Review an archive before installing it. Existing packs are never overwritten. */
final class PackImportScreen extends Screen {
    private final StudioScreen dashboard;
    private final PackWorkspaceStore packs;
    private final Path file;
    private PackWorkspaceStore.ImportInfo info;
    private String namespace="",message="";
    PackImportScreen(StudioScreen dashboard,PackWorkspaceStore packs,Path file) {
        super(Component.literal("Review Pack Import"));this.dashboard=dashboard;this.packs=packs;this.file=file;
        try {
            info=packs.inspectArchive(file);
            namespace=info.conflict()?info.metadata().id().substring(0,Math.min(58,info.metadata().id().length()))+"_copy":info.metadata().id();
        } catch(FormzException e){message=e.getMessage();}
    }
    private int x(){return Math.max(8,(width-420)/2);}
    private int w(){return Math.min(420,width-16);}
    private void btn(String s,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,w,20).build());
    }
    @Override protected void init() {
        int x=x(),w=w();
        boolean compact=height<230;
        int idY=compact?88:132;
        if(info!=null && info.conflict()) {
            EditBox id=new EditBox(font,x,idY,w,20,Component.literal("New namespace"));
            id.setHint(Component.literal("New namespace"));
            id.setMaxLength(64);id.setValue(namespace);id.setResponder(s->namespace=s);addRenderableWidget(id);
            btn("Open Existing",x,idY+24,w,()->dashboard.open(info.metadata().id()));
        }
        if(info!=null && info.problems().isEmpty()) btn(info.conflict()?"Import as Copy":"Import & Open",
                x,height-28,(w-4)/2,this::install);
        btn("Cancel",x+w/2+2,height-28,w/2-2,this::onClose);
    }
    private void install() {
        try {
            var p=packs.importArchive(file,info.conflict()?namespace.trim():null);
            dashboard.open(p.id());
        } catch(FormzException e){message=e.getMessage();}
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,"Review Pack Import",x(),10,0xFFE8F0EA,false);
        boolean compact=height<230;
        if(!compact)g.text(font,font.plainSubstrByWidth(file.getFileName().toString(),w()),x(),28,0xFFB9C8C1,false);
        if(info!=null) {
            var m=info.metadata();
            g.text(font,font.plainSubstrByWidth(m.name()+" ("+m.id()+")",w()),x(),compact?28:48,0xFFFFDD77,false);
            if(!compact)g.text(font,font.plainSubstrByWidth("Author: "+m.author(),w()),x(),62,0xFFB9C8C1,false);
            g.text(font,"Items "+info.items()+"  Blocks "+info.blocks()+"  Furniture "+info.furniture(),x(),compact?44:76,0xFFE8F0EA,false);
            if(!compact)g.text(font,font.plainSubstrByWidth(m.description(),w()),x(),90,0xFFB9C8C1,false);
            if(info.conflict()) {
                g.text(font,font.plainSubstrByWidth("Namespace already exists. Choose a new ID for the copy.",w()),x(),compact?66:108,0xFFFFCC77,false);
                if(!compact)g.text(font,"New namespace",x(),120,0xFFB9C8C1,false);
            }
            if(!info.problems().isEmpty()) g.text(font,font.plainSubstrByWidth("Invalid pack: "+info.problems().getFirst(),w()),x(),compact?66:186,0xFFFF7777,false);
        }
        g.text(font,font.plainSubstrByWidth(message,w()),x(),height-42,0xFFFF7777,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(dashboard);}
    @Override public boolean isPauseScreen(){return false;}
}
