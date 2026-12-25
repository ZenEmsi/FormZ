package dev.formz.fabric.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** Small visual editor for the supported on-use/on-attack action types. */
final class ActionEditor extends Screen {
    private record Label(String text,int x,int y) {}
    private static final String[] TYPES={"message","sound","effect","heal"};
    private final Screen parent;
    private final Consumer<JsonArray> apply;
    private final JsonArray actions;
    private int selected,first;
    private final java.util.List<Label> labels=new java.util.ArrayList<>();
    private boolean invalid;
    private EditBox value,amount,amplifier;

    ActionEditor(Screen parent,JsonArray initial,Consumer<JsonArray> apply) {
        super(Component.literal("Use Actions"));this.parent=parent;this.apply=apply;this.actions=initial.deepCopy();
    }
    private JsonObject action(){return actions.size()==0||selected>=actions.size()?null:actions.get(selected).getAsJsonObject();}
    @Override protected void init() {
        clearWidgets();labels.clear();invalid=false;int left=Math.max(80,Math.min(154,width/3)),right=width-left-16;
        button("Back",4,4,46,()->minecraft.gui.setScreen(parent));
        button("Apply",width-58,4,54,()->{if(valid()){apply.accept(actions.deepCopy());minecraft.gui.setScreen(parent);}else invalid=true;});
        int rows=Math.max(1,(height-92)/24);first=Math.min(first,Math.max(0,actions.size()-rows));
        for(int i=first;i<actions.size()&&i<first+rows;i++) {
            int n=i;JsonObject a=actions.get(i).getAsJsonObject();
            String type=a.has("type")?a.get("type").getAsString():"message";
            button((i==selected?"• ":"")+type,left,34+(i-first)*24,left-8,()->{selected=n;init();});
        }
        button("+ Add action",4,height-29,left-8,()->{
            JsonObject a=new JsonObject();a.addProperty("type","message");a.addProperty("text","Hello");actions.add(a);selected=actions.size()-1;init();
        });
        if(actions.size()>rows) {
            button("↑",4,height-53,(left-12)/2,()->{first=Math.max(0,first-1);init();});
            button("↓",left/2,height-53,(left-12)/2,()->{first=Math.min(Math.max(0,actions.size()-rows),first+1);init();});
        }
        JsonObject a=action();if(a==null)return;
        int x=left+8,w=Math.max(64,right),y=34;
        String type=a.has("type")?a.get("type").getAsString():"message";
        button("Type: "+type+"  ▾",x,y,w,()->cycleType(a));y+=28;
        String description=switch(type){case "message"->"Show this text to the player.";case "sound"->"Play a registered sound at the player.";
            case "effect"->"Apply this registered status effect.";case "heal"->"Restore the selected amount of health.";default->"Choose an action type.";};
        if(type.equals("sound")) {
            String id=a.has("sound")?a.get("sound").getAsString():"minecraft:block.wood.break";
            button("Sound: "+id,x,y,w,()->minecraft.gui.setScreen(new SoundSelector(this,id,s->set("sound",s))));y+=26;
            amount=field(x,y,w,"Volume 0–4",a.has("volume")?a.get("volume").getAsString():"1",v->set("volume",v));y+=42;
            amplifier=field(x,y,w,"Pitch 0.5–2",a.has("pitch")?a.get("pitch").getAsString():"1",v->set("pitch",v));y+=42;
            description="Choose a registered Minecraft or mod sound.";
        } else if(type.equals("message")) {
            value=field(x,y,w,"Message",a.has("text")?a.get("text").getAsString():"",v->set("text",v));y+=42;
        } else if(type.equals("effect")) {
            value=field(x,y,w,"Effect ID",a.has("effect")?a.get("effect").getAsString():"minecraft:speed",v->set("effect",v));y+=42;
            amount=field(x,y,w,"Duration in ticks",a.has("duration_ticks")?a.get("duration_ticks").getAsString():"200",v->set("duration_ticks",v));y+=42;
            amplifier=field(x,y,w,"Amplifier 0–9",a.has("amplifier")?a.get("amplifier").getAsString():"0",v->set("amplifier",v));y+=42;
        } else if(type.equals("heal")) {
            amount=field(x,y,w,"Health amount 0–100",a.has("amount")?a.get("amount").getAsString():"2",v->set("amount",v));y+=42;
        }
        button("Remove action",x,Math.min(height-31,y+7),w,()->{actions.remove(selected);selected=Math.max(0,selected-1);init();});
        // The explanation is rendered below the title, without blocking the editing flow.
        help=description;helpX=x;helpY=Math.max(60,height-45);
    }
    private String help="";private int helpX,helpY;
    private EditBox field(int x,int y,int w,String label,String text,Consumer<String> changed) {
        labels.add(new Label(label,x,y-11));
        EditBox box=new EditBox(font,x,y,w,20,Component.literal(label));box.setMaxLength(256);box.setValue(text);box.setResponder(changed);addRenderableWidget(box);return box;
    }
    private void set(String key,String text) {
        JsonObject a=action();if(a==null)return;
        try {
            if(key.equals("duration_ticks")||key.equals("amplifier"))a.addProperty(key,Integer.parseInt(text));
            else if(key.equals("amount")||key.equals("volume")||key.equals("pitch"))a.addProperty(key,Double.parseDouble(text));
            else a.addProperty(key,text);
            invalid=false;
        } catch(NumberFormatException ignored) { invalid=true; }
    }
    private boolean valid() {
        for(var e:actions) {
            JsonObject a=e.getAsJsonObject();String type=a.has("type")?a.get("type").getAsString():"message";
            try {
                if(type.equals("heal")) {double n=a.get("amount").getAsDouble();if(!Double.isFinite(n)||n<0||n>100)return false;}
                if(type.equals("sound")) {double volume=a.has("volume")?a.get("volume").getAsDouble():1,pitch=a.has("pitch")?a.get("pitch").getAsDouble():1;
                    if(!Double.isFinite(volume)||volume<0||volume>4||!Double.isFinite(pitch)||pitch<.5||pitch>2)return false;}
                if(type.equals("effect")) {int duration=a.get("duration_ticks").getAsInt(),amplifier=a.get("amplifier").getAsInt();
                    if(duration<1||duration>72000||amplifier<0||amplifier>9)return false;}
            } catch(RuntimeException e1){return false;}
        }
        return !invalid;
    }
    private void cycleType(JsonObject old) {
        String type=old.has("type")?old.get("type").getAsString():"message";int next=(java.util.Arrays.asList(TYPES).indexOf(type)+1)%TYPES.length;
        JsonObject a=new JsonObject();a.addProperty("type",TYPES[next]);
        switch(TYPES[next]){case "message"->a.addProperty("text","Hello");case "sound"->{a.addProperty("sound","minecraft:block.wood.break");a.addProperty("volume",1);a.addProperty("pitch",1);}
            case "effect"->{a.addProperty("effect","minecraft:speed");a.addProperty("duration_ticks",200);a.addProperty("amplifier",0);}case "heal"->a.addProperty("amount",2);}
        actions.set(selected,a);init();
    }
    private void button(String label,int x,int y,int w,Runnable run) {
        if(y<0||y+20>height)return;
        addRenderableWidget(Button.builder(Component.literal(label),b->run.run()).bounds(x,y,Math.max(18,w),20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF171B20);g.fill(0,0,width,26,0xFF27323C);g.fill(2,28,Math.min(width,Math.max(82,width/3)),height-32,0xFF20272E);
        g.text(font,"USE ACTIONS",8,9,0xFFE5EDF5,false);
        for(Label label:labels)g.text(font,label.text(),label.x(),label.y(),0xFFB9C8C1,false);
        if(!help.isBlank())g.text(font,font.plainSubstrByWidth(help,Math.max(1,width-helpX-8)),helpX,helpY,0xFF9CB3C5,false);
        if(invalid)g.text(font,"Check the value range before applying.",Math.min(width-180,helpX),height-40,0xFFFFB45C,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        int rows=Math.max(1,(height-92)/24);if(x<Math.max(80,Math.min(154,width/3))) {
            first=Math.max(0,Math.min(Math.max(0,actions.size()-rows),first-(int)Math.signum(sy)));init();return true;
        }
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public boolean isPauseScreen(){return false;}
}
