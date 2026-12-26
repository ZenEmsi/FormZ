package dev.formz.fabric.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Searchable picker for registered Minecraft and mod sound events. */
final class SoundSelector extends Screen {
    private final Screen parent;
    private final Consumer<String> apply;
    private final String initial;
    private final List<Identifier> sounds=new ArrayList<>();
    private EditBox search,custom;
    private int scroll,category;
    private String selected;
    private boolean rebuilding;
    private final String[] groups={"All","Blocks","Entities","Items","Other"};

    SoundSelector(Screen parent,String initial,Consumer<String> apply) {
        super(Component.literal("Block Sound"));this.parent=parent;this.initial=initial;this.selected=initial;this.apply=apply;
        BuiltInRegistries.SOUND_EVENT.keySet().stream().sorted(Comparator.comparing(Identifier::toString)).forEach(sounds::add);
    }
    @Override protected void init() {
        clearWidgets();int margin=8,w=Math.max(80,width-16);
        search=new EditBox(font,margin,27,Math.max(60,w-56),20,Component.literal("Search sounds"));
        search.setValue("");search.setResponder(v->{if(!rebuilding){scroll=0;rebuild();}});addRenderableWidget(search);
        button("Play",width-62,27,54,this::preview);
        custom=new EditBox(font,margin,52,Math.max(60,w-66),20,Component.literal("Sound ID"));custom.setValue(initial);
        custom.setMaxLength(128);addRenderableWidget(custom);
        button("Use ID",width-62,52,54,()->selectCustom());
        int bw=Math.max(36,(w-8)/groups.length);
        for(int i=0;i<groups.length;i++){int n=i;button(groups[i],margin+i*(bw+2),77,bw,()->{category=n;scroll=0;rebuild();});}
        List<Identifier> filtered=filtered();int rows=Math.max(1,(height-146)/22);scroll=Math.min(scroll,Math.max(0,filtered.size()-rows));
        for(int i=scroll;i<filtered.size()&&i<scroll+rows;i++) {
            Identifier id=filtered.get(i);int y=103+(i-scroll)*22;
            button(id.toString(),margin,y,w,()->{selected=id.toString();custom.setValue(selected);preview();});
        }
        button("Cancel",margin,height-28,Math.max(40,(w-4)/2),()->minecraft.gui.setScreen(parent));
        button("Select sound",margin+(w-4)/2+4,height-28,Math.max(40,(w-4)/2),()->selectCustom());
    }
    private void button(String text,int x,int y,int w,Runnable action) {
        if(y<0||y+20>height)return;
        addRenderableWidget(Button.builder(Component.literal(text),b->action.run()).bounds(x,y,Math.max(18,w),20).build());
    }
    private List<Identifier> filtered() {
        String needle=search==null?initial:search.getValue().trim().toLowerCase(Locale.ROOT);
        return sounds.stream().filter(id->{String value=id.toString().toLowerCase(Locale.ROOT);
            boolean inGroup=switch(category){case 1->value.contains(".block.")||value.startsWith("minecraft:block.");
                case 2->value.contains(".entity.")||value.startsWith("minecraft:entity.");
                case 3->value.contains(".item.")||value.startsWith("minecraft:item.");
                case 4->!(value.contains(".block.")||value.startsWith("minecraft:block.")||value.contains(".entity.")||value.startsWith("minecraft:entity.")||value.contains(".item.")||value.startsWith("minecraft:item."));
                default->true;};
            return inGroup&&value.contains(needle);}).toList();
    }
    private void preview() {
        Identifier id=Identifier.tryParse(custom.getValue().trim());if(id==null)return;
        SoundEvent sound=BuiltInRegistries.SOUND_EVENT.getValue(id);
        if(sound!=null)minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound,1f,1f));
    }
    private void selectCustom() {
        Identifier id=Identifier.tryParse(custom.getValue().trim());
        if(id==null||!BuiltInRegistries.SOUND_EVENT.containsKey(id))return;
        selected=id.toString();apply.accept(selected);minecraft.gui.setScreen(parent);
    }
    private void rebuild(){
        if(search==null||rebuilding)return;
        String value=search.getValue();int cursor=search.getCursorPosition();
        rebuilding=true;
        try{init();search.setValue(value);search.setCursorPosition(cursor);}
        finally{rebuilding=false;}
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy) {
        if(x>=4&&x<width-4&&y>=100&&y<height-34) {
            int max=Math.max(0,filtered().size()-Math.max(1,(height-146)/22));scroll=Math.max(0,Math.min(max,scroll-(int)Math.signum(sy)));rebuild();return true;
        }
        return super.mouseScrolled(x,y,sx,sy);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF171B20);g.fill(0,0,width,22,0xFF27323C);
        g.text(font,"BLOCK SOUND SELECTOR",8,7,0xFFE5EDF5,false);
        g.fill(4,100,width-4,height-32,0xFF20272E);
        g.text(font,"Registered Minecraft and mod sounds · select a row to preview",8,height-42,0xFF9BAFC0,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public boolean isPauseScreen(){return false;}
}
