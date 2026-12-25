package dev.formz.fabric.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.CubeModelDocument;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.studio.TransformGizmo;
import dev.formz.core.studio.ShapeDocument;
import dev.formz.core.studio.ProjectHistory;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.content.StructureSize;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** Cube workspace. Saving creates a new asset, leaving shared source models untouched. */
final class ModelWorkspace extends Screen {
    private enum Tool { SELECT, MOVE, SIZE, PIVOT, ROTATE }
    private final Screen parent;
    private final String modelTitle;
    private final ProjectStore store;
    private final String namespace;
    private final Consumer<String> apply;
    private final CubeModelDocument document;
    private final boolean blockbench;
    private final ProjectHistory history;
    private final BufferedImage texture;
    private final JsonObject guides;
    private final StructureSize guideSize;
    private boolean showGuides;
    private final StudioPreview preview=new StudioPreview();
    private final Identifier textureId=Identifier.fromNamespaceAndPath("formz","studio_uv/"+UUID.randomUUID());
    private DynamicTexture uvTexture;
    private boolean uvMode;
    private int faceIndex;
    private final Set<String> collapsed=new HashSet<>();
    private final EditBox[] uvInputs=new EditBox[4];
    private CubeModelDocument.Scene scene;
    private double[] bounds={0,0,0,1,1,1};
    private double yaw=35,pitch=25,zoom=1,panX,panY;
    private int selected=-1,first,revision,dragAxis=-1,outlinerScroll,transformScroll;
    private Tool tool=Tool.SELECT;
    private boolean grid=true,dragView,pan,dragTransform,confirmDiscard,dragOutlinerScroll,dragTransformScroll;
    private double lastX,lastY,startX,startY;
    private double scrollDragY;
    private JsonObject dragStart;
    private final EditBox[][] inputs=new EditBox[4][3];
    private final double[][] inputValues=new double[4][3];
    private final boolean[][] invalidInputs=new boolean[4][3];
    private final boolean[][] transformEdited=new boolean[4][3];
    private final String[][] transformDraft=new String[4][3];
    private boolean invalidTransform;
    private TransformGizmo dragGizmo;
    private String message="";
    private int left(){return Math.min(220,Math.max(96,width/5));}
    private int right(){return Math.min(270,Math.max(120,width/4));}
    private int vx(){return left()+4;}
    private int vw(){return Math.max(24,width-left()-right()-8);}
    private int vy(){return 54;}
    private int vh(){return Math.max(24,height-82);}
    private int rx(){return width-right();}
    private int panelWidth(){return right()-12;}
    private int listY(){return vy()+27;}
    private record Entry(String label,int index,int depth,String group) {}
    private void outline(JsonArray nodes,int depth,Map<String,Integer> cubes,Map<String,JsonObject> groups,
                         Set<String> seen,List<Entry> entries) {
        if(depth>32)return;
        for(JsonElement node:nodes) {
            if(node.isJsonPrimitive()) {
                String id=node.getAsString();if(!seen.add(id))continue;
                Integer index=cubes.get(id);
                if(index!=null) {
                    try {entries.add(new Entry(document.name(history.current(),index),index,depth,null));}catch(FormzException ignored){}
                } else if(groups.containsKey(id)) outlineGroup(groups.get(id),id,depth,cubes,groups,seen,entries);
            } else if(node.isJsonObject()) {
                JsonObject group=node.getAsJsonObject();String id=group.has("uuid")?group.get("uuid").getAsString():"group-"+depth+"-"+entries.size();
                if(seen.add(id))outlineGroup(group,id,depth,cubes,groups,seen,entries);
            }
        }
    }
    private void outlineGroup(JsonObject group,String id,int depth,Map<String,Integer> cubes,Map<String,JsonObject> groups,
                              Set<String> seen,List<Entry> entries) {
        String name=group.has("name")?group.get("name").getAsString():"Group";
        entries.add(new Entry((collapsed.contains(id)?"+ ":"- ")+name,-1,depth,id));
        if(!collapsed.contains(id) && group.has("children") && group.get("children").isJsonArray())
            outline(group.getAsJsonArray("children"),depth+1,cubes,groups,seen,entries);
    }
    private List<Entry> entries() throws FormzException {
        JsonObject root=history.current();var indices=document.cubes(root);var entries=new ArrayList<Entry>();
        var cubes=new HashMap<String,Integer>();var groups=new HashMap<String,JsonObject>();var seen=new HashSet<String>();
        if(blockbench && root.has("outliner") && root.has("elements")) {
            for(int i:indices) {JsonObject e=root.getAsJsonArray("elements").get(i).getAsJsonObject();
                if(e.has("uuid"))cubes.put(e.get("uuid").getAsString(),i);}
            if(root.has("groups") && root.get("groups").isJsonArray())for(var g:root.getAsJsonArray("groups"))
                if(g.isJsonObject() && g.getAsJsonObject().has("uuid"))groups.put(g.getAsJsonObject().get("uuid").getAsString(),g.getAsJsonObject());
            outline(root.getAsJsonArray("outliner"),0,cubes,groups,seen,entries);
        }
        for(int i:indices) {
            JsonObject e=root.getAsJsonArray("elements").get(i).getAsJsonObject();
            if(!e.has("uuid") || !seen.contains(e.get("uuid").getAsString()))entries.add(new Entry(document.name(root,i),i,0,null));
        }
        return entries;
    }
    private PreviewRenderer.Camera camera(){return new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY);}

    ModelWorkspace(Screen parent,ProjectStore store,String namespace,String source,BufferedImage texture,
                   JsonObject guides,StructureSize guideSize,
                   Consumer<String> apply) throws FormzException {
        super(Component.literal("Model Workspace"));
        this.parent=parent;this.store=store;this.namespace=namespace;this.texture=texture;this.apply=apply;
        String leaf=source==null||source.isBlank()?"Model Editor":Path.of(source).getFileName().toString();
        int dot=leaf.lastIndexOf('.');modelTitle=dot>0?leaf.substring(0,dot):leaf;
        this.guides=guides==null?null:guides.deepCopy();this.guideSize=guideSize;showGuides=guides!=null;
        if(this.guides!=null){ShapeDocument.prepareBoxes(this.guides);ShapeDocument.prepareSeats(this.guides);}
        boolean bb=source!=null && source.toLowerCase(Locale.ROOT).endsWith(".bbmodel");
        blockbench=bb;
        if(source!=null && !source.isBlank() && !bb && !source.toLowerCase(Locale.ROOT).endsWith(".json"))
            throw new FormzException("Cube editing supports Java JSON and Blockbench models. Other formats remain available in the preview.");
        document=new CubeModelDocument(bb);
        JsonObject root=source==null || source.isBlank()?CubeModelDocument.starter():
                Json.readObject(SafePaths.resolve(store.packRoot(namespace),source));
        history=new ProjectHistory(root);
        rebuildScene(true);
        var cubes=document.cubes(root);if(!cubes.isEmpty()) selected=cubes.getFirst();
    }
    private void rebuildScene(boolean frame) throws FormzException {
        scene=document.scene(history.current());revision++;
        if(frame && !scene.mesh().triangles().isEmpty()) {
            bounds=scene.mesh().bounds();for(int i=0;i<3;i++) if(bounds[i+3]-bounds[i]<1e-5){bounds[i]-=.05;bounds[i+3]+=.05;}
            if(showGuides && guideSize!=null) {
                int[] dimensions={guideSize.width(),guideSize.height(),guideSize.depth()};
                for(int i=0;i<3;i++){bounds[i]=Math.min(0,bounds[i]);bounds[i+3]=Math.max(dimensions[i],bounds[i+3]);}
            }
            zoom=1;panX=panY=0;
        }
    }
    private void rebuild(boolean frame) {
        try {rebuildScene(frame);message="";} catch(FormzException e){message=e.getMessage();}
        clearWidgets();init();
    }
    private final class Flat extends Button {
        private final boolean on,danger;
        Flat(String label,int x,int y,int w,boolean on,boolean danger,Runnable action) {
            super(x,y,w,20,Component.literal(label),b->action.run(),DEFAULT_NARRATION);this.on=on;this.danger=danger;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            int color=!active?0xFF20252B:danger?(isHoveredOrFocused()?0xFFB94343:0xFF873535):on?0xFF347BC3:isHoveredOrFocused()?0xFF384552:0xFF252C34;
            g.fill(getX(),getY(),getRight(),getBottom(),color);
            String s=clipped(getMessage().getString(),getWidth()-8);
            g.text(font,s,getX()+(getWidth()-font.width(s))/2,getY()+6,active?0xFFE5ECF3:0xFF707980,false);
        }
    }
    private void button(String text,int x,int y,int w,boolean on,Runnable action) {
        button(text,x,y,w,on,true,false,action);
    }
    private void button(String text,int x,int y,int w,boolean on,boolean enabled,boolean danger,Runnable action) {
        if(x>=rx() && y>=vy() && y<height-72 && (y<transformTop() || y+20>transformBottom()))return;
        Flat b=new Flat(text,x,y,Math.max(18,w),on,danger,action);b.active=enabled;
        if(font.width(text)>Math.max(1,w-8))b.setTooltip(Tooltip.create(Component.literal(text)));
        addRenderableWidget(b);
    }
    private String clipped(String value,int maxWidth) {
        if(font.width(value)<=maxWidth)return value;
        return font.plainSubstrByWidth(value,Math.max(1,maxWidth-font.width("…")))+"…";
    }
    private int outlinerCount() { return Math.max(0,(height-30-listY())/20); }
    private int outlinerMax(List<Entry> items) { return Math.max(0,items.size()-outlinerCount()); }
    private int transformContentHeight(){return 4*46;}
    private int transformTop(){return vy()+28;}
    private int transformBottom(){return height-76;}
    private int transformMaxScroll(){return Math.max(0,transformContentHeight()-Math.max(0,transformBottom()-transformTop()));}
    private int outlinerTrackHeight(){return Math.max(1,height-30-listY());}
    private int outlinerThumbHeight(List<Entry> items) {
        int count=outlinerCount(),track=outlinerTrackHeight();
        return items.size()<=count?track:Math.max(18,track*count/Math.max(1,items.size()));
    }
    private void setOutlinerScroll(int next) {
        List<Entry> items;try{items=entries();}catch(FormzException e){items=List.of();}
        first=Math.max(0,Math.min(outlinerMax(items),next));clearWidgets();init();
    }
    private void action(Runnable action) {
        try {action.run();rebuild(false);} catch(RuntimeException e){message=e.getMessage();}
    }
    private void mutate(JsonObject next) {
        try {document.scene(next);history.replace(next);rebuild(false);}
        catch(FormzException e){message=e.getMessage();}
    }
    @Override protected void init() {
        for(int r=0;r<4;r++)Arrays.fill(inputs[r],null);
        int headerW=width<300?34:42,saveW=width<300?52:66;
        int backX=4,undoX=width-saveW-4-42*2-6,redoX=undoX+48,saveX=width-saveW-4;
        button("Back",backX,4,headerW,false,this::onClose);
        String title=modelTitle+(history.dirty()?" *":"");int titleEnd=Math.max(64,undoX-8);
        int titleWidth=Math.max(20,titleEnd-60);
        button("Undo",undoX,4,42,false,history.canUndo(),false,()->{clearTransformDraft();history.undo();selected=-1;rebuild(false);});
        button("Redo",redoX,4,42,false,history.canRedo(),false,()->{clearTransformDraft();history.redo();selected=-1;rebuild(false);});
        button("Save Copy",saveX,4,saveW,false,!scene.mesh().triangles().isEmpty(),false,this::save);

        int modeW=Math.min(222,Math.max(135,width-right()-150)),modeUnit=Math.max(24,(modeW-12)/5);
        String[] full={"Select","Move","Size","Pivot","Rotate"},shortNames={"Sel","Move","Size","Pivot","Rot"};
        int tx=4;for(int i=0;i<Tool.values().length;i++) {
            Tool t=Tool.values()[i];int w=i==Tool.values().length-1?modeW-(modeUnit+3)*4:modeUnit;
            button(modeW<180?shortNames[i]:full[i],tx,27,w,t==tool,()->{tool=t;clearWidgets();init();});tx+=w+3;
        }
        int actionsW=Math.min(228,Math.max(128,right()-4)),actionGap=3,actionUnit=(actionsW-actionGap*3)/4,ax=width-actionsW-4;
        button("Grid",ax,27,actionUnit,grid,()->{grid=!grid;clearWidgets();init();});ax+=actionUnit+actionGap;
        button("Frame",ax,27,actionUnit,false,()->rebuild(true));ax+=actionUnit+actionGap;
        button("UV",ax,27,actionUnit,uvMode,()->{uvMode=!uvMode;transformScroll=0;clearWidgets();init();});ax+=actionUnit+actionGap;
        button("Shapes",ax,27,actionUnit,showGuides,guides!=null,false,()->{showGuides=!showGuides;rebuild(true);});

        int addY=height-24;
        button("+ Cube",4,addY,Math.max(44,left()-12),false,()->{
            JsonObject next=history.current();try{selected=document.add(next);mutate(next);}catch(FormzException e){message=e.getMessage();}
        });
        List<Entry> cubes;try{cubes=entries();}catch(FormzException e){cubes=List.of();}
        int count=outlinerCount();first=Math.min(first,outlinerMax(cubes));
        for(int row=0;row<count && first+row<cubes.size();row++) {
            Entry entry=cubes.get(first+row);int indent=Math.min(entry.depth()*6,Math.max(0,left()/3));
            button(entry.label(),4+indent,listY()+row*20,Math.max(24,left()-16-indent),entry.index()==selected&&selected>=0,()->{
                if(entry.group()!=null){if(!collapsed.remove(entry.group()))collapsed.add(entry.group());clearWidgets();init();}
                else select(entry.index());
            });
        }

        transformScroll=Math.min(transformScroll,transformMaxScroll());
        if(uvMode && selected>=0) {
            try {
                var faces=document.faces(history.current(),selected);
                if(!faces.isEmpty()) {
                    faceIndex=Math.floorMod(faceIndex,faces.size());String side=faces.get(faceIndex);
                    button("Face: "+side,rx()+6,transformTop()-transformScroll,panelWidth()-8,false,()->{faceIndex++;clearWidgets();init();});
                    double[] uv=document.uv(history.current(),selected,side);int start=transformTop()+28-transformScroll;
                    for(int i=0;i<4;i++) {
                        int y=start+i*23;if(y<transformTop()||y+20>transformBottom())continue;
                        EditBox b=new EditBox(font,rx()+6,y,panelWidth()-14,20,Component.literal("UV "+(i+1)));
                        b.setValue(Double.toString(uv[i]));uvInputs[i]=b;addRenderableWidget(b);
                    }
                    button("Apply UV",rx()+6,height-68,panelWidth()-14,true,!invalidTransform,false,()->applyUv(side));
                }
            } catch(FormzException e){message=e.getMessage();}
        } else {
            double[][] values=null;
            if(selected>=0)try{var tr=document.transform(history.current(),selected);values=new double[][]{tr.position(),tr.size(),document.pivot(history.current(),selected),tr.rotation()};}
            catch(FormzException e){message=e.getMessage();}
            int cell=Math.max(22,(panelWidth()-18)/3);
            for(int r=0;r<4;r++)for(int a=0;a<3;a++) {
                int y=transformTop()+r*46+16-transformScroll;
                if(y<transformTop()||y+20>transformBottom())continue;
                int row=r,col=a;double v=values==null?0:values[row][col];inputValues[row][col]=v;
                invalidInputs[row][col]=values!=null&&transformDraft[row][col]!=null&&!validTransformValue(row,col,transformDraft[row][col]);
                EditBox b=new EditBox(font,rx()+6+a*(cell+2),y,cell,20,Component.literal("XYZ".substring(a,a+1)));
                b.setMaxLength(24);b.setValue(values==null?"":transformDraft[row][col]!=null?transformDraft[row][col]:numberText(v));
                if(values==null){b.setEditable(false);b.active=false;}
                else b.setResponder(text->{
                    transformDraft[row][col]=text;transformEdited[row][col]=true;
                    boolean good=validTransformValue(row,col,text);invalidInputs[row][col]=!good;invalidTransform=hasInvalidInput();
                    b.setTextColor(good?0xFFFFFFFF:0xFFFF7777);message=good?"":"Enter a finite number; Size must be positive.";
                });
                if(invalidInputs[row][col])b.setTextColor(0xFFFF7777);
                inputs[row][col]=b;addRenderableWidget(b);
            }
            invalidTransform=hasInvalidInput();
            button("Apply Transform",rx()+6,height-72,panelWidth()-14,false,selected>=0&&!invalidTransform,false,this::applyTransform);
            int half=(panelWidth()-17)/2;
            button("Copy",rx()+6,height-44,half,false,selected>=0,false,()->{
                JsonObject next=history.current();try{selected=document.duplicate(next,selected);mutate(next);}catch(FormzException e){message=e.getMessage();}
            });
            button("Delete Cube",rx()+11+half,height-44,half,false,selected>=0,true,()->{
                JsonObject next=history.current();try{document.remove(next,selected);selected=-1;mutate(next);}catch(FormzException e){message=e.getMessage();}
            });
        }
    }
    private void select(int index){selected=index;faceIndex=0;confirmDiscard=false;clearTransformDraft();clearWidgets();init();}
    private void scrollOutlinerAt(double y) {
        List<Entry> items;try{items=entries();}catch(FormzException e){return;}
        int max=outlinerMax(items),travel=Math.max(1,outlinerTrackHeight()-outlinerThumbHeight(items));
        setOutlinerScroll((int)Math.round((y-listY()-outlinerThumbHeight(items)/2.0)*max/travel));
    }
    private void scrollTransformAt(double y) {
        int travel=Math.max(1,transformBottom()-transformTop()-Math.max(18,(transformBottom()-transformTop())*(transformBottom()-transformTop())/
                Math.max(1,transformBottom()-transformTop()+transformMaxScroll())));
        transformScroll=Math.max(0,Math.min(transformMaxScroll(),(int)Math.round((y-transformTop())*transformMaxScroll()/travel)));
        clearWidgets();init();
    }
    private String numberText(double value) {
        return String.format(Locale.ROOT,"%.2f",value).replaceAll("0+$","").replaceAll("\\.$","");
    }
    private boolean validTransformValue(int row,int column,String text) {
        try {
            double n=Double.parseDouble(text);if(!Double.isFinite(n))return false;
            return row==1?n>0&&n<=1024:row==3?Math.abs(n)<=360:Math.abs(n)<=1024;
        } catch(NumberFormatException e){return false;}
    }
    private boolean hasInvalidInput() {
        for(int r=0;r<4;r++)for(int a=0;a<3;a++)if(transformDraft[r][a]!=null&&!validTransformValue(r,a,transformDraft[r][a]))return true;
        return false;
    }
    private void clearTransformDraft() {
        for(int r=0;r<4;r++)for(int a=0;a<3;a++) {transformDraft[r][a]=null;transformEdited[r][a]=false;invalidInputs[r][a]=false;}
        invalidTransform=false;
    }
    private void applyTransform() {
        if(selected<0){message="Select a cube first.";return;}
        try {
            if(hasInvalidInput()){invalidTransform=true;message="Fix the red transform inputs before applying.";return;}
            var current=document.transform(history.current(),selected);
            double[][] v={current.position().clone(),current.size().clone(),document.pivot(history.current(),selected),current.rotation().clone()};
            for(int r=0;r<4;r++)for(int a=0;a<3;a++) {
                String draft=transformDraft[r][a];
                if(transformEdited[r][a]&&draft!=null)v[r][a]=Double.parseDouble(draft);
            }
            JsonObject next=history.current();
            document.transform(next,selected,new CubeModelDocument.Transform(v[0],v[1],v[3]));
            document.pivot(next,selected,v[2]);scene=document.scene(next);history.replace(next);revision++;
            clearTransformDraft();message="Transform applied.";clearWidgets();init();
        } catch(Exception e){message=e.getMessage()==null?"Invalid transform":e.getMessage();}
    }
    private void applyUv(String side) {
        try {
            double[] values=new double[4];for(int i=0;i<4;i++)values[i]=Double.parseDouble(uvInputs[i].getValue());
            JsonObject next=history.current();document.uv(next,selected,side,values);mutate(next);
        } catch(Exception e){message=e.getMessage()==null?"Invalid UV":e.getMessage();}
    }
    private void save() {
        Path temp=null;
        try {
            if(scene.mesh().triangles().isEmpty())throw new FormzException("Add a visible cube before saving.");
            JsonObject root=history.current();
            temp=Files.createTempDirectory("formz-model-");
            String name="studio_"+UUID.randomUUID().toString().replace("-","")+(blockbench?".bbmodel":".json");
            Path file=temp.resolve(name);
            Files.writeString(file,new GsonBuilder().setPrettyPrinting().create().toJson(root));
            String relative=store.importAsset(namespace,file,false);
            apply.accept(relative);history.markSaved();minecraft.gui.setScreen(parent);
        } catch(Exception e){message=e.getMessage()==null?"Could not save model":e.getMessage();}
        finally {if(temp!=null)try(var files=Files.list(temp)){for(Path p:files.toList())Files.deleteIfExists(p);Files.deleteIfExists(temp);}catch(Exception ignored){}}
    }
    private boolean inside(double x,double y){return x>=vx() && x<vx()+vw() && y>=vy() && y<vy()+vh();}
    private PreviewRenderer.Point project(double x,double y,double z) {
        var view=preview.view();return view==null?null:view.project(x,y,z);
    }
    private TransformGizmo gizmo() {
        try {
            if(selected<0 || preview.view()==null)return null;
            var t=document.transform(history.current(),selected);double[] p=t.position(),s=t.size();
            double[] c=tool==Tool.ROTATE || tool==Tool.PIVOT?document.pivot(history.current(),selected):p.clone();
            if(tool!=Tool.ROTATE && tool!=Tool.PIVOT)for(int i=0;i<3;i++)c[i]+=s[i]/2;
            return new TransformGizmo(preview.view(),c[0]/16,c[1]/16,c[2]/16,40);
        } catch(Exception e){return null;}
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice) {
        int backW=width<300?34:42; if(!(e.x()>=4 && e.x()<4+backW && e.y()>=4 && e.y()<24))confirmDiscard=false;
        if(e.button()==InputConstants.MOUSE_BUTTON_LEFT && e.x()>=left()-9 && e.x()<left() && e.y()>=listY() && e.y()<height-30) {
            dragOutlinerScroll=true;scrollDragY=e.y();scrollOutlinerAt(e.y());return true;
        }
        if(e.button()==InputConstants.MOUSE_BUTTON_LEFT && e.x()>=width-9 && e.x()<width && e.y()>=transformTop() && e.y()<transformBottom() && transformMaxScroll()>0) {
            dragTransformScroll=true;scrollDragY=e.y();scrollTransformAt(e.y());return true;
        }
        if(uvMode && inside(e.x(),e.y()))return true;
        if(!inside(e.x(),e.y()) || preview.view()==null)return super.mouseClicked(e,twice);
        startX=lastX=e.x();startY=lastY=e.y();
        if(e.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            dragGizmo=gizmo();
            dragAxis=dragGizmo==null || tool==Tool.SELECT?-1:dragGizmo.pick(e.x()-vx(),e.y()-vy(),tool==Tool.ROTATE,7);
            if(dragAxis>=0) {dragStart=history.current();history.beginGesture();dragTransform=true;return true;}
            int pick=preview.pick(e.x()-vx(),e.y()-vy());selected=pick;faceIndex=0;clearTransformDraft();
            clearWidgets();init();
            if(pick<0){dragView=true;pan=false;}
            return true;
        }
        if(e.button()==InputConstants.MOUSE_BUTTON_RIGHT){dragView=true;pan=true;return true;}
        return super.mouseClicked(e,twice);
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy) {
        if(dragOutlinerScroll){scrollOutlinerAt(e.y());scrollDragY=e.y();return true;}
        if(dragTransformScroll){scrollTransformAt(e.y());scrollDragY=e.y();return true;}
        if(dragTransform) {
            if(dragGizmo==null)return true;
            double units=dragGizmo.move(dragAxis,e.x()-startX,e.y()-startY)*16;
            units=Math.round(units*(e.hasShiftDown()?1:4))/(e.hasShiftDown()?1:4);
            try {
                var t=document.transform(dragStart,selected);double[] p=t.position().clone(),s=t.size().clone(),r=t.rotation().clone();
                if(tool==Tool.MOVE)p[dragAxis]+=units;
                if(tool==Tool.SIZE)s[dragAxis]=Math.max(.25,s[dragAxis]+units);
                if(tool==Tool.ROTATE) {
                    if(!blockbench)Arrays.fill(r,0);
                    double angle=dragGizmo.rotation(dragAxis,startX-vx(),startY-vy(),e.x()-vx(),e.y()-vy());
                    r[dragAxis]=Math.max(-360,Math.min(360,r[dragAxis]+Math.round(angle/(e.hasShiftDown()?1:5))*(e.hasShiftDown()?1:5)));
                }
                JsonObject next=dragStart.deepCopy();
                if(tool==Tool.PIVOT) {double[] pivot=document.pivot(dragStart,selected);pivot[dragAxis]+=units;document.pivot(next,selected,pivot);}
                else document.transform(next,selected,new CubeModelDocument.Transform(p,s,r));
                var updated=document.scene(next);history.updateGesture(next);scene=updated;revision++;message="";
            } catch(Exception ex){message=ex.getMessage()==null?"Invalid transform":ex.getMessage();}
            return true;
        }
        if(dragView) {
            if(pan){panX+=e.x()-lastX;panY+=e.y()-lastY;}
            else {yaw-=(e.x()-lastX)*.6;pitch=Math.max(-85,Math.min(85,pitch+(e.y()-lastY)*.6));}
            lastX=e.x();lastY=e.y();return true;
        }
        return super.mouseDragged(e,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent e) {
        if(dragOutlinerScroll||dragTransformScroll){dragOutlinerScroll=dragTransformScroll=false;return true;}
        if(dragTransform){history.endGesture();dragTransform=false;dragAxis=-1;clearWidgets();init();return true;}
        if(dragView){dragView=false;return true;}return super.mouseReleased(e);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(x<left() && y>=listY() && y<height-30) {
            List<Entry> items;try{items=entries();}catch(FormzException e){return true;}
            if(outlinerMax(items)>0){setOutlinerScroll(first+(sy>0?-1:1));return true;}
        }
        if(x>=rx() && y>=transformTop() && y<transformBottom() && transformMaxScroll()>0) {
            transformScroll=Math.max(0,Math.min(transformMaxScroll(),transformScroll+(sy>0?-28:28)));
            clearWidgets();init();return true;
        }
        if(inside(x,y)){zoom=Math.max(.2,Math.min(5,zoom*Math.pow(1.15,sy)));return true;}
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean keyPressed(KeyEvent e) {
        if(confirmDiscard && e.key()!=InputConstants.KEY_ESCAPE)confirmDiscard=false;
        if(e.key()==InputConstants.KEY_RETURN || e.key()==InputConstants.KEY_NUMPADENTER) {
            for(var row:inputs)for(var b:row)if(b!=null&&b.isFocused()){applyTransform();return true;}
        }
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Z){clearTransformDraft();history.undo();selected=-1;rebuild(false);return true;}
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Y){clearTransformDraft();history.redo();selected=-1;rebuild(false);return true;}
        if(e.hasControlDown() && e.key()==InputConstants.KEY_S){save();return true;}
        for(var row:inputs)for(var b:row)if(b!=null && b.isFocused())return super.keyPressed(e);
        Tool next=switch(e.key()){case InputConstants.KEY_G->Tool.MOVE;case InputConstants.KEY_S->Tool.SIZE;
            case InputConstants.KEY_R->Tool.ROTATE;default->null;};
        if(next!=null){tool=next;clearWidgets();init();return true;}return super.keyPressed(e);
    }
    private void segment(GuiGraphicsExtractor g,double x,double y,double ex,double ey,int color) {
        int n=Math.min(1024,Math.max(1,(int)Math.ceil(Math.max(Math.abs(ex-x),Math.abs(ey-y)))));
        for(int i=0;i<=n;i++){int a=(int)Math.round(x+(ex-x)*i/n),b=(int)Math.round(y+(ey-y)*i/n);g.fill(a,b,a+2,b+2,color);}
    }
    private void drawUvCanvas(GuiGraphicsExtractor g) {
        g.fill(vx(),vy(),vx()+vw(),vy()+vh(),0xFF222830);
        if(texture==null){g.text(font,"No texture is assigned to this model.",vx()+12,vy()+12,0xFFB9C8C1,false);return;}
        if(uvTexture==null) {
            double scale=Math.min(1,1024.0/Math.max(texture.getWidth(),texture.getHeight()));
            int w=Math.max(1,(int)(texture.getWidth()*scale)),h=Math.max(1,(int)(texture.getHeight()*scale));
            uvTexture=new DynamicTexture("FormZ UV",w,h,false);var pixels=uvTexture.getPixels();
            for(int py=0;py<h;py++)for(int px=0;px<w;px++) {
                int c=texture.getRGB(px*texture.getWidth()/w,py*texture.getHeight()/h);
                pixels.setPixelABGR(px,py,(c&0xFF00FF00)|((c>>16)&255)|((c&255)<<16));
            }
            Minecraft.getInstance().getTextureManager().register(textureId,uvTexture);uvTexture.upload();
        }
        int maxW=Math.max(8,vw()-32),maxH=Math.max(8,vh()-32);
        double scale=Math.min((double)maxW/texture.getWidth(),(double)maxH/texture.getHeight());
        int drawW=Math.max(1,(int)Math.round(texture.getWidth()*scale)),drawH=Math.max(1,(int)Math.round(texture.getHeight()*scale));
        int x=vx()+(vw()-drawW)/2,y=vy()+(vh()-drawH)/2;
        for(int py=0;py<drawH;py+=12)for(int px=0;px<drawW;px+=12)
            g.fill(x+px,y+py,x+Math.min(drawW,px+12),y+Math.min(drawH,py+12),
                    ((px/12+py/12)&1)==0?0xFF303841:0xFF252C34);
        g.blit(textureId,x,y,x+drawW,y+drawH,0,1,0,1);
        if(selected>=0)try {
            var faces=document.faces(history.current(),selected);
            if(faces.isEmpty())return;
            double[] uv=document.uv(history.current(),selected,faces.get(Math.floorMod(faceIndex,faces.size()))),sz=document.uvSize(history.current());
            double a=x+drawW*uv[0]/sz[0],b=y+drawH*uv[1]/sz[1],c=x+drawW*uv[2]/sz[0],d=y+drawH*uv[3]/sz[1];
            segment(g,a,b,c,b,0xFFFFD474);segment(g,c,b,c,d,0xFFFFD474);
            segment(g,c,d,a,d,0xFFFFD474);segment(g,a,d,a,b,0xFFFFD474);
        } catch(FormzException ignored) {}
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF171B20);
        g.fill(0,0,width,25,0xFF20262D);
        g.fill(0,25,width,49,0xFF20262D);
        g.fill(0,50,left()+2,height-25,0xFF20262D);
        g.fill(rx()-2,50,width,height-25,0xFF20262D);
        String title=modelTitle+(history.dirty()?" *":"");int undoX=width-(width<300?52:66)-4-42*2-6;
        String shortTitle=clipped(title,Math.max(20,undoX-68));g.text(font,shortTitle,60,10,0xFFCDD9E5,false);
        int titleW=Math.max(20,undoX-68);
        if(font.width(title)>titleW && mx>=60 && mx<60+titleW && my>=4 && my<24)
            g.setTooltipForNextFrame(font,Component.literal(title),mx,my);
        g.text(font,"OUTLINER",5,vy()+5,0xFF9CAEBF,false);
        g.text(font,uvMode?"FACE UV":"TRANSFORM",rx()+6,vy()+5,0xFF9CAEBF,false);
        if(scene!=null) {
            g.enableScissor(vx(),vy(),vx()+vw(),vy()+vh());
            if(uvMode) drawUvCanvas(g);
            else {
                preview.draw(g,vx(),vy(),vw(),vh(),bounds,camera(),scene.mesh(),texture,StructureSize.SINGLE,
                        "model-"+revision,selected,true,grid,scene.elementIds());
                if(showGuides)ShapeGuides.draw(g,preview.view(),vx(),vy(),guides,guideSize);
                var gizmo=gizmo();
                if(gizmo!=null && tool!=Tool.SELECT) {
                    int[] colors={0xFFE55B59,0xFF66C979,0xFF5999F0};
                    for(int i=0;i<3;i++) {
                        if(tool==Tool.ROTATE) {
                            var prev=gizmo.ring(i,0);
                            for(int j=1;j<=64;j++){var p=gizmo.ring(i,j*Math.PI/32);segment(g,vx()+prev.x(),vy()+prev.y(),vx()+p.x(),vy()+p.y(),colors[i]);prev=p;}
                        } else {
                            var o=gizmo.center();var p=gizmo.axis(i);double px=vx()+p.x(),py=vy()+p.y();
                            segment(g,vx()+o.x(),vy()+o.y(),px,py,colors[i]);g.fill((int)px-3,(int)py-3,(int)px+4,(int)py+4,colors[i]);
                        }
                    }
                }
            }
            g.disableScissor();
        }
        if(selected<0)g.text(font,"No Selection",rx()+6,transformTop()+4,0xFF9CAEBF,false);
        if(!uvMode) {
            String[] labels={"Position","Size","Pivot","Rotation"};
            for(int r=0;r<4;r++) {
                int y=transformTop()+r*46-transformScroll;
                if(y>=transformTop() && y+14<=transformBottom())g.text(font,labels[r],rx()+6,y,0xFFCDD9E5,false);
            }
        } else {
            g.text(font,"Texture UV coordinates",rx()+6,transformTop()+3,0xFFCDD9E5,false);
        }
        List<Entry> items;try{items=entries();}catch(FormzException e){items=List.of();}
        int count=outlinerCount(),track=outlinerTrackHeight(),thumb=outlinerThumbHeight(items);
        if(items.isEmpty())g.text(font,"No cubes in model.",8,listY()+4,0xFF9CAEBF,false);
        if(items.size()>count && track>0) {
            int max=outlinerMax(items),ty=listY()+(track-thumb)*first/Math.max(1,max);
            g.fill(left()-7,listY(),left()-4,listY()+track,0xFF171B20);
            g.fill(left()-7,ty,left()-4,ty+thumb,0xFF778695);
        }
        if(transformMaxScroll()>0) {
            int trackH=Math.max(1,transformBottom()-transformTop()),thumbH=Math.max(18,trackH*trackH/(trackH+transformMaxScroll()));
            int ty=transformTop()+(trackH-thumbH)*transformScroll/transformMaxScroll();
            g.fill(width-7,transformTop(),width-4,transformTop()+trackH,0xFF171B20);
            g.fill(width-7,ty,width-4,ty+thumbH,0xFF778695);
        }
        String status=message.isEmpty()?"Empty: orbit | Right: pan | Scroll: zoom":message;
        g.text(font,font.plainSubstrByWidth(status,Math.max(1,vw()-8)),vx()+4,height-17,message.isEmpty()?0xFF9CAEBF:0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
        for(int r=0;r<4;r++)for(int a=0;a<3;a++)if(invalidInputs[r][a]&&inputs[r][a]!=null) {
            var b=inputs[r][a];int c=0xFFFF5555;
            g.fill(b.getX()-1,b.getY()-1,b.getRight()+1,b.getY()+1,c);g.fill(b.getX()-1,b.getBottom()-1,b.getRight()+1,b.getBottom()+1,c);
            g.fill(b.getX()-1,b.getY(),b.getX()+1,b.getBottom(),c);g.fill(b.getRight()-1,b.getY(),b.getRight()+1,b.getBottom(),c);
        }
        if(confirmDiscard)g.text(font,"Press Back or Esc again to discard. Any other action keeps editing.",6,height-28,0xFFFFCC77,false);
    }
    @Override public void onClose() {
        if(history.dirty() && !confirmDiscard){confirmDiscard=true;return;}
        minecraft.gui.setScreen(parent);
    }
    @Override public void removed(){
        preview.close();
        if(uvTexture!=null){Minecraft.getInstance().getTextureManager().release(textureId);uvTexture=null;}
        super.removed();
    }
    @Override public boolean isPauseScreen(){return false;}
}
