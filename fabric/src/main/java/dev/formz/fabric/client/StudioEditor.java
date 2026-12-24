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
import dev.formz.core.studio.ProjectHistory;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.studio.DraftStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;

/** Edits runtime definitions, preserving fields unknown to the form. */
final class StudioEditor extends Screen {
    private record Field(String key, String type) {}
    private final StudioScreen parent;
    private final ProjectStore store;
    private final ProjectStore.Kind kind;
    private ProjectStore.Project original;
    private final ProjectHistory history;
    private String namespace, savedNamespace, message = "", raw = "", previewKey = "";
    private final Map<String, String> invalid = new HashMap<>();
    private int page;
    private double yaw = 35, pitch = 25, zoom = 1;
    private boolean grid = true, shapes = true, armed;
    private Mesh mesh;
    private double[] meshBounds = {0,0,0,1,1,1};
    private double[] previewBounds = {0,0,0,1,1,1};
    private BufferedImage image;
    private final DraftStore drafts;
    private final boolean ownsDraft;
    private String journalSnapshot="";
    private long nextJournal;

    StudioEditor(StudioScreen parent, ProjectStore store, ProjectStore.Kind kind,
                 ProjectStore.Project project, boolean duplicate) {
        this(parent,store,kind,project,duplicate,null);
    }
    StudioEditor(StudioScreen parent, ProjectStore store, ProjectStore.Kind kind,
                 ProjectStore.Project project, boolean duplicate, JsonObject recovery) {
        super(Component.literal("FormZ Studio"));
        this.parent = parent; this.store = store; this.kind = kind;
        drafts=new DraftStore(dev.formz.fabric.FormzContent.packDirectory());
        ownsDraft=recovery!=null || !drafts.exists();
        JsonObject initial = new JsonObject();
        namespace = project == null ? "studio" : project.namespace();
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
                namespace=Json.string(recovery,"namespace");
                history.replace(Json.object(recovery,"definition"));
                message="Recovery draft opened";
            } catch(FormzException e) { message=e.getMessage(); }
        }
    }

    private Field f(String key, String type) { return new Field(key, type); }
    private Field[] fields() {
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
        addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x,y,w,20).build());
    }
    private void refresh() { clearWidgets(); init(); }
    private int split() { return Math.max(105, width - Math.min(190, width / 2)); }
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
    private void change(Field field, String text) {
        if (field.key.equals("@namespace")) { namespace = text; previewKey = ""; return; }
        JsonObject next = history.current();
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
            invalid.remove(field.key);
            history.replace(next);
            if (field.key.equals("model") || field.key.equals("texture")) previewKey = "";
        } catch (Exception e) { invalid.put(field.key, "Invalid " + field.key); }
    }
    @Override protected void init() {
        int s = split(), right = width - s - 8, x = s + 4;
        button("Save", 4, 4, 48, this::save);
        button("Undo", 56, 4, 48, () -> { history.undo(); invalid.clear(); previewKey = ""; refresh(); });
        button("Redo", 108, 4, 48, () -> { history.redo(); invalid.clear(); previewKey = ""; refresh(); });
        button("Back", width - 52, 4, 48, this::onClose);
        if (page < 6) {
            int y = 58;
            for (Field field : fields()) {
                if (y + 34 > height - 40) break;
                if (field.type.equals("bool")) {
                    boolean on = value(field).equals("true");
                    button(field.key + (on ? " ON" : " OFF"), x, y + 10, right, () -> {
                        JsonObject next = history.current();
                        container(next, field.key, true).addProperty(leaf(field.key), !on);
                        history.replace(next); refresh();
                    });
                } else {
                    EditBox box = new EditBox(font, x, y + 10, right, 20, Component.literal(field.key));
                    box.setMaxLength(field.type.equals("json") ? 8192 : 512);
                    box.setValue(value(field));
                    box.setResponder(v -> change(field, v));
                    addRenderableWidget(box);
                }
                y += 37;
            }
            if (page == 1 && y + 44 < height - 36) {
                button("Import PNG", x, y, right, () -> importFile(true));
                button("Import model", x, y + 22, right, () -> importFile(false));
            }
            if (page == 4 && kind != ProjectStore.Kind.ITEM && y + 20 < height - 36)
                button("Edit sit points", x, y, right, this::openSeats);
            if (page == 5 && kind != ProjectStore.Kind.ITEM && y + 20 < height - 36)
                button("Edit hitboxes", x, y, right, () -> minecraft.gui.setScreen(new HitboxEditor()));
        } else {
            raw = history.current().toString();
            EditBox json = new EditBox(font, x, 66, right, 20, Component.literal("Project JSON"));
            json.setMaxLength(32767); json.setValue(raw); json.setResponder(v -> raw = v);
            addRenderableWidget(json);
            button("Apply JSON", x, 90, right, () -> {
                try { history.replace(Json.parseObject(raw, "Project")); invalid.clear(); previewKey = ""; message = "JSON applied"; refresh(); }
                catch (FormzException e) { message = e.getMessage(); }
            });
        }
        button("<", x, height - 25, 26, () -> { page = Math.max(0,page-1); refresh(); });
        button(">", x + 30, height - 25, 26, () -> { page = Math.min(6,page+1); refresh(); });
        int by = height - 25;
        button("Rotate", 4, by, 48, () -> yaw += 30);
        button("+", 56, by, 22, () -> zoom = Math.min(3,zoom * 1.2));
        button("-", 82, by, 22, () -> zoom = Math.max(.3,zoom / 1.2));
        button("Grid", 108, by, 40, () -> grid = !grid);
        if (s >= 200) button("Shapes", 152, by, 54, () -> shapes = !shapes);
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
            JsonObject next=history.current(); action.accept(list(next)); history.replace(next);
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
            g.text(font,"Hitbox "+(list(history.current()).isEmpty()?0:index+1)+" / "+list(history.current()).size(),x+60,10,0xFFE8F0EA,false);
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
            history.replace(next);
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
            JsonObject next=history.current(); edit.accept(points(next)); history.replace(next);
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
                    history.replace(next); errors.remove(key);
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
            g.text(font,"Sit point "+(points(history.current()).isEmpty()?"0":index+1)+" / "+points(history.current()).size(),x+60,10,0xFFE8F0EA,false);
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
        var file = StudioFiles.choose(false, null);
        if (file == null) return;
        try {
            String path = store.importAsset(namespace, file, texture);
            change(f(texture ? "texture" : "model", "text"), path);
            message = "Imported " + path; refresh();
        } catch (FormzException e) { message = e.getMessage(); }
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
        previewKey = key; mesh = null; image = null;
        try {
            var root = store.packRoot(namespace);
            if (!model.isBlank()) {
                mesh = ModelLoader.load(SafePaths.resolve(root, model), root);
                meshBounds = mesh.bounds();
            }
            if (!texture.isBlank()) {
                var p = SafePaths.resolve(root, texture);
                if (Files.isRegularFile(p) && Files.size(p) <= 32L * 1024 * 1024) image = ImageIO.read(p.toFile());
            }
        } catch (Exception ignored) { /* Incomplete drafts have no preview. */ }
    }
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
        double scale = Math.min(split(), height-70)*.55*zoom;
        return new int[]{(int)(split()/2+u*scale), (int)((height+20)/2-(y*Math.cos(b)-v*Math.sin(b))*scale)};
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
            edge(g,normalized(a[0],a[1],a[2]),normalized(z[0],z[1],z[2]),color);
        }
    }
    private void preview(GuiGraphicsExtractor g) {
        updatePreview();
        StructureSize structure=kind==ProjectStore.Kind.ITEM?StructureSize.SINGLE:dimensions();
        previewBounds=kind==ProjectStore.Kind.ITEM && mesh!=null ? meshBounds
                : new double[]{0,0,0,structure.width(),structure.height(),structure.depth()};
        if (grid) for (int i=-5;i<=5;i++) {
            edge(g,new double[]{i*.1,-.5,-.5},new double[]{i*.1,-.5,.5},0xFF39444B);
            edge(g,new double[]{-.5,-.5,i*.1},new double[]{.5,-.5,i*.1},0xFF39444B);
        }
        if (mesh != null) {
            var cells=structure.cells(0);
            int limit=Math.max(1,Math.min(120,1200/cells.size()));
            for(var cell:cells) {
              int count = 0;
              for (var t : mesh.triangles()) {
                if (++count > limit) break;
                var v = new Mesh.Vertex[]{t.a(),t.b(),t.c()};
                for (int i=0;i<3;i++) {
                    var p=v[i]; var q=v[(i+1)%3];
                    edge(g,normalized(p.x()+cell.x(),p.y()+cell.y(),p.z()+cell.z()),
                            normalized(q.x()+cell.x(),q.y()+cell.y(),q.z()+cell.z()),0xFF9AD8BF);
                }
              }
            }
        } else if(kind!=ProjectStore.Kind.ITEM && image!=null) {
            for(var c:structure.cells(0)) box(g,new double[]{c.x(),c.y(),c.z(),c.x()+1,c.y()+1,c.z()+1},0xFF9AD8BF);
        } else if (image != null) {
            int size = Math.min(split()-12, Math.max(32,height/2)), left=(split()-size)/2, top=(height-size)/2;
            for (int y=0;y<32;y++) for (int x=0;x<32;x++) {
                int c=image.getRGB(x*image.getWidth()/32,y*image.getHeight()/32);
                g.fill(left+x*size/32,top+y*size/32,left+(x+1)*size/32,top+(y+1)*size/32,c);
            }
        } else g.text(font, "Import a model or texture", 6, 35, 0xFFB9C8C1, false);
        if (shapes && kind != ProjectStore.Kind.ITEM) {
            JsonObject data=history.current();
            try {
                if (data.has("hitbox")) box(g,Json.vector(data.get("hitbox"),6,"hitbox"),0xFFFFCC77);
                if (data.has("collision")) for (var c:data.getAsJsonArray("collision"))
                    box(g,Json.vector(c,6,"collision"),0xFF70B9F0);
                if(data.has("hitboxes")) {
                    int drawn=0;
                    for(var e:data.getAsJsonArray("hitboxes")) {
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
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        journal();
        g.fill(0,0,width,height,0xFF20242A);
        g.fill(2,28,split()-2,height-29,0xFF293138);
        g.fill(split(),28,width,height-29,0xFF303840);
        preview(g);
        String[] pages = {"Basic","Assets","Properties","Runtime",kind==ProjectStore.Kind.ITEM?"Item options":"Seats",
                kind==ProjectStore.Kind.ITEM?"Food":"Dimensions","JSON"};
        g.text(font, kind.name() + " / " + pages[page] + (history.dirty() ? " *" : ""), split()+4, 34, 0xFFE8F0EA, false);
        int y=58;
        if (page < 6) for (Field field : fields()) {
            if (y+34 > height-40) break;
            g.text(font, field.key.equals("@namespace") ? "Namespace" : field.key, split()+4,y,0xFFB9C8C1,false);
            y+=37;
        }
        String status = invalid.isEmpty() ? message : invalid.values().iterator().next();
        g.text(font,font.plainSubstrByWidth(status,Math.max(1,width-8)),4,height-37,0xFFFFCC77,false);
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
            armed=true; message="Press Back again to discard unsaved changes."; return;
        }
        if (ownsDraft) try { drafts.clear(); } catch(FormzException e) { message=e.getMessage(); return; }
        minecraft.gui.setScreen(new StudioScreen());
    }
    @Override public boolean isPauseScreen() { return false; }
}
