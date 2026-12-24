package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.studio.DraftStore;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.ProjectStore;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Entry point for independent local pack workspaces. */
public final class StudioScreen extends Screen {
    final PackWorkspaceStore packs=new PackWorkspaceStore(FormzContent.packDirectory());
    private boolean recent;
    private int page;
    private String query="",builtQuery="",message="";
    private EditBox search;
    StudioScreen(boolean recent) {super(Component.literal("FormZ Packs"));this.recent=recent;}
    public StudioScreen() {this(true);}
    private int x(){return Math.max(8,(width-480)/2);}
    private int w(){return Math.min(480,width-16);}
    private void btn(String label,int x,int y,int w,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(x,y,w,20).build());
    }
    private void refresh(){clearWidgets();init();}
    void open(String id) {
        try {packs.opened(id);minecraft.gui.setScreen(new PackWorkspaceScreen(this,packs,id));}
        catch(FormzException e){message=e.getMessage();refresh();}
    }
    @Override protected void init() {
        if(recent && packs.recent().isEmpty()) recent=false;
        int x=x(),w=w(),third=(w-8)/3;
        btn("Create New Pack",x,28,third,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,null)));
        btn("Open Existing",x+third+4,28,third,()->{
            var folder=StudioFiles.chooseFolder(); if(folder==null)return;
            try {open(packs.openFolder(folder).id());} catch(FormzException e){message=e.getMessage();refresh();}
        });
        btn("Import Pack",x+2*(third+4),28,third,()->{
            var file=StudioFiles.choose(false,null); if(file==null)return;
            try {open(packs.install(file).id());} catch(FormzException e){message=e.getMessage();refresh();}
        });
        btn("Recent Packs",x,56,(w-4)/2,()->{recent=true;page=0;refresh();});
        btn("Pack Library",x+(w-4)/2+4,56,(w-4)/2,()->{recent=false;page=0;refresh();});
        builtQuery=query;
        search=new EditBox(font,x,82,w,20,Component.literal("Search packs"));
        search.setHint(Component.literal("Search packs"));search.setValue(query);
        search.setResponder(s->{query=s;page=0;});addRenderableWidget(search);
        List<PackWorkspaceStore.Pack> list=new ArrayList<>();
        try {
            list.addAll(packs.list());
            if(recent) {
                var ids=packs.recent();
                list.removeIf(p->!ids.contains(p.id()));
                list.sort(Comparator.comparingInt(p->ids.indexOf(p.id())));
            }
            list.removeIf(p->!(p.metadata().name()+" "+p.id()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)));
        } catch(FormzException e){message=e.getMessage();}
        int rows=Math.max(1,Math.min(9,(height-174)/24));
        page=Math.min(page,Math.max(0,(list.size()-1)/rows));
        for(int i=0;i<rows && page*rows+i<list.size();i++) {
            var p=list.get(page*rows+i);
            btn(p.metadata().name()+"  ·  "+p.id(),x,108+i*24,w,()->open(p.id()));
        }
        btn("<",x,height-48,32,()->{page=Math.max(0,page-1);refresh();});
        btn(">",x+36,height-48,32,()->{page++;refresh();});
        btn("Reload Runtime",x+72,height-48,104,()->{
            if(minecraft.level!=null && !minecraft.hasSingleplayerServer()){message="Reload requires singleplayer.";return;}
            try {var r=FormzContent.reload();minecraft.reloadResourcePacks();message="Loaded "+r.entries()+" entries, "+r.errors()+" errors.";}
            catch(FormzException e){message=e.getMessage();}
        });
        var drafts=new DraftStore(FormzContent.packDirectory());
        if(drafts.exists()) btn("Recover Draft",x+180,height-48,100,()->{
            try {
                var d=drafts.read();String id=Json.string(d,"namespace");
                var parent=new PackWorkspaceScreen(this,packs,id);
                var original=packs.content(id).stream().filter(p->p.key().equals(d.has("original") && !d.get("original").isJsonNull()?d.get("original").getAsString():"")).findFirst().orElse(null);
                minecraft.gui.setScreen(new StudioEditor(parent,packs.projects(),ProjectStore.Kind.valueOf(Json.string(d,"kind")),original,false,d));
            } catch(Exception e){message="Cannot recover: "+e.getMessage();}
        });
        btn("Back",x+w-60,height-48,60,this::onClose);
    }
    @Override public void tick() {
        if(!query.equals(builtQuery)) {
            boolean focus=search!=null && search.isFocused();
            refresh();
            if(focus) {setFocused(search);search.setFocused(true);search.setCursorPosition(query.length());}
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,"FormZ Packs",x(),10,0xFFE8F0EA,false);
        g.text(font,recent?"Recently opened · Select a pack to continue":"Pack Library · All local packs",x(),height-72,0xFFB9C8C1,false);
        g.text(font,font.plainSubstrByWidth(message,w()),x(),height-20,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(new FormzScreen());}
    @Override public boolean isPauseScreen(){return false;}
}
