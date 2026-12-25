package dev.formz.fabric.client;

import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.StructureSize;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.EmbeddedTexture;
import dev.formz.core.model.Mesh;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.texture.TextureInspector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.util.*;

/** Pack summary and the shared, compact content/asset browser. */
final class PackWorkspaceScreen extends Screen {
    private enum Tab { OVERVIEW, ITEMS, BLOCKS, FURNITURE, ASSETS }
    private static final int W=320,H=220,PANEL=0xFFC6C6C6,SLOT=0xFF8B8B8B;
    private final StudioScreen dashboard;
    private final PackWorkspaceStore packs;
    private final String id;
    private final StudioPreview preview=new StudioPreview();
    private Tab tab=Tab.OVERVIEW;
    private boolean textures=true,reverse,multi,deleteArmed,dragging;
    private String query="",builtQuery="",message="",selected="",previewKey="",validation="Validation not run.";
    private int scroll,dragOffset;
    private final LinkedHashSet<String> selectedMany=new LinkedHashSet<>();
    private EditBox search;
    private PackWorkspaceStore.Pack pack;
    private List<ProjectStore.Project> content=List.of();
    private List<String> assets=List.of();
    private int assetTotal;
    private Mesh mesh;
    private BufferedImage image;
    private final double[] unit={0,0,0,1,1,1};
    PackWorkspaceScreen(StudioScreen dashboard,PackWorkspaceStore packs,String id) {
        super(Component.literal("Pack Workspace"));this.dashboard=dashboard;this.packs=packs;this.id=id;
    }
    String namespace(){return id;}
    private int x(){return Math.max(0,(width-W)/2);}
    private int y(){return Math.max(0,(height-H)/2);}
    private int mainX(){return x()+84;}
    private void btn(String label,int bx,int by,int bw,int bh,Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(bx,by,bw,bh).build());
    }
    private void refresh(){clearWidgets();init();}
    private ProjectStore.Kind kind(){return switch(tab){case ITEMS->ProjectStore.Kind.ITEM;case BLOCKS->ProjectStore.Kind.BLOCK;case FURNITURE->ProjectStore.Kind.FURNITURE;default->null;};}
    private void switchTab(Tab next){tab=next;query="";scroll=0;selected="";selectedMany.clear();multi=false;deleteArmed=false;message="";previewKey="";refresh();}
    private int rowCount(){return tab==Tab.ASSETS?assets.size():(int)content.stream().filter(p->p.kind()==kind()).count();}
    private List<String> rows(){
        var result=new ArrayList<String>();
        if(tab==Tab.ASSETS) result.addAll(assets);
        else for(var p:content)if(p.kind()==kind())result.add(p.key());
        result.removeIf(key->{
            String name=key;
            if(tab!=Tab.ASSETS){var p=content.stream().filter(c->c.key().equals(key)).findFirst().orElse(null);if(p!=null)name=p.name()+" "+p.id();}
            return !name.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
        });
        Comparator<String> order=Comparator.comparing(key->{var p=tab==Tab.ASSETS?null:project(key);return p==null?key:p.name();},String.CASE_INSENSITIVE_ORDER);
        result.sort(reverse?order.reversed():order);
        return result;
    }
    private ProjectStore.Project project(String key){return content.stream().filter(p->p.key().equals(key)).findFirst().orElse(null);}
    private void loadPack(){
        try{pack=packs.get(id);content=packs.content(id);assets=packs.projects().assets(id,textures);assetTotal=packs.projects().assets(id,true).size()+packs.projects().assets(id,false).size();}
        catch(Exception e){message=e.getMessage();content=List.of();assets=List.of();}
    }
    private void create(ProjectStore.Kind k){minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),k,null,false));}
    private void exportPack(){StudioFiles.save(this,"Export Pack",id+".formz",file->{try{packs.export(id,file);message="Pack exported.";}catch(FormzException e){message=e.getMessage();}},".formz",".zip");}
    private void savePack(){try{packs.save(id);message="Pack saved.";refresh();}catch(FormzException e){message=e.getMessage();}}
    private void validate(){try{var errors=packs.validate(id);validation=errors.isEmpty()?"Pack validation passed.":errors.getFirst();}catch(FormzException e){validation=e.getMessage();}message=validation;}
    private void openSelected(){if(tab==Tab.ASSETS){if(!selected.isEmpty())minecraft.gui.setScreen(new PackAssetScreen(this,packs,id,selected,textures));return;}var p=project(selected);if(p!=null)minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),p.kind(),p,false));}
    private void inspectSelection(){
        mesh=null;image=null;if(selected.isEmpty())return;
        try {
            var root=packs.projects().packRoot(id);
            if(tab==Tab.ASSETS) {
                var file=SafePaths.resolve(root,selected);
                if(textures){TextureInspector.inspect(file);image=ImageIO.read(file.toFile());mesh=PreviewRenderer.cube(true);}
                else mesh=ModelLoader.load(file,root);
            } else {
                var p=project(selected);if(p==null)return;JsonObject data=packs.projects().open(p);
                String model=Json.string(data,"model","");String texture=Json.string(data,"texture","");
                mesh=model.isBlank()?PreviewRenderer.cube(p.kind()==ProjectStore.Kind.ITEM):ModelLoader.load(SafePaths.resolve(root,model),root);
                if(!texture.isBlank())image=ImageIO.read(SafePaths.resolve(root,texture).toFile());
                else if(!model.isBlank())try{image=EmbeddedTexture.read(Json.readObject(SafePaths.resolve(root,model)));}catch(Exception ignored){}
            }
            previewKey=id+"/"+selected+"/"+textures+"/"+System.nanoTime();
        } catch(Exception e){message="Preview unavailable: "+e.getMessage();mesh=null;image=null;}
    }
    private void select(String key,boolean doubleClick){
        if(multi){if(!selectedMany.add(key))selectedMany.remove(key);selected=selectedMany.stream().findFirst().orElse("");}
        else {selected=key;selectedMany.clear();selectedMany.add(key);inspectSelection();}
        deleteArmed=false;message="";refresh();if(doubleClick&&!multi)openSelected();
    }
    private void importAsset(){boolean texture=textures;StudioFiles.open(this,texture?"Import Texture":"Import Model",file->{
        try{selected=packs.projects().importAsset(id,file,texture);selectedMany.clear();selectedMany.add(selected);inspectSelection();message="Imported "+selected;refresh();}
        catch(FormzException e){message=e.getMessage();}
    },texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});}
    private void rename(){if(multi||selected.isEmpty())return;String key=selected;ProjectStore.Project p=project(key);
        minecraft.gui.setScreen(new WorkspacePrompt(this,"Rename",p==null?key.substring(key.lastIndexOf('/')+1):p.name(),value->{
            if(p==null){String ext=key.substring(key.lastIndexOf('/')+1);String suffix=ext.contains(".")?ext.substring(ext.lastIndexOf('.')):"";packs.projects().transferAsset(id,key,value+suffix,textures,true);}
            else{var data=packs.projects().open(p);data.addProperty("name",value);packs.projects().save(id,p.kind(),data,p);}
            selected="";selectedMany.clear();previewKey="";message="Renamed.";refresh();
        }));}
    private void duplicate(){
        if(selectedMany.isEmpty())return;
        if(!multi&&selectedMany.size()==1){var p=project(selected);if(p!=null){minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),p.kind(),p,true));return;}}
        try {
            for(String key:List.copyOf(selectedMany)) {
                var p=project(key);
                if(p!=null){var data=packs.projects().open(p);String base=p.id()+"_copy",next=base;int suffix=2;Set<String> ids=new HashSet<>();for(var existing:content)ids.add(existing.id());while(ids.contains(next))next=base+suffix++;data.addProperty("id",next);data.addProperty("name",p.name()+" Copy");packs.projects().save(id,p.kind(),data,null);}
                else{String filename=key.substring(key.lastIndexOf('/')+1);int dot=filename.lastIndexOf('.');String stem=dot<0?filename:filename.substring(0,dot),ext=dot<0?"":filename.substring(dot);packs.projects().transferAsset(id,key,stem+"_copy"+ext,textures,false);}
            }
            message="Duplicated selected entries.";selected="";selectedMany.clear();refresh();
        } catch(FormzException e){message=e.getMessage();refresh();}
    }
    private void delete(){
        if(selectedMany.isEmpty())return;
        if(!deleteArmed){deleteArmed=true;message="Confirm deletion of selected entries.";refresh();return;}
        try{for(String key:List.copyOf(selectedMany)){if(tab==Tab.ASSETS)packs.projects().removeAsset(id,key);else{var p=project(key);if(p!=null)packs.projects().delete(p);}}message="Deleted selected entries.";selected="";selectedMany.clear();previewKey="";}
        catch(Exception e){message=e.getMessage();}
        deleteArmed=false;refresh();
    }
    @Override protected void init(){
        loadPack();int x=x(),y=y(),mx=mainX();
        btn("< Pack",x+8,y+8,44,16,()->minecraft.gui.setScreen(dashboard));
        String title=pack==null?id:pack.metadata().name();
        addRenderableWidget(Button.builder(Component.literal("Save"),b->savePack()).bounds(x+210,y+8,46,16).build());
        btn("Export",x+260,y+8,52,16,this::exportPack);
        String[] labels={"Summary","Items","Blocks","Furniture","Assets"};
        int[] counts={0,(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.ITEM).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.BLOCK).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.FURNITURE).count(),assetTotal};
        Tab[] tabs=Tab.values();for(int i=0;i<tabs.length;i++){final Tab t=tabs[i];addRenderableWidget(new TabButton(x+8,y+30+i*23,labels[i],counts[i],t));}
        btn("Settings",x+8,y+188,68,19,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,id)));
        if(tab==Tab.OVERVIEW){
            int[] vals={(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.ITEM).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.BLOCK).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.FURNITURE).count(),assets.size()};
            String[] names={"Items","Blocks","Furniture","Assets"};
            btn("+ Item",mx,y+128,72,25,()->create(ProjectStore.Kind.ITEM));btn("+ Block",mx+76,y+128,72,25,()->create(ProjectStore.Kind.BLOCK));btn("+ Furniture",mx+152,y+128,72,25,()->create(ProjectStore.Kind.FURNITURE));
            btn("Manage Assets",mx,y+158,110,22,()->switchTab(Tab.ASSETS));btn("Validate Pack",mx+114,y+158,110,22,this::validate);
        } else {
            builtQuery=query;search=new EditBox(font,mx,y+31,128,16,Component.literal("Search"));search.setHint(Component.literal("Search..."));search.setValue(query);search.setResponder(v->{query=v;scroll=0;});addRenderableWidget(search);
            btn(reverse?"Z–A":"A–Z",mx+132,y+31,42,16,()->{reverse=!reverse;scroll=0;refresh();});
            btn(multi?"Done":"Select",mx+178,y+31,46,16,()->{multi=!multi;selectedMany.clear();selected="";refresh();});
            if(tab==Tab.ASSETS){
                btn(textures?"Textures":"Models",mx,y+50,60,16,()->{textures=!textures;query="";scroll=0;selected="";selectedMany.clear();previewKey="";refresh();});
                btn(textures?"Models":"Textures",mx+64,y+50,60,16,()->{textures=!textures;query="";scroll=0;selected="";selectedMany.clear();previewKey="";refresh();});
            }
            int listY=y+(tab==Tab.ASSETS?70:52),listX=mx,listW=124,rowH=20,visible=tab==Tab.ASSETS?4:5;List<String> rows=rows();int max=Math.max(0,rows.size()-visible);scroll=Math.max(0,Math.min(max,scroll));
            if(tab==Tab.ASSETS)btn("Import Asset",mx,y+158,124,16,this::importAsset);else btn("+ Create",mx,y+158,124,16,()->create(kind()));
            if(!selected.isEmpty()) {
                int dx=mx+136;
                if(multi){
                    btn("Duplicate",dx,y+176,44,16,this::duplicate);
                    btn(deleteArmed?"Confirm":"Delete",dx+48,y+176,44,16,this::delete);
                } else {
                    btn(tab==Tab.ASSETS?"Open Asset":"Open Editor",dx,y+146,92,16,this::openSelected);
                    btn("Rename",dx,y+164,44,16,this::rename);btn("Duplicate",dx+48,y+164,44,16,this::duplicate);
                    btn("Copy ID",dx,y+182,44,16,()->minecraft.keyboardHandler.setClipboard(selected));
                    btn(deleteArmed?"Confirm":"Delete",dx+48,y+182,44,16,this::delete);
                }
            }
        }
    }
    @Override public void tick(){if(tab!=Tab.OVERVIEW&&!query.equals(builtQuery)){boolean focus=search!=null&&search.isFocused();refresh();if(focus){setFocused(search);search.setFocused(true);search.setCursorPosition(query.length());}}}
    private final class TabButton extends Button {
        private final String label;private final int count;private final Tab tabValue;
        TabButton(int x,int y,String label,int count,Tab value){super(x,y,68,19,Component.literal(label),b->switchTab(value),DEFAULT_NARRATION);this.label=label;this.count=count;tabValue=value;}
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta){box(g,getX(),getY(),68,19,tab==tabValue?0xFF6376A6:0xFF000000);g.text(font,label,getX()+5,getY()+6,0xFFFFFFFF,false);if(tabValue!=Tab.OVERVIEW)g.text(font,""+count,getX()+68-font.width(""+count)-5,getY()+6,0xFFE5E5E5,false);}
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta){
        this.my=my;int x=x(),y=y(),main=mainX();panel(g,x,y,W,H);
        String name=pack==null?id:pack.metadata().name();g.text(font,font.plainSubstrByWidth(name,148),x+56,y+12,0xFF3F3F3F,false);
        for(int i=0;i<Tab.values().length;i++){int by=y+30+i*23;box(g,x+8,by,68,19,tab==Tab.values()[i]?0xFF6376A6:0xFF000000);}
        box(g,x+8,y+188,68,19,0xFF000000);
        if(tab==Tab.OVERVIEW)drawSummary(g,main,y,mx,my);else {panel(g,main,y+28,228,184);drawList(g,main,y,mx,my);}
        if(!message.isBlank())g.text(font,font.plainSubstrByWidth(message,218),main,y+216,0xFF704500,false);
        super.extractRenderState(g,mx,my,delta);
    }
    private void drawSummary(GuiGraphicsExtractor g,int main,int y,int mx,int my){
        panel(g,main,y+28,228,184);
        int[] vals={(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.ITEM).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.BLOCK).count(),(int)content.stream().filter(p->p.kind()==ProjectStore.Kind.FURNITURE).count(),assetTotal};
        String[] labels={"Items","Blocks","Furniture","Assets"};
        for(int i=0;i<4;i++){int bx=main+4+i*56;box(g,bx,y+34,52,38,0xFF000000);String number=""+vals[i];g.text(font,number,bx+(52-font.width(number))/2,y+37,0xFF333333,false);g.text(font,labels[i],bx+(52-font.width(labels[i]))/2,y+57,0xFF555555,false);}
        if(pack!=null){g.text(font,font.plainSubstrByWidth("v"+pack.metadata().version()+" · "+pack.metadata().author(),218),main+4,y+78,0xFFFFFFFF,false);String desc=pack.metadata().description().isBlank()?"No description":pack.metadata().description();String first=font.plainSubstrByWidth(desc,218);String rest=desc.length()>first.length()?font.plainSubstrByWidth(desc.substring(first.length()).stripLeading(),218):"";g.text(font,first,main+4,y+94,0xFFE8E8E8,false);g.text(font,rest,main+4,y+106,0xFFE8E8E8,false);if(font.width(desc)>218&&mxOver(mx,main+4,y+92,218,27))g.setTooltipForNextFrame(font,Component.literal(desc),mx,my);}
        g.text(font,font.plainSubstrByWidth(validation,218),main+4,y+184,0xFFFFE477,false);
    }
    private boolean mxOver(int mx,int ax,int ay,int aw,int ah){return mx>=ax&&mx<ax+aw&&my>=ay&&my<ay+ah;}
    private int my;
    private void drawList(GuiGraphicsExtractor g,int main,int y,int mouseX,int mouseY){
        my=mouseY;int listX=main,listY=y+(tab==Tab.ASSETS?70:52),rowH=20,visible=tab==Tab.ASSETS?4:5;List<String> rows=rows();int max=Math.max(0,rows.size()-visible);scroll=Math.max(0,Math.min(max,scroll));
        if(tab==Tab.ASSETS){box(g,main,y+50,60,16,textures?0xFF6376A6:0xFF000000);box(g,main+64,y+50,60,16,textures?0xFF000000:0xFF6376A6);}
        for(int i=0;i<visible;i++){int by=listY+i*rowH;String key=i+scroll<rows.size()?rows.get(i+scroll):"";boolean active=selectedMany.contains(key);box(g,listX,by,124,rowH,active?0xFF6376A6:0xFF000000);
            if(!key.isEmpty()){String label=key;if(tab!=Tab.ASSETS){var p=project(key);if(p!=null)label=p.name();}if(multi)g.text(font,active?"✓":"□",listX+4,by+5,0xFFFFFFFF,false);String clipped=font.plainSubstrByWidth(label,102);g.text(font,clipped,listX+(multi?18:5),by+5,0xFFFFFFFF,false);if(font.width(label)>102&&mouseX>=listX&&mouseX<listX+124&&mouseY>=by&&mouseY<by+20)g.setTooltipForNextFrame(font,Component.literal(label),mouseX,mouseY);}
        }
        int trackH=visible*rowH,thumb=max==0?trackH:Math.max(18,trackH*visible/Math.max(1,rows.size())),ty=listY+(max==0?0:(trackH-thumb)*scroll/max);g.fill(main+126,listY,main+131,listY+trackH,max==0?0xFFAAAAAA:0xFF555555);g.fill(main+126,ty,main+131,ty+thumb,0xFFC7C7C7);
        int dx=main+136,dy=y+30,dw=92,dh=182;panel(g,dx,dy,dw,dh);
        if(selected.isEmpty()){g.text(font,"Select from list",dx+6,dy+10,0xFFFFFFFF,false);return;}
        if(mesh!=null)preview.draw(g,dx+8,dy+8,76,65,mesh.bounds(),new PreviewRenderer.Camera(35,25,1,0,0),mesh,image,StructureSize.SINGLE,previewKey);
        String label=selected;String type=tab==Tab.ASSETS?(textures?"Texture":"Model"):tab.name();
        if(!multi){var p=project(selected);if(p!=null){label=p.name();type=p.kind().name();}}
        g.text(font,font.plainSubstrByWidth(label,80),dx+6,dy+78,0xFFFFFFFF,false);g.text(font,font.plainSubstrByWidth(selected,80),dx+6,dy+92,0xFFE5E5E5,false);g.text(font,font.plainSubstrByWidth(type,80),dx+6,dy+106,0xFFE5E5E5,false);
        if(multi){g.text(font,selectedMany.size()+" selected",dx+6,dy+122,0xFFFFDD77,false);return;}
        if(font.width(label)>80&&mouseX>=dx+6&&mouseX<dx+86&&mouseY>=dy+76&&mouseY<dy+90)g.setTooltipForNextFrame(font,Component.literal(label),mouseX,mouseY);
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean doubleClick){
        int main=mainX(),listY=y()+(tab==Tab.ASSETS?70:52),visible=tab==Tab.ASSETS?4:5,trackH=visible*20;
        if(tab!=Tab.OVERVIEW&&e.x()>=main&&e.x()<main+124&&e.y()>=listY&&e.y()<listY+trackH){int index=(int)((e.y()-listY)/20)+scroll;List<String> values=rows();if(index<values.size())select(values.get(index),doubleClick);return true;}
        if(tab!=Tab.OVERVIEW&&e.x()>=main+126&&e.x()<main+132&&e.y()>=listY&&e.y()<listY+trackH){dragging=true;dragOffset=0;return true;}
        return super.mouseClicked(e,doubleClick);
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy){if(dragging){int visible=tab==Tab.ASSETS?4:5,max=Math.max(0,rows().size()-visible),listY=y()+(tab==Tab.ASSETS?70:52);scroll=Math.max(0,Math.min(max,(int)((e.y()-listY)*max/(double)Math.max(1,visible*20))));return true;}return super.mouseDragged(e,dx,dy);}
    @Override public boolean mouseReleased(MouseButtonEvent e){dragging=false;return super.mouseReleased(e);}
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy){if(tab!=Tab.OVERVIEW){int visible=tab==Tab.ASSETS?4:5;scroll=Math.max(0,Math.min(Math.max(0,rows().size()-visible),scroll+(sy>0?-1:1)));return true;}return super.mouseScrolled(mx,my,sx,sy);}
    @Override public void removed(){preview.close();super.removed();}
    @Override public void onClose(){minecraft.gui.setScreen(dashboard);}
    @Override public boolean isPauseScreen(){return false;}
    private static void panel(GuiGraphicsExtractor g,int x,int y,int w,int h){g.fill(x,y,x+w,y+h,0xFF000000);g.fill(x+1,y+1,x+w-1,y+h-1,PANEL);g.fill(x+1,y+1,x+w-2,y+3,0xFFFFFFFF);g.fill(x+1,y+1,x+3,y+h-2,0xFFFFFFFF);g.fill(x+2,y+h-3,x+w-1,y+h-1,0xFF555555);g.fill(x+w-3,y+2,x+w-1,y+h-1,0xFF555555);}
    private static void box(GuiGraphicsExtractor g,int x,int y,int w,int h,int ignored){g.fill(x,y,x+w,y+h,0xFF373737);g.fill(x+1,y+1,x+w-1,y+h-1,ignored==0xFF000000?SLOT:ignored);}
}
