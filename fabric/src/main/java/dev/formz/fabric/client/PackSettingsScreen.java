package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.studio.PackWorkspaceStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.nio.file.Path;

/** Pack creation and metadata editing share the same form. Namespace stays stable after creation. */
final class PackSettingsScreen extends Screen {
    private final Screen parent;
    private final PackWorkspaceStore store;
    private final String existing;
    private String name="",id="my_pack",description="",author="",version="1.0.0",message="";
    private boolean customId,generating;
    private Path icon;
    PackSettingsScreen(Screen parent,PackWorkspaceStore store,String existing) {
        super(Component.literal(existing==null?"Create New Pack":"Pack Settings"));
        this.parent=parent;this.store=store;this.existing=existing;
        if(existing!=null) try {
            var meta=store.get(existing).metadata();
            name=meta.name();id=meta.id();description=meta.description();author=meta.author();version=meta.version().toString();
            customId=true;
        } catch(FormzException e){message=e.getMessage();}
    }
    private int x(){return Math.max(8,(width-340)/2);}
    private int w(){return Math.min(340,width-16);}
    private void btn(String s,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,w,20).build());
    }
    private EditBox field(String label,String value,int y,java.util.function.Consumer<String> change) {
        EditBox box=new EditBox(font,x(),y,w(),20,Component.literal(label));
        box.setHint(Component.literal(label));box.setMaxLength(256);box.setValue(value);box.setResponder(change);addRenderableWidget(box);return box;
    }
    private EditBox idBox;
    @Override protected void init() {
        boolean compact=height<230;
        int start=compact?22:30,gap=compact?24:34;
        field("Pack name",name,start,s->{
            name=s;
            if(!customId) {
                id=PackWorkspaceStore.suggestedId(s);
                generating=true;
                try {if(idBox!=null) idBox.setValue(id);} finally {generating=false;}
            }
        });
        idBox=field("Pack ID",id,start+gap,s->{id=s;if(!generating) customId=true;});
        if(existing!=null) idBox.setEditable(false);
        field("Description",description,start+2*gap,s->description=s);
        field("Author",author,start+3*gap,s->author=s);
        field("Version",version,start+4*gap,s->version=s);
        int half=(w()-8)/3;
        int actions=compact?start+5*gap:192;
        btn(icon==null?"Choose Icon":"Icon Selected",x(),actions,half,()->
                StudioFiles.open(this,"Choose Pack Icon",p->icon=p,".png"));
        btn(existing==null?"Create & Open":"Save",x()+half+4,actions,half,this::save);
        btn("Back",x()+2*(half+4),actions,half,this::onClose);
    }
    private void save() {
        try {
            if(name.isBlank()) throw new FormzException("Enter a pack name.");
            if(existing==null) {
                var p=store.create(name.trim(),id.trim(),description,author,version.trim(),icon);
                if(parent instanceof StudioScreen dashboard) dashboard.open(p.id());
                else {store.opened(p.id());minecraft.gui.setScreen(new PackWorkspaceScreen(new StudioScreen(),store,p.id()));}
            } else {
                store.settings(existing,name.trim(),description,author,version.trim(),icon);
                minecraft.gui.setScreen(parent);
            }
        } catch(FormzException e){message=e.getMessage();}
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,getTitle(),x(),8,0xFFE8F0EA,false);
        if(height>=230) {
            String[] labels={"Pack name","Pack ID / namespace","Description (optional)","Author (optional)","Version"};
            for(int i=0;i<labels.length;i++) g.text(font,labels[i],x(),19+34*i,0xFFB9C8C1,false);
        }
        g.text(font,font.plainSubstrByWidth(message,w()),x(),height-12,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
