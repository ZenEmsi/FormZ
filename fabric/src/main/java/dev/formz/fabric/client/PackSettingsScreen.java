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
    private int x(){return Math.max(0,(width-320)/2);}
    private int y(){return Math.max(0,(height-220)/2);}
    private int w(){return 304;}
    private void btn(String s,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,w,20).build());
    }
    private EditBox field(String label,String value,int y,java.util.function.Consumer<String> change) {
        EditBox box=new EditBox(font,x()+8,y,w()-16,18,Component.literal(label));
        box.setHint(Component.literal(label));box.setMaxLength(256);box.setValue(value);box.setResponder(change);addRenderableWidget(box);return box;
    }
    private EditBox idBox;
    @Override protected void init() {
        int bx=x(),by=y();
        int start=by+30,gap=29;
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
        int actions=by+190;
        btn(icon==null?"Choose Icon":"Icon Selected",bx+8,actions,half,()->
                StudioFiles.open(this,"Choose Pack Icon",p->icon=p,".png"));
        btn(existing==null?"Create & Open":"Save",bx+8+half+4,actions,half,this::save);
        btn("Back",bx+8+2*(half+4),actions,half,this::onClose);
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
        int bx=x(),by=y();panel(g,bx,by,320,220);g.text(font,getTitle(),bx+8,by+8,0xFF3F3F3F,false);
        String[] labels={"Pack name","Pack ID / namespace","Description (optional)","Author (optional)","Version"};
        for(int i=0;i<labels.length;i++)g.text(font,labels[i],bx+8,by+20+i*29,0xFF555555,false);
        if(!message.isBlank())g.text(font,font.plainSubstrByWidth(message,288),bx+8,by+215,0xFF704500,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
    private static void panel(GuiGraphicsExtractor g,int x,int y,int w,int h){g.fill(x,y,x+w,y+h,0xFF000000);g.fill(x+1,y+1,x+w-1,y+h-1,0xFFC6C6C6);g.fill(x+1,y+1,x+w-2,y+3,0xFFFFFFFF);g.fill(x+1,y+1,x+3,y+h-2,0xFFFFFFFF);g.fill(x+2,y+h-3,x+w-1,y+h-1,0xFF555555);g.fill(x+w-3,y+2,x+w-1,y+h-1,0xFF555555);}
}
