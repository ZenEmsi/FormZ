package dev.formz.fabric.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.Box;
import dev.formz.core.content.CollisionPreset;
import dev.formz.core.content.CollisionDetection;
import dev.formz.core.content.HitboxConfig;
import dev.formz.core.content.StructureSize;
import dev.formz.core.io.Json;
import dev.formz.core.model.Mesh;
import dev.formz.core.studio.PreviewRenderer;
import dev.formz.core.studio.ProjectHistory;
import dev.formz.core.studio.ShapeDocument;
import dev.formz.core.studio.TransformGizmo;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.function.Consumer;

/** Visual editing of cell shapes or independent seats over the content model. */
final class ShapeWorkspace extends Screen {
    private enum Tool { SELECT, MOVE, SIZE, ROTATE }
    private final Screen parent;
    private final Consumer<JsonObject> apply;
    private final ProjectHistory history;
    private final boolean seats;
    private final Mesh mesh;
    private final BufferedImage image;
    private final StructureSize size;
    private final double[] bounds;
    private final StudioPreview preview=new StudioPreview();
    private final EditBox[][] inputs=new EditBox[3][3];
    private final EditBox[][] collisionGridInputs=new EditBox[2][3];
    private EditBox idInput;
    private EditBox range;
    private int selected,first,axis=-1;
    private int settingsScroll;
    private int issueCursor;
    private CollisionDetection.Result detection;
    private final Set<String> hiddenPreviewIds=new HashSet<>();
    private Tool tool=Tool.MOVE;
    private boolean grid=true,shapes=true,showDetectionWarnings=true,drag,orbit,pan,discard;
    private double yaw=35,pitch=25,zoom=1,panX,panY,startX,startY,lastX,lastY;
    private JsonObject original;
    private TransformGizmo dragGizmo;
    private String message="";
    private int helpIndex;
    ShapeWorkspace(Screen parent,JsonObject root,boolean seats,Mesh mesh,BufferedImage image,
                   double[] bounds,StructureSize size,Consumer<JsonObject> apply) {
        super(Component.literal(seats?"Seat Editor":"Collision Manager"));
        this.parent=parent;this.seats=seats;this.mesh=mesh;this.image=image;this.bounds=bounds;this.size=size;this.apply=apply;
        JsonObject next=root.deepCopy();
        if(seats)ShapeDocument.prepareSeats(next);else ShapeDocument.prepareCollisions(next,size);
        history=new ProjectHistory(next);
        if(!seats)refreshDetection();
    }
    private int left(){return Math.min(150,Math.max(width<500?80:120,width/5));}
    private int right(){return Math.min(260,Math.max(width<500?132:198,(int)(width*.30)));}
    private int vx(){return left()+3;}
    private int vy(){return 52;}
    private int vw(){return Math.max(20,width-left()-right()-6);}
    private int vh(){return Math.max(20,height-78);}
    private int rx(){return width-right();}
    private int pw(){return right()-12;}
    private int settingsScrollMax(){return Math.max(0,340-Math.max(48,height-102));}
    private JsonArray list(JsonObject root) {
        return seats?root.getAsJsonObject("sitting").getAsJsonArray("points"):root.getAsJsonArray("collisions");
    }
    private JsonObject item(JsonObject root){return list(root).get(selected).getAsJsonObject();}
    private double[] transform(JsonObject root) throws FormzException {
        JsonObject o=item(root);
        if(!seats)return ShapeDocument.boxTransform(o);
        double[] p=Json.vector(o.get("position"),3,"position");
        return new double[]{p[0],p[1],p[2],0,0,0,o.has("rotation")?o.get("rotation").getAsDouble():0};
    }
    private void setTransform(JsonObject root,double[] t) throws FormzException {
        if(seats)ShapeDocument.setSeat(item(root),new double[]{t[0],t[1],t[2]},t[6],size);
        else ShapeDocument.setCollision(item(root),t,size,size.height()*(root.has("height")&&root.get("height").getAsString().equals("HALF_BLOCK")?.5:1));
    }
    private void rebuild(){clearWidgets();init();}
    private void refreshDetection() {
        JsonObject root=history.current();
        double maxHeight=size.height()*(root.has("height")&&root.get("height").isJsonPrimitive()
                &&root.get("height").getAsString().equals("HALF_BLOCK")?.5:1);
        detection=CollisionDetection.analyze(root,size,maxHeight);
    }
    private void detectAgain() {
        refreshDetection();
        message="Detection complete: "+detection.errors()+" errors, "+detection.warnings()+" warnings.";
        rebuild();
    }
    private void recheckDetection() {
        refreshDetection();
        message="Recheck complete: "+detection.errors()+" errors, "+detection.warnings()+" warnings.";
        rebuild();
    }
    private void resetCamera() {yaw=35;pitch=25;zoom=1;panX=0;panY=0;message="Camera reset.";}
    private void edit(Consumer<JsonObject> action) {
        try {JsonObject next=history.current();action.accept(next);history.replace(next);if(!seats)refreshDetection();rebuild();}
        catch(RuntimeException e){message=e.getMessage()==null?"Invalid settings":e.getMessage();}
    }
    private void button(String text,int x,int y,int w,boolean active,Runnable action) {
        button(text,x,y,w,active,action,text);
    }
    private void button(String text,int x,int y,int w,boolean active,Runnable action,String tooltip) {
        addRenderableWidget(new Flat(text,x,y,Math.max(18,w),active,action,tooltip));
    }
    private final class Flat extends Button {
        private final boolean on;
        Flat(String text,int x,int y,int w,boolean on,Runnable action,String tooltip) {
            super(x,y,w,20,Component.literal(text),b->action.run(),DEFAULT_NARRATION);this.on=on;
            setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(getX(),getY(),getRight(),getBottom(),on?0xFF347BC3:isHoveredOrFocused()?0xFF384552:0xFF252C34);
            String original=getMessage().getString();String s=font.plainSubstrByWidth(original,getWidth()-10);
            if(!s.equals(original))s=font.plainSubstrByWidth(original,Math.max(1,getWidth()-font.width("…")-10))+"…";
            g.text(font,s,getX()+(getWidth()-font.width(s))/2,getY()+6,0xFFE5ECF3,false);
        }
    }
    private void choose(int i){selected=i;discard=false;message=seats?"Seat selected.":"Edit this collision's shape, position, and size.";rebuild();}
    private void undo(boolean redo) {
        if(redo)history.redo();else history.undo();
        if(!seats)refreshDetection();
        selected=Math.max(0,Math.min(selected,list(history.current()).size()-1));rebuild();
    }
    private void add() {
        edit(root->{
            selected=seats?ShapeDocument.addSeat(root,size):ShapeDocument.addCollision(root,size);
            first=Math.max(0,selected-listRows()+1);
            if(!seats)message="New collision added. Choose Box, Stair, or Slab.";
        });
    }
    private int listRows(){return Math.max(1,(vh()-54)/(seats?20:36));}
    private String shapeName(JsonObject collision) {
        if(!collision.has("preset"))return "Custom";
        CollisionPreset preset=ShapeDocument.collisionPreset(collision);
        if(preset==CollisionPreset.FULL_BLOCK)return "Box";
        return switch(preset){case BOX->"Box";case STAIR->"Stair";case SLAB->"Slab";case FULL_BLOCK->"Box";};
    }
    private String shapeSize(JsonObject collision) {
        if(collision.has("grid_size")) {
            int[] values=ShapeDocument.collisionGrid(collision,"grid_size",new int[]{1,1,1});
            double y=values[1]*(ShapeDocument.collisionPreset(collision)==CollisionPreset.SLAB?.5:1);
            return values[0]+"×"+format(y)+"×"+values[2];
        }
        try {double[] t=ShapeDocument.boxTransform(collision);return format(t[3])+"×"+format(t[4])+"×"+format(t[5]);}
        catch(Exception ignored){return "—";}
    }
    private String issueSummary() {
        if(detection==null)return "Not checked";
        return left()<115?"E"+detection.errors()+" · W"+detection.warnings():
                "Errors "+detection.errors()+" · Warnings "+detection.warnings();
    }
    private void selectNextIssue() {
        if(detection==null){message="Run Detect Collisions to create validation results.";rebuild();return;}
        List<CollisionDetection.Issue> issues=detection.issues().stream()
                .filter(i->!i.id().isBlank()&&list(history.current()).asList().stream().anyMatch(e->e.isJsonObject()
                        &&e.getAsJsonObject().has("id")&&i.id().equals(e.getAsJsonObject().get("id").getAsString())))
                .toList();
        if(issues.isEmpty()){message=detection.issues().isEmpty()?"All collisions are valid.":detection.issues().getFirst().message();rebuild();return;}
        CollisionDetection.Issue issue=issues.get(Math.floorMod(issueCursor++,issues.size()));
        for(int i=0;i<list(history.current()).size();i++)if(issue.id().equals(list(history.current()).get(i).getAsJsonObject().get("id").getAsString())){
            selected=i;first=Math.max(0,Math.min(selected,Math.max(0,list(history.current()).size()-listRows())));break;
        }
        message=issue.message();rebuild();
    }
    private final class CollisionEntry extends Button {
        private final boolean active,warning,error;
        private final boolean chosen;
        private final String detail;
        CollisionEntry(int index,JsonObject collision,int x,int y,int w,boolean selected,Runnable action) {
            super(x,y,w,32,Component.literal("Collision "+(index+1)),b->action.run(),DEFAULT_NARRATION);
            chosen=selected;
            active=!collision.has("enabled")||collision.get("enabled").getAsBoolean();
            String id=collision.has("id")?collision.get("id").getAsString():"";
            List<CollisionDetection.Issue> issues=detection==null?List.of():detection.forCollision(id);
            error=issues.stream().anyMatch(v->v.severity()==CollisionDetection.Severity.ERROR);
            warning=issues.stream().anyMatch(v->v.severity()==CollisionDetection.Severity.WARNING);
            detail=shapeName(collision)+" · "+shapeSize(collision)+(active?"":" · Disabled");
            setTooltip(Tooltip.create(Component.literal(getMessage().getString()+"\n"+detail+"\nID: "+id)));
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            int color=isHoveredOrFocused()?0xFF384552:chosen?0xFF3B5B7C:error?0xFF713B3B:warning?0xFF645032:active?0xFF252C34:0xFF20252B;
            g.fill(getX(),getY(),getRight(),getBottom(),color);
            g.fill(getX(),getY(),getX()+3,getBottom(),error?0xFFE95B5B:warning?0xFFFFB45C:chosen?0xFF75B5EF:active?0xFF58636D:0xFF343B42);
            String name=getMessage().getString(),sub=detail;
            g.text(font,font.plainSubstrByWidth(name,getWidth()-12),getX()+7,getY()+4,0xFFE7EDF3,false);
            g.text(font,font.plainSubstrByWidth(sub,getWidth()-12),getX()+7,getY()+18,error?0xFFFF9A90:warning?0xFFFFC879:0xFFABB7C2,false);
        }
    }
    private void remove() {
        edit(root->{
            JsonArray a=list(root);if(a.isEmpty())return;
            a.remove(selected);selected=Math.max(0,Math.min(selected,a.size()-1));
            if(!seats)message="Collision removed.";
            if(seats && !a.isEmpty() && a.asList().stream().noneMatch(e->e.getAsJsonObject().has("default") && e.getAsJsonObject().get("default").getAsBoolean()))
                ShapeDocument.makeDefault(a,0);
        });
    }
    private void done() {
        if(history.dirty())apply.accept(history.current());
        minecraft.gui.setScreen(parent);
    }
    @Override protected void init() {
        if(!seats){initCollisionManager();return;}
        boolean compact=height<260;
        button("Undo",4,4,40,false,()->undo(false));button("Redo",48,4,40,false,()->undo(true));
        button("Apply",92,4,44,true,this::done);button("Back",width-46,4,42,false,this::onClose);
        if(selected<list(history.current()).size())button("Remove",140,4,54,false,this::remove);
        int x=4,w=Math.min(52,Math.max(30,(width-12)/6));
        for(Tool t:Tool.values()) {
            if(seats && t==Tool.SIZE)continue;
            button(t.name().substring(0,1)+t.name().substring(1).toLowerCase(Locale.ROOT),x,28,w,tool==t,()->{tool=t;rebuild();});x+=w+3;
        }
        button("Grid",x,28,w,grid,()->{grid=!grid;rebuild();});x+=w+3;
        button("Shapes",x,28,Math.min(55,width-x-4),shapes,()->{shapes=!shapes;rebuild();});
        JsonArray a=list(history.current());
        first=Math.max(0,Math.min(first,Math.max(0,a.size()-listRows())));
        for(int i=first;i<a.size() && i<first+listRows();i++) {
            int n=i;JsonObject o=a.get(i).getAsJsonObject();
            String label=seats && o.has("name")?o.get("name").getAsString():o.get("id").getAsString();
            button(label,4,vy()+18+(i-first)*20,left()-6,selected==i,()->choose(n));
        }
        if(a.size()>listRows()) {
            button("<",4,vy()+vh()-34,(left()-9)/2,false,()->{first=Math.max(0,first-listRows());rebuild();});
            button(">",left()/2,vy()+vh()-34,(left()-9)/2,false,()->{first+=listRows();rebuild();});
        }
        button("+ Add",4,vy()+vh()-12,left()-6,false,this::add);
        if(a.isEmpty() || selected>=a.size())return;
        JsonObject o=item(history.current());
        if(seats) {
            boolean on=!o.has("enabled") || o.get("enabled").getAsBoolean();
            button(on?"Enabled":"Disabled",rx()+6,compact?vy()+103:vy()+128,pw()/2-2,on,()->edit(r->item(r).addProperty("enabled",!on)));
            button("Default",rx()+6+pw()/2,compact?vy()+103:vy()+128,pw()/2,false,()->edit(r->ShapeDocument.makeDefault(list(r),selected)));
        } else {
            boolean on=!o.has("enabled") || o.get("enabled").getAsBoolean();
            int row=compact?vy()+103:vy()+128;
            button(on?"Enabled":"Disabled",rx()+6,row,pw()/2-2,on,()->edit(r->item(r).addProperty("enabled",!on)));
            button("Duplicate",rx()+8+pw()/2,row,pw()/2-2,false,()->edit(r->selected=ShapeDocument.duplicateCollision(r,selected)));
            idInput=new EditBox(font,rx()+6,row+23,pw(),18,Component.literal("Collision ID"));
            idInput.setMaxLength(64);idInput.setValue(o.get("id").getAsString());addRenderableWidget(idInput);
            button("Rename collision",rx()+6,row+44,pw(),false,()->renameCollision());
        }
        try {
            double[] t=transform(history.current());int cell=Math.max(19,(pw()-6)/3);
            for(int k=0;k<3;k++) {
                EditBox b=new EditBox(font,rx()+6+k*(cell+2),vy()+(compact?17:25),cell,18,
                        Component.literal("Position "+"XYZ".charAt(k)));
                b.setMaxLength(12);b.setValue(format(t[k]));inputs[0][k]=b;addRenderableWidget(b);
            }
            if(seats) {
                NumberControl.add(widget->addRenderableWidget(widget),font,rx()+6,vy()+(compact?38:55),pw(),
                        "Range",o.has("range")?o.get("range").getAsDouble():3,.1,16,.1,3,n->{
                    JsonObject next=history.current();item(next).addProperty("range",n);history.replace(next);
                });
            } else for(int k=0;k<3;k++) {
                EditBox b=new EditBox(font,rx()+6+k*(cell+2),vy()+(compact?38:55),cell,18,
                        Component.literal("Size "+"XYZ".charAt(k)));
                b.setMaxLength(12);b.setValue(format(t[3+k]));inputs[1][k]=b;addRenderableWidget(b);
            }
            EditBox rotation=new EditBox(font,rx()+6,vy()+(compact?59:85),pw(),18,Component.literal("Rotation Y"));
            rotation.setMaxLength(12);rotation.setValue(format(t[6]));inputs[2][0]=rotation;addRenderableWidget(rotation);
            button("Apply transform",rx()+6,compact?vy()+81:vy()+106,pw(),false,this::applyInputs);
        } catch(FormzException e){message=e.getMessage();}
    }
    private void initCollisionManager() {
        int panelX=rx()+6, panelW=pw(), top=54, row=23;
        int viewH=Math.max(48,height-102);settingsScroll=Math.max(0,Math.min(settingsScroll,settingsScrollMax()));
        JsonArray a=list(history.current());
        button("Undo",4,4,42,false,()->undo(false));button("Redo",50,4,42,false,()->undo(true));
        button("Apply & Close",96,4,82,true,this::done,"Apply all collision edits and return to the previous screen.");
        if(!a.isEmpty()&&selected<a.size()&&width>=360)
            button("Duplicate",184,4,64,false,()->edit(root->selected=ShapeDocument.duplicateCollision(root,selected)));
        button("Back",width-48,4,44,false,this::onClose);
        button("? Help",width-106,4,54,false,()->{
            String[] tips={"Each collision has its own shape, integer position, and size.","Detect checks overlaps, bounds, and disabled or invalid shapes.",
                    "Detection never changes collision data.","Sit height moves the seat vertically and may use decimals.",
                    "Lock Body keeps the rider's body facing the furniture."};
            message=tips[helpIndex++%tips.length];
        });
        int resetW=vw()<112?34:vw()<160?42:68,gridW=vw()<112?28:vw()<160?34:52,shapeW=vw()<112?28:vw()<160?42:64;
        button(vw()<160?"Reset":"Reset View",vx()+2,vy()+2,resetW,false,()->resetCamera(),"Reset the 3D camera to its starting view.");
        button(grid?"Grid On":"Grid Off",vx()+resetW+5,vy()+2,gridW,grid,()->{grid=!grid;rebuild();},"Show or hide the viewport grid.");
        button(shapes?"Shapes On":"Shapes Off",vx()+resetW+gridW+8,vy()+2,shapeW,shapes,()->{shapes=!shapes;rebuild();},"Show or hide every collision outline.");
        int visible=listRows();first=Math.max(0,Math.min(first,Math.max(0,a.size()-visible)));
        for(int i=first;i<a.size()&&i<first+visible;i++) {
            int n=i;JsonObject c=a.get(i).getAsJsonObject();
            addRenderableWidget(new CollisionEntry(i,c,4,top+17+(i-first)*36,left()-6,selected==i,()->choose(n)));
        }
        int bottom=Math.max(top+38,height-51);
        button("Add Collision",4,bottom,Math.max(28,left()-6),false,this::add,"Add a new independent collision shape.");
        button(issueSummary(),4,height-22,Math.max(42,left()-6),false,this::selectNextIssue,"Click to select the next collision with a validation issue.");
        if(a.size()>visible) {
            button("↑",4,bottom-23,Math.max(20,(left()-9)/2),false,()->{first=Math.max(0,first-1);rebuild();});
            button("↓",left()/2,bottom-23,Math.max(20,(left()-9)/2),false,()->{first=Math.min(Math.max(0,a.size()-visible),first+1);rebuild();});
        }
        int smallW=Math.max(30,(panelW-4)/2);
        String detectLabel=panelW<170?"Detect":"Detect Collisions";
        String recheckLabel=panelW<170?"Recheck":"Recheck Collisions";
        panelButton(detectLabel,panelX,top+18,smallW,false,this::detectAgain,"Analyze every collision and report any issues.");
        panelButton(recheckLabel,panelX+smallW+4,top+18,smallW,false,this::recheckDetection,"Run validation again on the current collision data.");
        panelButton("Clear Results",panelX,top+41,smallW,false,()->{detection=null;message="Detection results cleared; collision data was kept.";rebuild();},"Clear detection results without changing collisions.");
        String warningLabel=showDetectionWarnings?"Warnings On":"Warnings Off";
        panelButton(panelW<170?(showDetectionWarnings?"Warn On":"Warn Off"):warningLabel,panelX+smallW+4,top+41,smallW,showDetectionWarnings,
                ()->{showDetectionWarnings=!showDetectionWarnings;rebuild();},"Show or hide collision validation warning colors.");
        if(a.isEmpty()||selected>=a.size())return;
        JsonObject c=item(history.current());
        CollisionPreset preset=ShapeDocument.collisionPreset(c);
        int gap=3, buttonW=Math.max(28,(panelW-2*gap)/3);
        CollisionPreset[] editorShapes={CollisionPreset.BOX,CollisionPreset.STAIR,CollisionPreset.SLAB};
        for(int n=0;n<editorShapes.length;n++) {
            CollisionPreset p=editorShapes[n];String label=switch(p){case BOX->"Box";case STAIR->"Stair";case SLAB->"Slab";case FULL_BLOCK->"Box";};
            panelButton(label,panelX+n*(buttonW+gap),top+64,buttonW,p==preset||preset==CollisionPreset.FULL_BLOCK&&p==CollisionPreset.BOX,()->edit(root->{
                JsonObject selectedCollision=item(root);int pos=ShapeDocument.collisionPosition(selectedCollision);
                ShapeDocument.setCollisionPreset(selectedCollision,p,pos);message="Shape changed. Collision preview updated.";
            }),label+" collision preset.");
        }
        int y=top+84;
        int[] gridPosition=ShapeDocument.collisionGrid(c,"grid_position",new int[]{0,0,0});
        int[] gridSize=ShapeDocument.collisionGrid(c,"grid_size",new int[]{1,1,1});
        int cell=Math.max(22,(panelW-6)/3);
        boolean gridFieldsVisible=true;
        for(int group=0;group<2;group++) {
            int gy=y-settingsScroll+10;
            gridFieldsVisible&=gy>=72&&gy+18<=height-24;
            for(int axis=0;axis<3;axis++) {
                EditBox input=new EditBox(font,panelX+axis*(cell+3),gy,cell,18,
                        Component.literal((group==0?"Position ":"Size ")+"XYZ".charAt(axis)));
                input.setMaxLength(8);input.setValue(Integer.toString(group==0?gridPosition[axis]:gridSize[axis]));
                input.setTooltip(Tooltip.create(Component.literal((group==0?"Position ":"Size ")+"XYZ".charAt(axis)+" · whole numbers only")));
                collisionGridInputs[group][axis]=input;
                if(gy>=72&&gy+18<=height-24)addRenderableWidget(input);
            }
            y+=28;
        }
        if(gridFieldsVisible)panelButton("Apply Changes",panelX,y,panelW,true,this::applyCollisionGrid,
                "Apply the selected collision's position and size.");y+=row;
        boolean enabled=!c.has("enabled")||c.get("enabled").getAsBoolean();
        String selectedId=c.get("id").getAsString();boolean previewVisible=!hiddenPreviewIds.contains(selectedId);
        panelButton(enabled?"Collision enabled":"Collision disabled",panelX,y,smallW,enabled,
                ()->edit(root->{JsonObject v=item(root);v.addProperty("enabled",!enabled);}),"Enable or disable this collision in the game.");
        panelButton("Duplicate",panelX+smallW+4,y,smallW,false,()->edit(root->selected=ShapeDocument.duplicateCollision(root,selected)));
        y+=row;
        panelButton(previewVisible?"Preview Visible":"Preview Hidden",panelX,y,panelW,previewVisible,
                ()->{if(previewVisible)hiddenPreviewIds.add(selectedId);else hiddenPreviewIds.remove(selectedId);rebuild();},
                "Hide or show only this collision's editor preview. Runtime collision data is unchanged.");y+=row;
        int idY=y-settingsScroll;
        if(idY>=72&&idY+18<=height-24) {
            idInput=new EditBox(font,panelX,idY,panelW,18,Component.literal("Collision ID"));
            idInput.setMaxLength(64);idInput.setValue(selectedId);
            idInput.setTooltip(Tooltip.create(Component.literal("Collision ID · lowercase letters, digits, and underscores")));
            addRenderableWidget(idInput);
        }
        y+=20;
        panelButton("Rename Collision",panelX,y,panelW,false,this::renameCollision,"Save the edited collision ID.");y+=row;
        boolean canSit=c.has("can_sit_on_here")&&c.get("can_sit_on_here").getAsBoolean();
        panelButton(canSit?"Can Sit On Here · On":"Can Sit On Here · Off",panelX,y,panelW,canSit,
                ()->edit(root->{JsonObject v=item(root);v.addProperty("can_sit_on_here",!canSit);
                    if(!v.has("sit_height"))v.addProperty("sit_height",0);message="Can Sit On Here creates a seat centered on this collision.";}));y+=row;
        if(canSit) {
            double sitHeight=c.has("sit_height")?c.get("sit_height").getAsDouble():0;
            int sy=y-settingsScroll;
            if(sy>=72&&sy+24<=height-24)NumberControl.add(widget->addRenderableWidget(widget),font,panelX,sy,panelW,"Sit height",sitHeight,0,.5,.01,0,
                    n->{JsonObject next=history.current();item(next).addProperty("sit_height",n);history.replace(next);message="Sit height updated.";});y+=25;
        }
        boolean lock=!c.has("lock_body")||c.get("lock_body").getAsBoolean();
        panelButton(lock?"Lock Body · On":"Lock Body · Off",panelX,y,panelW,lock,
                ()->edit(root->{item(root).addProperty("lock_body",!lock);message="Lock Body controls the rider's body rotation.";}));y+=row;
        button("Remove Collision",panelX,height-22,panelW,false,this::remove,
                "Remove only the selected collision from this block.");
    }
    private void applyCollisionGrid() {
        try {
            int[] position=new int[3],dimensions=new int[3];
            for(int axis=0;axis<3;axis++) {
                position[axis]=Integer.parseInt(collisionGridInputs[0][axis].getValue().trim());
                dimensions[axis]=Integer.parseInt(collisionGridInputs[1][axis].getValue().trim());
            }
            JsonObject next=history.current();
            ShapeDocument.setCollisionGrid(item(next),position,dimensions,size,
                    size.height()*(next.has("height")&&next.get("height").getAsString().equals("HALF_BLOCK")?.5:1));
            history.replace(next);refreshDetection();message="Position and size saved as whole blocks.";rebuild();
        } catch(NumberFormatException e) {message="Position and size accept whole numbers only. Sit height can use decimals.";}
        catch(FormzException e) {message=e.getMessage();}
    }
    private void panelButton(String text,int x,int y,int w,boolean active,Runnable action) {
        panelButton(text,x,y,w,active,action,text);
    }
    private void panelButton(String text,int x,int y,int w,boolean active,Runnable action,String tooltip) {
        int at=y-settingsScroll;if(at>=72&&at+20<=height-24)button(text,x,at,w,active,action,tooltip);
    }
    private void renameCollision() {
        String value=idInput==null?"":idInput.getValue().trim();
        if(!value.matches("[a-z0-9_]{1,64}")){message="Use 1-64 lowercase letters, digits, or underscores.";return;}
        for(int i=0;i<list(history.current()).size();i++)if(i!=selected&&list(history.current()).get(i).getAsJsonObject().get("id").getAsString().equals(value)){
            message="Collision IDs must be unique.";return;
        }
        edit(r->item(r).addProperty("id",value));
    }
    private String format(double value) {
        return String.format(Locale.ROOT,"%.4f",value).replaceAll("0+$","").replaceAll("\\.$","");
    }
    private void applyInputs() {
        try {
            JsonObject next=history.current();double[] t=transform(next);
            for(int k=0;k<3;k++)t[k]=Double.parseDouble(inputs[0][k].getValue());
            if(seats) {
                // The range slider writes its precise value immediately.
            } else for(int k=0;k<3;k++)t[3+k]=Double.parseDouble(inputs[1][k].getValue());
            t[6]=Double.parseDouble(inputs[2][0].getValue());setTransform(next,t);
            history.replace(next);message="";rebuild();
        } catch(Exception e){message=e.getMessage()==null?"Invalid transform":e.getMessage();}
    }
    private TransformGizmo gizmo() {
        if(preview.view()==null || selected>=list(history.current()).size())return null;
        try {
            double[] t=transform(history.current());
            return new TransformGizmo(preview.view(),t[0]+(seats?0:t[3]/2),t[1]+(seats?0:t[4]/2),t[2]+(seats?0:t[5]/2),32);
        } catch(Exception e){return null;}
    }
    private boolean inside(double x,double y){return x>=vx() && x<vx()+vw() && y>=vy() && y<vy()+vh();}
    private void line(GuiGraphicsExtractor g,double x,double y,double a,double b,int color) {
        int n=Math.min(1024,Math.max(1,(int)Math.ceil(Math.max(Math.abs(a-x),Math.abs(b-y))/2)));
        for(int i=0;i<=n;i++){int px=(int)Math.round(x+(a-x)*i/n),py=(int)Math.round(y+(b-y)*i/n);g.fill(px,py,px+2,py+2,color);}
    }
    private PreviewRenderer.Point project(double x,double y,double z){return preview.view().project(x,y,z);}
    private PreviewRenderer.Point[] corners(double[] p,double angle) {
        double c=Math.cos(Math.toRadians(angle)),s=Math.sin(Math.toRadians(angle));
        PreviewRenderer.Point[] corners=new PreviewRenderer.Point[8];
        for(int i=0;i<8;i++) {
            double dx=((i&1)==0?-.5:.5)*p[3],dy=((i&2)==0?0:1)*p[4],dz=((i&4)==0?-.5:.5)*p[5];
            corners[i]=project(p[0]+p[3]/2+dx*c+dz*s,p[1]+dy,p[2]+p[5]/2-dx*s+dz*c);
        }
        return corners;
    }
    private void wire(GuiGraphicsExtractor g,double[] p,double angle,int color) {
        var corners=corners(p,angle);
        for(int i=0;i<8;i++)for(int bit:new int[]{1,2,4})if((i&bit)==0) {
            var a=corners[i];var b=corners[i|bit];line(g,vx()+a.x(),vy()+a.y(),vx()+b.x(),vy()+b.y(),color);
        }
    }
    private double distance(double x,double y,PreviewRenderer.Point a,PreviewRenderer.Point b) {
        double dx=b.x()-a.x(),dy=b.y()-a.y(),len=dx*dx+dy*dy;
        double t=len<1e-8?0:Math.max(0,Math.min(1,((x-a.x())*dx+(y-a.y())*dy)/len));
        return Math.hypot(x-a.x()-t*dx,y-a.y()-t*dy);
    }
    private double[] center(double[] t) {return new double[]{t[0]+(seats?0:t[3]/2),t[1]+(seats?0:t[4]/2),t[2]+(seats?0:t[5]/2)};}
    private int pick(double x,double y) {
        int best=-1;double dist=14;
        JsonObject root=history.current();
        for(int i=0;i<list(root).size();i++)try {
            JsonObject o=list(root).get(i).getAsJsonObject();
            double[] t;
            if(seats) {double[] p=Json.vector(o.get("position"),3,"position");t=new double[]{p[0],p[1],p[2],0,0,0,0};}
            else t=ShapeDocument.boxTransform(o);
            double[] c=center(t);var p=project(c[0],c[1],c[2]);
            double d=Math.hypot(x-p.x(),y-p.y());
            if(!seats) {
                var corners=corners(new double[]{t[0],t[1],t[2],t[3],t[4],t[5]},t[6]);
                for(int k=0;k<8;k++)for(int bit:new int[]{1,2,4})if((k&bit)==0)
                    d=Math.min(d,distance(x,y,corners[k],corners[k|bit]));
            }
            if(d<dist){dist=d;best=i;}
        }catch(Exception ignored){}
        return best;
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice) {
        if(!inside(e.x(),e.y()) || preview.view()==null)return super.mouseClicked(e,twice);
        startX=lastX=e.x();startY=lastY=e.y();
        if(e.button()==InputConstants.MOUSE_BUTTON_RIGHT){orbit=true;pan=true;return true;}
        if(e.button()!=InputConstants.MOUSE_BUTTON_LEFT)return super.mouseClicked(e,twice);
        dragGizmo=gizmo();
        if(dragGizmo!=null && tool!=Tool.SELECT) {
            axis=tool==Tool.ROTATE?(dragGizmo.pickRing(1,e.x()-vx(),e.y()-vy(),6)?1:-1):
                    dragGizmo.pick(e.x()-vx(),e.y()-vy(),false,6);
            if(axis>=0 && (!seats || tool!=Tool.ROTATE || axis==1) && (tool!=Tool.ROTATE || axis==1)) {
                original=history.current();history.beginGesture();drag=true;return true;
            }
        }
        int hit=pick(e.x()-vx(),e.y()-vy());
        if(hit>=0){choose(hit);return true;}
        int modelPick=preview.pick(e.x()-vx(),e.y()-vy());
        if(modelPick>=0 && seats) {orbit=true;pan=false;} else {orbit=true;pan=false;}
        return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy) {
        if(drag) {
            try {
                JsonObject next=original.deepCopy();double[] t=transform(original);
                if(tool==Tool.ROTATE) {
                    double angle=dragGizmo.rotation(1,startX-vx(),startY-vy(),e.x()-vx(),e.y()-vy());
                    t[6]=Math.max(-360,Math.min(360,t[6]+Math.round(angle/5)*5));
                } else {
                    double delta=dragGizmo.move(axis,e.x()-startX,e.y()-startY);
                    double snap=e.hasShiftDown()?16:64;delta=Math.round(delta*snap)/snap;
                    if(tool==Tool.SIZE && !seats)t[3+axis]+=delta;else t[axis]+=delta;
                }
                setTransform(next,t);history.updateGesture(next);message="";
            } catch(Exception ex){message=ex.getMessage()==null?"Invalid transform":ex.getMessage();}
            return true;
        }
        if(orbit) {
            if(pan){panX+=e.x()-lastX;panY+=e.y()-lastY;}
            else {yaw-=(e.x()-lastX)*.6;pitch=Math.max(-85,Math.min(85,pitch+(e.y()-lastY)*.6));}
            lastX=e.x();lastY=e.y();return true;
        }
        return super.mouseDragged(e,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent e) {
        if(drag){history.endGesture();drag=false;axis=-1;rebuild();return true;}
        if(orbit){orbit=false;return true;}return super.mouseReleased(e);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(!seats && x>=0 && x<left() && y>=vy()+18 && y<vy()+vh()-36) {
            int max=Math.max(0,list(history.current()).size()-listRows());
            first=Math.max(0,Math.min(max,first-(int)Math.signum(sy)));rebuild();return true;
        }
        if(!seats&&x>=rx()&&x<width&&y>=vy()&&y<height-24) {
            settingsScroll=Math.max(0,Math.min(settingsScrollMax(),settingsScroll-(int)Math.signum(sy)));
            rebuild();return true;
        }
        if(inside(x,y)){zoom=Math.max(.2,Math.min(5,zoom*Math.pow(1.15,sy)));return true;}
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean keyPressed(KeyEvent e) {
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Z){undo(false);return true;}
        if(e.hasControlDown() && e.key()==InputConstants.KEY_Y){undo(true);return true;}
        return super.keyPressed(e);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF171B20);g.fill(0,0,width,49,0xFF20262D);
        g.fill(0,50,left()+1,height-24,0xFF20262D);g.fill(rx()-2,50,width,height-24,0xFF20262D);
        if(seats)g.text(font,"SEATS",5,vy()+4,0xFF9CAEBF,false);
        if(!seats) {
            g.fill(rx()+2,50,width,height-24,0xFF222A32);
            int activeCount=0;for(var value:list(history.current()))if(!value.getAsJsonObject().has("enabled")||value.getAsJsonObject().get("enabled").getAsBoolean())activeCount++;
            g.text(font,"Inspector · "+activeCount+"/"+list(history.current()).size()+" active",rx()+6,vy()+3,0xFFE4EDF5,false);
            g.text(font,"COLLISIONS "+activeCount+"/"+list(history.current()).size(),5,vy()+4,0xFF9CAEBF,false);
            if(selected<list(history.current()).size()) {
                int firstLabel=54+84-settingsScroll,secondLabel=firstLabel+28;
                if(firstLabel>=72&&firstLabel+9<=height-24)g.text(font,"Position · X   Y   Z",rx()+6,firstLabel,0xFFCDD9E5,false);
                if(secondLabel>=72&&secondLabel+9<=height-24)g.text(font,"Size · X   Y   Z",rx()+6,secondLabel,0xFFCDD9E5,false);
            }
            int scrollMax=settingsScrollMax();
            if(scrollMax>0) {
                int trackY=72,trackH=Math.max(1,height-102),thumb=Math.max(18,trackH*trackH/(trackH+scrollMax));
                int thumbY=trackY+(trackH-thumb)*settingsScroll/scrollMax;
                g.fill(width-7,trackY,width-4,trackY+trackH,0xFF3B4650);
                g.fill(width-7,thumbY,width-4,thumbY+thumb,0xFF9BA8B4);
            }
        }
        if(seats)g.text(font,"TRANSFORM",rx()+6,vy()+4,0xFF9CAEBF,false);
        if(seats&&selected<list(history.current()).size()) {
            String[] labels={"Position",seats?"Range":"Size","Rotation Y"};
            boolean compact=height<260;
            for(int r=0;r<3;r++)g.text(font,labels[r],rx()+6,vy()+(compact?4:14)+r*(compact?21:30),0xFFCDD9E5,false);
        }
        g.enableScissor(vx(),vy(),vx()+vw(),vy()+vh());
        preview.draw(g,vx(),vy(),vw(),vh(),bounds,new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY),
                mesh,image,size,"shapes",-1,true,grid,null);
        if(preview.view()!=null && (seats||shapes)) {
            JsonObject root=history.current();JsonArray a=list(root);
            var cells=size.cells(0);
            for(int i=0;i<a.size();i++)try {
                JsonObject o=a.get(i).getAsJsonObject();boolean enabled=!o.has("enabled") || o.get("enabled").getAsBoolean();
                String id=o.has("id")?o.get("id").getAsString():"Collision "+(i+1);
                if(!seats&&hiddenPreviewIds.contains(id))continue;
                List<CollisionDetection.Issue> issues=!seats&&detection!=null?detection.forCollision(id):List.of();
                boolean error=showDetectionWarnings&&issues.stream().anyMatch(v->v.severity()==CollisionDetection.Severity.ERROR);
                boolean warning=showDetectionWarnings&&issues.stream().anyMatch(v->v.severity()==CollisionDetection.Severity.WARNING);
                int color=i==selected?0xFFFFD474:!enabled?0xFF66717A:error?0xFFE85B5B:warning?0xFFFFB45C:seats?0xFFEA82C8:0xFF70B9F0;
                if(seats) {
                    double[] p=Json.vector(o.get("position"),3,"position");
                    wire(g,new double[]{p[0]-.09,p[1]-.04,p[2]-.09,.18,.08,.18},0,color);
                    double a1=Math.toRadians(o.has("rotation")?o.get("rotation").getAsDouble():0);
                    var p1=project(p[0],p[1],p[2]);var p2=project(p[0]+Math.sin(a1)*.3,p[1],p[2]-Math.cos(a1)*.3);
                    line(g,vx()+p1.x(),vy()+p1.y(),vx()+p2.x(),vy()+p2.y(),color);
                    if(i==selected) {
                        double[] b=o.has("interaction_box")?Json.vector(o.get("interaction_box"),6,"interaction_box"):
                                new double[]{p[0]-.25,p[1]-.25,p[2]-.25,p[0]+.25,p[1]+.25,p[2]+.25};
                        wire(g,new double[]{b[0],b[1],b[2],b[3]-b[0],b[4]-b[1],b[5]-b[2]},0,0xFFAA8555);
                    }
                } else {
                    CollisionPreset preset=ShapeDocument.collisionPreset(o);
                    if(o.has("preset")) {
                        int shapeColor=i==selected?0xFFFFD474:!enabled?0xFF66717A:error?0xFFE85B5B:warning?0xFFFFB45C:switch(preset) {
                            case BOX,FULL_BLOCK -> 0xFF70B9F0;case STAIR -> 0xFFB58BFA;case SLAB -> 0xFFFFB45C;
                        };
                        for(Box b:ShapeDocument.collisionBoxes(o))
                            wire(g,new double[]{b.minX(),b.minY(),b.minZ(),b.maxX()-b.minX(),b.maxY()-b.minY(),b.maxZ()-b.minZ()},0,enabled?shapeColor:0xFF66717A);
                        if(o.has("can_sit_on_here")&&o.get("can_sit_on_here").getAsBoolean()) {
                            Box b=ShapeDocument.collisionBoxes(o).stream().max(java.util.Comparator.comparingDouble(Box::maxY)).orElseThrow();
                            var p=project((b.minX()+b.maxX())/2,b.maxY(),(b.minZ()+b.maxZ())/2);
                            g.text(font,"S",vx()+(int)p.x()-3,vy()+(int)p.y()-6,0xFF78E1B0,false);
                        }
                    } else {
                        double[] t=ShapeDocument.boxTransform(o);
                        wire(g,new double[]{t[0],t[1],t[2],t[3],t[4],t[5]},t[6],color);
                    }
                    if(enabled&&(error||warning)) {
                        Box markBox;
                        if(o.has("preset")) {
                            List<Box> boxes=ShapeDocument.collisionBoxes(o);
                            double minX=boxes.stream().mapToDouble(Box::minX).min().orElse(0);
                            double minZ=boxes.stream().mapToDouble(Box::minZ).min().orElse(0);
                            double maxX=boxes.stream().mapToDouble(Box::maxX).max().orElse(1);
                            double maxZ=boxes.stream().mapToDouble(Box::maxZ).max().orElse(1);
                            double maxY=boxes.stream().mapToDouble(Box::maxY).max().orElse(1);
                            markBox=new Box(minX,0,minZ,maxX,maxY,maxZ);
                        } else {
                            double[] t=ShapeDocument.boxTransform(o);
                            markBox=new HitboxConfig("marker",HitboxConfig.Kind.COLLISION,
                                    new Box(t[0],t[1],t[2],t[0]+t[3],t[1]+t[4],t[2]+t[5]),t[6],0,0,0,true).bounds();
                        }
                        var mark=project((markBox.minX()+markBox.maxX())/2,markBox.maxY(),(markBox.minZ()+markBox.maxZ())/2);
                        g.text(font,error?"×":"!",vx()+(int)mark.x()-3,vy()+(int)mark.y()-8,error?0xFFFF5E5E:0xFFFFC65B,false);
                    }
                }
            }catch(Exception ignored){}
            var giz=seats?gizmo():null;int[] colors={0xFFE55B59,0xFF66C979,0xFF5999F0};
            if(giz!=null && tool!=Tool.SELECT)for(int i=0;i<3;i++) {
                if(tool==Tool.ROTATE && i!=1)continue;
                if(tool==Tool.ROTATE) {
                    var p=giz.ring(i,0);for(int j=1;j<=64;j++){var q=giz.ring(i,j*Math.PI/32);
                        line(g,vx()+p.x(),vy()+p.y(),vx()+q.x(),vy()+q.y(),colors[i]);p=q;}
                } else {
                    var p=giz.center();var q=giz.axis(i);line(g,vx()+p.x(),vy()+p.y(),vx()+q.x(),vy()+q.y(),colors[i]);
                    g.fill(vx()+(int)q.x()-3,vy()+(int)q.y()-3,vx()+(int)q.x()+4,vy()+(int)q.y()+4,colors[i]);
                }
            }
        }
        g.disableScissor();
        if(seats) {
            String status=message.isEmpty()?"Drag edit | Empty orbit | Right pan | Wheel zoom":message;
            drawStatus(g,status,4,height-17,Math.max(1,width-8),message.isEmpty()?0xFF9CAEBF:0xFFFFCC77,mx,my);
        } else if(!message.isEmpty()) {
            drawStatus(g,message,vx()+4,height-17,Math.max(1,vw()-8),0xFFFFCC77,mx,my);
        }
        if(discard)g.text(font,"Back again to discard",4,height-27,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose() {
        if(history.dirty() && !discard){discard=true;return;}
        minecraft.gui.setScreen(parent);
    }
    private void drawStatus(GuiGraphicsExtractor g,String value,int x,int y,int maxWidth,int color,int mx,int my) {
        int widthLimit=Math.max(1,maxWidth);
        boolean truncated=font.width(value)>widthLimit;
        String shown=truncated?font.plainSubstrByWidth(value,Math.max(1,widthLimit-font.width("…")))+"…":value;
        g.text(font,shown,x,y,color,false);
        if(truncated&&mx>=x&&mx<x+widthLimit&&my>=y-2&&my<y+font.lineHeight+2)
            g.setTooltipForNextFrame(font,Component.literal(value),mx,my);
    }
    @Override public void removed(){preview.close();super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
