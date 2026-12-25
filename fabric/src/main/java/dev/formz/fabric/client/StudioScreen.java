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
import net.minecraft.world.item.ItemStack;

import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.*;

/** Compact, centered pack gallery for FormZ Studio. */
public final class StudioScreen extends Screen {
    static final int W=320,H=230;
    private static final int PANEL=0xFFC6C6C6,SLOT=0xFF8B8B8B,WHITE=0xFFFFFFFF,TEXT=0xFF3F3F3F;
    final PackWorkspaceStore packs=new PackWorkspaceStore(FormzContent.packDirectory());
    private record Stats(int items,int blocks,int furniture,BufferedImage icon,FormzContent.Entry preview) {}
    private record Card(PackWorkspaceStore.Pack pack,String action) {}
    private final Map<String,Stats> stats=new HashMap<>();
    private List<PackWorkspaceStore.Pack> list=List.of(),visible=List.of();
    private String selected="",active="",query="",builtQuery="",message="";
    private boolean recent,choosing,armed,more,dragging;
    private int scroll,dragOffset;
    private EditBox search;
    StudioScreen(boolean recent){super(Component.literal("FormZ Studio"));this.recent=recent;}
    public StudioScreen(){this(false);}
    private int x(){return Math.max(0,(width-W)/2);}
    private int y(){return Math.max(0,(height-H)/2);}
    private void btn(String label,int bx,int by,int bw,int bh,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(bx,by,bw,bh).build());
    }
    private void refresh(){clearWidgets();init();}
    private PackWorkspaceStore.Pack selectedPack() { return list.stream().filter(p->p.id().equals(selected)).findFirst().orElse(null); }
    void open(String id) {
        try {
            var errors=packs.validate(id);
            if(!errors.isEmpty()) throw new FormzException("Invalid pack: "+errors.getFirst());
            packs.opened(id);active=selected=id;choosing=false;armed=false;more=false;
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
                    if(java.nio.file.Files.isRegularFile(path) && java.nio.file.Files.size(path)<=32L*1024*1024) icon=ImageIO.read(path.toFile());
                } catch(Exception ignored) {}
                FormzContent.Entry preview=FormzContent.entries().stream().filter(e->e.packId().equals(p.id()))
                        .sorted(Comparator.comparingInt(e->e.kind()==FormzContent.Kind.FURNITURE?0:1)).findFirst().orElse(null);
                stats.put(p.id(),new Stats((int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.ITEM).count(),
                        (int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.BLOCK).count(),
                        (int)entries.stream().filter(c->c.kind()==ProjectStore.Kind.FURNITURE).count(),icon,preview));
            }
        } catch(FormzException e){list=List.of();message=e.getMessage();}
    }
    private void filter() {
        var result=new ArrayList<>(list);
        if(recent && !choosing) {var ids=packs.recent();result.removeIf(p->!ids.contains(p.id()));result.sort(Comparator.comparingInt(p->ids.indexOf(p.id())));}
        result.removeIf(p->!(p.metadata().name()+" "+p.id()).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)));
        visible=List.copyOf(result);
        int total=(visible.size()+2)/3+1;
        scroll=Math.max(0,Math.min(scroll,Math.max(0,total-2)));
    }
    private int totalRows(){return (visible.size()+2)/3+1;}
    private void chooseFolder() {
        StudioFiles.folder(this,"Browse Pack Folder",folder->{try{open(packs.openFolder(folder).id());}catch(FormzException e){message=e.getMessage();}});
    }
    private void export() {
        if(selectedPack()==null)return;String id=selected;
        StudioFiles.save(this,"Export Pack",id+".formz",file->{try{packs.export(id,file);message="Pack exported.";}catch(FormzException e){message=e.getMessage();}},".formz",".zip");
    }
    private void duplicate() {
        if(selectedPack()==null)return;String original=selected;
        minecraft.gui.setScreen(new WorkspacePrompt(this,"Duplicate pack — new ID",PackWorkspaceStore.suggestedId(original+"_copy"),id->{
            var copy=packs.duplicate(original,id);selected=copy.id();message="Pack duplicated.";armed=false;refresh();
        }));
    }
    private void delete() {
        if(selectedPack()==null)return;
        if(!armed){armed=true;message="Confirm to move this pack to .studio-trash.";refresh();return;}
        try{packs.trash(selected);if(active.equals(selected))active="";selected="";message="Pack moved to .studio-trash.";}
        catch(FormzException e){message=e.getMessage();}
        armed=false;more=false;refresh();
    }
    private void newPack(){minecraft.gui.setScreen(new PackSettingsScreen(this,packs,null));}
    private void importPack(){StudioFiles.open(this,"Import Pack",file->minecraft.gui.setScreen(new PackImportScreen(this,packs,file)),".formz",".zip");}
    @Override protected void init() {
        scan();filter();int x=x(),y=y();
        btn("×",x+264,y+6,48,16,this::onClose);
        btn("Open Folder",x+8,y+208,70,16,this::chooseFolder);
        builtQuery=query;search=new EditBox(font,x+82,y+6,176,16,Component.literal("Search packs"));
        search.setHint(Component.literal("Search packs"));search.setValue(query);search.setResponder(s->{query=s;scroll=0;});addRenderableWidget(search);
        int rows=totalRows();
        for(int row=0;row<2 && row+scroll<rows;row++) for(int col=0;col<3;col++) {
            int index=(row+scroll)*3+col,bx=x+8+col*100,by=y+28+row*74;
            if(index<visible.size()) addRenderableWidget(new GalleryCard(bx,by,visible.get(index)));
            else if(index==visible.size()) addRenderableWidget(new GalleryAction(bx,by,"Create New Pack",this::newPack));
            else if(index==visible.size()+1) addRenderableWidget(new GalleryAction(bx,by,"Import Pack",this::importPack));
        }
        if(rows>2) { /* scrollbar is handled directly in mouse events */ }
        if(!selected.isEmpty()) {
            int by=y+178;
            if(more) {
                btn("Export",x+152,by,72,20,this::export);
                btn(armed?"Confirm Delete":"Delete",x+228,by,84,20,this::delete);
                btn("Back",x+8,by,64,20,()->{more=false;refresh();});
            } else {
                btn("Open",x+8,by,92,20,()->open(selected));
                btn("Edit",x+104,by,62,20,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,selected)));
                btn("Duplicate",x+170,by,84,20,this::duplicate);
                btn("…",x+258,by,54,20,()->{more=true;refresh();});
            }
        }
        var drafts=new DraftStore(FormzContent.packDirectory());
        if(drafts.exists()) btn("Recover",x+82,y+208,64,16,()->{
            try {var d=drafts.read();String id=Json.string(d,"namespace");var parent=new PackWorkspaceScreen(this,packs,id);
                var original=packs.content(id).stream().filter(p->p.key().equals(d.has("original")&&!d.get("original").isJsonNull()?d.get("original").getAsString():"")).findFirst().orElse(null);
                minecraft.gui.setScreen(new StudioEditor(parent,packs.projects(),ProjectStore.Kind.valueOf(Json.string(d,"kind")),original,false,d));
            } catch(Exception e){message="Cannot recover: "+e.getMessage();}
        });
    }
    private final class GalleryCard extends Button {
        private final PackWorkspaceStore.Pack pack;
        GalleryCard(int x,int y,PackWorkspaceStore.Pack p) {
            super(x,y,96,70,Component.literal(p.metadata().name()),b->{
                if(selected.equals(p.id())) {open(p.id());return;}
                selected=p.id();armed=false;more=false;StudioScreen.this.message="";refresh();
            },DEFAULT_NARRATION);pack=p;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            int color=selected.equals(pack.id())?0xFFFFD477:isHoveredOrFocused()?0xFF555555:0xFF000000;
            box(g,getX(),getY(),96,70,color);g.fill(getX()+2,getY()+2,getX()+94,getY()+43,0xFF464B52);
            Stats s=stats.get(pack.id());
            if(s!=null && s.preview()!=null && s.preview().item()!=null) g.item(new ItemStack(s.preview().item()),getX()+38,getY()+13);
            else if(s!=null && s.icon()!=null) image(g,s.icon(),getX()+36,getY()+7,24);
            else g.text(font,"FZ",getX()+37,getY()+20,0xFFFFFFFF,false);
            String fullName=pack.metadata().name(),name=ellipsis(fullName,90);
            g.text(font,name,getX()+3,getY()+47,0xFFFFFFFF,false);
            if(font.width(fullName)>90&&mx>=getX()&&mx<getRight()&&my>=getY()&&my<getBottom())g.setTooltipForNextFrame(font,Component.literal(fullName),mx,my);
            int count=s==null?0:s.items()+s.blocks()+s.furniture();
            g.text(font,count+" items",getX()+3,getY()+58,0xFFE5E5E5,false);
        }
    }
    private final class GalleryAction extends Button {
        private final String label;
        GalleryAction(int x,int y,String label,Runnable action){super(x,y,96,70,Component.literal(label),b->action.run(),DEFAULT_NARRATION);this.label=label;}
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta){
            g.fill(getX(),getY(),getRight(),getBottom(),isHoveredOrFocused()?0xFF707070:0xFF999999);
            g.fill(getX()+2,getY()+2,getRight()-2,getBottom()-2,0xFFB7B7B7);
            String symbol=label.startsWith("Create")?"+":"↓";
            g.text(font,symbol,getX()+40,getY()+13,0xFF555555,false);
            String text=font.plainSubstrByWidth(label,88);g.text(font,text,getX()+(96-font.width(text))/2,getY()+48,0xFF404040,false);
        }
    }
    private static void image(GuiGraphicsExtractor g,BufferedImage source,int x,int y,int size) {
        for(int py=0;py<size;py++)for(int px=0;px<size;px++)g.fill(x+px,y+py,x+px+1,y+py+1,source.getRGB(px*source.getWidth()/size,py*source.getHeight()/size));
    }
    private String ellipsis(String text,int maxWidth){if(font.width(text)<=maxWidth)return text;String value=text;while(!value.isEmpty()&&font.width(value+"…")>maxWidth)value=value.substring(0,value.length()-1);return value+"…";}
    private static void box(GuiGraphicsExtractor g,int x,int y,int w,int h,int edge) {
        g.fill(x,y,x+w,y+h,edge);g.fill(x+2,y+2,x+w-2,y+h-2,0xFF8B8B8B);
    }
    @Override public void tick(){if(!query.equals(builtQuery)){boolean focus=search!=null&&search.isFocused();refresh();if(focus){setFocused(search);search.setFocused(true);search.setCursorPosition(query.length());}}}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        int x=x(),y=y();panel(g,x,y,W,H);g.text(font,"FormZ Studio",x+8,y+8, TEXT,false);
        int rows=totalRows();if(rows>2){int sy=y+28,sh=144,thumb=Math.max(20,sh*2/rows),ty=sy+(sh-thumb)*scroll/(rows-2);g.fill(x+308,sy,x+314,sy+sh,0xFF555555);g.fill(x+308,ty,x+314,ty+thumb,0xFFC7C7C7);}
        if(!message.isBlank()) g.text(font,font.plainSubstrByWidth(message,158),x+150,y+218,0xFF704500,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent e,boolean doubleClick) {
        if(e.x()>=x()+308 && e.x()<x()+314 && e.y()>=y()+28 && e.y()<y()+172 && totalRows()>2){dragging=true;dragOffset=0;return true;}
        return super.mouseClicked(e,doubleClick);
    }
    @Override public boolean mouseDragged(net.minecraft.client.input.MouseButtonEvent e,double dx,double dy) {
        if(dragging){int max=Math.max(0,totalRows()-2),next=Math.max(0,Math.min(max,(int)((e.y()-y()-28)*max/124.0)));if(next!=scroll){scroll=next;refresh();}return true;}
        return super.mouseDragged(e,dx,dy);
    }
    @Override public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent e){dragging=false;return super.mouseReleased(e);}
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy){int max=Math.max(0,totalRows()-2),next=Math.max(0,Math.min(max,scroll+(sy>0?-1:1)));if(next!=scroll){scroll=next;refresh();}return true;}
    @Override public void onClose(){minecraft.gui.setScreen(new FormzScreen());}
    @Override public boolean isPauseScreen(){return false;}
    private static void panel(GuiGraphicsExtractor g,int x,int y,int w,int h){g.fill(x,y,x+w,y+h,0xFF000000);g.fill(x+1,y+1,x+w-1,y+h-1,PANEL);g.fill(x+1,y+1,x+w-2,y+3,0xFFFFFFFF);g.fill(x+1,y+1,x+3,y+h-2,0xFFFFFFFF);g.fill(x+2,y+h-3,x+w-1,y+h-1,0xFF555555);g.fill(x+w-3,y+2,x+w-1,y+h-1,0xFF555555);}
}
