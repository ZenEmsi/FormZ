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
    private int page;
    private double yaw = 35, pitch = 25, zoom = 1;
    private double panX,panY;
    private enum Mode { BASIC, ADVANCED, EXPERT }
    private enum Tool { ORBIT, ADD_SEAT, SEATS, BOXES }
    private Mode mode=Mode.BASIC;
    private Tool tool=Tool.ORBIT;
    private int step,selectedSeat=-1,selectedBox=-1,dragSeat=-1,dragBox=-1,dragHandle;
    private boolean draggingView,draggingPart;
    private double dragPlane;
    private JsonObject dragOriginal;
    private final StudioPreview viewport=new StudioPreview();
    private boolean grid = true, shapes = true, armed;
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
        button(label,x,y,w,action,null);
    }
    private void button(String label,int x,int y,int w,Runnable action,String hint) {
        var b=Button.builder(Component.literal(label), button->action.run()).bounds(x,y,w,20).build();
        if(hint!=null) b.setTooltip(Tooltip.create(Component.literal(hint)));
        addRenderableWidget(b);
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
        message="";
        if (field.key.equals("@namespace")) {
            if(lockedNamespace==null) {namespace = text; previewKey = "";}
            return;
        }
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
            if(field.key.equals("name") && original==null) {
                String previous=obj.has("id")?obj.get("id").getAsString():"";
                String oldSlug=slug(lastName);
                if(previous.isEmpty() || previous.equals(oldSlug)) obj.addProperty("id",slug(text));
                lastName=text;
            }
            invalid.remove(field.key);
            history.replace(next);
            if (field.key.equals("model") || field.key.equals("texture")) previewKey = "";
        } catch (Exception e) { invalid.put(field.key, "Invalid " + field.key); }
    }
    private String lastName="";
    private static String slug(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+","_").replaceAll("^_+|_+$","").substring(0,
                Math.min(60,s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+","_").replaceAll("^_+|_+$","").length()));
    }
    @Override protected void init() {
        int s = split(), right = width - s - 8, x = s + 4;
        button("Save", 4, 4, 48, this::save);
        button("Undo", 56, 4, 48, () -> { history.undo(); invalid.clear(); previewKey = ""; refresh(); });
        button("Redo", 108, 4, 48, () -> { history.redo(); invalid.clear(); previewKey = ""; refresh(); });
        button("Back", width - 52, 4, 48, this::onClose);
        int tab=Math.max(30,(right-4)/3);
        for(Mode m:Mode.values()) {
            button((mode==m?"• ":"")+switch(m){case BASIC->"Basic";case ADVANCED->"Advanced";case EXPERT->"Expert";},
                    x+m.ordinal()*(tab+2),30,tab,()->{
                        mode=m; tool=Tool.ORBIT; page=m==Mode.ADVANCED?2:0; sectionOpen=true; refresh();
                    },switch(m){case BASIC->"Guided creation";case ADVANCED->"Shapes, seats and structure";case EXPERT->"Technical configuration and JSON";});
        }
        if(mode==Mode.BASIC) {
            initBasic(x,right);
            cameraButtons();
            return;
        }
        initTechnical(x,right);
        cameraButtons();
    }
    private void initTechnical(int x,int right) {
        button(sectionOpen?"[-] Settings":"[+] Settings",x,56,right,()->{sectionOpen=!sectionOpen;refresh();},
                "Expand or collapse this settings section.");
        if (sectionOpen && page < 6) {
            int y = 80;
            for (Field field : fields()) {
                if (y + 29 > height - 29) break;
                if (field.type.equals("bool")) {
                    boolean on = value(field).equals("true");
                    button(field.key + (on ? " ON" : " OFF"), x, y + 9, right, () -> {
                        JsonObject next = history.current();
                        container(next, field.key, true).addProperty(leaf(field.key), !on);
                        history.replace(next); refresh();
                    });
                } else {
                    EditBox box = new EditBox(font, x, y + 9, right, 19, Component.literal(field.key));
                    box.setMaxLength(field.type.equals("json") ? 8192 : 512);
                    box.setValue(value(field));
                    if(field.key.equals("@namespace") && lockedNamespace!=null) box.setEditable(false);
                    box.setResponder(v -> change(field, v));
                    addRenderableWidget(box);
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
                try { history.replace(Json.parseObject(raw, "Project")); invalid.clear(); previewKey = ""; message = "JSON applied"; refresh(); }
                catch (FormzException e) { message = e.getMessage(); }
            });
        }
        button("<", x, height - 25, 26, () -> { page = Math.max(mode==Mode.ADVANCED?2:0,page-1); sectionOpen=true; refresh(); });
        button(">", x + 30, height - 25, 26, () -> { page = Math.min(mode==Mode.ADVANCED?5:6,page+1); sectionOpen=true; refresh(); });
    }
    private void cameraButtons() {
        int s=split();
        int by = height - 25;
        button("Reset", 4, by, 48, () -> {yaw=35;pitch=25;zoom=1;panX=panY=0;});
        button("+", 56, by, 22, () -> zoom = Math.min(3,zoom * 1.2));
        button("-", 82, by, 22, () -> zoom = Math.max(.3,zoom / 1.2));
        button("Grid", 108, by, 40, () -> grid = !grid);
        if (s >= 200) {
            if(tool==Tool.SEATS || tool==Tool.BOXES)
                button("Rotate",152,by,54,this::rotateSelection,"Rotate the selected seat or box.");
            else button("Shapes", 152, by, 54, () -> shapes = !shapes);
        }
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
            b.addProperty("rotation",angle);history.replace(next);
        } catch(Exception e) {message="Select a valid box first.";}
    }
    private void startBoxes() {
        JsonObject next=history.current();
        if(!next.has("hitboxes")) next.add("hitboxes",new JsonArray());
        JsonArray boxes=next.getAsJsonArray("hitboxes");
        if(boxes.isEmpty()) {
            JsonObject b=new JsonObject(); b.addProperty("id","box_0"); b.addProperty("type","COLLISION");
            b.add("box",vector(0,0,0,1,1,1)); boxes.add(b); history.replace(next);
        }
        selectedBox=0; tool=Tool.BOXES;
        message="Drag the center to move or the corner to resize. Shift-drag changes height.";
    }
    private void setSize(int w,int h,int d) {
        JsonObject next=history.current(), dimensions=container(next,"dimensions.width",true);
        dimensions.addProperty("width",w); dimensions.addProperty("height",h); dimensions.addProperty("depth",d);
        history.replace(next); refresh();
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
        history.replace(next); tool=enabled?Tool.SEATS:Tool.ORBIT; refresh();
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
        history.replace(next); refresh();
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
                history.replace(next); refresh();
            });
        } else {
            EditBox b=new EditBox(font,x,y+10,w,20,Component.literal(f.key));
            b.setMaxLength(512); b.setValue(value(f)); b.setResponder(v->change(f,v)); addRenderableWidget(b);
        }
        return y+38;
    }
    private void initBasic(int x,int w) {
        int y=78;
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
                int a=axis, yy=y+69+axis*23, third=Math.min(28,w/4);
                button("−",x,yy,third,()->resizeStructure(a,-1));
                button("+",x+w-third,yy,third,()->resizeStructure(a,1));
            }
        }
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
                EditBox b=new EditBox(font,x,y+25,w,20,Component.literal(action.equals("Message")?"Message":"Amount"));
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
                        invalid.remove("action"); history.replace(next);
                    } catch(RuntimeException e) {invalid.put("action","Enter a healing amount from 0 to 100.");}
                }); addRenderableWidget(b);
            }
        }
        if(step==3 && kind!=ProjectStore.Kind.ITEM && !interactionPanel) {
            boolean enabled=history.current().has("sitting") && history.current().getAsJsonObject("sitting").has("enabled")
                    && history.current().getAsJsonObject("sitting").get("enabled").getAsBoolean();
            button(enabled?"Seats: On":"Seats: Off",x,y,w,()->toggleSeats(!enabled),"Allow players to sit on this content.");
            if(enabled) {
                button("Add Seat",x,y+23,w,()->{tool=Tool.ADD_SEAT;message="Click the preview to place a seat.";},
                        "Click the 3D preview to place a seat.");
                button("Select / Move Seats",x,y+46,w,this::prepareSeats);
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
        if(step>0) button("Back",x,height-25,Math.max(40,(w-4)/2),()->{step--;tool=Tool.ORBIT;refresh();});
        if(step<4) button("Next",x+(w-4)/2+4,height-25,Math.max(40,(w-4)/2),()->{
            if(step==0 && value(f("name","text")).isBlank()) {message="Enter a name first.";return;}
            if(step==1 && value(f("model","text")).isBlank() && value(f("texture","text")).isBlank()) {
                message="Import a model or texture first.";return;
            }
            step++; tool=step==3 && kind!=ProjectStore.Kind.ITEM && seatsEnabled()?Tool.SEATS:Tool.ORBIT;
            if(tool==Tool.SEATS) prepareSeats();
            message=""; refresh();
        });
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
        next.add("on_use",actions);invalid.remove("action");history.replace(next);refresh();
    }
    private void resizeStructure(int axis,int delta) {
        var size=dimensions(); int[] v={size.width(),size.height(),size.depth()};
        v[axis]=Math.max(1,Math.min(6,v[axis]+delta)); setSize(v[0],v[1],v[2]);
    }
    private void prepareSeats() {
        JsonObject next=history.current();
        JsonArray a=points(next);
        if(a.isEmpty()) addSeat(next,dimensions().width()/2.0,.5,dimensions().depth()/2.0);
        history.replace(next); tool=Tool.SEATS;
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
    private void generateCollision() {
        JsonObject next=history.current();
        if(next.has("collision") || next.has("hitboxes")) return;
        updatePreview();
        if(mesh==null) return;
        double[] b=mesh.bounds();
        for(int i=0;i<3;i++) {
            b[i]=Math.max(0,b[i]); b[i+3]=Math.min(1,b[i+3]);
            if(b[i]>=b[i+3]) return;
        }
        JsonArray boxes=new JsonArray(); boxes.add(vector(b));
        next.add("collision",boxes); history.replace(next);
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
        return !model.isBlank() && !model.toLowerCase(java.util.Locale.ROOT).endsWith(".json")
                ? "This model previews here; Minecraft currently displays a cube for this format." : "";
    }
    private double[] dragPoint;
    private double dragStartY;
    private boolean inViewport(double x,double y) { return x>=2 && x<split()-2 && y>=30 && y<height-30; }
    private PreviewRenderer.Position plane(double x,double y,double worldY) {
        return viewport.view().onPlane(x-2,y-30,worldY);
    }
    private double clamp(double n,double min,double max) {return Math.max(min,Math.min(max,n));}
    private double snap(double n) {return Math.round(n*16)/16.0;}
    private PreviewRenderer.Point screen(double x,double y,double z) {
        var p=viewport.view().project(x,y,z);
        return new PreviewRenderer.Point(p.x()+2,p.y()+30,p.depth());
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
        double x=event.x(),y=event.y();
        if(!inViewport(x,y) || viewport.view()==null) return super.mouseClicked(event,doubleClick);
        dragStartY=y;
        if(tool==Tool.ADD_SEAT && event.button()==InputConstants.MOUSE_BUTTON_LEFT) {
            var p=plane(x,y,.5); var size=dimensions(); JsonObject next=history.current();
            addSeat(next,clamp(snap(p.x()),0,size.width()),.5,clamp(snap(p.z()),0,size.depth()));
            history.replace(next); tool=Tool.SEATS; refresh(); return true;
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
        draggingView=true; return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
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
                history.updateGesture(next);
            } catch(FormzException ignored) {}
            return true;
        }
        if(draggingView) {
            if(event.button()==InputConstants.MOUSE_BUTTON_RIGHT || event.button()==InputConstants.MOUSE_BUTTON_MIDDLE) {
                panX+=dx;panY+=dy;
            } else {yaw=(yaw+dx*.65)%360; pitch=clamp(pitch+dy*.65,10,80);}
            return true;
        }
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if(draggingPart || draggingView) {
            if(draggingPart) history.endGesture();
            draggingPart=false;draggingView=false;return true;
        }
        return super.mouseReleased(event);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(inViewport(x,y)) {zoom=clamp(zoom*Math.pow(1.15,sy),.3,4);return true;}
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if(event.hasControlDown()) {
            if(event.key()==InputConstants.KEY_Z) {history.undo();invalid.clear();refresh();return true;}
            if(event.key()==InputConstants.KEY_Y) {history.redo();invalid.clear();refresh();return true;}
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

        Mesh scene=mesh!=null?mesh:PreviewRenderer.cube(kind==ProjectStore.Kind.ITEM);
        double[] bounds=previewBounds;
        if(mesh!=null && kind!=ProjectStore.Kind.ITEM) {
            bounds=new double[]{Math.min(0,meshBounds[0]),Math.min(0,meshBounds[1]),Math.min(0,meshBounds[2]),
                    Math.max(structure.width(),meshBounds[3]+structure.width()-1),
                    Math.max(structure.height(),meshBounds[4]+structure.height()-1),
                    Math.max(structure.depth(),meshBounds[5]+structure.depth()-1)};
            previewBounds=bounds;
        }
        viewport.draw(g,2,30,split()-4,height-60,bounds,
                new PreviewRenderer.Camera(yaw,pitch,zoom,panX,panY),scene,image,structure,previewKey);
        if(mesh==null && image==null)
            g.text(font,"Import a model or texture",6,35,0xFFB9C8C1,false);
        if (shapes && mode!=Mode.BASIC && kind != ProjectStore.Kind.ITEM) {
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
        if(kind!=ProjectStore.Kind.ITEM && (tool==Tool.SEATS || tool==Tool.ADD_SEAT || (mode!=Mode.BASIC && shapes))) {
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
        g.fill(0,0,width,height,0xFF20242A);
        g.fill(2,28,split()-2,height-29,0xFF293138);
        g.fill(split(),28,width,height-29,0xFF303840);
        preview(g);
        String[] pages = {"Basic","Assets","Properties","Runtime",kind==ProjectStore.Kind.ITEM?"Item options":"Seats",
                kind==ProjectStore.Kind.ITEM?"Food":"Dimensions","JSON"};
        if(mode==Mode.BASIC) {
            String[] steps={"Create content","Import assets","Edit appearance","Configure behavior","Test & apply"};
            g.text(font, (step+1)+"/5  "+steps[step]+(history.dirty()?" *":""),split()+4,54,0xFFE8F0EA,false);
            int y=78;
            for(Field field:basicFields()) {
                String label=switch(field.key) {
                    case "name" -> "Display name"; case "description" -> "Description (optional)";
                    case "max_stack_size" -> "Stack size"; case "durability" -> "Durability";
                    case "fire_resistant" -> "Fire resistance"; default -> field.key;
                };
                g.text(font,label,split()+4,y,0xFFB9C8C1,false); y+=38;
            }
            if(step==1) {
                g.text(font,"Model: "+(mesh==null?"None":"Loaded"),split()+4,150,0xFFB9C8C1,false);
                g.text(font,"Texture: "+(image==null?"None":"Loaded"),split()+4,162,0xFFB9C8C1,false);
            }
            if(step==2 && kind!=ProjectStore.Kind.ITEM) {
                var d=dimensions();
                if(customSize) {
                    String[] values={"Width  "+d.width(),"Height  "+d.height(),"Depth  "+d.depth()};
                    for(int i=0;i<3;i++) g.text(font,values[i],split()+4+Math.min(28,(width-split()-8)/4)+4,
                            78+69+i*23+6,0xFFE8F0EA,false);
                } else g.text(font,d.width()+" × "+d.height()+" × "+d.depth()+" blocks",split()+4,153,0xFFB9C8C1,false);
            }
        } else {
            g.text(font,kind.name()+" / "+pages[page]+(history.dirty()?" *":""),split()+4,54,0xFFE8F0EA,false);
            int y=80;
            if (page < 6) for (Field field : fields()) {
                if(!sectionOpen || y+29 > height-29) break;
                g.text(font, field.key.equals("@namespace") ? "Namespace" : field.key, split()+4,y,0xFFB9C8C1,false);
                y+=31;
            }
        }
        String help=tool==Tool.ADD_SEAT?"Click to place a seat":tool==Tool.SEATS?
                "Drag seats · Shift to raise":"Drag to orbit · Right-drag to pan · Scroll to zoom";
        if(tool==Tool.BOXES) help="Drag handles · Shift-drag for height";
        g.text(font,font.plainSubstrByWidth(help,split()-12),6,31,0xFFB9C8C1,false);
        String status = invalid.isEmpty() ? message : invalid.values().iterator().next();
        if(status.isBlank() && (mode!=Mode.BASIC || step>=2)) {
            String error=validateDraft();
            if(!assetIssue.isBlank()) status="Asset: "+assetIssue;
            else if(!error.isBlank()) status="Check project: "+error;
            else if(!runtimeWarning().isBlank()) status=runtimeWarning();
            else if(mode==Mode.BASIC && step==4) status="Project settings are valid.";
        }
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
        minecraft.gui.setScreen(parent);
    }
    @Override public boolean isPauseScreen() { return false; }
}
