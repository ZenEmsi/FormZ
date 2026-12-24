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
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.*;

/** Pack dashboard and existing-pack chooser. */
public final class StudioScreen extends Screen {
    final PackWorkspaceStore packs=new PackWorkspaceStore(FormzContent.packDirectory());
    private record Stats(int items,int blocks,int furniture,BufferedImage icon) {}
    private final Map<String,Stats> stats=new HashMap<>();
    private List<PackWorkspaceStore.Pack> list=List.of(),visible=List.of();
    private String selected="",active="",query="",builtQuery="",message="";
    private boolean recent,choosing,armed;
    private int page;
    private EditBox search;
    StudioScreen(boolean recent){super(Component.literal("FormZ Packs"));this.recent=recent;}
    public StudioScreen(){this(true);}
    private int x(){return Math.max(8,(width-620)/2);}
    private int w(){return Math.min(620,width-16);}
    private int left(){return (w()*55)/100;}
    private int rightX(){return x()+left()+8;}
    private int rightW(){return w()-left()-8;}
    private int rows(){return Math.max(1,(height-190)/46);}
    private void btn(String label,int x,int y,int w,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(x,y,w,20).build());
    }
    private void refresh(){clearWidgets();init();}
    private PackWorkspaceStore.Pack selectedPack() {
        return list.stream().filter(p->p.id().equals(selected)).findFirst().orElse(null);
    }
    void open(String id) {
        try {
            var errors=packs.validate(id);
            if(!errors.isEmpty()) throw new FormzException("Invalid pack: "+errors.getFirst());
            packs.opened(id);active=selected=id;choosing=false;armed=false;
            minecraft.gui.setScreen(new PackWorkspaceScreen(this,packs,id));
        } catch(FormzException e){message=e.getMessage();refresh();}
    }
    private void scan() {
        stats.clear();
        try {
            list=packs.list();
            var content=packs.projects().list();
            for(var p:list) {
                var entries=content.stream().filter(c->c.namespace().equals(p.id())).toList();
                BufferedImage icon=null;
                try {
                    var path=p.folder().resolve("pack.png");
                    if(java.nio.file.Files.isRegularFile(path) && java.nio.file.Files.size(path)<=32L*1024*1024)
                        icon=ImageIO.read(path.toFile());
                } catch(Exception ignored) {}
                stats.put(p.id(),new Stats((int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.ITEM).count(),
                        (int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.BLOCK).count(),
                        (int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.FURNITURE).count(),icon));
            }
        } catch(FormzException e){list=List.of();message=e.getMessage();}
    }
    private void filter() {
        var result=new ArrayList<>(list);
        if(recent && !choosing) {
            var ids=packs.recent();result.removeIf(p->!ids.contains(p.id()));
            result.sort(Comparator.comparingInt(p->ids.indexOf(p.id())));
        }
        result.removeIf(p->!(p.metadata().name()+" "+p.id()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)));
        visible=List.copyOf(result);page=Math.min(page,Math.max(0,(visible.size()-1)/rows()));
    }
    private void chooseFolder() {
        StudioFiles.folder(this,"Browse Pack Folder",folder->{
            try {open(packs.openFolder(folder).id());} catch(FormzException e){message=e.getMessage();}
        });
    }
    private void export() {
        if(selectedPack()==null)return;
        String id=selected;
        StudioFiles.save(this,"Export Pack",id+".formz",file->{
            try {packs.export(id,file);message="Pack exported.";} catch(FormzException e){message=e.getMessage();}
        },".formz",".zip");
    }
    private void duplicate() {
        if(selectedPack()==null)return;
        String original=selected;
        minecraft.gui.setScreen(new WorkspacePrompt(this,"Duplicate pack — new namespace",
                original.substring(0,Math.min(58,original.length()))+"_copy",id->{
            var copy=packs.duplicate(original,id);selected=copy.id();message="Pack duplicated.";armed=false;
        }));
    }
    private void delete() {
        if(selectedPack()==null)return;
        if(!armed){armed=true;message="Confirm to move this pack to .studio-trash.";refresh();return;}
        try {packs.trash(selected);if(active.equals(selected))active="";selected="";message="Pack moved to .studio-trash.";}
        catch(FormzException e){message=e.getMessage();}
        armed=false;refresh();
    }
    @Override protected void init() {
        scan();filter();
        int x=x(),w=w(),third=(w-8)/3;
        btn("Create New Pack",x,28,third,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,null)));
        btn(choosing?"Browse Folder":"Open Existing",x+third+4,28,third,()->{
            if(choosing) chooseFolder();
            else {choosing=true;recent=false;selected="";query="";page=0;message="Select a pack or browse for a folder.";refresh();}
        });
        btn("Import Pack",x+2*(third+4),28,third,()->{
            StudioFiles.open(this,"Browse Pack Archive",file->
                    minecraft.gui.setScreen(new PackImportScreen(this,packs,file)),".formz",".zip");
        });
        btn("Recent Packs",x,54,(w-4)/2,()->{recent=true;choosing=false;page=0;selected="";refresh();});
        btn("Pack Library",x+(w-4)/2+4,54,(w-4)/2,()->{recent=false;choosing=false;page=0;selected="";refresh();});
        builtQuery=query;
        search=new EditBox(font,x,78,w,20,Component.literal("Search packs"));
        search.setHint(Component.literal("Search packs"));search.setValue(query);
        search.setResponder(s->{query=s;page=0;});addRenderableWidget(search);
        int listY=height<240?100:104;
        for(int i=0;i<rows() && page*rows()+i<visible.size();i++) {
            var p=visible.get(page*rows()+i);
            addRenderableWidget(new PackRow(x,listY+i*46,left(),p,height<240));
        }
        int y=height<240?height-78:height-86,rx=rightX(),rw=rightW(),half=(rw-4)/2;
        btn("Open",rx,y,rw,()->{if(selectedPack()!=null)open(selected);});
        btn("Edit Settings",rx,y+22,half,()->{
            if(selectedPack()!=null) minecraft.gui.setScreen(new PackSettingsScreen(this,packs,selected));
        });
        btn("Duplicate",rx+half+4,y+22,half,this::duplicate);
        btn("Export",rx,y+44,half,this::export);
        btn(armed?"Confirm":"Delete",rx+half+4,y+44,half,this::delete);
        btn("<",x,height-30,30,()->{page=Math.max(0,page-1);refresh();});
        btn(">",x+34,height-30,30,()->{page++;refresh();});
        btn("Reload",x+68,height-30,58,()->{
            if(minecraft.level!=null && !minecraft.hasSingleplayerServer()){message="Reload requires singleplayer.";return;}
            try {var r=FormzContent.reload();minecraft.reloadResourcePacks();message="Loaded "+r.entries()+" entries, "+r.errors()+" errors.";}
            catch(FormzException e){message=e.getMessage();}
        });
        var drafts=new DraftStore(FormzContent.packDirectory());
        if(drafts.exists()) btn("Recover",x+130,4,60,()->{
            try {
                var d=drafts.read();String id=Json.string(d,"namespace");
                var parent=new PackWorkspaceScreen(this,packs,id);
                var original=packs.content(id).stream().filter(p->p.key().equals(d.has("original") && !d.get("original").isJsonNull()?d.get("original").getAsString():"")).findFirst().orElse(null);
                minecraft.gui.setScreen(new StudioEditor(parent,packs.projects(),ProjectStore.Kind.valueOf(Json.string(d,"kind")),original,false,d));
            } catch(Exception e){message="Cannot recover: "+e.getMessage();}
        });
        btn("Back",width-58,4,54,this::onClose);
    }
    private void icon(GuiGraphicsExtractor g,BufferedImage image,int x,int y,int size) {
        if(image==null){g.fill(x,y,x+size,y+size,0xFF51616B);return;}
        for(int j=0;j<size;j++) for(int i=0;i<size;i++)
            g.fill(x+i,y+j,x+i+1,y+j+1,image.getRGB(i*image.getWidth()/size,j*image.getHeight()/size));
    }
    private final class PackRow extends Button {
        private final PackWorkspaceStore.Pack pack;
        PackRow(int x,int y,int w,PackWorkspaceStore.Pack p,boolean compact) {
            super(x,y,w,compact?22:44,Component.literal(p.metadata().name()),b->{selected=p.id();armed=false;StudioScreen.this.message="";refresh();},DEFAULT_NARRATION);
            pack=p;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            boolean on=selected.equals(pack.id());
            g.fill(getX(),getY(),getRight(),getBottom(),on?0xFFFFD477:0xFF52616A);
            g.fill(getX()+1,getY()+1,getRight()-1,getBottom()-1,on?0xFF455244:isHoveredOrFocused()?0xFF394750:0xFF293138);
            Stats s=stats.get(pack.id());
            if(getHeight()<30) {
                String compact=pack.metadata().name()+"  ·  "+pack.id()+(StudioScreen.this.active.equals(pack.id())?"  Open":"");
                g.text(font,font.plainSubstrByWidth(compact,Math.max(1,getWidth()-8)),getX()+4,getY()+7,0xFFE8F0EA,false);
                return;
            }
            if(s!=null) icon(g,s.icon(),getX()+4,getY()+5,24);
            int tx=getX()+32,tw=Math.max(1,getWidth()-36);
            g.text(font,font.plainSubstrByWidth(pack.metadata().name()+(StudioScreen.this.active.equals(pack.id())?" *":""),tw),tx,getY()+3,0xFFE8F0EA,false);
            String info=pack.id()+" v"+pack.metadata().version();
            g.text(font,font.plainSubstrByWidth(info,tw),tx,getY()+13,0xFFB9C8C1,false);
            if(s!=null) g.text(font,font.plainSubstrByWidth("Items "+s.items()+"  Blocks "+s.blocks()+"  Furniture "+s.furniture(),tw),tx,getY()+23,0xFFB9C8C1,false);
            g.text(font,font.plainSubstrByWidth("Modified "+pack.modified().toString().substring(0,10),tw),tx,getY()+33,0xFFB9C8C1,false);
        }
    }
    @Override public void tick() {
        if(!query.equals(builtQuery)) {
            boolean focus=search!=null && search.isFocused();refresh();
            if(focus){setFocused(search);search.setFocused(true);search.setCursorPosition(query.length());}
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,choosing?"Open Existing Pack":"FormZ Packs",x(),10,0xFFE8F0EA,false);
        int rx=rightX(),rw=rightW();
        g.text(font,"Selected Pack",rx,104,0xFFB9C8C1,false);
        var p=selectedPack();
        if(p==null) g.text(font,"No Selection",rx,118,0xFFB9C8C1,false);
        else {
            g.text(font,font.plainSubstrByWidth(p.metadata().name(),rw),rx,118,0xFFFFDD77,false);
            g.text(font,font.plainSubstrByWidth(p.id()+" v"+p.metadata().version(),rw),rx,130,0xFFB9C8C1,false);
            g.text(font,font.plainSubstrByWidth("Modified "+p.modified().toString(),rw),rx,142,0xFFB9C8C1,false);
        }
        g.text(font,font.plainSubstrByWidth(message,w()),x(),height-9,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(new FormzScreen());}
    @Override public boolean isPauseScreen(){return false;}
}
