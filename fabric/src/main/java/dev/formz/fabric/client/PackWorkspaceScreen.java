package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.studio.PackWorkspaceStore;
import dev.formz.core.studio.ProjectStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.*;

/** All lists and actions are scoped to one immutable pack ID. */
final class PackWorkspaceScreen extends Screen {
    private enum Tab { OVERVIEW, ITEMS, BLOCKS, FURNITURE, ASSETS }
    private final StudioScreen dashboard;
    private final PackWorkspaceStore packs;
    private final String id;
    private Tab tab=Tab.OVERVIEW;
    private boolean textures=true, reverse, multi;
    private String query="",message="";
    private int page;
    private final LinkedHashSet<String> selected=new LinkedHashSet<>();
    private BufferedImage icon;
    private PackWorkspaceStore.Pack pack;
    private EditBox searchBox;
    private String builtQuery="";
    private int assetCount;
    private List<ProjectStore.Project> content=List.of();
    private List<String> assets=List.of();
    private boolean deleteArmed;
    private final Map<String,Integer> rowPositions=new HashMap<>();
    PackWorkspaceScreen(StudioScreen dashboard,PackWorkspaceStore packs,String id) {
        super(Component.literal("Pack Workspace"));this.dashboard=dashboard;this.packs=packs;this.id=id;
    }
    String namespace(){return id;}
    private int left(){return Math.min(100,Math.max(74,width/4));}
    private int x(){return left()+12;}
    private int w(){return width-x()-8;}
    private void btn(String s,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,Math.max(20,w),20).build());
    }
    private void refresh(){clearWidgets();init();}
    private void switchTab(Tab t) {
        tab=t;query="";page=0;selected.clear();deleteArmed=false;multi=false;message="";refresh();
    }
    private ProjectStore.Kind kind() {
        return switch(tab) {case ITEMS->ProjectStore.Kind.ITEM;case BLOCKS->ProjectStore.Kind.BLOCK;
            case FURNITURE->ProjectStore.Kind.FURNITURE;default->null;};
    }
    private void create(ProjectStore.Kind k) {
        minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),k,null,false));
    }
    private void exportPack() {
        StudioFiles.save(this,"Export Pack",id+".formz",file->{
            try {packs.export(id,file);message="Pack exported.";} catch(FormzException e){message=e.getMessage();}
        },".formz",".zip");
    }
    private void validate() {
        try {var errors=packs.validate(id);message=errors.isEmpty()?"Pack validation passed.":errors.getFirst();}
        catch(FormzException e){message=e.getMessage();}
    }
    @Override protected void init() {
        rowPositions.clear();
        try {
            var p=packs.get(id);pack=p;
            content=packs.content(id);
            assets=packs.projects().assets(id,textures);
            assetCount=packs.projects().assets(id,true).size()+packs.projects().assets(id,false).size();
            var iconFile=p.folder().resolve("pack.png");
            icon=java.nio.file.Files.isRegularFile(iconFile)?ImageIO.read(iconFile.toFile()):null;
        } catch(Exception e){message=e.getMessage();content=List.of();assets=List.of();}
        int gap=4,inner=Math.max(200,width-16-3*gap);
        int top=Math.min(84,Math.max(54,(inner-48-96-84)/2));
        int saveWidth=48,settingsWidth=Math.min(96,Math.max(72,(inner-top-saveWidth-84)/2));
        int exportWidth=Math.min(84,Math.max(58,inner-top-saveWidth-settingsWidth));
        btn("Dashboard",8,28,top,()->minecraft.gui.setScreen(dashboard));
        btn("Save",8+top+gap,28,saveWidth,()->{
            try {packs.save(id);message="Pack saved.";}
            catch(FormzException e){message=e.getMessage();}
        });
        btn("Pack Settings",8+top+gap+saveWidth+gap,28,settingsWidth,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,id)));
        btn("Export Pack",8+top+gap+saveWidth+gap+settingsWidth+gap,28,exportWidth,this::exportPack);
        int y=58;
        for(Tab t:Tab.values()) {
            String label=switch(t){case OVERVIEW->"Overview";case ITEMS->"Items";case BLOCKS->"Blocks";
                case FURNITURE->"Furniture";case ASSETS->"Assets";};
            btn((t==tab?"> ":"")+label,8,y,left(),()->switchTab(t));y+=24;
        }
        if(tab==Tab.OVERVIEW) {
            int col=(w()-4)/2;
            btn("Create Item",x(),112,col,()->create(ProjectStore.Kind.ITEM));
            btn("Create Block",x()+col+4,112,col,()->create(ProjectStore.Kind.BLOCK));
            btn("Create Furniture",x(),136,col,()->create(ProjectStore.Kind.FURNITURE));
            btn("Manage Assets",x()+col+4,136,col,()->switchTab(Tab.ASSETS));
            btn("Validate Pack",x(),160,col,this::validate);
            btn("Pack Settings",x()+col+4,160,col,()->minecraft.gui.setScreen(new PackSettingsScreen(this,packs,id)));
            return;
        }
        boolean compact=height<230;
        int searchY=compact?58:76,sortY=compact?82:100,listY=compact?106:124;
        builtQuery=query;
        EditBox search=new EditBox(font,x(),searchY,w(),20,Component.literal("Search"));searchBox=search;
        search.setHint(Component.literal("Search"));search.setValue(query);
        search.setResponder(s->{query=s;page=0;});addRenderableWidget(search);
        btn("Sort "+(reverse?"Z–A":"A–Z"),x(),sortY,72,()->{reverse=!reverse;page=0;refresh();});
        btn(multi?"Done selecting":"Multi-select",x()+76,sortY,94,()->{multi=!multi;selected.clear();refresh();});
        if(tab==Tab.ASSETS) btn(textures?"Models":"Textures",x()+174,sortY,w()-174,()->{
            textures=!textures;selected.clear();page=0;refresh();
        });
        List<String> rows=rows();
        rowPositions.clear();
        int bottom=height-64;
        int count=Math.max(1,Math.min(7,(bottom-listY-4)/22));
        page=Math.min(page,Math.max(0,(rows.size()-1)/count));
        for(int i=0;i<count && page*count+i<rows.size();i++) {
            String key=rows.get(page*count+i);
            rowPositions.put(key,listY+i*22);
            String label=tab==Tab.ASSETS?key:content.stream().filter(p->p.key().equals(key)).findFirst().map(p->p.name()+"  ·  "+p.id()).orElse(key);
            btn((selected.contains(key)?"✓ ":"")+label,x(),listY+i*22,w(),()->{
                if(!multi) selected.clear();
                if(!selected.add(key)) selected.remove(key);
                deleteArmed=false;refresh();
            });
        }
        int half=(w()-4)/2, third=(w()-8)/3;
        btn("<",x(),bottom,30,()->{page=Math.max(0,page-1);refresh();});
        btn(">",x()+34,bottom,30,()->{page++;refresh();});
        if(tab==Tab.ASSETS) btn("Import Assets",x()+68,bottom,w()-68,this::importAsset);
        else btn("Create New",x()+68,bottom,w()-68,()->create(kind()));
        btn(tab==Tab.ASSETS?"Open Asset":"Open Editor",x(),bottom+22,half,()->{
            if(tab==Tab.ASSETS) {
                if(selected.size()==1) minecraft.gui.setScreen(new PackAssetScreen(this,packs,id,selected.getFirst(),textures));
                else if(!selected.isEmpty()) validateSelected();
            } else openSelected();
        });
        btn("Rename",x()+half+4,bottom+22,half,this::rename);
        btn("Duplicate",x(),bottom+44,third,this::duplicate);
        btn(deleteArmed?"Confirm":"Delete",x()+third+4,bottom+44,third,this::delete);
        btn("Copy ID",x()+2*(third+4),bottom+44,third,()->{
            if(selected.size()==1) minecraft.keyboardHandler.setClipboard(tab==Tab.ASSETS?id+":"+selected.getFirst():selected.getFirst());
        });
        if(!selected.isEmpty()) btn("Clear",8,height-24,left(),()->{selected.clear();deleteArmed=false;refresh();});
    }
    @Override public void tick() {
        if(tab!=Tab.OVERVIEW && !query.equals(builtQuery)) {
            boolean focus=searchBox!=null && searchBox.isFocused();
            refresh();
            if(focus && searchBox!=null) {setFocused(searchBox);searchBox.setFocused(true);searchBox.setCursorPosition(query.length());}
        }
    }
    private List<String> rows() {
        var list=new ArrayList<String>();
        if(tab==Tab.ASSETS) list.addAll(assets);
        else for(var p:content) if(p.kind()==kind()) list.add(p.key());
        list.removeIf(s->!s.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))
                && content.stream().noneMatch(p->p.key().equals(s) && p.name().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))));
        list.sort(reverse?String.CASE_INSENSITIVE_ORDER.reversed():String.CASE_INSENSITIVE_ORDER);
        return list;
    }
    private ProjectStore.Project project() {
        if(selected.size()!=1)return null;
        return content.stream().filter(p->p.key().equals(selected.getFirst())).findFirst().orElse(null);
    }
    private void openSelected() {
        var p=project();if(p!=null) minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),p.kind(),p,false));
    }
    private void importAsset() {
        boolean texture=textures;
        StudioFiles.open(this,texture?"Import Texture":"Import Model",source->{
            try {String path=packs.projects().importAsset(id,source,texture);selected.clear();selected.add(path);message="Imported "+path;}
            catch(FormzException e){message=e.getMessage();}
        },texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});
    }
    private void validateSelected() {
        if(selected.isEmpty())return;
        try {for(String path:selected) packs.projects().validateAsset(id,path,textures);message="Assets valid.";}
        catch(FormzException e){message=e.getMessage();}
    }
    private void rename() {
        if(selected.size()!=1)return;
        String key=selected.getFirst();var p=project();
        minecraft.gui.setScreen(new WorkspacePrompt(this,"Rename",p==null?key.substring(key.lastIndexOf('/')+1):p.name(),value->{
            if(p==null) packs.projects().transferAsset(id,key,value,textures,true);
            else {var data=packs.projects().open(p);data.addProperty("name",value);packs.projects().save(id,p.kind(),data,p);}
            selected.clear();message="Renamed.";
        }));
    }
    private void duplicate() {
        if(selected.size()!=1)return;
        var p=project();
        if(p!=null) {minecraft.gui.setScreen(new StudioEditor(this,packs.projects(),p.kind(),p,true));return;}
        String key=selected.getFirst();
        minecraft.gui.setScreen(new WorkspacePrompt(this,"Duplicate asset",key.substring(key.lastIndexOf('/')+1),value->{
            packs.projects().transferAsset(id,key,value,textures,false);message="Duplicated.";selected.clear();
        }));
    }
    private void delete() {
        if(selected.isEmpty())return;
        if(!deleteArmed){deleteArmed=true;message="Confirm to delete selected entries.";refresh();return;}
        try {
            for(String key:List.copyOf(selected)) {
                if(tab==Tab.ASSETS) packs.projects().removeAsset(id,key);
                else {
                    var p=content.stream().filter(c->c.key().equals(key)).findFirst().orElseThrow();
                    packs.projects().delete(p);
                }
                selected.remove(key);
            }
            message="Deleted selected entries.";
        } catch(Exception e){message=e.getMessage();}
        deleteArmed=false;refresh();
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);g.fill(0,52,left()+16,height,0xFF293138);
        String name=id;
        if(pack!=null) {
            var p=pack;name=p.metadata().name();
            if(tab==Tab.OVERVIEW) {
                int start=x(),y=60;
                g.text(font,"Overview",start,y,0xFFE8F0EA,false);
                String desc=p.metadata().description();
                g.text(font,font.plainSubstrByWidth(desc.isBlank()?"No description":desc,w()),start,y+14,0xFFB9C8C1,false);
                long items=content.stream().filter(c->c.kind()==ProjectStore.Kind.ITEM).count();
                long blocks=content.stream().filter(c->c.kind()==ProjectStore.Kind.BLOCK).count();
                long furniture=content.stream().filter(c->c.kind()==ProjectStore.Kind.FURNITURE).count();
                g.text(font,"Items "+items+"  ·  Blocks "+blocks+"  ·  Furniture "+furniture,start,y+28,0xFFE8F0EA,false);
                g.text(font,"Assets "+assetCount+"  ·  "+p.metadata().version()+"  ·  "+p.metadata().author(),start,y+42,0xFFB9C8C1,false);
                g.text(font,font.plainSubstrByWidth("Modified "+p.modified(),w()),start,y+54,0xFFB9C8C1,false);
            }
        }
        if(icon!=null) {
            int size=18;
            for(int y=0;y<size;y++) for(int x=0;x<size;x++)
                g.fill(8+x,7+y,9+x,8+y,icon.getRGB(x*icon.getWidth()/size,y*icon.getHeight()/size));
        }
        g.text(font,font.plainSubstrByWidth(name,width-42),icon==null?8:32,10,0xFFE8F0EA,false);
        if(tab!=Tab.OVERVIEW && rows().isEmpty()) g.text(font,"Nothing here yet. Create or import to begin.",x(),126,0xFFB9C8C1,false);
        if(tab!=Tab.OVERVIEW) {
            g.text(font,"Selected Object",8,180,0xFFB9C8C1,false);
            if(selected.isEmpty()) g.text(font,"No Selection",8,192,0xFFB9C8C1,false);
            else if(selected.size()>1) g.text(font,selected.size()+" selected",8,192,0xFFFFDD77,false);
            else {
                String key=selected.getFirst();
                var p=project();
                String label=p==null?key:p.name();
                String type=p==null?(textures?"Texture":"Model"):p.kind().name();
                g.text(font,font.plainSubstrByWidth(label,left()),8,192,0xFFFFDD77,false);
                g.text(font,font.plainSubstrByWidth(type+" "+key,left()),8,204,0xFFB9C8C1,false);
            }
        }
        g.text(font,font.plainSubstrByWidth(message,width-16),8,height-16,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
        for(String key:selected) {
            Integer y=rowPositions.get(key);
            if(y!=null) {g.fill(x(),y,x()+2,y+20,0xFFFFD477);}
        }
    }
    @Override public void onClose(){minecraft.gui.setScreen(dashboard);}
    @Override public boolean isPauseScreen(){return false;}
}
