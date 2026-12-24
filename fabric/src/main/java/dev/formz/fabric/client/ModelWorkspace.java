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
    private int selected=-1,first,revision,dragAxis=-1;
    private Tool tool=Tool.SELECT;
    private boolean grid=true,dragView,pan,dragTransform,confirmDiscard;
    private double lastX,lastY,startX,startY;
    private JsonObject dragStart;
    private final EditBox[][] inputs=new EditBox[4][3];
    private TransformGizmo dragGizmo;
    private String message="";
    private int left(){return Math.min(112,Math.max(70,width/6));}
    private int right(){return Math.min(180,Math.max(112,width/4));}
    private int vx(){return left()+4;}
    private int vw(){return Math.max(24,width-left()-right()-8);}
    private int vy(){return 54;}
    private int vh(){return Math.max(24,height-82);}
    private int rx(){return width-right();}
    private int panelWidth(){return right()-12;}
    private int listY(){return vy()+(height>=300?100:height>=200?72:20);}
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
        private final boolean on;
        Flat(String label,int x,int y,int w,boolean on,Runnable action) {
            super(x,y,w,20,Component.literal(label),b->action.run(),DEFAULT_NARRATION);this.on=on;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(getX(),getY(),getRight(),getBottom(),on?0xFF347BC3:isHoveredOrFocused()?0xFF384552:0xFF252C34);
            String s=font.plainSubstrByWidth(getMessage().getString(),getWidth()-4);
            g.text(font,s,getX()+(getWidth()-font.width(s))/2,getY()+6,active?0xFFE5ECF3:0xFF707980,false);
        }
    }
    private void button(String text,int x,int y,int w,boolean on,Runnable action) {
        addRenderableWidget(new Flat(text,x,y,Math.max(18,w),on,action));
    }
    private void action(Runnable action) {
        try {action.run();rebuild(false);} catch(RuntimeException e){message=e.getMessage();}
    }
    private void mutate(JsonObject next) {
        try {document.scene(next);history.replace(next);rebuild(false);}
        catch(FormzException e){message=e.getMessage();}
    }
    @Override protected void init() {
        int x=4, unit=Math.min(45,Math.max(18,(width-36)/9));
        for(Tool t:Tool.values()) {
            String label=switch(t){case SELECT->"Select";case MOVE->"Move";case SIZE->"Size";case PIVOT->"Pivot";case ROTATE->"Rotate";};
            int w=unit;
            button(label,x,27,w,t==tool,()->{tool=t;clearWidgets();init();});x+=w+3;
        }
        button("Grid",x,27,unit,grid,()->{grid=!grid;clearWidgets();init();});x+=unit+3;
        button("Frame",x,27,unit,false,()->rebuild(true));x+=unit+3;
        if(x+24<=width) {
            int uvWidth=Math.min(30,width-x-4);
            button("UV",x,27,uvWidth,uvMode,()->{uvMode=!uvMode;clearWidgets();init();});x+=uvWidth+3;
            if(guides!=null && x+40<=width)button("Shapes",x,27,40,showGuides,()->{
                showGuides=!showGuides;rebuild(true);
            });
        }
        button("Undo",4,4,42,false,()->{history.undo();selected=-1;rebuild(false);});
        button("Redo",49,4,42,false,()->{history.redo();selected=-1;rebuild(false);});
        button("Save copy",94,4,66,true,this::save);
        button("Back",width-46,4,42,false,this::onClose);
        boolean compact=height<230;
        button("+ Cube",4,54+vh()+3,Math.min(60,left()-8),false,()->{
            JsonObject next=history.current();
            try{selected=document.add(next);mutate(next);}catch(FormzException e){message=e.getMessage();}
        });
        int row=0,count=Math.max(1,(vy()+vh()-listY()-28)/20);
        List<Entry> cubes;
        try {cubes=entries();}catch(FormzException e){cubes=List.of();}
        first=Math.min(first,Math.max(0,cubes.size()-count));
        for(int i=first;i<cubes.size() && row<count;i++,row++) {
            Entry entry=cubes.get(i);int indent=Math.min(entry.depth()*6,left()/3);
            button(entry.label(),4+indent,listY()+row*20,left()-6-indent,entry.index()==selected && selected>=0,()->{
                if(entry.group()!=null) {if(!collapsed.remove(entry.group()))collapsed.add(entry.group());clearWidgets();init();}
                else select(entry.index());
            });
        }
        if(cubes.size()>count) {
            button("<",4,vy()+vh()-20,(left()-8)/2,false,()->{first=Math.max(0,first-count);clearWidgets();init();});
            button(">",left()/2,vy()+vh()-20,(left()-8)/2,false,()->{first+=count;clearWidgets();init();});
        }
        if(selected<0)return;
        try {
            if(uvMode) {
                var faces=document.faces(history.current(),selected);
                if(faces.isEmpty())return;
                faceIndex=Math.floorMod(faceIndex,faces.size());String side=faces.get(faceIndex);
                button("Face: "+side,rx()+6,vy()+22,panelWidth(),false,()->{faceIndex++;clearWidgets();init();});
                double[] uv=document.uv(history.current(),selected,side);
                int cell=Math.max(24,(panelWidth()-4)/2);
                for(int i=0;i<4;i++) {
                    EditBox b=new EditBox(font,rx()+6+(i%2)*(cell+3),vy()+54+(i/2)*24,cell,20,Component.literal("UV "+i));
                    b.setValue(Double.toString(uv[i]));uvInputs[i]=b;addRenderableWidget(b);
                }
                button("Apply UV",rx()+6,vy()+106,panelWidth(),false,()->{
                    try {double[] v=new double[4];for(int i=0;i<4;i++)v[i]=Double.parseDouble(uvInputs[i].getValue());
                        JsonObject next=history.current();document.uv(next,selected,side,v);mutate(next);
                    } catch(Exception e){message=e.getMessage()==null?"Invalid UV":e.getMessage();}
                });
                return;
            }
            var tr=document.transform(history.current(),selected);
            double[][] values={tr.position(),tr.size(),document.pivot(history.current(),selected),tr.rotation()};
            int cell=Math.max(20,(panelWidth()-8)/3);
            for(int r=0;r<4;r++) for(int a=0;a<3;a++) {
                EditBox b=new EditBox(font,rx()+6+a*(cell+2),vy()+(compact?17:27)+r*(compact?21:30),cell,18,Component.literal("XYZ".substring(a,a+1)));
                b.setMaxLength(12);b.setValue(String.format(Locale.ROOT,"%.4f",values[r][a]).replaceAll("0+$","").replaceAll("\\.$",""));
                inputs[r][a]=b;addRenderableWidget(b);
            }
            button("Apply transform",rx()+6,compact?vy()+102:vy()+139,panelWidth(),false,this::applyTransform);
            int half=(panelWidth()-3)/2;
            button("Copy",rx()+6,compact?height-22:vy()+161,half,false,()->{
                JsonObject next=history.current();try{selected=document.duplicate(next,selected);mutate(next);}catch(FormzException e){message=e.getMessage();}
            });
            button("Delete",rx()+9+half,compact?height-22:vy()+161,half,false,()->{
                JsonObject next=history.current();try{document.remove(next,selected);selected=-1;mutate(next);}catch(FormzException e){message=e.getMessage();}
            });
        } catch(FormzException e){message=e.getMessage();}
    }
    private void select(int index){selected=index;faceIndex=0;confirmDiscard=false;clearWidgets();init();}
    private void applyTransform() {
        try {
            double[][] v=new double[4][3];
            for(int r=0;r<4;r++)for(int a=0;a<3;a++)v[r][a]=Double.parseDouble(inputs[r][a].getValue());
            JsonObject next=history.current();
            document.transform(next,selected,new CubeModelDocument.Transform(v[0],v[1],v[3]));
            document.pivot(next,selected,v[2]);mutate(next);
        } catch(Exception e){message=e.getMessage()==null?"Invalid transform":e.getMessage();}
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
        if(!inside(e.x(),e.y()) || preview.view()==null)return super.mouseClicked(e,twice);
        startX=lastX=e.x();startY=lastY=e.y();
        if(e.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            dragGizmo=gizmo();
            dragAxis=dragGizmo==null || tool==Tool.SELECT?-1:dragGizmo.pick(e.x()-vx(),e.y()-vy(),tool==Tool.ROTATE,7);
            if(dragAxis>=0) {dragStart=history.current();history.beginGesture();dragTransform=true;return true;}
            int pick=preview.pick(e.x()-vx(),e.y()-vy());selected=pick;faceIndex=0;
            clearWidgets();init();
            if(pick<0){dragView=true;pan=false;}
            return true;
        }
        if(e.button()==InputConstants.MOUSE_BUTTON_RIGHT){dragView=true;pan=true;return true;}
        return super.mouseClicked(e,twice);
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy) {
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
        if(dragTransform){history.endGesture();dragTransform=false;dragAxis=-1;clearWidgets();init();return true;}
        if(dragView){dragView=false;return true;}return super.mouseReleased(e);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(inside(x,y)){zoom=Math.max(.2,Math.min(5,zoom*Math.pow(1.15,sy)));return true;}
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean keyPressed(KeyEvent e) {
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Z){history.undo();selected=-1;rebuild(false);return true;}
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Y){history.redo();selected=-1;rebuild(false);return true;}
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
    private void drawTexture(GuiGraphicsExtractor g) {
        int x=5,y=vy()+18,side=Math.min(height>=300?64:40,left()-10);
        g.text(font,"UV / Texture",5,vy()+5,0xFF9CAEBF,false);
        for(int j=0;j<side;j+=8)for(int i=0;i<side;i+=8)
            g.fill(x+i,y+j,x+Math.min(side,i+8),y+Math.min(side,j+8),
                    ((i/8+j/8)&1)==0?0xFF303841:0xFF252C34);
        if(texture==null) {g.text(font,"No texture",x,y+side/2-4,0xFFB9C8C1,false);return;}
        if(uvTexture==null) {
            int w=Math.min(256,texture.getWidth()),h=Math.min(256,texture.getHeight());
            uvTexture=new DynamicTexture("FormZ UV",w,h,false);
            var pixels=uvTexture.getPixels();
            for(int py=0;py<h;py++)for(int px=0;px<w;px++) {
                int c=texture.getRGB(px*texture.getWidth()/w,py*texture.getHeight()/h);
                pixels.setPixelABGR(px,py,(c&0xFF00FF00)|((c>>16)&255)|((c&255)<<16));
            }
            Minecraft.getInstance().getTextureManager().register(textureId,uvTexture);uvTexture.upload();
        }
        g.blit(textureId,x,y,x+side,y+side,0,1,0,1);
        if(uvMode && selected>=0)try {
            var root=history.current();var faces=document.faces(root,selected);
            if(faces.isEmpty())return;
            double[] uv=document.uv(root,selected,faces.get(Math.floorMod(faceIndex,faces.size()))),sz=document.uvSize(root);
            double a=x+side*uv[0]/sz[0],b=y+side*uv[1]/sz[1],c=x+side*uv[2]/sz[0],d=y+side*uv[3]/sz[1];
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
        if(width>240)g.text(font,font.plainSubstrByWidth("FormZ / Model Editor",width-218),166,10,0xFFCDD9E5,false);
        if(height>=200)drawTexture(g);
        g.text(font,"OUTLINER",5,listY()-13,0xFF9CAEBF,false);
        g.text(font,uvMode?"FACE UV":"TRANSFORM",rx()+6,vy()+5,0xFF9CAEBF,false);
        if(selected>=0 && !uvMode) {
            String[] labels={"Position","Size","Pivot Point","Rotation"};
            boolean compact=height<230;
            for(int r=0;r<4;r++)g.text(font,labels[r],rx()+6,vy()+(compact?4:16)+r*(compact?21:30),0xFFCDD9E5,false);
        } else if(selected<0) g.text(font,"No Selection",rx()+6,vy()+28,0xFF9CAEBF,false);
        else if(uvMode) g.text(font,"U1 / V1 / U2 / V2",rx()+6,vy()+44,0xFF9CAEBF,false);
        if(scene!=null) {
            g.enableScissor(vx(),vy(),vx()+vw(),vy()+vh());
            preview.draw(g,vx(),vy(),vw(),vh(),bounds,camera(),scene.mesh(),texture,StructureSize.SINGLE,
                    "model-"+revision,selected,true,grid,scene.elementIds());
            if(showGuides)ShapeGuides.draw(g,preview.view(),vx(),vy(),guides,guideSize);
            var gizmo=gizmo();
            if(gizmo!=null && tool!=Tool.SELECT) {
                int[] colors={0xFFE55B59,0xFF66C979,0xFF5999F0};
                for(int i=0;i<3;i++) {
                    if(tool==Tool.ROTATE) {
                        var prev=gizmo.ring(i,0);
                        for(int j=1;j<=64;j++) {var p=gizmo.ring(i,j*Math.PI/32);
                            segment(g,vx()+prev.x(),vy()+prev.y(),vx()+p.x(),vy()+p.y(),colors[i]);prev=p;}
                    } else {
                        var o=gizmo.center();var p=gizmo.axis(i);double x=vx()+p.x(),y=vy()+p.y();
                        segment(g,vx()+o.x(),vy()+o.y(),x,y,colors[i]);
                        g.fill((int)x-3,(int)y-3,(int)x+4,(int)y+4,colors[i]);
                    }
                }
            }
            g.disableScissor();
        }
        String status=message.isEmpty()?"Empty: orbit | Right: pan | Scroll: zoom":message;
        g.text(font,font.plainSubstrByWidth(status,Math.max(1,vw()-8)),vx()+4,height-17,message.isEmpty()?0xFF9CAEBF:0xFFFFCC77,false);
        if(confirmDiscard)g.text(font,"Press Back again to discard changes.",6,height-28,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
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
