package dev.formz.fabric.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.Mesh;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.content.StructureSize;
import dev.formz.core.content.HitboxConfig;
import dev.formz.core.content.CollisionPreset;
import dev.formz.core.content.ModelCollisionFit;
import dev.formz.core.content.HeightMode;
import dev.formz.core.studio.ProjectHistory;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.studio.DraftStore;
import dev.formz.core.studio.PreviewRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.components.Tooltip;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** Edits runtime definitions, preserving fields unknown to the form. */
final class StudioEditor extends Screen {
    private record PanelLabel(String text,int x,int y) {}
    private record Field(String key, String type) {}
    private final Screen parent;
    private final String lockedNamespace;
    private final ProjectStore store;
    private final ProjectStore.Kind kind;
    private ProjectStore.Project original;
    private final ProjectHistory history;
    private String namespace, savedNamespace, message = "", raw = "", previewKey = "";
    private String assetIssue="", validationKey="", validationMessage="";
    private final Map<String, String> invalid = new HashMap<>();
    private final java.util.List<PanelLabel> panelLabels=new java.util.ArrayList<>();
    private int page;
    private int panelScroll;
    private boolean draggingPanelScroll;
    private int panelScrollDragOffset;
    private double yaw = 35, pitch = 25, zoom = 1;
    private double panX,panY;
    private enum Mode { BASIC, ADVANCED, EXPERT }
    private enum Tool { ORBIT, ADD_SEAT, SEATS, BOXES }
    private Mode mode=Mode.ADVANCED;
    private Tool tool=Tool.ORBIT;
    private int step,selectedSeat=-1,selectedBox=-1,dragSeat=-1,dragBox=-1,dragHandle;
    private int selectedPart=-1;
    private Mesh fallbackMesh;
    private boolean draggingView,draggingPart;
    private double dragPlane;
    private JsonObject dragOriginal;
    private final StudioPreview viewport=new StudioPreview();
    private boolean grid = true, shapes, armed;
    private boolean customSize;
    private boolean sectionOpen=true;
    private boolean interactionPanel;
    private Mesh mesh;
    private double[] meshBounds = {0,0,0,1,1,1};
    private double[] previewBounds = {0,0,0,1,1,1};
    private BufferedImage image;
    private final DraftStore drafts;
    private final boolean ownsDraft;
    private String journalSnapshot="";
    private long nextJournal;

    StudioEditor(Screen parent, ProjectStore store, ProjectStore.Kind kind,
                 ProjectStore.Project project, boolean duplicate) {
        this(parent,store,kind,project,duplicate,null);
    }
    StudioEditor(Screen parent, ProjectStore store, ProjectStore.Kind kind,
                 ProjectStore.Project project, boolean duplicate, JsonObject recovery) {
        super(Component.literal("Content Editor"));
        this.parent = parent; this.store = store; this.kind = kind;
        drafts=new DraftStore(dev.formz.fabric.FormzContent.packDirectory());
        ownsDraft=recovery!=null || !drafts.exists();
        JsonObject initial = new JsonObject();
        lockedNamespace=parent instanceof PackWorkspaceScreen workspace ? workspace.namespace() : null;
        namespace = lockedNamespace!=null ? lockedNamespace : project == null ? "studio" : project.namespace();
        if (project != null) {
            try { initial = store.open(project); }
            catch (FormzException e) { message = e.getMessage(); }
        }
        if (duplicate) {
            initial.addProperty("id", project.id() + "_copy");
            initial.addProperty("name", project.name() + " Copy");
        } else original = project;
        savedNamespace = namespace;
        history = new ProjectHistory(initial);
        if (recovery!=null) {
            try {
                String recoveredNamespace=Json.string(recovery,"namespace");
                if(lockedNamespace!=null && !lockedNamespace.equals(recoveredNamespace))
                    throw new FormzException("Draft belongs to another pack");
                namespace=recoveredNamespace;
                replaceHistory(Json.object(recovery,"definition"));
                message="Recovery draft opened";
            } catch(FormzException e) { message=e.getMessage(); }
        }
    }

    private Field f(String key, String type) { return new Field(key, type); }
    private Field[] fields() {
        if (mode==Mode.EXPERT) return new Field[]{f("@namespace","text"),f("id","text")};
        if (page == 0) return new Field[]{f("@namespace","text"), f("id","text"), f("name","text"), f("description","text")};
        if (page == 1) return new Field[]{f("texture","text"), f("model","text")};
        if (page == 2 && kind == ProjectStore.Kind.ITEM)
            return new Field[]{f("max_stack_size","number"), f("durability","number"), f("rarity","text"), f("cooldown_ticks","number")};
        if (page == 2)
            return new Field[]{f("height","text"), f("sound","text"), f("collision","json"), f("hitbox","json")};
        if (page == 4 && kind == ProjectStore.Kind.ITEM)
            return new Field[]{f("fire_resistant","bool"),f("glint","bool"),f("enchantability","number"),f("mining_speed","number")};
        if (page == 5 && kind == ProjectStore.Kind.ITEM)
            return new Field[]{f("food.nutrition","number"),f("food.saturation","number"),f("food.always_edible","bool"),f("food.consume_seconds","number")};
        if (page == 4 && kind != ProjectStore.Kind.ITEM)
            return new Field[]{f("sitting.enabled","bool"), f("sitting.points","json"), f("body_lock","json")};
        if (page == 5 && kind != ProjectStore.Kind.ITEM)
            return new Field[]{f("dimensions.width","number"),f("dimensions.height","number"),f("dimensions.depth","number")};
        if (page == 3 && kind == ProjectStore.Kind.FURNITURE)
            return new Field[]{f("sitting.positions","json"), f("sitting.rotation","number"), f("on_use","json")};
        if (page == 3 && kind == ProjectStore.Kind.BLOCK)
            return new Field[]{f("hardness","number"), f("resistance","number"), f("on_use","json")};
        return new Field[]{f("on_use","json"), f("on_attack","json")};
    }
    private void button(String label, int x, int y, int w, Runnable action) {
        button(label,x,y,w,action,null);
    }
    private void button(String label,int x,int y,int w,Runnable action,String hint) {
        if(x>=split() && y>=26 && y<height-30 && y!=30 && (y<76 || y+20>height-48)) return;
        var b=new FlatButton(label,x,y,w,action);
        if(hint!=null) b.setTooltip(Tooltip.create(Component.literal(hint)));
        addRenderableWidget(b);
    }
    private final class FlatButton extends Button {
        FlatButton(String label,int x,int y,int w,Runnable action) {
            super(x,y,w,20,Component.literal(label),button->action.run(),DEFAULT_NARRATION);
        }
            @Override protected void extractContents(GuiGraphicsExtractor g,int mx,int my,float delta) {
                g.fill(getX(),getY(),getRight(),getBottom(),isHoveredOrFocused()?0xFF3B4957:0xFF29313A);
                String text=font.plainSubstrByWidth(getMessage().getString(),Math.max(1,getWidth()-4));
                g.text(font,text,getX()+(getWidth()-font.width(text))/2,getY()+6,0xFFE2EAF3,false);
            }
    }
    private void refresh() { clearWidgets(); init(); }
    private int split() { return Math.max(110,Math.min(Math.max(110,width-110),(int)(width*.55))); }
    private JsonObject container(JsonObject root, String key, boolean create) {
        int dot = key.indexOf('.');
        if (dot < 0) return root;
        String head = key.substring(0, dot);
        if (!root.has(head) || !root.get(head).isJsonObject()) {
            if (!create) return new JsonObject();
            root.add(head, new JsonObject());
        }
        return root.getAsJsonObject(head);
    }
    private String leaf(String key) { return key.substring(key.lastIndexOf('.') + 1); }
    private String value(Field field) {
        if (field.key.equals("@namespace")) return namespace;
        JsonElement e = container(history.current(), field.key, false).get(leaf(field.key));
        if (e == null) return "";
        return e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : e.toString();
    }
    private record Range(double min,double max,double step,double initial) {}
    private Range range(String key) {
        return switch(key) {
            case "max_stack_size" -> new Range(1,99,1,64);
            case "durability" -> new Range(0,1_000_000,1,0);
            case "cooldown_ticks" -> new Range(0,72000,1,0);
            case "enchantability" -> new Range(0,100,1,0);
            case "mining_speed" -> new Range(0,1000,.1,0);
            case "food.nutrition" -> new Range(0,20,1,0);
            case "food.saturation" -> new Range(0,20,.1,.6);
            case "food.consume_seconds" -> new Range(.1,60,.1,1.6);
            case "hardness" -> new Range(-1,1000,.1,1.5);
            case "resistance" -> new Range(0,3600000,1,6);
            case "sitting.rotation" -> new Range(-360,360,1,0);
            case "dimensions.width","dimensions.height","dimensions.depth" -> new Range(1,6,1,1);
            default -> null;
        };
    }
    private void numeric(Field field,int x,int y,int w,Range r) {
        if(x>=split() && (y<76 || y+24>height-48)) return;
        double initial=r.initial();
        try {if(!value(field).isBlank()) initial=Double.parseDouble(value(field));} catch(NumberFormatException ignored) {}
        NumberControl.add(widget->addRenderableWidget(widget),font,x,y,w,leaf(field.key),initial,
                r.min(),r.max(),r.step(),r.initial(),n->change(field,Double.toString(n)));
    }
    private void change(Field field, String text) {
        message="";
        if (field.key.equals("@namespace")) {
            if(lockedNamespace==null && !namespace.equals(text)) {namespace = text; previewKey = ""; armed=false;}
            return;
        }
        JsonObject next = history.current();
        JsonObject before = next.deepCopy();
        JsonObject obj = container(next, field.key, true);
        String key = leaf(field.key);
        try {
            if (text.isBlank()) obj.remove(key);
            else if (field.type.equals("number")) {
                double n = Double.parseDouble(text);
                if (!Double.isFinite(n)) throw new IllegalArgumentException();
                obj.addProperty(key, n);
            } else if (field.type.equals("json")) {
                JsonObject wrapper = Json.parseObject("{\"v\":" + text + "}", key);
                obj.add(key, wrapper.get("v"));
            } else obj.addProperty(key, text);
            if(field.key.equals("name") && original==null) {
                String previous=obj.has("id")?obj.get("id").getAsString():"";
                String oldSlug=slug(lastName);
                if(previous.isEmpty() || previous.equals(oldSlug)) obj.addProperty("id",slug(text));
                lastName=text;
            }
            invalid.remove(field.key);
            replaceHistory(next);
            if (!before.equals(next)) armed=false;
            if (field.key.equals("model") || field.key.equals("texture")) {previewKey = "";clearSelection();}
        } catch (Exception e) { invalid.put(field.key, "Invalid " + field.key); }
    }
    private void replaceHistory(JsonObject next) {
        if (!history.current().equals(next)) armed=false;
        history.replace(next);
    }
    private void updateGesture(JsonObject next) {
        if (!history.current().equals(next)) armed=false;
        history.updateGesture(next);
    }
    private String lastName="";
    private void panelLabel(String text,int x,int y){panelLabels.add(new PanelLabel(text,x,y));}
    private static String slug(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+","_").replaceAll("^_+|_+$","").substring(0,
                Math.min(60,s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+","_").replaceAll("^_+|_+$","").length()));
    }
    @Override protected void init() {
        panelLabels.clear();
        int s=split(),right=width-s-12,x=s+4;
        panelScroll=Math.min(panelScroll,maxPanelScroll());
        int actionW=width<260?34:48,saveW=width<260?40:56,gap=4;
        int saveX=width-saveW-4,redoX=saveX-gap-actionW,undoX=redoX-gap-actionW;
        button("Back",4,4,actionW,this::onClose);
        button("Undo",undoX,4,actionW,()->{history.undo();invalid.clear();previewKey="";refresh();});
        button("Redo",redoX,4,actionW,()->{history.redo();invalid.clear();previewKey="";refresh();});
        button("Save",saveX,4,saveW,this::save);
        int modelW=Math.min(78,Math.max(52,s-84));
        button("Model Editor",4,30,modelW,this::openModelWorkspace,"Edit cubes in the source model.");
        button("Parts",modelW+8,30,Math.max(36,s-modelW-12),()->minecraft.gui.setScreen(new SelectionList()),"Select model parts, seats, or hitboxes.");
        initAdvanced(x,right);
        cameraButtons();
        if(hasSelection()) {
            int bar=height-49;
            button("Edit",Math.max(4,s-80),bar,36,this::inspectSelection,"Inspect the selected object.");
            button("Clear",Math.max(42,s-42),bar,38,()->{clearSelection();refresh();},"Clear selection.");
        }
        initNext(x,right);
    }
    private void initNext(int x,int w) {
        if(mode!=Mode.BASIC) return;
        int half=(w-4)/2;
        if(step>0) button("Previous",x,height-26,half,()->{step--;panelScroll=0;tool=Tool.ORBIT;refresh();});
        int nx=step>0?x+half+4:x,nw=step>0?w-half-4:w;
        if(step<4) button("Next ("+(step+1)+"/5)",nx,height-26,nw,this::advanceBasic);
        else button("Save & Apply",nx,height-26,nw,()->applyInWorld(false));
    }
    private void advanceBasic() {
        if(step==0 && value(f("name","text")).isBlank()) {message="Enter a name first.";return;}
        if(step==1 && value(f("model","text")).isBlank() && value(f("texture","text")).isBlank()) {
            message="Import a model or texture first.";return;
        }
        step++;tool=step==3 && kind!=ProjectStore.Kind.ITEM && seatsEnabled()?Tool.SEATS:Tool.ORBIT;
        if(tool==Tool.SEATS)prepareSeats();message="";refresh();
    }
    private void initTechnical(int x,int right) {
        if(mode==Mode.ADVANCED) { initAdvanced(x,right); return; }
        if(shapePage()) {
            if(sectionOpen) initShapeSettings(x,right);
            return;
        }
        if (sectionOpen && page < 6) {
            int y = 80-panelScroll;
            for (Field field : fields()) {
                if (y + 29 > height - 29) break;
                if (field.type.equals("bool")) {
                    boolean on = value(field).equals("true");
                    button(field.key + (on ? " ON" : " OFF"), x, y + 9, right, () -> {
                        JsonObject next = history.current();
                        container(next, field.key, true).addProperty(leaf(field.key), !on);
                        replaceHistory(next); refresh();
                    });
                } else if(field.type.equals("number") && range(field.key)!=null) {
                    numeric(field,x,y+9,right,range(field.key));
                } else {
                    if(panelVisible(y+9,19)) {
                        EditBox box = new EditBox(font, x, y + 9, right, 19, Component.literal(field.key));
                        box.setMaxLength(field.type.equals("json") ? 8192 : 512);
                        box.setValue(value(field));
                        if(field.key.equals("@namespace") && lockedNamespace!=null) box.setEditable(false);
                        box.setResponder(v -> change(field, v));
                        addRenderableWidget(box);
                    }
                }
                y += 31;
            }
            if (page == 1 && y + 44 < height - 36) {
                button("Import PNG", x, y, right, () -> importFile(true));
                button("Import model", x, y + 22, right, () -> importFile(false));
            }
            if (page == 4 && kind != ProjectStore.Kind.ITEM && y + 20 < height - 28) {
                button("Details",x,y,(right-4)/2,this::openSeats);
                button("Place seats",x+(right-4)/2+4,y,(right-4)/2,this::prepareSeats);
            }
            if (page == 5 && kind != ProjectStore.Kind.ITEM && y + 20 < height - 28) {
                button("Details",x,y,(right-4)/2,()->minecraft.gui.setScreen(new HitboxEditor()));
                button("Visual",x+(right-4)/2+4,y,(right-4)/2,this::startBoxes,
                        "Drag box handles in the preview. Shift-drag to change height.");
            }
        } else if(sectionOpen) {
            raw = history.current().toString();
            EditBox json = new EditBox(font, x, 84, right, 20, Component.literal("Project JSON"));
            json.setMaxLength(32767); json.setValue(raw); json.setResponder(v -> raw = v);
            addRenderableWidget(json);
            button("Apply JSON", x, 108, right, () -> {
                try { replaceHistory(Json.parseObject(raw, "Project")); invalid.clear(); previewKey = ""; message = "JSON applied"; refresh(); }
                catch (FormzException e) { message = e.getMessage(); }
            });
        }
    }
    private boolean panelVisible(int y,int h) { return y>=76 && y+h<=height-48; }
    private void panelButton(String label,int x,int y,int w,Runnable action) {
        panelButton(label,x,y,w,action,"");
    }
    private void panelButton(String label,int x,int y,int w,Runnable action,String tooltip) {
        int at=y-panelScroll;
        if(panelVisible(at,20)) button(label,x,at,w,action,tooltip);
    }
    private int panelContentHeight() {
        if(mode==Mode.EXPERT)return 165;
        if(mode==Mode.ADVANCED)return kind==ProjectStore.Kind.ITEM?980:610;
        return switch(step) {case 0->155;case 1->185;case 2->customSize?230:170;case 3->kind==ProjectStore.Kind.ITEM?170:230;default->150;};
    }
    private int maxPanelScroll() { return Math.max(0,panelContentHeight()-(height-124)); }
    private void panelField(Field field,String label,int x,int y,int w) {
        int at=y-panelScroll;
        if(!panelVisible(at,38)) return;
        if(field.type.equals("bool")) {
            boolean on=value(field).equals("true");
            button(label+": "+(on?"On":"Off"),x,at+15,w,()->{
                JsonObject next=history.current();container(next,field.key,true).addProperty(leaf(field.key),!on);replaceHistory(next);refresh();
            });
        } else if(field.type.equals("number")&&range(field.key)!=null) {
            numeric(field,x,at+15,w,range(field.key));
        } else {
            EditBox box=new EditBox(font,x,at+15,w,19,Component.literal(label));
            box.setMaxLength(field.type.equals("json")?8192:512);box.setValue(value(field));
            if(field.key.equals("@namespace")&&lockedNamespace!=null)box.setEditable(false);
            box.setResponder(v->change(field,v));addRenderableWidget(box);
        }
    }
    private void soundPicker(int x,int y,int w) {
        String selected=value(f("sound","text"));String shown=selected.isBlank()?"wood":selected;
        panelButton("Block sound: "+shown,x,y,w,()->minecraft.gui.setScreen(new SoundSelector(this,shown,
                sound->{change(f("sound","text"),sound);previewKey="";refresh();})));
    }
    private void openPackAssets() {
        try {
            store.packRoot(namespace);
            minecraft.gui.setScreen(new PackAssetPicker(this,store,namespace,this::selectAsset));
        } catch(FormzException e) {message="Save or create the pack first: "+e.getMessage();}
    }
    private int actionCount(String key) {
        try {return history.current().getAsJsonArray(key).size();}catch(RuntimeException ignored){return 0;}
    }
    private void openActionEditor(String key) {
        JsonArray initial=history.current().has(key)&&history.current().get(key).isJsonArray()
                ?history.current().getAsJsonArray(key):new JsonArray();
        minecraft.gui.setScreen(new ActionEditor(this,initial,actions->{
            JsonObject next=history.current();next.add(key,actions.deepCopy());replaceHistory(next);refresh();
        }));
    }
    private void initAdvanced(int x,int w) {
        panelLabel(kind==ProjectStore.Kind.ITEM?"Item properties":"Block properties",x,61);
        int y=78;
        panelLabel("Identity",x,y);y+=17;
        panelLabel(lockedNamespace==null?"Namespace":"Namespace · locked",x,y);panelField(f("@namespace","text"),"Namespace",x,y,w);y+=43;
        panelLabel("ID",x,y);panelField(f("id","text"),"ID",x,y,w);y+=43;
        panelLabel("Display name",x,y);panelField(f("name","text"),"Display name",x,y,w);y+=43;
        panelLabel("Description",x,y);panelField(f("description","text"),"Description",x,y,w);y+=47;
        if(kind!=ProjectStore.Kind.ITEM) {
            panelLabel("Assets and sound",x,y);y+=17;
            panelLabel("Model",x,y);panelField(f("model","text"),"Model",x,y,w);y+=43;
            panelLabel("Texture",x,y);panelField(f("texture","text"),"Texture",x,y,w);y+=47;
            int half=(w-4)/2;
            panelButton("Import model",x,y,half,()->importFile(false),"Copy a model file into this pack.");
            panelButton("Import texture",x+half+4,y,w-half-4,()->importFile(true),"Copy a texture file into this pack.");y+=24;
            panelButton("Browse pack assets",x,y,w,this::openPackAssets,"Choose an existing model or texture from this pack.");y+=30;
            soundPicker(x,y,w);y+=28;
            panelLabel("Collision and use",x,y);y+=17;
            panelButton("Detect collision",x,y,w,()->{detectCollision();refresh();},"Estimate a supported preset from the imported model.");y+=24;
            panelButton("Collision & sitting editor",x,y,w,()->openShapes(false),"Manage collision presets, position, sitting and Lock Body.");y+=34;
            panelLabel("Use behavior",x,y);
            panelButton("Configure on-use actions · "+actionCount("on_use"),x,y,w,
                    ()->openActionEditor("on_use"),"Messages, registered sounds, status effects, and healing.");y+=29;
            if(kind==ProjectStore.Kind.BLOCK) {
                panelLabel("Block durability",x,y);
                panelField(f("hardness","number"),"Hardness",x,y,w);y+=43;
                panelLabel("Resistance",x,y);
                panelField(f("resistance","number"),"Resistance",x,y,w);
            }
        } else {
            panelLabel("Assets",x,y);y+=17;
            panelLabel("Model",x,y);panelField(f("model","text"),"Model",x,y,w);y+=43;
            panelLabel("Texture",x,y);panelField(f("texture","text"),"Texture",x,y,w);y+=47;
            int half=(w-4)/2;
            panelButton("Import model",x,y,half,()->importFile(false),"Copy a model file into this pack.");
            panelButton("Import texture",x+half+4,y,w-half-4,()->importFile(true),"Copy a texture file into this pack.");y+=24;
            panelButton("Browse pack assets",x,y,w,this::openPackAssets,"Choose an existing model or texture from this pack.");y+=30;
            panelLabel("Item settings",x,y);y+=17;
            for(Field f: new Field[]{f("max_stack_size","number"),f("durability","number"),
                    f("rarity","text"),f("cooldown_ticks","number"),
                    f("fire_resistant","bool"),f("glint","bool"),f("enchantability","number"),f("mining_speed","number"),
                    f("food.nutrition","number"),f("food.saturation","number"),f("food.always_edible","bool"),f("food.consume_seconds","number")}) {
                panelLabel(f.key,x,y);panelField(f,f.key,x,y,w);y+=43;
            }
            panelLabel("Use behavior",x,y);
            panelButton("On-use actions · "+actionCount("on_use"),x,y,w,()->openActionEditor("on_use"));y+=24;
            panelButton("On-attack actions · "+actionCount("on_attack"),x,y,w,()->openActionEditor("on_attack"));
        }
    }
    private boolean shapePage() {
        return mode==Mode.ADVANCED && kind!=ProjectStore.Kind.ITEM &&
                (page==2 || page==4 || page==5 || (page==3 && kind==ProjectStore.Kind.FURNITURE));
    }
    private void initShapeSettings(int x,int w) {
        int offset=panelScroll;
        if(page==2) {
            soundPicker(x,82,w);
            button("Detect collision",x,109-offset,w,()->{ detectCollision(); refresh(); },"Estimate a supported preset from the imported model.");
            button("Collision & sitting editor",x,133-offset,w,()->openShapes(false));
            button("Shape details",x,167-offset,w,()->minecraft.gui.setScreen(new HitboxEditor()));
        } else if(page==3) {
            button("Collision & sitting editor",x,82-offset,w,()->openShapes(false));
            Field actions=f("on_use","json");
            EditBox box=new EditBox(font,x,120-offset,w,20,Component.literal("On-use actions"));
            box.setMaxLength(8192);box.setValue(value(actions));box.setResponder(v->change(actions,v));addRenderableWidget(box);
        } else if(page==4) {
            button("Collision & sitting editor",x,82-offset,w,()->openShapes(false));
            button("Sitting is configured per collision",x,106-offset,w,()->openShapes(false));
        } else {
            button("Open collision editor",x,111-offset,w,()->openShapes(false));
        }
    }
    private void openShapes(boolean seats) {
        updatePreview();
        var d=dimensions();
        if(fallbackMesh==null)fallbackMesh=PreviewRenderer.cube(false);
        double[] bounds={0,0,0,d.width(),d.height(),d.depth()};
        if(mesh!=null)for(int i=0;i<3;i++) {
            bounds[i]=Math.min(bounds[i],meshBounds[i]);
            bounds[i+3]=Math.max(bounds[i+3],meshBounds[i+3]+new int[]{d.width(),d.height(),d.depth()}[i]-1);
        }
        try {
            minecraft.gui.setScreen(new ShapeWorkspace(this,history.current(),seats,mesh==null?fallbackMesh:mesh,image,bounds,d,next->{
                replaceHistory(next);previewKey="";invalid.clear();clearSelection();tool=Tool.ORBIT;
                message=seats?"Seats updated.":"Shapes updated.";refresh();
            }));
        } catch(RuntimeException e) {message="Check shape settings before opening the editor.";}
    }
    private void cameraButtons() {
        int by=height-25;
        button("Reset",4,by,42,()->{yaw=35;pitch=25;zoom=1;panX=panY=0;});
        button("+",50,by,20,()->zoom=Math.min(3,zoom*1.2));
        button("−",74,by,20,()->zoom=Math.max(.3,zoom/1.2));
        button("Grid",98,by,38,()->grid=!grid);
        if(split()>=192) button(tool==Tool.SEATS||tool==Tool.BOXES?"Rotate":"Shapes",140,by,48,()->{
            if(tool==Tool.SEATS||tool==Tool.BOXES)rotateSelection();else shapes=!shapes;
        });
    }
    private void openModelWorkspace() {
        try {
            updatePreview();
            String source=value(f("model","text"));
            minecraft.gui.setScreen(new ModelWorkspace(this,store,namespace,source,image,
                    kind==ProjectStore.Kind.ITEM?null:history.current(),dimensions(),path->{
                change(f("model","text"),path);previewKey="";message="Model copy attached.";
            }));
        } catch(FormzException e) {message=e.getMessage();}
        catch(RuntimeException e) {message="Check shape settings before opening the model editor.";}
    }
    private void clearSelection(){selectedPart=selectedSeat=selectedBox=-1;}
    private boolean hasSelection() {
        return tool==Tool.BOXES?selectedBox>=0:(tool==Tool.SEATS || tool==Tool.ADD_SEAT)?selectedSeat>=0:selectedPart>=0;
    }
    private String selectionName() {
        try {
            JsonObject data=history.current();
            if(tool==Tool.BOXES && selectedBox>=0) {
                var b=data.getAsJsonArray("hitboxes").get(selectedBox).getAsJsonObject();
                return "Hitbox · "+b.get("id").getAsString();
            }
            if((tool==Tool.SEATS || tool==Tool.ADD_SEAT) && selectedSeat>=0) {
                var s=points(data).get(selectedSeat).getAsJsonObject();
                return "Seat · "+(s.has("name")?s.get("name").getAsString():s.get("id").getAsString())
                        +" ["+s.get("id").getAsString()+"]";
            }
            if(selectedPart>=0) return "Model · Part "+(selectedPart+1);
        } catch(Exception ignored) {}
        return "No Selection";
    }
    private void inspectSelection() {
        if(hasSelection()) minecraft.gui.setScreen(new SelectionInspector());
    }
    private final class SelectionList extends Screen {
        private int category,page;
        SelectionList(){super(Component.literal("Object Selection"));
            category=tool==Tool.BOXES?2:tool==Tool.SEATS || tool==Tool.ADD_SEAT?1:0;}
        private java.util.List<String> entries() {
            var names=new java.util.ArrayList<String>();
            try {
                JsonObject data=history.current();
                if(category==0) {
                    var p=viewport.parts(mesh!=null?mesh:fallbackMesh);
                    if(p!=null) for(var part:p.parts()) names.add(part.name());
                } else if(category==1) {
                    for(var v:points(data)) {
                        var s=v.getAsJsonObject();names.add((s.has("name")?s.get("name").getAsString():"Seat")+" ["+s.get("id").getAsString()+"]");
                    }
                } else if(data.has("hitboxes")) {
                    for(var v:data.getAsJsonArray("hitboxes")) names.add(v.getAsJsonObject().get("id").getAsString());
                }
            } catch(Exception ignored) {}
            return names;
        }
        private void b(String s,int x,int y,int w,Runnable r) {
            addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,w,20).build());
        }
        private void rebuild(){clearWidgets();init();}
        @Override protected void init() {
            int w=Math.min(360,width-16),x=(width-w)/2,third=(w-8)/3;
            String[] labels={"Model","Seats","Hitboxes"};
            for(int i=0;i<3;i++) {int c=i;b((category==i?"> ":"")+labels[i],x+i*(third+4),26,third,()->{category=c;page=0;rebuild();});}
            var list=entries();int count=Math.max(1,(height-90)/23);page=Math.min(page,Math.max(0,(list.size()-1)/count));
            for(int i=0;i<count && page*count+i<list.size();i++) {
                int n=page*count+i;
                boolean active=category==0?tool==Tool.ORBIT && selectedPart==n:category==1?tool==Tool.SEATS && selectedSeat==n:tool==Tool.BOXES && selectedBox==n;
                b((active?"> ":"")+list.get(n),x,50+i*23,w,()->{
                    clearSelection();
                    if(category==0){tool=Tool.ORBIT;selectedPart=n;}
                    else if(category==1){tool=Tool.SEATS;selectedSeat=n;}
                    else {tool=Tool.BOXES;selectedBox=n;mode=Mode.ADVANCED;StudioEditor.this.page=5;shapes=true;}
                    minecraft.gui.setScreen(StudioEditor.this);
                });
            }
            b("Previous",x,height-26,64,()->{page=Math.max(0,page-1);rebuild();});
            b("Next",x+68,height-26,54,()->{page++;rebuild();});
            b("Back",x+w-54,height-26,54,this::onClose);
        }
        @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(0,0,width,height,0xFF20242A);
            g.text(font,"Selected: "+(hasSelection()?selectionName():"No Selection"),8,8,0xFFFFDD77,false);
            if(entries().isEmpty()) g.text(font,"No objects in this category.",8,54,0xFFB9C8C1,false);
            super.extractRenderState(g,mx,my,delta);
        }
        @Override public void onClose(){minecraft.gui.setScreen(StudioEditor.this);}
        @Override public boolean isPauseScreen(){return false;}
    }
    /** Numeric edits are bound to the selection captured when this inspector opens. */
    private final class SelectionInspector extends Screen {
        private final Tool target=tool;
        private final int index=target==Tool.BOXES?selectedBox:
                target==Tool.SEATS || target==Tool.ADD_SEAT?selectedSeat:selectedPart;
        private String message="";
        private final StudioPreview live=new StudioPreview();
        private int panel(){return Math.max(112,width*2/5);}
        SelectionInspector(){super(Component.literal("Selected Object"));}
        private double number(JsonObject o,String key,double fallback) {
            return o.has(key)?o.get(key).getAsDouble():fallback;
        }
        private void control(int y,String label,double value,double min,double max,double step,double def,
                             java.util.function.DoubleConsumer action) {
            NumberControl.add(widget->addRenderableWidget(widget),font,panel()+8,y,width-panel()-16,label,value,min,max,step,def,action);
        }
        private void seatValue(String key,int axis,double value) {
            try {
                JsonObject next=history.current(),seat=points(next).get(index).getAsJsonObject();
                if(key.equals("position")) {
                    double[] pos=Json.vector(seat.get("position"),3,"position");pos[axis]=value;seat.add(key,vector(pos));
                } else seat.addProperty(key,value);
                replaceHistory(next);
            } catch(Exception e){message="Cannot edit this seat.";}
        }
        private void boxValue(int field,double value) {
            try {
                JsonObject next=history.current(),box=next.getAsJsonArray("hitboxes").get(index).getAsJsonObject();
                double[] b=Json.vector(box.get("box"),6,"box");
                if(field==6) box.addProperty("rotation",value);
                else {
                    int axis=field%3;
                    double center=(b[axis]+b[axis+3])/2, size=b[axis+3]-b[axis];
                    if(field<3) center=Math.max(size/2,Math.min(1-size/2,value));
                    else size=Math.min(value,2*Math.min(center,1-center));
                    b[axis]=center-size/2;b[axis+3]=center+size/2;
                    box.add("box",vector(b));
                }
                double[] off=box.has("offset")?Json.vector(box.get("offset"),3,"offset"):new double[3];
                var config=new HitboxConfig("preview",HitboxConfig.Kind.CUSTOM,
                        new dev.formz.core.content.Box(b[0],b[1],b[2],b[3],b[4],b[5]),
                        number(box,"rotation",0),off[0],off[1],off[2],true);
                var bounds=config.bounds();
                if(bounds.minX()< -1e-8 || bounds.minY()< -1e-8 || bounds.minZ()< -1e-8
                        || bounds.maxX()>1+1e-8 || bounds.maxY()>1+1e-8 || bounds.maxZ()>1+1e-8) {
                    message="Rotated bounds must fit inside the block.";return;
                }
                message="";replaceHistory(next);
            } catch(Exception e){message="Cannot edit this hitbox.";}
        }
        @Override protected void init() {
            addRenderableWidget(Button.builder(Component.literal("Back"),b->minecraft.gui.setScreen(StudioEditor.this))
                    .bounds(width-60,4,56,20).build());
            try {
                JsonObject data=history.current();
                if(target==Tool.SEATS || target==Tool.ADD_SEAT) {
                    JsonObject seat=points(data).get(index).getAsJsonObject();
                    double[] p=Json.vector(seat.get("position"),3,"position");
                    var size=dimensions();double[] max={size.width(),size.height()+.5,size.depth()};
                    for(int i=0;i<3;i++) {int a=i;control(32+i*24,"Position "+ "XYZ".charAt(i),p[i],0,max[i],.0625,.5,
                            n->seatValue("position",a,n));}
                    control(104,"Rotation",number(seat,"rotation",0),-360,360,1,0,n->seatValue("rotation",0,n));
                    control(128,"Range",number(seat,"range",3),.1,16,.1,3,n->seatValue("range",0,n));
                } else if(target==Tool.BOXES) {
                    JsonObject box=data.getAsJsonArray("hitboxes").get(index).getAsJsonObject();
                    double[] b=Json.vector(box.get("box"),6,"box");
                    for(int i=0;i<3;i++) {
                        int a=i;double center=(b[i]+b[i+3])/2,size=b[i+3]-b[i];
                        control(32+i*24,"Center "+"XYZ".charAt(i),center,0,1,.0625,.5,n->boxValue(a,n));
                        control(104+i*24,"Size "+"XYZ".charAt(i),size,.0625,1,.0625,1,n->boxValue(a+3,n));
                    }
                    control(176,"Rotation",number(box,"rotation",0),-360,360,1,0,n->boxValue(6,n));
                }
            } catch(Exception e){message="Selection is unavailable.";}
        }
        @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(0,0,width,height,0xFF20242A);
            g.text(font,selectionName(),8,9,0xFFFFDD77,false);
            Mesh scene=mesh!=null?mesh:fallbackMesh;
            if(scene!=null) {
                g.fill(4,30,panel()+2,height-24,0xFF293138);
                live.draw(g,4,30,panel()-4,height-58,previewBounds,
                        new PreviewRenderer.Camera(yaw,pitch,1,0,0),scene,image,
                        kind==ProjectStore.Kind.ITEM?StructureSize.SINGLE:dimensions(),previewKey,
                        target==Tool.ORBIT?index:-1,true);
                if(live.view()!=null && target!=Tool.ORBIT) try {
                    double[] b;
                    if(target==Tool.BOXES) b=Json.vector(history.current().getAsJsonArray("hitboxes").get(index)
                            .getAsJsonObject().get("box"),6,"box");
                    else {
                        double[] p=Json.vector(points(history.current()).get(index).getAsJsonObject().get("position"),3,"position");
                        b=new double[]{p[0]-.08,p[1]-.08,p[2]-.08,p[0]+.08,p[1]+.08,p[2]+.08};
                    }
                    var view=live.view();
                    for(int axis=0;axis<3;axis++) for(int j=0;j<4;j++) {
                        double[] a={b[0],b[1],b[2]},z={b[0],b[1],b[2]};int bit=0;
                        for(int k=0;k<3;k++) if(k!=axis) a[k]=z[k]=b[k+(((j>>bit++)&1)*3)];
                        z[axis]=b[axis+3];
                        var p=view.project(a[0],a[1],a[2]);var q=view.project(z[0],z[1],z[2]);
                        int steps=Math.max(1,(int)Math.max(Math.abs(q.x()-p.x()),Math.abs(q.y()-p.y())));
                        for(int t=0;t<=steps && t<1000;t++) {
                            int px=4+(int)(p.x()+(q.x()-p.x())*t/steps),py=30+(int)(p.y()+(q.y()-p.y())*t/steps);
                            if(px>=4 && px<panel() && py>=30 && py<height-28) g.fill(px,py,px+1,py+1,0xFFFFFF88);
                        }
                    }
                } catch(Exception ignored) {}
            }
            if(target==Tool.ORBIT) {
                var parts=viewport.parts(mesh!=null?mesh:fallbackMesh);
                if(parts!=null && index>=0 && index<parts.parts().size()) {
                    double[] b=parts.parts().get(index).bounds();
                    for(int i=0;i<3;i++) {
                        g.text(font,font.plainSubstrByWidth("Position "+"XYZ".charAt(i)+": "+((b[i]+b[i+3])/2),width-panel()-16),panel()+8,34+i*18,0xFFE8F0EA,false);
                        g.text(font,font.plainSubstrByWidth("Size "+"XYZ".charAt(i)+": "+(b[i+3]-b[i]),width-panel()-16),panel()+8,90+i*18,0xFFE8F0EA,false);
                    }
                    g.text(font,"Source geometry (read-only)",panel()+8,150,0xFFB9C8C1,false);
                }
            }
            g.text(font,message,8,height-18,0xFFFFCC77,false);
            super.extractRenderState(g,mx,my,delta);
        }
        @Override public void removed(){live.close();super.removed();}
        @Override public void onClose(){minecraft.gui.setScreen(StudioEditor.this);}
        @Override public boolean isPauseScreen(){return false;}
    }
    private void rotateSelection() {
        if(tool==Tool.SEATS && selectedSeat>=0) {seatAction("rotate");return;}
        if(tool!=Tool.BOXES || selectedBox<0) return;
        JsonObject next=history.current();
        try {
            JsonObject b=next.getAsJsonArray("hitboxes").get(selectedBox).getAsJsonObject();
            double angle=((b.has("rotation")?b.get("rotation").getAsDouble():0)+90)%360;
            double[] v=Json.vector(b.get("box"),6,"box");
            double[] off=b.has("offset")?Json.vector(b.get("offset"),3,"offset"):new double[3];
            var config=new HitboxConfig("preview",HitboxConfig.Kind.CUSTOM,
                    new dev.formz.core.content.Box(v[0],v[1],v[2],v[3],v[4],v[5]),angle,off[0],off[1],off[2],true);
            var bounds=config.bounds();
            if(bounds.minX()< -1e-8 || bounds.minZ()< -1e-8 || bounds.maxX()>1+1e-8 || bounds.maxZ()>1+1e-8) {
                message="Rotation would move the box outside its block.";return;
            }
            b.addProperty("rotation",angle);replaceHistory(next);
        } catch(Exception e) {message="Select a valid box first.";}
    }
    private void startBoxes() {
        JsonObject next=history.current();
        if(!next.has("hitboxes")) next.add("hitboxes",new JsonArray());
        JsonArray boxes=next.getAsJsonArray("hitboxes");
        if(boxes.isEmpty()) {
            JsonObject b=new JsonObject(); b.addProperty("id","box_0"); b.addProperty("type","COLLISION");
            b.add("box",vector(0,0,0,1,1,1)); boxes.add(b); replaceHistory(next);
        }
        selectedBox=0; tool=Tool.BOXES;
        message="Drag the center to move or the corner to resize. Shift-drag changes height.";
        refresh();
    }
    private void setSize(int w,int h,int d) {
        JsonObject next=history.current(), dimensions=container(next,"dimensions.width",true);
        dimensions.addProperty("width",w); dimensions.addProperty("height",h); dimensions.addProperty("depth",d);
        replaceHistory(next); refresh();
    }
    private JsonArray points(JsonObject root) {
        JsonObject sit=container(root,"sitting.enabled",true);
        if(!sit.has("points")) {
            JsonArray points=new JsonArray();
            if(sit.has("positions") && sit.get("positions").isJsonArray()) {
                int i=0;
                for(var pos:sit.getAsJsonArray("positions")) {
                    JsonObject p=new JsonObject(); p.addProperty("id","seat_"+i);
                    p.add("position",pos.deepCopy()); p.addProperty("default",i++==0); points.add(p);
                }
            }
            if(points.isEmpty() && sit.has("position") && sit.get("position").isJsonArray()) {
                JsonObject p=new JsonObject(); p.addProperty("id","seat_0");
                p.add("position",sit.get("position").deepCopy()); p.addProperty("default",true); points.add(p);
            }
            sit.add("points",points);
        }
        return sit.getAsJsonArray("points");
    }
    private void toggleSeats(boolean enabled) {
        JsonObject next=history.current();
        container(next,"sitting.enabled",true).addProperty("enabled",enabled);
        if(enabled && points(next).isEmpty()) addSeat(next,dimensions().width()/2.0,.5,dimensions().depth()/2.0);
        replaceHistory(next); tool=enabled?Tool.SEATS:Tool.ORBIT; refresh();
    }
    private static JsonArray vector(double... values) {
        JsonArray a=new JsonArray(); for(double v:values) a.add(v); return a;
    }
    private void addSeat(JsonObject root,double x,double y,double z) {
        JsonArray a=points(root);
        if(a.size()>=8) {message="Up to 8 seats are supported.";return;}
        java.util.Set<String> ids=new java.util.HashSet<>();
        for(var e:a) ids.add(e.getAsJsonObject().get("id").getAsString());
        int n=0; while(ids.contains("seat_"+n)) n++;
        JsonObject p=new JsonObject(); p.addProperty("id","seat_"+n); p.addProperty("name","Seat "+(n+1));
        p.add("position",vector(x,y,z)); p.addProperty("enabled",true); p.addProperty("default",a.isEmpty());
        a.add(p); selectedSeat=a.size()-1;
    }
    private void seatAction(String action) {
        JsonObject next=history.current(); JsonArray a=points(next);
        if(selectedSeat<0 || selectedSeat>=a.size()) return;
        if(action.equals("remove")) {a.remove(selectedSeat); selectedSeat=-1;}
        else if(action.equals("enabled")) {
            JsonObject p=a.get(selectedSeat).getAsJsonObject();
            p.addProperty("enabled",p.has("enabled") && !p.get("enabled").getAsBoolean());
        } else if(action.equals("rotate")) {
            JsonObject p=a.get(selectedSeat).getAsJsonObject();
            p.addProperty("rotation",((p.has("rotation")?p.get("rotation").getAsDouble():0)+45)%360);
        } else if(action.equals("raise")) {
            JsonObject p=a.get(selectedSeat).getAsJsonObject();
            try {
                double[] pos=Json.vector(p.get("position"),3,"position");
                pos[1]=Math.min(dimensions().height()+.5,pos[1]+.0625);
                p.add("position",vector(pos));
            } catch(FormzException e) {message=e.getMessage();}
        } else for(int i=0;i<a.size();i++) a.get(i).getAsJsonObject().addProperty("default",i==selectedSeat);
        replaceHistory(next); refresh();
    }
    private void applyInWorld(boolean test) {
        if(minecraft.level==null || !minecraft.hasSingleplayerServer()) {
            message="Apply and test require a singleplayer world.";return;
        }
        if(test && (minecraft.player==null || !minecraft.player.hasInfiniteMaterials())) {
            message="Switch to Creative to receive the test item.";return;
        }
        save();
        if(original==null || history.dirty() || !message.startsWith("Saved")) return;
        try {
            var report=dev.formz.fabric.FormzContent.reload();
            minecraft.reloadResourcePacks();
            var entry=dev.formz.fabric.FormzContent.entries().stream()
                    .filter(e->e.key().equals(original.key())).findFirst().orElse(null);
            if(report.errors()>0 || entry==null || !entry.placeable()) {
                message="Reload needs attention. Check Studio or restart for free slots.";return;
            }
            message="Saved and applied.";
            if(test) {
                var server=minecraft.getSingleplayerServer();
                var id=minecraft.player.getUUID();
                var item=entry.item();
                server.execute(()->{
                    var player=server.getPlayerList().getPlayer(id);
                    if(player!=null) {
                        player.getInventory().add(new net.minecraft.world.item.ItemStack(item));
                        player.containerMenu.broadcastChanges();
                    }
                });
                minecraft.gui.setScreen(null);
            }
        } catch(FormzException e) {message=e.getMessage();}
    }
    private Field[] basicFields() {
        return switch(step) {
            case 0 -> new Field[]{f("name","text"),f("description","text")};
            case 1 -> new Field[]{};
            case 2 -> kind==ProjectStore.Kind.ITEM
                    ? new Field[]{f("max_stack_size","number")}
                    : new Field[]{};
            case 3 -> kind==ProjectStore.Kind.ITEM
                    ? new Field[]{f("durability","number"),f("fire_resistant","bool")}
                    : new Field[]{};
            default -> new Field[]{};
        };
    }
    private int basicField(int x,int y,int w,Field f) {
        if(f.type.equals("bool")) {
            boolean on=value(f).equals("true");
            button((on?"On":"Off"),x,y+10,w,()->{
                JsonObject next=history.current(); container(next,f.key,true).addProperty(leaf(f.key),!on);
                replaceHistory(next); refresh();
            });
        } else {
            int at=y+10-panelScroll;
            if(panelVisible(at,20)) {EditBox b=new EditBox(font,x,at,w,20,Component.literal(f.key));
                b.setMaxLength(512); b.setValue(value(f)); b.setResponder(v->change(f,v)); addRenderableWidget(b);}
        }
        return y+38;
    }
    private void initBasic(int x,int w) {
        int y=78-panelScroll;
        for(Field field:basicFields()) y=basicField(x,y,w,field);
        if(step==1) {
            button("Import model…",x,y,w,()->importFile(false),"Choose a model. A matching texture is imported automatically.");
            button("Import texture…",x,y+23,w,()->importFile(true),"Choose a PNG texture.");
            button("Choose from pack",x,y+46,w,()->{
                try {
                    store.packRoot(namespace);
                    minecraft.gui.setScreen(new PackAssetPicker(this,store,namespace,this::selectAsset));
                } catch(FormzException e) {message="Save or create the pack first: "+e.getMessage();}
            },"Reuse a model or texture already in this pack.");
        }
        if(step==2 && kind!=ProjectStore.Kind.ITEM) {
            var size=dimensions();
            button((!size.multi()?"✓ ":"")+"Single Block",x,y,w,()->{customSize=false;setSize(1,1,1);},"One block in the world.");
            button("Multi-Block  2 × 2",x,y+23,w,()->{customSize=false;setSize(2,1,2);},"Create a linked 2 by 2 structure.");
            button((customSize?"✓ ":"")+"Custom Size",x,y+46,w,()->{customSize=!customSize;refresh();},"Adjust width, height and depth.");
            if(customSize) for(int axis=0;axis<3;axis++) {
                int a=axis;
                double value=axis==0?size.width():axis==1?size.height():size.depth();
                int at=y+69+axis*23;
                if(panelVisible(at,24)) NumberControl.add(widget->addRenderableWidget(widget),font,x,at,w,
                        new String[]{"Width","Height","Depth"}[axis],value,1,6,1,1,n->{
                    var d=dimensions();int[] v={d.width(),d.height(),d.depth()};v[a]=(int)n;
                    JsonObject next=history.current(),dim=container(next,"dimensions.width",true);
                    dim.addProperty("width",v[0]);dim.addProperty("height",v[1]);dim.addProperty("depth",v[2]);replaceHistory(next);
                });
            }
        }
        if(step==2 && kind!=ProjectStore.Kind.ITEM && !customSize)
            button("Collision manager",x,y+72,w,()->openShapes(false),
                    "Manage independent collision boxes for this block.");
        if(step==2 && kind==ProjectStore.Kind.ITEM) {
            String[] rarities={"common","uncommon","rare","epic"};
            String rarity=value(f("rarity","text")); if(rarity.isEmpty()) rarity="common";
            String current=rarity;
            button("Rarity: "+current,x,y,w,()->{
                int n=java.util.Arrays.asList(rarities).indexOf(current);
                change(f("rarity","text"),rarities[(n+1)%rarities.length]);refresh();
            },"Cycle the item's rarity.");
        }
        if(step==3 && kind!=ProjectStore.Kind.ITEM) {
            int half=(w-4)/2;
            button(interactionPanel?"Seats":"• Seats",x,y,half,()->{interactionPanel=false;prepareSeats();refresh();});
            button(interactionPanel?"• Interactions":"Interactions",x+half+4,y,half,()->{interactionPanel=true;tool=Tool.ORBIT;refresh();});
            y+=25;
        }
        if(step==3 && (kind==ProjectStore.Kind.ITEM || interactionPanel)) {
            String action=basicAction();
            button("On use: "+action,x,y,w,this::cycleAction,"Choose a simple interaction or use Advanced for more actions.");
            if(action.equals("Message") || action.equals("Heal")) {
                int at=y+25-panelScroll;
                EditBox b=new EditBox(font,x,at,w,20,Component.literal(action.equals("Message")?"Message":"Amount"));
                JsonObject root=history.current(),a=root.getAsJsonArray("on_use").get(0).getAsJsonObject();
                String key=action.equals("Message")?"text":"amount";
                b.setValue(a.has(key)?a.get(key).getAsString():"");
                b.setResponder(v->{
                    JsonObject next=history.current(),entry=next.getAsJsonArray("on_use").get(0).getAsJsonObject();
                    try {
                        if(key.equals("amount")) {
                            double n=Double.parseDouble(v);
                            if(!Double.isFinite(n) || n<0 || n>100) throw new IllegalArgumentException();
                            entry.addProperty(key,n);
                        } else entry.addProperty(key,v);
                        invalid.remove("action"); replaceHistory(next);
                    } catch(RuntimeException e) {invalid.put("action","Enter a healing amount from 0 to 100.");}
                }); if(panelVisible(at,20)) addRenderableWidget(b);
            }
        }
        if(step==3 && kind!=ProjectStore.Kind.ITEM && !interactionPanel) {
            boolean enabled=history.current().has("sitting") && history.current().getAsJsonObject("sitting").has("enabled")
                    && history.current().getAsJsonObject("sitting").get("enabled").getAsBoolean();
            button(enabled?"Seats: On":"Seats: Off",x,y,w,()->toggleSeats(!enabled),"Allow players to sit on this content.");
            if(enabled) {
                button("Edit seats in 3D",x,y+23,w,()->openShapes(true),
                        "Add, move, rotate and choose the default seat.");
                button("Seat details",x,y+46,w,this::openSeats);
                if(selectedSeat>=0) {
                    int half=(w-4)/2;
                    button("Default",x,y+69,half,()->seatAction("default"));
                    button("Remove",x+half+4,y+69,half,()->seatAction("remove"));
                    int third=(w-8)/3;
                    button("Rotate",x,y+92,third,()->seatAction("rotate"));
                    button("Raise",x+third+4,y+92,third,()->seatAction("raise"));
                    button("Toggle",x+2*(third+4),y+92,third,()->seatAction("enabled"),"Enable or disable this seat.");
                }
            }
        }
        if(step==4) {
            button("Save & Apply",x,y,w,()->applyInWorld(false),"Save and reload this project in singleplayer.");
            button("Test in World",x,y+23,w,()->applyInWorld(true),"Give the saved content to your creative player.");
        }
    }
    private String basicAction() {
        JsonObject root=history.current();
        if(!root.has("on_use") || !root.get("on_use").isJsonArray() || root.getAsJsonArray("on_use").isEmpty()) return "None";
        JsonArray a=root.getAsJsonArray("on_use");
        if(a.size()!=1 || !a.get(0).isJsonObject()) return "Custom";
        JsonObject e=a.get(0).getAsJsonObject();
        if(!e.has("type")) return "Custom";
        return switch(e.get("type").getAsString()) {case "message"->"Message";case "heal"->"Heal";default->"Custom";};
    }
    private void cycleAction() {
        String current=basicAction();
        if(current.equals("Custom")) {mode=Mode.ADVANCED;page=3;tool=Tool.ORBIT;refresh();return;}
        JsonObject next=history.current();
        String type=switch(current) {case "None"->"message";case "Message"->"heal";default->"";};
        JsonArray actions=new JsonArray();
        if(!type.isEmpty()) {
            JsonObject action=new JsonObject();action.addProperty("type",type);
            if(type.equals("message")) action.addProperty("text","Hello!");
            else action.addProperty("amount",2);
            actions.add(action);
        }
        next.add("on_use",actions);invalid.remove("action");replaceHistory(next);refresh();
    }
    private void resizeStructure(int axis,int delta) {
        var size=dimensions(); int[] v={size.width(),size.height(),size.depth()};
        v[axis]=Math.max(1,Math.min(6,v[axis]+delta)); setSize(v[0],v[1],v[2]);
    }
    private void prepareSeats() {
        JsonObject next=history.current();
        JsonArray a=points(next);
        if(a.isEmpty()) addSeat(next,dimensions().width()/2.0,.5,dimensions().depth()/2.0);
        else if(selectedSeat<0 || selectedSeat>=a.size()) selectedSeat=0;
        replaceHistory(next); tool=Tool.SEATS;refresh();
    }
    private boolean seatsEnabled() {
        try {return Json.bool(Json.object(history.current(),"sitting"),"enabled",false);}
        catch(FormzException e) {return false;}
    }
    private final class HitboxEditor extends Screen {
        private int index;
        private String error="";
        private final Map<String,String> errors=new HashMap<>();
        HitboxEditor(){super(Component.literal("Hitboxes"));}
        private JsonArray list(JsonObject o) {
            if(!o.has("hitboxes")) o.add("hitboxes",new JsonArray());
            return o.getAsJsonArray("hitboxes");
        }
        private void edit(java.util.function.Consumer<JsonArray> action) {
            JsonObject next=history.current(); action.accept(list(next)); replaceHistory(next);
        }
        private void btn(String label,int x,int y,int w,Runnable r) {
            addRenderableWidget(Button.builder(Component.literal(label),b->r.run()).bounds(x,y,w,20).build());
        }
        private void rebuild(){clearWidgets(); init();}
        private String newId(JsonArray a) {
            java.util.Set<String> ids=new java.util.HashSet<>();
            for(var e:a) ids.add(e.getAsJsonObject().get("id").getAsString());
            int n=0; while(ids.contains("box_"+n)) n++;
            return "box_"+n;
        }
        @Override protected void init() {
            JsonArray a=list(history.current());
            index=Math.max(0,Math.min(index,a.size()-1));
            int x=Math.max(8,(width-300)/2),w=Math.min(300,width-16);
            btn("Back",x,4,48,()->{if(errors.isEmpty()) minecraft.gui.setScreen(StudioEditor.this);});
            btn("<",x,30,24,()->{if(errors.isEmpty()){index=Math.max(0,index-1);rebuild();}});
            btn(">",x+28,30,24,()->{if(errors.isEmpty()){index=Math.min(Math.max(0,a.size()-1),index+1);rebuild();}});
            btn("Add",x+56,30,44,()->{
                if(a.size()>=32 || !errors.isEmpty()) return;
                edit(v->{JsonObject b=new JsonObject(); b.addProperty("id",newId(v)); b.addProperty("type","COLLISION");
                    b.add("box",com.google.gson.JsonParser.parseString("[0,0,0,1,1,1]")); v.add(b);});
                index=a.size(); rebuild();
            });
            btn("Copy",x+104,30,44,()->{
                if(a.isEmpty() || a.size()>=32 || !errors.isEmpty()) return;
                edit(v->{JsonObject b=v.get(index).getAsJsonObject().deepCopy(); b.addProperty("id",newId(v));v.add(b);});
                index=a.size(); rebuild();
            });
            btn("Delete",x+152,30,56,()->{if(!a.isEmpty()){edit(v->v.remove(index));index--;errors.clear();rebuild();}});
            if(a.isEmpty()) return;
            JsonObject b=a.get(index).getAsJsonObject();
            String type=b.has("type")?b.get("type").getAsString():"CUSTOM";
            btn(type,x,56,100,()->{
                if(!errors.isEmpty())return;
                var kinds=HitboxConfig.Kind.values(); int n=0;
                for(int i=0;i<kinds.length;i++) if(kinds[i].name().equals(type)) n=i;
                String next=kinds[(n+1)%kinds.length].name();
                edit(v->v.get(index).getAsJsonObject().addProperty("type",next)); rebuild();
            });
            boolean enabled=!b.has("enabled") || b.get("enabled").getAsBoolean();
            btn(enabled?"Enabled":"Disabled",x+104,56,76,()->{
                edit(v->v.get(index).getAsJsonObject().addProperty("enabled",!enabled)); rebuild();
            });
            String[] keys={"id","box","rotation","offset"};
            for(int i=0;i<keys.length;i++) {
                String key=keys[i]; int y=90+i*35;
                if(key.equals("rotation")) {
                    NumberControl.add(widget->addRenderableWidget(widget),font,x,y+10,w,"Rotation",
                            b.has(key)?b.get(key).getAsDouble():0,-360,360,1,0,n->{
                        JsonObject candidate=list(history.current()).get(index).getAsJsonObject().deepCopy();candidate.addProperty(key,n);
                        try {
                            double[] v=Json.vector(candidate.get("box"),6,"box");
                            double[] off=candidate.has("offset")?Json.vector(candidate.get("offset"),3,"offset"):new double[3];
                            var bounds=new HitboxConfig("preview",HitboxConfig.Kind.CUSTOM,
                                    new dev.formz.core.content.Box(v[0],v[1],v[2],v[3],v[4],v[5]),n,
                                    off[0],off[1],off[2],true).bounds();
                            if(bounds.minX()< -1e-8 || bounds.minZ()< -1e-8 || bounds.maxX()>1+1e-8 || bounds.maxZ()>1+1e-8) {
                                error="Rotated bounds must fit inside the block.";return;
                            }
                            edit(vs->vs.get(index).getAsJsonObject().addProperty(key,n));error="";
                        } catch(Exception e){error="Invalid hitbox.";}
                    });
                    continue;
                }
                EditBox field=new EditBox(font,x,y+10,w,20,Component.literal(key));
                field.setMaxLength(512);
                if(b.has(key)) {var v=b.get(key);field.setValue(v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()?v.getAsString():v.toString());}
                field.setResponder(v->{
                    try {
                        edit(arr->{JsonObject dest=arr.get(index).getAsJsonObject();
                            if(v.isBlank()) dest.remove(key);
                            else if(key.equals("id")) dest.addProperty(key,v);
                            else if(key.equals("rotation")) {double n=Double.parseDouble(v); if(!Double.isFinite(n))throw new IllegalArgumentException();dest.addProperty(key,n);}
                            else try {dest.add(key,Json.parseObject("{\"v\":"+v+"}",key).get("v"));} catch(FormzException e){throw new IllegalArgumentException(e);}
                        }); errors.remove(key);
                    } catch(RuntimeException e){errors.put(key,"Invalid "+key);}
                }); addRenderableWidget(field);
            }
        }
        @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta){
            g.fill(0,0,width,height,0xFF20242A);
            int x=Math.max(8,(width-300)/2);
            JsonArray current=list(history.current());
            g.text(font,current.isEmpty()?"Selected: No Selection":"Selected: Hitbox "+current.get(index).getAsJsonObject().get("id").getAsString(),
                    x+60,10,0xFFFFDD77,false);
            if(!list(history.current()).isEmpty()) {
                String[] keys={"id","box [minX,minY,minZ,maxX,maxY,maxZ]","rotation (yaw)","offset [x,y,z]"};
                for(int i=0;i<keys.length;i++) g.text(font,keys[i],x,90+i*35,0xFFB9C8C1,false);
            }
            g.text(font,errors.isEmpty()?error:errors.values().iterator().next(),x,height-18,0xFFFFCC77,false);
            super.extractRenderState(g,mx,my,delta);
        }
        @Override public void onClose(){if(errors.isEmpty()) minecraft.gui.setScreen(StudioEditor.this);}
        @Override public boolean isPauseScreen(){return false;}
    }
    private void openSeats() {
        JsonObject next=history.current();
        JsonObject sitting=container(next,"sitting.enabled",true);
        if (!sitting.has("points")) {
            JsonArray points=new JsonArray();
            JsonArray positions=sitting.has("positions") && sitting.get("positions").isJsonArray()
                    ? sitting.getAsJsonArray("positions") : new JsonArray();
            if (positions.isEmpty() && sitting.has("position") && sitting.get("position").isJsonArray())
                positions.add(sitting.get("position").deepCopy());
            for (int i=0;i<positions.size();i++) {
                JsonObject p=new JsonObject();
                p.addProperty("id","seat_"+i); p.addProperty("name","Seat "+(i+1));
                p.add("position",positions.get(i).deepCopy());
                if (sitting.has("rotation")) p.add("rotation",sitting.get("rotation").deepCopy());
                p.addProperty("default",i==0); p.addProperty("enabled",true);
                points.add(p);
            }
            sitting.add("points",points);
            replaceHistory(next);
        }
        minecraft.gui.setScreen(new SeatEditor());
    }
    private final class SeatEditor extends Screen {
        private int index, section;
        private String error="";
        private final Map<String,String> errors=new HashMap<>();
        SeatEditor() { super(Component.literal("Sit points")); }
        private JsonArray points(JsonObject root) { return root.getAsJsonObject("sitting").getAsJsonArray("points"); }
        private void rebuild() { clearWidgets(); init(); }
        private void btn(String label,int x,int y,int w,Runnable action) {
            addRenderableWidget(Button.builder(Component.literal(label), b->action.run()).bounds(x,y,w,20).build());
        }
        private void mutate(java.util.function.Consumer<JsonArray> edit) {
            JsonObject next=history.current(); edit.accept(points(next)); replaceHistory(next);
        }
        @Override protected void init() {
            JsonArray list=points(history.current());
            index=Math.max(0,Math.min(index,list.size()-1));
            int x=Math.max(8,(width-300)/2), w=Math.min(300,width-16);
            btn("Back",x,4,48,()-> { if (errors.isEmpty()) minecraft.gui.setScreen(StudioEditor.this); else error="Fix invalid fields first"; });
            btn("<",x,30,24,()->{ if(errors.isEmpty()){ index=Math.max(0,index-1); rebuild(); } });
            btn(">",x+28,30,24,()->{ if(errors.isEmpty()){ index=Math.min(Math.max(0,list.size()-1),index+1); rebuild(); } });
            btn("Add",x+60,30,42,()->{
                if(list.size()>=8) { error="Maximum 8 sit points"; return; }
                mutate(a->{ JsonObject p=new JsonObject(); int n=0;
                    java.util.Set<String> ids=new java.util.HashSet<>();
                    for(var v:a) ids.add(v.getAsJsonObject().get("id").getAsString());
                    while(ids.contains("seat_"+n)) n++;
                    p.addProperty("id","seat_"+n); p.addProperty("name","Seat "+(n+1));
                    p.add("position",com.google.gson.JsonParser.parseString("[0.5,0.5,0.5]"));
                    p.addProperty("enabled",true); p.addProperty("default",a.size()==0); a.add(p);
                }); index=list.size(); rebuild();
            });
            btn("Copy",x+106,30,44,()->{
                if(list.size()==0 || list.size()>=8) return;
                mutate(a->{ JsonObject p=a.get(index).getAsJsonObject().deepCopy();
                    java.util.Set<String> ids=new java.util.HashSet<>();
                    for(var v:a) ids.add(v.getAsJsonObject().get("id").getAsString());
                    int n=0; while(ids.contains("seat_"+n)) n++;
                    p.addProperty("id","seat_"+n); p.addProperty("default",false); a.add(p);
                }); index=list.size(); rebuild();
            });
            btn("Delete",x+154,30,54,()->{ if(!list.isEmpty()){ mutate(a->a.remove(index)); index--; rebuild(); } });
            if(list.isEmpty()) return;
            btn("Identity",x,56,70,()->{ if(errors.isEmpty()){section=0; rebuild();} });
            btn("Position",x+74,56,70,()->{ if(errors.isEmpty()){section=1; rebuild();} });
            btn("Rules",x+148,56,54,()->{ if(errors.isEmpty()){section=2; rebuild();} });
            JsonObject p=list.get(index).getAsJsonObject();
            if(section==0) {
                seatField(x,86,w,p,"id","text"); seatField(x,122,w,p,"name","text");
                seatToggle(x,158,100,p,"enabled"); seatToggle(x+104,158,100,p,"default");
            } else if(section==1) {
                seatField(x,86,w,p,"position","json"); seatField(x,122,w,p,"interaction_box","json");
                seatField(x,158,w,p,"rotation","number");
            } else {
                seatField(x,86,w,p,"range","number"); seatField(x,122,w,p,"priority","number");
                seatField(x,158,w,p,"occupancy_limit","number");
            }
        }
        private void seatField(int x,int y,int w,JsonObject p,String key,String type) {
            if(type.equals("number")) {
                double min=switch(key){case "rotation","priority" -> key.equals("rotation")?-360:-1000;
                    case "range"->.1;default->1;};
                double max=switch(key){case "rotation"->360;case "priority"->1000;case "range"->16;default->8;};
                double def=key.equals("range")?3:key.equals("occupancy_limit")?1:0;
                NumberControl.add(widget->addRenderableWidget(widget),font,x,y+10,w,key,
                        p.has(key)?p.get(key).getAsDouble():def,min,max,key.equals("range")?.1:1,def,n->
                                mutate(a->a.get(index).getAsJsonObject().addProperty(key,n)));
                return;
            }
            EditBox b=new EditBox(font,x,y+10,w,20,Component.literal(key));
            b.setMaxLength(512);
            if(p.has(key)) { var v=p.get(key); b.setValue(v.isJsonPrimitive() && v.getAsJsonPrimitive().isString() ? v.getAsString() : v.toString()); }
            b.setResponder(v->{
                try {
                    JsonObject next=history.current(); JsonObject dest=points(next).get(index).getAsJsonObject();
                    if(v.isBlank()) dest.remove(key);
                    else if(type.equals("number")) { double n=Double.parseDouble(v); if(!Double.isFinite(n)) throw new IllegalArgumentException(); dest.addProperty(key,n); }
                    else if(type.equals("json")) dest.add(key,Json.parseObject("{\"v\":"+v+"}",key).get("v"));
                    else dest.addProperty(key,v);
                    replaceHistory(next); errors.remove(key);
                } catch(Exception e) { errors.put(key,"Invalid "+key); }
            }); addRenderableWidget(b);
        }
        private void seatToggle(int x,int y,int w,JsonObject p,String key) {
            boolean on=p.has(key) ? p.get(key).getAsBoolean() : key.equals("enabled");
            btn(key+(on?" ON":" OFF"),x,y,w,()->{
                mutate(a->{ if(key.equals("default") && !on) for(var v:a) v.getAsJsonObject().addProperty("default",false);
                    a.get(index).getAsJsonObject().addProperty(key,!on); }); rebuild();
            });
        }
        @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
            g.fill(0,0,width,height,0xFF20242A);
            int x=Math.max(8,(width-300)/2);
            var current=points(history.current());
            g.text(font,current.isEmpty()?"Selected: No Selection":"Selected: "+current.get(index).getAsJsonObject().get("id").getAsString(),
                    x+60,10,0xFFFFDD77,false);
            if(!points(history.current()).isEmpty()) {
                String[] labels=section==0?new String[]{"id","name"}:section==1?new String[]{"position","interaction_box","rotation"}:new String[]{"range","priority","occupancy_limit"};
                for(int i=0;i<labels.length;i++) g.text(font,labels[i],x,86+i*36,0xFFB9C8C1,false);
            }
            g.text(font,errors.isEmpty()?error:errors.values().iterator().next(),x,height-20,0xFFFFCC77,false);
            super.extractRenderState(g,mx,my,delta);
        }
        @Override public void onClose() { if(errors.isEmpty()) minecraft.gui.setScreen(StudioEditor.this); }
        @Override public boolean isPauseScreen() { return false; }
    }
    private void importFile(boolean texture) {
        StudioFiles.open(this,texture?"Import Texture":"Import Model",file->importSelected(file,texture),
                texture?new String[]{".png"}:new String[]{".json",".bbmodel",".obj",".glb",".gltf"});
    }
    private void importSelected(java.nio.file.Path file,boolean texture) {
        try {
            String path = store.importAsset(namespace, file, texture);
            change(f(texture ? "texture" : "model", "text"), path);
            message = "Imported " + path;
            String name=file.getFileName().toString();
            String stem=name.contains(".")?name.substring(0,name.lastIndexOf('.')):name;
            String other=texture?"model":"texture";
            if(value(f(other,"text")).isBlank()) {
                String[] extensions=texture?new String[]{".json",".bbmodel",".obj",".glb",".gltf"}:new String[]{".png"};
                var matches=new java.util.ArrayList<java.nio.file.Path>();
                for(String ext:extensions) {
                    var candidate=file.resolveSibling(stem+ext);
                    if(Files.isRegularFile(candidate)) matches.add(candidate);
                }
                if(matches.size()==1) {
                    try {
                        String paired=store.importAsset(namespace,matches.getFirst(),!texture);
                        change(f(other,"text"),paired); message+=" · Matched "+paired;
                    } catch(FormzException ignored) { /* The primary import remains usable. */ }
                }
            }
            if(!texture && kind!=ProjectStore.Kind.ITEM) generateCollision();
            refresh();
        } catch (FormzException e) { message = e.getMessage(); }
    }
    private void selectAsset(String path,boolean texture) {
        change(f(texture?"texture":"model","text"),path);
        if(!texture && kind!=ProjectStore.Kind.ITEM) generateCollision();
        message="Selected "+path;
    }
    private boolean hasCollisionData(JsonObject root) {
        if(root.has("collisions")||root.has("collision"))return true;
        if(root.has("hitboxes"))for(var e:root.getAsJsonArray("hitboxes"))
            if(e.getAsJsonObject().has("type")&&e.getAsJsonObject().get("type").getAsString().equals("COLLISION"))return true;
        return false;
    }
    private void generateCollision() {
        JsonObject next=history.current();
        if(hasCollisionData(next)) return;
        detectCollision();
    }
    private void detectCollision() {
        JsonObject next=history.current();
        if(!next.has("collisions")&&next.has("collision"))
            dev.formz.core.studio.ShapeDocument.prepareCollisions(next,dimensions());
        JsonArray existing=next.has("collisions")&&next.get("collisions").isJsonArray()
                ?next.getAsJsonArray("collisions"):new JsonArray();
        updatePreview();
        if(mesh==null) {message="Import a model before detecting collision.";return;}
        boolean clipped;
        try {
            var fitted=ModelCollisionFit.fit(mesh.bounds(),dimensions(),
                    value(f("height","text")).equals("HALF_BLOCK")?HeightMode.HALF_BLOCK:HeightMode.FULL_BLOCK);
            var box=fitted.collision();
            JsonObject detected=null;int detectedIndex=-1;
            for(int i=0;i<existing.size();i++) {
                JsonObject candidate=existing.get(i).getAsJsonObject();
                if(candidate.has("auto_detected")&&candidate.get("auto_detected").getAsBoolean()) {
                    detected=candidate;detectedIndex=i;break;
                }
            }
            if(detected==null) {
                detected=new JsonObject();String id="detected_1";int suffix=2;
                boolean occupied=true;
                while(occupied) {
                    occupied=false;
                    for(var e:existing)if(e.isJsonObject()&&e.getAsJsonObject().has("id")
                            &&id.equals(e.getAsJsonObject().get("id").getAsString())){occupied=true;id="detected_"+suffix++;break;}
                }
                detected.addProperty("id",id);detected.addProperty("auto_detected",true);
            }
            detected.remove("box");detected.remove("rotation");
            detected.remove("grid_position");detected.remove("grid_size");
            boolean slab=box.maxY()-box.minY()<=.55;
            int minX=(int)Math.floor(box.minX()),minZ=(int)Math.floor(box.minZ());
            int maxX=(int)Math.ceil(box.maxX()),maxZ=(int)Math.ceil(box.maxZ());
            detected.addProperty("preset",slab?"SLAB":"BOX");
            detected.add("grid_position",new JsonArray());
            JsonArray position=detected.getAsJsonArray("grid_position");position.add(minX);position.add(slab?0:(int)Math.floor(box.minY()));position.add(minZ);
            JsonArray dimensions=new JsonArray();dimensions.add(Math.max(1,maxX-minX));
            dimensions.add(slab?1:Math.max(1,(int)Math.ceil(box.maxY())-(int)Math.floor(box.minY())));
            dimensions.add(Math.max(1,maxZ-minZ));detected.add("grid_size",dimensions);
            detected.addProperty("enabled",true);detected.addProperty("can_sit_on_here",false);
            detected.addProperty("sit_height",0);detected.addProperty("lock_body",true);
            if(detectedIndex<0)existing.add(detected);
            else existing.set(detectedIndex,detected);
            next.remove("collision");next.add("collisions",existing);
            clipped=fitted.clipped();
        } catch(FormzException e) {message=e.getMessage();return;}
        replaceHistory(next); armed=false;
        message=clipped?"Added or updated the detected collision; the model extends beyond supported bounds.":
                "Added or updated one detected collision. Other collision shapes were preserved.";
    }
    private void save() {
        if (!invalid.isEmpty()) { message = invalid.values().iterator().next(); return; }
        try {
            if (original != null && !namespace.equals(savedNamespace))
                throw new FormzException("Use Duplicate to change namespace");
            original = store.save(namespace, kind, history.current(), original);
            savedNamespace = namespace; history.markSaved(); message = "Saved. Reload in Studio to apply."; armed = false;
            if (ownsDraft) drafts.clear();
            journalSnapshot="";
        } catch (FormzException e) { message = e.getMessage(); }
    }
    private void updatePreview() {
        JsonObject o = history.current();
        String model = o.has("model") && o.get("model").isJsonPrimitive() ? o.get("model").getAsString() : "";
        String texture = o.has("texture") && o.get("texture").isJsonPrimitive() ? o.get("texture").getAsString() : "";
        String key = namespace + "|" + model + "|" + texture;
        if (key.equals(previewKey)) return;
        previewKey = key; mesh = null; image = null; assetIssue="";
        try {
            var root = store.packRoot(namespace);
            if (!model.isBlank()) {
                mesh = ModelLoader.load(SafePaths.resolve(root, model), root);
                meshBounds = mesh.bounds();
                    if(texture.isBlank() && model.toLowerCase(java.util.Locale.ROOT).endsWith(".bbmodel"))
                        image=dev.formz.core.model.EmbeddedTexture.read(Json.readObject(SafePaths.resolve(root,model)));
            }
            if (!texture.isBlank()) {
                var p = SafePaths.resolve(root, texture);
                if (Files.isRegularFile(p) && Files.size(p) <= 32L * 1024 * 1024) image = ImageIO.read(p.toFile());
            }
        } catch (Exception e) {
            if(!model.isBlank() || !texture.isBlank()) assetIssue=e.getMessage()==null?"Asset could not be loaded":e.getMessage();
        }
    }
    private String validateDraft() {
        JsonObject data=history.current();
        String key=data.toString();
        if(!key.equals(validationKey)) {
            validationKey=key;
            try {ProjectStore.validate(kind,data); validationMessage="";}
            catch(FormzException e) {validationMessage=e.getMessage();}
        }
        return validationMessage;
    }
    private String runtimeWarning() {
        String model=value(f("model","text"));
        if(model.toLowerCase(java.util.Locale.ROOT).endsWith(".bbmodel"))
            return "Blockbench cubes export to Java with one rotation axis per cube.";
        return !model.isBlank() && !model.toLowerCase(java.util.Locale.ROOT).endsWith(".json")
                ? "This model previews here; Minecraft currently displays a cube for this format." : "";
    }
    private double[] dragPoint;
    private double dragStartY;
    private boolean inViewport(double x,double y) { return x>=2 && x<split()-2 && y>=56 && y<height-70; }
    private PreviewRenderer.Position plane(double x,double y,double worldY) {
        return viewport.view().onPlane(x-2,y-56,worldY);
    }
    private double clamp(double n,double min,double max) {return Math.max(min,Math.min(max,n));}
    private double snap(double n) {return Math.round(n*16)/16.0;}
    private PreviewRenderer.Point screen(double x,double y,double z) {
        var p=viewport.view().project(x,y,z);
        return new PreviewRenderer.Point(p.x()+2,p.y()+56,p.depth());
    }
    private int nearestSeat(double x,double y) {
        try {
            JsonArray a=points(history.current()); int best=-1; double distance=14*14;
            for(int i=0;i<a.size();i++) {
                double[] p=Json.vector(a.get(i).getAsJsonObject().get("position"),3,"position");
                var s=screen(p[0],p[1],p[2]); double d=Math.pow(s.x()-x,2)+Math.pow(s.y()-y,2);
                if(d<distance) {distance=d;best=i;}
            }
            return best;
        } catch(Exception e) {return -1;}
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean doubleClick) {
        int top=76,trackH=Math.max(1,height-124),max=maxPanelScroll();
        if(max>0 && event.x()>=width-10 && event.x()<width-2 && event.y()>=top && event.y()<top+trackH) {
            int thumb=Math.max(18,trackH*trackH/(trackH+max));
            int thumbY=top+(trackH-thumb)*panelScroll/max;
            draggingPanelScroll=true;
            if(event.y()>=thumbY && event.y()<thumbY+thumb) panelScrollDragOffset=(int)event.y()-thumbY;
            else {panelScrollDragOffset=thumb/2;setPanelScrollFromMouse(event.y());}
            return true;
        }
        double x=event.x(),y=event.y();
        int backW=width<260?34:48; if(!(x>=4 && x<4+backW && y>=4 && y<24))armed=false;
        if(split()>=120 && x>=split()-82 && x<split()-4 && y>=30 && y<50)
            return super.mouseClicked(event,doubleClick);
        if(!inViewport(x,y) || viewport.view()==null) return super.mouseClicked(event,doubleClick);
        dragStartY=y;
        if(tool==Tool.ADD_SEAT && event.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            var p=plane(x,y,.5); var size=dimensions(); JsonObject next=history.current();
            addSeat(next,clamp(snap(p.x()),0,size.width()),.5,clamp(snap(p.z()),0,size.depth()));
            replaceHistory(next); tool=Tool.SEATS; refresh(); return true;
        }
        if(tool==Tool.SEATS && event.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            selectedSeat=nearestSeat(x,y);
            if(selectedSeat>=0) {
                try {
                    dragOriginal=history.current();
                    double[] pos=Json.vector(points(dragOriginal).get(selectedSeat).getAsJsonObject().get("position"),3,"position");
                    dragPlane=pos[1]; var p=plane(x,y,dragPlane);
                    dragPoint=new double[]{p.x(),p.z()};
                    history.beginGesture(); draggingPart=true;
                } catch(FormzException ignored) {}
            }
            refresh(); return true;
        }
        if(tool==Tool.BOXES && event.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            JsonObject root=history.current();
            if(!root.has("hitboxes")) root.add("hitboxes",new JsonArray());
            JsonArray boxes=root.getAsJsonArray("hitboxes");
            int best=-1,handle=0; double dist=16*16;
            for(int i=0;i<boxes.size();i++) try {
                double[] b=Json.vector(boxes.get(i).getAsJsonObject().get("box"),6,"box");
                for(int h=0;h<2;h++) {
                    var p=h==0?screen((b[0]+b[3])/2,(b[1]+b[4])/2,(b[2]+b[5])/2):screen(b[3],b[4],b[5]);
                    double d=Math.pow(p.x()-x,2)+Math.pow(p.y()-y,2);
                    if(d<dist) {dist=d;best=i;handle=h;}
                }
            } catch(FormzException ignored) {}
            selectedBox=best; dragHandle=handle;
            if(best>=0) try {
                dragOriginal=root; double[] b=Json.vector(boxes.get(best).getAsJsonObject().get("box"),6,"box");
                dragPlane=handle==1?b[4]:(b[1]+b[4])/2;
                var p=plane(x,y,dragPlane); dragPoint=new double[]{p.x(),p.z()};
                history.beginGesture(); draggingPart=true;
            } catch(FormzException ignored) {}
            refresh(); return true;
        }
        if(tool==Tool.ORBIT && event.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            selectedPart=viewport.pick(x-2,y-56);selectedSeat=selectedBox=-1;refresh();
        }
        draggingView=true; return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
        if(draggingPanelScroll) {setPanelScrollFromMouse(event.y());return true;}
        if(draggingPart && viewport.view()!=null) {
            var p=plane(event.x(),event.y(),dragPlane);
            JsonObject next=dragOriginal.deepCopy();
            double dxw=p.x()-dragPoint[0], dzw=p.z()-dragPoint[1];
            try {
                if(tool==Tool.SEATS && selectedSeat>=0) {
                    JsonObject seat=points(next).get(selectedSeat).getAsJsonObject();
                    double[] v=Json.vector(seat.get("position"),3,"position"); var size=dimensions();
                    v[0]=clamp(snap(v[0]+dxw),0,size.width()); v[2]=clamp(snap(v[2]+dzw),0,size.depth());
                    if(event.hasShiftDown()) {
                        double scale=viewport.view().scale()*Math.cos(Math.toRadians(pitch));
                        v[0]=Json.vector(seat.get("position"),3,"position")[0];
                        v[2]=Json.vector(seat.get("position"),3,"position")[2];
                        v[1]=clamp(snap(v[1]+(dragStartY-event.y())/Math.max(1,scale)),0,size.height()+.5);
                    }
                    seat.add("position",vector(v));
                } else if(tool==Tool.BOXES && selectedBox>=0) {
                    JsonObject box=next.getAsJsonArray("hitboxes").get(selectedBox).getAsJsonObject();
                    double[] v=Json.vector(box.get("box"),6,"box");
                    if(dragHandle==1) {
                        v[3]=clamp(snap(v[3]+dxw),v[0]+.0625,1);
                        v[5]=clamp(snap(v[5]+dzw),v[2]+.0625,1);
                        if(event.hasShiftDown()) {
                            double scale=viewport.view().scale()*Math.cos(Math.toRadians(pitch));
                            v[3]=Json.vector(box.get("box"),6,"box")[3];
                            v[5]=Json.vector(box.get("box"),6,"box")[5];
                            v[4]=clamp(snap(v[4]+(dragStartY-event.y())/Math.max(1,scale)),v[1]+.0625,1);
                        }
                    } else {
                        double mx=clamp(snap(dxw),-v[0],1-v[3]), mz=clamp(snap(dzw),-v[2],1-v[5]);
                        v[0]+=mx;v[3]+=mx;v[2]+=mz;v[5]+=mz;
                    }
                    box.add("box",vector(v));
                }
                updateGesture(next);
            } catch(FormzException ignored) {}
            return true;
        }
        if(draggingView) {
            if(event.button()==InputConstants.MOUSE_BUTTON_RIGHT || event.button()==InputConstants.MOUSE_BUTTON_MIDDLE) {
                panX+=dx;panY+=dy;
            } else {yaw=(yaw-dx*.65)%360; pitch=clamp(pitch+dy*.65,10,80);}
            return true;
        }
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(draggingPanelScroll) {draggingPanelScroll=false;return true;}
        if(draggingPart || draggingView) {
            if(draggingPart) history.endGesture();
            draggingPart=false;draggingView=false;return true;
        }
        return super.mouseReleased(event);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(inViewport(x,y)) {zoom=clamp(zoom*Math.pow(1.15,sy),.3,4);return true;}
        if(x>=split() && y>=76 && y<height-48 && maxPanelScroll()>0) {
            int next=Math.max(0,Math.min(maxPanelScroll(),panelScroll+(sy>0?-28:28)));
            if(next!=panelScroll){panelScroll=next;refresh();}
            return true;
        }
        return super.mouseScrolled(x,y,sx,sy);
    }
    private void setPanelScrollFromMouse(double mouseY) {
        int top=76,trackH=Math.max(1,height-124),max=maxPanelScroll();
        int thumb=Math.max(18,trackH*trackH/(trackH+max));
        panelScroll=Math.max(0,Math.min(max,(int)Math.round((mouseY-top-panelScrollDragOffset)*(double)max/Math.max(1,trackH-thumb))));
        refresh();
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if(armed && event.key()!=InputConstants.KEY_ESCAPE)armed=false;
        if(event.hasControlDown()) {
            if(event.key()==InputConstants.KEY_Z) {history.undo();clearSelection();invalid.clear();refresh();return true;}
            if(event.key()==InputConstants.KEY_Y) {history.redo();clearSelection();invalid.clear();refresh();return true;}
            if(event.key()==InputConstants.KEY_S) {save();return true;}
        }
        return super.keyPressed(event);
    }
    @Override public void removed() {viewport.close(); super.removed();}
    private void line(GuiGraphicsExtractor g, int x, int y, int a, int b, int color) {
        int steps = Math.max(Math.abs(a-x), Math.abs(b-y));
        if (steps > 800) return;
        int segments = Math.max(1, (steps+5)/6);
        for (int i=0; i<segments; i++) {
            int px=x+(a-x)*i/segments, py=y+(b-y)*i/segments;
            int qx=x+(a-x)*(i+1)/segments, qy=y+(b-y)*(i+1)/segments;
            int l=Math.max(2,Math.min(px,qx)), r=Math.min(split()-2,Math.max(px,qx)+1);
            int t=Math.max(30,Math.min(py,qy)), bot=Math.min(height-30,Math.max(py,qy)+1);
            if (l<r && t<bot) g.fill(l,t,r,bot,color);
        }
    }
    private int[] project(double x, double y, double z) {
        double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
        double u = x*Math.cos(a)-z*Math.sin(a), v = x*Math.sin(a)+z*Math.cos(a);
        double scale = Math.min(split()-4, height-60)*.73*zoom;
        return new int[]{(int)(split()/2.0+panX+u*scale), (int)(height/2.0+panY-(y*Math.cos(b)-v*Math.sin(b))*scale)};
    }
    private void edge(GuiGraphicsExtractor g, double[] a, double[] b, int color) {
        int[] p = project(a[0],a[1],a[2]), q = project(b[0],b[1],b[2]);
        line(g,p[0],p[1],q[0],q[1],color);
    }
    private double[] bounds() {
        return previewBounds;
    }
    private StructureSize dimensions() {
        try {
            JsonObject d=Json.object(history.current(),"dimensions");
            return new StructureSize(Json.integer(d,"width",1,1,6),Json.integer(d,"height",1,1,6),
                    Json.integer(d,"depth",1,1,6));
        } catch(FormzException e) { return StructureSize.SINGLE; }
    }
    private double[] normalized(double x, double y, double z) {
        double[] b=bounds();
        double size=Math.max(1e-6,Math.max(b[3]-b[0],Math.max(b[4]-b[1],b[5]-b[2])));
        return new double[]{(x-(b[0]+b[3])/2)/size,(y-(b[1]+b[4])/2)/size,(z-(b[2]+b[5])/2)/size};
    }
    private void box(GuiGraphicsExtractor g, double[] b, int color) {
        for (int axis=0;axis<3;axis++) for (int j=0;j<4;j++) {
            double[] a={b[0],b[1],b[2]}, z={b[0],b[1],b[2]};
            int n=0;
            for (int k=0;k<3;k++) if (k!=axis) {
                a[k]=z[k]=b[k+(((j>>n++)&1)*3)];
            }
            z[axis]=b[axis+3];
            if(viewport.view()!=null) {
                var p=screen(a[0],a[1],a[2]);var q=screen(z[0],z[1],z[2]);
                line(g,(int)p.x(),(int)p.y(),(int)q.x(),(int)q.y(),color);
            }
        }
    }
    private void preview(GuiGraphicsExtractor g) {
        updatePreview();
        StructureSize structure=kind==ProjectStore.Kind.ITEM?StructureSize.SINGLE:dimensions();
        previewBounds=kind==ProjectStore.Kind.ITEM && mesh!=null ? meshBounds
                : new double[]{0,0,0,structure.width(),structure.height(),structure.depth()};

        if(fallbackMesh==null) fallbackMesh=PreviewRenderer.cube(kind==ProjectStore.Kind.ITEM);
        Mesh scene=mesh!=null?mesh:fallbackMesh;
        double[] bounds=previewBounds;
        if(mesh!=null && kind!=ProjectStore.Kind.ITEM) {
            bounds=new double[]{Math.min(0,meshBounds[0]),Math.min(0,meshBounds[1]),Math.min(0,meshBounds[2]),
                    Math.max(structure.width(),meshBounds[3]+structure.width()-1),
                    Math.max(structure.height(),meshBounds[4]+structure.height()-1),
                    Math.max(structure.depth(),meshBounds[5]+structure.depth()-1)};
            previewBounds=bounds;
        }
        viewport.draw(g,2,56,split()-4,Math.max(56,height-126),bounds,
                new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY),scene,image,structure,previewKey,
                tool==Tool.ORBIT?selectedPart:-1,true,grid,null);
        if(mesh==null && image==null)
            g.text(font,"Import a model or texture",6,35,0xFFB9C8C1,false);
        if (shapes && kind != ProjectStore.Kind.ITEM) {
            JsonObject data=history.current();
            try {
                if (data.has("hitbox")) box(g,Json.vector(data.get("hitbox"),6,"hitbox"),0xFFFFCC77);
                if (data.has("collision")) for (var c:data.getAsJsonArray("collision"))
                    box(g,Json.vector(c,6,"collision"),0xFF70B9F0);
                if(data.has("collisions")) for(var entry:data.getAsJsonArray("collisions")) {
                    JsonObject collision=entry.getAsJsonObject();
                    if(collision.has("enabled")&&!collision.get("enabled").getAsBoolean())continue;
                    CollisionPreset preset=CollisionPreset.parse(collision.has("preset")?collision.get("preset").getAsString():null);
                    if(preset!=null)for(var b:preset.boxes(collision.has("position")?collision.get("position").getAsInt():1))
                        box(g,new double[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()},0xFF70B9F0);
                    else {
                        double[] v=Json.vector(collision.get("box"),6,"collision box");
                        var config=new HitboxConfig(collision.get("id").getAsString(),HitboxConfig.Kind.COLLISION,
                                new dev.formz.core.content.Box(v[0],v[1],v[2],v[3],v[4],v[5]),
                                collision.has("rotation")?collision.get("rotation").getAsDouble():0,0,0,0,true);
                        var b=config.bounds();box(g,new double[]{b.minX(),b.minY(),b.minZ(),b.maxX(),b.maxY(),b.maxZ()},0xFF70B9F0);
                    }
                }
                if(data.has("hitboxes")) {
                    int drawn=0,partIndex=0;
                    for(var e:data.getAsJsonArray("hitboxes")) {
                        int index=partIndex++;
                        JsonObject h=e.getAsJsonObject();
                        if(h.has("enabled") && !h.get("enabled").getAsBoolean()) continue;
                        double[] v=Json.vector(h.get("box"),6,"box");
                        double[] off=h.has("offset")?Json.vector(h.get("offset"),3,"offset"):new double[3];
                        var kind=HitboxConfig.Kind.valueOf(h.get("type").getAsString());
                        var config=new HitboxConfig("preview",kind,new dev.formz.core.content.Box(v[0],v[1],v[2],v[3],v[4],v[5]),
                                h.has("rotation")?h.get("rotation").getAsDouble():0,off[0],off[1],off[2],true);
                        var b=config.bounds();
                        int color=switch(kind) { case COLLISION -> 0xFF70B9F0; case INTERACTION -> 0xFF77DDAA;
                            case SELECTION -> 0xFFFFCC77; case CUSTOM -> 0xFFB799F0; };
                        if(tool==Tool.BOXES && index==selectedBox) color=0xFFFFFF88;
                        for(var c:structure.cells(0)) {
                            if(++drawn>256) break;
                            box(g,new double[]{b.minX()+c.x(),b.minY()+c.y(),b.minZ()+c.z(),
                                    b.maxX()+c.x(),b.maxY()+c.y(),b.maxZ()+c.z()},color);
                        }
                    }
                }
                if (data.has("sitting")) {
                    JsonObject sit=data.getAsJsonObject("sitting");
                    if (sit.has("positions")) for (var p:sit.getAsJsonArray("positions")) {
                        double[] v=Json.vector(p,3,"position");
                        box(g,new double[]{v[0]-.08,v[1]-.08,v[2]-.08,v[0]+.08,v[1]+.08,v[2]+.08},0xFFE48CC5);
                    }
                    if (sit.has("points")) for (var point:sit.getAsJsonArray("points")) {
                        double[] v=Json.vector(point.getAsJsonObject().get("position"),3,"position");
                        box(g,new double[]{v[0]-.08,v[1]-.08,v[2]-.08,v[0]+.08,v[1]+.08,v[2]+.08},0xFFE48CC5);
                    }
                }
            } catch (Exception ignored) { /* Invalid drafts are reported on save. */ }
        }
        if(kind!=ProjectStore.Kind.ITEM && (tool==Tool.SEATS || tool==Tool.ADD_SEAT || shapes)) {
            try {
                JsonObject data=history.current();
                if(data.has("sitting") && data.getAsJsonObject("sitting").has("points")) {
                    JsonArray seats=data.getAsJsonObject("sitting").getAsJsonArray("points");
                    for(int i=0;i<seats.size();i++) {
                        JsonObject seat=seats.get(i).getAsJsonObject();
                        double[] p=Json.vector(seat.get("position"),3,"position");
                        var at=screen(p[0],p[1],p[2]); int x=(int)at.x(),y=(int)at.y();
                        int color=i==selectedSeat?0xFFFFFF88:0xFFE48CC5;
                        g.fill(x-5,y-5,x+6,y+6,0xFF20242A); g.fill(x-3,y-3,x+4,y+4,color);
                        if(seat.has("default") && seat.get("default").getAsBoolean()) g.text(font,"★",x+6,y-5,color,false);
                    }
                }
                if(tool==Tool.BOXES && data.has("hitboxes")) {
                    JsonArray boxes=data.getAsJsonArray("hitboxes");
                    for(int i=0;i<boxes.size();i++) {
                        double[] b=Json.vector(boxes.get(i).getAsJsonObject().get("box"),6,"box");
                        var center=screen((b[0]+b[3])/2,(b[1]+b[4])/2,(b[2]+b[5])/2);
                        var corner=screen(b[3],b[4],b[5]);
                        int c=i==selectedBox?0xFFFFFF88:0xFF70B9F0;
                        g.fill((int)center.x()-4,(int)center.y()-4,(int)center.x()+5,(int)center.y()+5,c);
                        g.fill((int)corner.x()-4,(int)corner.y()-4,(int)corner.x()+5,(int)corner.y()+5,c);
                    }
                }
            } catch(Exception ignored) {}
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        journal();
        g.fill(0,0,width,height,0xFF1B2026);
        g.fill(2,54,split()-2,height-70,0xFF191D22);
        g.fill(split(),54,width,height-48,0xFF222830);
        JsonObject current=history.current();
        String name=current.has("name")?current.get("name").getAsString():"Untitled";
        int actionW=width<260?34:48,saveW=width<260?40:56,undoX=width-saveW-4-4-actionW*2-4;
        g.text(font,font.plainSubstrByWidth(name+(history.dirty()?" *":""),Math.max(20,undoX-68)),60,10,0xFFB9C8C1,false);
        preview(g);
        int left=split()+8, right=width-12;
        if(mode==Mode.BASIC) {
            String[] steps={"Create content","Import assets","Edit appearance","Configure behavior","Test & apply"};
            g.text(font,steps[Math.min(4,step)],left,61,0xFFE8F0EA,false);
            int y=78-panelScroll;
            for(Field field:basicFields()) {
                String label=switch(field.key) {
                    case "name" -> "Display name"; case "description" -> "Description (optional)";
                    case "max_stack_size" -> "Stack size"; case "durability" -> "Durability";
                    case "fire_resistant" -> "Fire resistance"; default -> field.key;
                };
                if(panelVisible(y,12))g.text(font,label,left,y,0xFFB9C8C1,false); y+=38;
            }
            if(step==1) {
                if(panelVisible(150-panelScroll,12))g.text(font,"Model: "+(mesh==null?"None":"Loaded"),left,150-panelScroll,0xFFB9C8C1,false);
                if(panelVisible(162-panelScroll,12))g.text(font,"Texture: "+(image==null?"None":"Loaded"),left,162-panelScroll,0xFFB9C8C1,false);
            }
            if(step==2 && kind!=ProjectStore.Kind.ITEM) {
                var d=dimensions();
                if(customSize) {
                    String[] values={"Width  "+d.width(),"Height  "+d.height(),"Depth  "+d.depth()};
                    for(int i=0;i<3;i++) {
                        int labelY=78+69+i*23+6-panelScroll;
                        if(panelVisible(labelY,12))g.text(font,values[i],split()+4+Math.min(28,(width-split()-8)/4)+4,
                                labelY,0xFFE8F0EA,false);
                    }
                } else g.text(font,d.width()+" × "+d.height()+" × "+d.depth()+" blocks",left,153-panelScroll,0xFFB9C8C1,false);
            }
        } else if(mode==Mode.EXPERT) {
            g.text(font,"Expert · identifiers",left,61,0xFFE8F0EA,false);
            if(panelVisible(78-panelScroll,12))g.text(font,"Namespace",left,78-panelScroll,0xFFB9C8C1,false);
            if(panelVisible(109-panelScroll,12))g.text(font,"ID",left,109-panelScroll,0xFFB9C8C1,false);
        } else {
            g.text(font,"Settings",left,61,0xFFE8F0EA,false);
            g.enableScissor(split()+2,54,width-8,height-48);
            for(PanelLabel label:panelLabels) {
                int yy=label.y()-panelScroll;
                if(panelVisible(yy,12))g.text(font,label.text(),label.x(),yy,0xFFB9C8C1,false);
            }
            g.disableScissor();
        }
        String help=tool==Tool.ADD_SEAT?"Click to add seat":tool==Tool.SEATS?
                "Drag seat · Shift: raise · Rotate: button":"Drag: orbit · Right-drag: pan · Wheel: zoom";
        if(tool==Tool.BOXES) help="Drag box · Shift: height · Rotate: button";
        if(split()<240 && tool==Tool.ORBIT) help="Orbit drag · Pan right · Zoom wheel";
        g.text(font,help,6,height-64,0xFFB9C8C1,false);
        String status = invalid.isEmpty() ? message : invalid.values().iterator().next();
        if(status.isBlank() && (mode!=Mode.BASIC || step>=2)) {
            String error=validateDraft();
            if(!assetIssue.isBlank()) status="Asset: "+assetIssue;
            else if(!error.isBlank()) status="Check project: "+error;
            else if(!runtimeWarning().isBlank()) status=runtimeWarning();
            else if(mode==Mode.BASIC && step==4) status="Project settings are valid.";
        }
        g.text(font,font.plainSubstrByWidth(status,Math.max(1,width-split()-20)),left,height-38,0xFFFFCC77,false);
        if(maxPanelScroll()>0) {
            int trackY=76,trackH=Math.max(1,height-124),max=maxPanelScroll();
            int thumb=Math.max(18,trackH*trackH/(trackH+max));
            int ty=trackY+(trackH-thumb)*panelScroll/max;
            g.fill(width-7,trackY,width-4,trackY+trackH,0xFF3B4650);g.fill(width-7,ty,width-4,ty+thumb,0xFF9BA8B4);
        }
        super.extractRenderState(g,mx,my,delta);
    }
    private void journal() {
        long now=System.currentTimeMillis();
        if (!ownsDraft || now<nextJournal) return;
        nextJournal=now+2000;
        String snapshot=namespace+"|"+history.current();
        if (snapshot.equals(journalSnapshot) || (!history.dirty() && original!=null && namespace.equals(savedNamespace))) return;
        if (history.current().entrySet().isEmpty()) return;
        try {
            drafts.write(namespace,kind,original==null?null:original.key(),history.current());
            journalSnapshot=snapshot;
        } catch(FormzException e) { message=e.getMessage(); }
    }
    @Override public void onClose() {
        if ((history.dirty() || !namespace.equals(savedNamespace) || (original == null && !history.current().entrySet().isEmpty())) && !armed) {
            armed=true; message="Press Back or Esc again to discard unsaved changes. Any other action keeps editing."; return;
        }
        if (ownsDraft) try { drafts.clear(); } catch(FormzException e) { message=e.getMessage(); return; }
        minecraft.gui.setScreen(parent);
    }
    @Override public boolean isPauseScreen() { return false; }
}
