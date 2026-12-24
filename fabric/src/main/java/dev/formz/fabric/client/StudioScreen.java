package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.core.pack.FormzArchive;
import dev.formz.core.studio.ProjectStore;
import dev.formz.core.studio.DraftStore;
import dev.formz.core.io.Json;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.List;
import java.util.Locale;

/** Local project dashboard. All entries come from the runtime pack directory. */
public final class StudioScreen extends Screen {
    private final ProjectStore store = new ProjectStore(FormzContent.packDirectory());
    private List<ProjectStore.Project> projects = List.of();
    private ProjectStore.Kind filter;
    private ProjectStore.Project selected;
    private EditBox search;
    private String query = "", message = "";
    private int page;
    private boolean deleteArmed;
    private boolean discardDraft;

    public StudioScreen() { super(Component.literal("FormZ Studio")); }
    private int x() { return Math.max(8, (width - 440) / 2); }
    private int span() { return Math.min(440, width - 16); }
    private void button(String label, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 20).build());
    }
    private void scan() {
        try { projects = store.list(); }
        catch (FormzException e) { message = e.getMessage(); projects = List.of(); }
    }
    private List<ProjectStore.Project> shown() {
        String q = query.toLowerCase(Locale.ROOT).trim();
        return projects.stream().filter(p -> filter == null || p.kind() == filter)
                .filter(p -> (p.key() + " " + p.name()).toLowerCase(Locale.ROOT).contains(q)).toList();
    }
    private void refresh() { clearWidgets(); init(); }
    @Override protected void init() {
        scan();
        int x = x(), w = span(), y = 32;
        DraftStore drafts=new DraftStore(FormzContent.packDirectory());
        if (drafts.exists()) button("Recover",x+Math.min(150,w-70),4,70,()->{
            try {
                var d=drafts.read();
                var kind=ProjectStore.Kind.valueOf(Json.string(d,"kind"));
                String key=d.has("original") && !d.get("original").isJsonNull() ? d.get("original").getAsString() : "";
                var original=projects.stream().filter(p->p.key().equals(key)).findFirst().orElse(null);
                minecraft.gui.setScreen(new StudioEditor(this,store,kind,original,false,d));
            } catch(Exception e) { message="Recovery failed: "+e.getMessage(); }
        });
        if (drafts.exists()) button(discardDraft?"Confirm":"Discard",x+Math.min(224,w-70),4,70,()->{
            if (!discardDraft) { discardDraft=true; message="Press Confirm to discard the recovery draft."; refresh(); return; }
            try { drafts.clear(); message="Recovery draft discarded."; }
            catch(FormzException e) { message=e.getMessage(); }
            discardDraft=false; refresh();
        });
        int filterWidth = Math.max(50, (w - 12) / 4);
        button("All", x, y, filterWidth, () -> { filter = null; page = 0; refresh(); });
        int col = x + filterWidth + 4;
        for (ProjectStore.Kind k : ProjectStore.Kind.values()) {
            button(k.name(), col, y, filterWidth, () -> { filter = k; page = 0; refresh(); });
            col += filterWidth + 4;
        }
        search = new EditBox(font, x, y + 25, w-60, 18, Component.literal("Search projects"));
        search.setHint(Component.literal("Search projects"));
        search.setValue(query);
        search.setResponder(s -> { query = s; page = 0; selected = null; });
        addRenderableWidget(search);
        button("Search", x+w-56, y+24, 56, () -> refresh());
        List<ProjectStore.Project> list = shown();
        int rows = Math.max(1, Math.min(6, (height - 160) / 22));
        page = Math.min(page, Math.max(0, (list.size() - 1) / rows));
        for (int i = 0; i < rows && page * rows + i < list.size(); i++) {
            ProjectStore.Project p = list.get(page * rows + i);
            String label = (p.equals(selected) ? "> " : "") + p.name() + "  |  " + p.key() + "  |  " + p.kind();
            button(label, x, 83 + i * 22, w, () -> { selected = p; deleteArmed = false; refresh(); });
        }
        int bottom = height - 69;
        int small = (w - 16) / 5;
        button("Prev", x, bottom, small, () -> { page = Math.max(0, page - 1); refresh(); });
        button("Next", x + small+4, bottom, small, () -> { page++; refresh(); });
        button("Edit", x + 2*(small+4), bottom, small, () -> { if (selected != null) minecraft.gui.setScreen(new StudioEditor(this, store, selected.kind(), selected, false)); });
        button("Duplicate", x + 3*(small+4), bottom, small, () -> { if (selected != null) minecraft.gui.setScreen(new StudioEditor(this, store, selected.kind(), selected, true)); });
        button(deleteArmed ? "Confirm" : "Delete", x + 4*(small+4), bottom, small, () -> {
            if (selected == null) return;
            if (!deleteArmed) { deleteArmed = true; message = "Press Confirm to delete the selected definition."; refresh(); return; }
            try { store.delete(selected); selected = null; message = "Definition deleted. Reload to apply."; }
            catch (FormzException e) { message = e.getMessage(); }
            deleteArmed = false; refresh();
        });
        int n = 0;
        for (ProjectStore.Kind k : ProjectStore.Kind.values()) {
            String label=switch(k) {case ITEM->"Create Item";case BLOCK->"Create Block";case FURNITURE->"Create Furniture";};
            button(label, x + n * (w/3), height - 44, w/3-4,
                    () -> minecraft.gui.setScreen(new StudioEditor(this, store, k, null, false)));
            n++;
        }
        button("Import", x + 136, height - 22, 60, () -> {
            var file = StudioFiles.choose(false, null);
            if (file == null) return;
            try { FormzArchive.install(file, FormzContent.packDirectory()); message = "Pack imported. Reload to apply."; }
            catch (FormzException e) { message = e.getMessage(); }
            refresh();
        });
        button("Export", x + 200, height - 22, 60, () -> {
            if (selected == null) return;
            var file = StudioFiles.choose(true, selected.namespace() + ".formz");
            if (file == null) return;
            try { FormzArchive.export(store.packRoot(selected.namespace()), file); message = "Pack exported."; }
            catch (FormzException e) { message = e.getMessage(); }
        });
        button("Assets",x+264,height-22,Math.min(64,w-264),()->
                minecraft.gui.setScreen(new StudioAssets(store,selected==null?"studio":selected.namespace())));
        button("Reload", x, height - 22, 64, () -> {
            if (minecraft.level != null && !minecraft.hasSingleplayerServer()) { message = "Reload requires singleplayer."; return; }
            try {
                var r = FormzContent.reload();
                minecraft.reloadResourcePacks();
                message = "Loaded " + r.entries() + "; errors " + r.errors() + "; restart needed " + r.unregistered();
            } catch (FormzException e) { message = e.getMessage(); }
            refresh();
        });
        button("Close", x + 68, height - 22, 64, this::onClose);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xFF20242A);
        g.text(font, "FormZ Studio", x(), 10, 0xFFE8F0EA, false);
        g.text(font, font.plainSubstrByWidth(message, span()), x(), height - 82, 0xFFFFCC77, false);
        if (selected != null) g.text(font, "Modified: " + selected.modified(), x() + 138, height - 17, 0xFFB9C8C1, false);
        super.extractRenderState(g, mx, my, delta);
    }
    @Override public void onClose() { minecraft.gui.setScreen(new FormzScreen()); }
    @Override public boolean isPauseScreen() { return false; }
}
