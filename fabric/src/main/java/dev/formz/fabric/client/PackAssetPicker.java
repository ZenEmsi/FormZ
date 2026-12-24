package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.studio.ProjectStore;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;
import java.util.Locale;

/** Reuses the pack's asset list without copying files into another namespace. */
final class PackAssetPicker extends Screen {
    interface Choice {void accept(String path,boolean texture);}
    private final Screen parent;
    private final ProjectStore store;
    private final String namespace;
    private final Choice choice;
    private boolean textures=true;
    private int page;
    private String query="",builtQuery="",message="";
    private EditBox search;
    PackAssetPicker(Screen parent,ProjectStore store,String namespace,Choice choice) {
        super(Component.literal("Choose Pack Asset"));
        this.parent=parent;this.store=store;this.namespace=namespace;this.choice=choice;
    }
    private void btn(String s,int x,int y,int w,Runnable r) {
        addRenderableWidget(Button.builder(Component.literal(s),b->r.run()).bounds(x,y,w,20).build());
    }
    private void refresh(){clearWidgets();init();}
    private int x(){return Math.max(8,(width-360)/2);}
    private int w(){return Math.min(360,width-16);}
    @Override protected void init() {
        int x=x(),w=w();
        btn(textures?"> Textures":"Textures",x,26,w/2-2,()->{textures=true;page=0;refresh();});
        btn(textures?"Models":"> Models",x+w/2+2,26,w/2-2,()->{textures=false;page=0;refresh();});
        builtQuery=query;
        search=new EditBox(font,x,50,w,20,Component.literal("Search assets"));
        search.setHint(Component.literal("Search assets"));search.setValue(query);
        search.setResponder(s->{query=s;page=0;});addRenderableWidget(search);
        List<String> files=List.of();
        try {files=store.assets(namespace,textures).stream().filter(s->s.toLowerCase(Locale.ROOT)
                .contains(query.toLowerCase(Locale.ROOT))).toList();}
        catch(FormzException e){message=e.getMessage();}
        int rows=Math.max(1,(height-112)/22);
        page=Math.min(page,Math.max(0,(files.size()-1)/rows));
        for(int i=0;i<rows && page*rows+i<files.size();i++) {
            String path=files.get(page*rows+i);
            btn(path,x,74+i*22,w,()->{choice.accept(path,textures);minecraft.gui.setScreen(parent);});
        }
        btn("<",x,height-26,32,()->{page=Math.max(0,page-1);refresh();});
        btn(">",x+36,height-26,32,()->{page++;refresh();});
        btn("Back",x+w-56,height-26,56,this::onClose);
    }
    @Override public void tick() {
        if(!query.equals(builtQuery)) {
            boolean focused=search.isFocused();refresh();
            if(focused) {setFocused(search);search.setFocused(true);search.setCursorPosition(query.length());}
        }
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,"Choose from "+namespace,x(),8,0xFFE8F0EA,false);
        g.text(font,message,x(),height-42,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
