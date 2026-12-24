package dev.formz.fabric.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.Box;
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
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;
import java.awt.image.BufferedImage;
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
    private EditBox range;
    private int selected,first,axis=-1;
    private Tool tool=Tool.MOVE;
    private boolean grid=true,shapes=true,drag,orbit,pan,discard;
    private double yaw=35,pitch=25,zoom=1,panX,panY,startX,startY,lastX,lastY;
    private JsonObject original;
    private TransformGizmo dragGizmo;
    private String message="";
    ShapeWorkspace(Screen parent,JsonObject root,boolean seats,Mesh mesh,BufferedImage image,
                   double[] bounds,StructureSize size,Consumer<JsonObject> apply) {
        super(Component.literal(seats?"Seat Editor":"Collision & Selection"));
        this.parent=parent;this.seats=seats;this.mesh=mesh;this.image=image;this.bounds=bounds;this.size=size;this.apply=apply;
        JsonObject next=root.deepCopy();
        if(seats)ShapeDocument.prepareSeats(next);else ShapeDocument.prepareBoxes(next);
        history=new ProjectHistory(next);
    }
    private int left(){return Math.min(105,Math.max(66,width/6));}
    private int right(){return Math.min(165,Math.max(136,width/4));}
    private int vx(){return left()+3;}
    private int vy(){return 52;}
    private int vw(){return Math.max(20,width-left()-right()-6);}
    private int vh(){return Math.max(20,height-78);}
    private int rx(){return width-right();}
    private int pw(){return right()-12;}
    private JsonArray list(JsonObject root) {
        return seats?root.getAsJsonObject("sitting").getAsJsonArray("points"):root.getAsJsonArray("hitboxes");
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
        else ShapeDocument.setBox(item(root),t);
    }
    private void rebuild(){clearWidgets();init();}
    private void edit(Consumer<JsonObject> action) {
        try {JsonObject next=history.current();action.accept(next);history.replace(next);message="";rebuild();}
        catch(RuntimeException e){message=e.getMessage()==null?"Invalid settings":e.getMessage();}
    }
    private void button(String text,int x,int y,int w,boolean active,Runnable action) {
        addRenderableWidget(new Flat(text,x,y,Math.max(18,w),active,action));
    }
    private final class Flat extends Button {
        private final boolean on;
        Flat(String text,int x,int y,int w,boolean on,Runnable action) {
            super(x,y,w,20,Component.literal(text),b->action.run(),DEFAULT_NARRATION);this.on=on;
        }
        @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(getX(),getY(),getRight(),getBottom(),on?0xFF347BC3:isHoveredOrFocused()?0xFF384552:0xFF252C34);
            String s=font.plainSubstrByWidth(getMessage().getString(),getWidth()-4);
            g.text(font,s,getX()+(getWidth()-font.width(s))/2,getY()+6,0xFFE5ECF3,false);
        }
    }
    private void choose(int i){selected=i;discard=false;message="";rebuild();}
    private void undo(boolean redo) {
        if(redo)history.redo();else history.undo();
        selected=Math.max(0,Math.min(selected,list(history.current()).size()-1));rebuild();
    }
    private void add() {
        edit(root->{
            selected=seats?ShapeDocument.addSeat(root,size):ShapeDocument.addBox(root,"COLLISION");
            first=Math.max(0,selected-listRows()+1);
        });
    }
    private int listRows(){return Math.max(1,(vh()-54)/20);}
    private void remove() {
        edit(root->{
            JsonArray a=list(root);if(a.isEmpty())return;
            if(!seats) {
                String type=item(root).get("type").getAsString();
                boolean last=true;for(int i=0;i<a.size();i++)if(i!=selected && a.get(i).getAsJsonObject().get("type").getAsString().equals(type))last=false;
                if(last && (type.equals("COLLISION") || type.equals("SELECTION"))) {
                    item(root).addProperty("enabled",false);return;
                }
            }
            a.remove(selected);selected=Math.max(0,Math.min(selected,a.size()-1));
            if(seats && !a.isEmpty() && a.asList().stream().noneMatch(e->e.getAsJsonObject().has("default") && e.getAsJsonObject().get("default").getAsBoolean()))
                ShapeDocument.makeDefault(a,0);
        });
    }
    private void done() {
        if(history.dirty())apply.accept(history.current());
        minecraft.gui.setScreen(parent);
    }
    @Override protected void init() {
        boolean compact=height<230;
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
            String type=o.get("type").getAsString();
            button(type,rx()+6,compact?vy()+103:vy()+128,pw(),false,()->edit(r->{
                String[] types={"COLLISION","INTERACTION","SELECTION","CUSTOM"};int n=java.util.Arrays.asList(types).indexOf(type);
                // Keep a disabled shape when changing the last legacy-overriding type.
                if(type.equals("COLLISION") || type.equals("SELECTION")) {
                    boolean other=false;for(var e:list(r))if(e.getAsJsonObject()!=item(r) && e.getAsJsonObject().get("type").getAsString().equals(type))other=true;
                    if(!other) {ShapeDocument.addBox(r,type);list(r).get(list(r).size()-1).getAsJsonObject().addProperty("enabled",false);}
                }
                item(r).addProperty("type",types[(n+1)%types.length]);
            }));
            boolean on=!o.has("enabled") || o.get("enabled").getAsBoolean();
            button(on?"Enabled":"Disabled",rx()+6,compact?vy()+126:vy()+151,pw(),on,()->edit(r->item(r).addProperty("enabled",!on)));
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
        g.text(font,"OUTLINER",5,vy()+4,0xFF9CAEBF,false);
        g.text(font,"TRANSFORM",rx()+6,vy()+4,0xFF9CAEBF,false);
        if(selected<list(history.current()).size()) {
            String[] labels={"Position",seats?"Range":"Size","Rotation Y"};
            boolean compact=height<230;
            for(int r=0;r<3;r++)g.text(font,labels[r],rx()+6,vy()+(compact?4:14)+r*(compact?21:30),0xFFCDD9E5,false);
        }
        g.enableScissor(vx(),vy(),vx()+vw(),vy()+vh());
        preview.draw(g,vx(),vy(),vw(),vh(),bounds,new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY),
                mesh,image,size,"shapes",-1,true,grid,null);
        if(preview.view()!=null && shapes) {
            JsonObject root=history.current();JsonArray a=list(root);
            var cells=size.cells(0);
            for(int i=0;i<a.size();i++)try {
                JsonObject o=a.get(i).getAsJsonObject();boolean enabled=!o.has("enabled") || o.get("enabled").getAsBoolean();
                int color=i==selected?0xFFFFD474:!enabled?0xFF66717A:seats?0xFFEA82C8:
                        switch(o.get("type").getAsString()){case "SELECTION"->0xFFFFAD68;case "INTERACTION"->0xFF6BCB9A;
                            case "CUSTOM"->0xFFBB91F0;default->0xFF70B9F0;};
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
                    double[] t=ShapeDocument.boxTransform(o);
                    int drawn=0;
                    for(var cell:cells) {
                        if(drawn++>=64)break;
                        double x=t[0]+cell.x(),y=t[1]+cell.y(),z=t[2]+cell.z();
                        wire(g,new double[]{x,y,z,t[3],t[4],t[5]},t[6],color);
                        if(t[6]!=0) {
                            Box b=new HitboxConfig("preview",HitboxConfig.Kind.CUSTOM,new Box(x,y,z,x+t[3],y+t[4],z+t[5]),t[6],0,0,0,true).bounds();
                            wire(g,new double[]{b.minX(),b.minY(),b.minZ(),b.maxX()-b.minX(),b.maxY()-b.minY(),b.maxZ()-b.minZ()},0,0xFFAA8555);
                        }
                    }
                }
            }catch(Exception ignored){}
            var giz=gizmo();int[] colors={0xFFE55B59,0xFF66C979,0xFF5999F0};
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
        String status=message.isEmpty()?"Handles: edit | Empty: orbit | Right: pan | Scroll: zoom":message;
        g.text(font,font.plainSubstrByWidth(status,Math.max(1,vw()-6)),vx()+3,height-17, message.isEmpty()?0xFF9CAEBF:0xFFFFCC77,false);
        if(discard)g.text(font,"Back again to discard",4,height-27,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose() {
        if(history.dirty() && !discard){discard=true;return;}
        minecraft.gui.setScreen(parent);
    }
    @Override public void removed(){preview.close();super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
