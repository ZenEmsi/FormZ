package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class WorkspacePrompt extends Screen {
    interface Action {void apply(String value) throws FormzException;}
    private final Screen parent;
    private final Action action;
    private String value,message="";
    WorkspacePrompt(Screen parent,String title,String initial,Action action) {
        super(Component.literal(title));this.parent=parent;this.value=initial;this.action=action;
    }
    @Override protected void init() {
        int w=Math.min(300,width-16),x=(width-w)/2,y=height/2-24;
        EditBox box=new EditBox(font,x,y,w,20,Component.literal("Name"));
        box.setValue(value);box.setResponder(s->value=s);addRenderableWidget(box);
        addRenderableWidget(Button.builder(Component.literal("Save"),b->{
            if(value.isBlank()){message="Enter a name.";return;}
            try {action.apply(value.trim());minecraft.gui.setScreen(parent);}
            catch(FormzException e){message=e.getMessage();}
        }).bounds(x,y+24,w/2-2,20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"),b->onClose()).bounds(x+w/2+2,y+24,w/2-2,20).build());
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float delta) {
        g.fill(0,0,width,height,0xFF20242A);
        g.text(font,getTitle(),Math.max(8,(width-Math.min(300,width-16))/2),height/2-40,0xFFE8F0EA,false);
        g.text(font,message,8,height-16,0xFFFFCC77,false);
        super.extractRenderState(g,mx,my,delta);
    }
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
