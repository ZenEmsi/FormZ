package dev.formz.fabric.client;

import dev.formz.core.FormzException;
import dev.formz.fabric.FormzContent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Dedicated FormZ content browser. Its list is independent of vanilla Creative Inventory tabs. */
public final class FormzScreen extends Screen {
    private static final int COLUMNS = 9, ROWS = 4, CELL = 22, SLOT_SIZE = 20;
    private static final int LEFT_WIDTH = 106, INFO_WIDTH = 142, WIDTH = LEFT_WIDTH + COLUMNS * CELL + INFO_WIDTH + 34, HEIGHT = 286;
    private static final int PANEL = 0xF0202830, BORDER = 0xFF6C7A8A, SLOT = 0xFF39434F, HOVER = 0xFF66788C;
    private static final int TEXT = 0xFFFFFFFF, MUTED = 0xFFB8C2CC, ACCENT = 0xFF91D7FF;
    private static final Set<String> FAVORITES = new LinkedHashSet<>();

    private enum Filter { ALL, FURNITURE, BLOCKS, ITEMS, PACKS, FAVORITES }
    private Filter filter = Filter.ALL;
    private String pack = "";
    private int scroll;
    private FormzContent.Entry selected;
    private EditBox search;
    private Component status = Component.empty();
    private long statusUntil;

    public FormzScreen() { super(Component.translatable("formz.menu.title")); }
    private int left() { return (width - WIDTH) / 2; }
    private int top() { return (height - HEIGHT) / 2; }
    private int gridX() { return left() + LEFT_WIDTH + 6; }
    private int gridY() { return top() + 31; }
    private int infoX() { return gridX() + COLUMNS * CELL + 8; }
    private int inventoryY() { return gridY() + ROWS * CELL + 20; }

    /** Compatibility helper used by client game tests and integrations. */
    public int[] cellCenter(int index) {
        return new int[]{gridX() + index % COLUMNS * CELL + CELL / 2,
                gridY() + index / COLUMNS * CELL + CELL / 2};
    }

    /** Selects a pack in the independent menu filter. */
    public void selectTab(String packId) {
        pack = packId == null ? "" : packId;
        filter = Filter.PACKS;
        scroll = 0;
        selected = null;
    }
    @Override protected void init() {
        search = new EditBox(font, left() + LEFT_WIDTH + 8, top() + 7, 150, 18, Component.translatable("formz.menu.search"));
        search.setHint(Component.translatable("formz.menu.search_hint"));
        search.setResponder(value -> { scroll = 0; selected = null; });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.reload"), b -> reload())
                .bounds(left() + 6, top() + HEIGHT - 24, LEFT_WIDTH - 12, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("formz.menu.favorite"), b -> toggleFavorite())
                .bounds(infoX(), top() + HEIGHT - 24, INFO_WIDTH, 18).build());
    }

    private Map<String, String> packs() {
        Map<String, String> names = new LinkedHashMap<>();
        FormzContent.entries().forEach(e -> names.putIfAbsent(e.packId(), e.packName()));
        return names;
    }

    private List<FormzContent.Entry> shown() {
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return FormzContent.entries().stream().filter(e -> {
            boolean type = switch (filter) {
                case ALL, PACKS -> true;
                case FURNITURE -> e.kind() == FormzContent.Kind.FURNITURE;
                case BLOCKS -> e.kind() == FormzContent.Kind.BLOCK;
                case ITEMS -> e.kind() == FormzContent.Kind.ITEM;
                case FAVORITES -> FAVORITES.contains(e.key());
            };
            boolean packMatch = pack.isEmpty() || e.packId().equals(pack);
            boolean query = q.isEmpty() || (e.name() + " " + e.id() + " " + e.packName()).toLowerCase(Locale.ROOT).contains(q);
            return type && packMatch && query;
        }).sorted(Comparator.comparing(FormzContent.Entry::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(FormzContent.Entry::key)).toList();
    }

    private void reload() {
        if (minecraft.level != null && !minecraft.hasSingleplayerServer()) {
            setStatus(Component.translatable("formz.menu.reload_singleplayer")); return;
        }
        setStatus(Component.translatable("formz.menu.reloading"));
        try {
            FormzContent.Report report = FormzContent.reload();
            selected = null; scroll = 0;
            minecraft.reloadResourcePacks();
            setStatus(Component.translatable("formz.menu.reloaded_full", report.packs(), report.entries(), report.errors(), report.unregistered()));
        } catch (FormzException e) {
            LoggerFactory.getLogger("FormZ").error(e.getMessage(), e);
            setStatus(Component.literal(e.getMessage()));
        }
    }
    private void setStatus(Component value) { status = value; statusUntil = System.currentTimeMillis() + 6000; }
    private void toggleFavorite() {
        if (selected == null) return;
        if (!FAVORITES.add(selected.key())) FAVORITES.remove(selected.key());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        int x = left(), y = top();
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, PANEL);
        graphics.outline(x, y, WIDTH, HEIGHT, BORDER);
        graphics.text(font, title, x + 8, y + 11, TEXT);
        graphics.text(font, Component.translatable("formz.menu.count", shown().size(), FormzContent.entries().size()), x + 8, y + 23, MUTED);

        String[] labels = {"All", "Furniture", "Blocks", "Items", "Packs", "Favorites"};
        Filter[] filters = Filter.values();
        for (int i = 0; i < filters.length; i++) {
            int ty = y + 36 + i * 21;
            boolean active = filter == filters[i];
            graphics.fill(x + 5, ty, x + LEFT_WIDTH - 5, ty + 17, active ? HOVER : SLOT);
            graphics.text(font, Component.translatable("formz.menu.tab." + labels[i].toLowerCase(Locale.ROOT)), x + 10, ty + 5, active ? TEXT : MUTED);
        }

        if (filter == Filter.PACKS && pack.isEmpty()) {
            int line = 0;
            for (Map.Entry<String, String> p : packs().entrySet()) {
                if (line++ >= ROWS) break;
                int py = gridY() + (line - 1) * 18;
                graphics.fill(gridX(), py, gridX() + COLUMNS * CELL, py + 17, SLOT);
                graphics.text(font, font.plainSubstrByWidth(p.getValue(), COLUMNS * CELL - 8), gridX() + 4, py + 4, TEXT);
            }
        }
        List<FormzContent.Entry> entries = filter == Filter.PACKS && pack.isEmpty() ? List.of() : shown();
        int max = Math.max(0, (entries.size() + COLUMNS - 1) / COLUMNS - ROWS);
        scroll = Math.max(0, Math.min(scroll, max));
        FormzContent.Entry hovered = null;
        for (int cell = 0; cell < COLUMNS * ROWS && !(filter == Filter.PACKS && pack.isEmpty()); cell++) {
            int cx = gridX() + 1 + cell % COLUMNS * CELL, cy = gridY() + 1 + cell / COLUMNS * CELL;
            boolean over = inside(mouseX, mouseY, cx, cy, CELL, CELL);
            graphics.fill(cx, cy, cx + SLOT_SIZE, cy + SLOT_SIZE, over ? HOVER : SLOT);
            int index = scroll * COLUMNS + cell;
            if (index < entries.size()) {
                FormzContent.Entry entry = entries.get(index);
                if (entry.item() != null) graphics.item(new ItemStack(entry.item()), cx + 2, cy + 2);
                else graphics.text(font, Component.literal(entry.kind() == FormzContent.Kind.ITEM ? "I" : "?"), cx + 7, cy + 6, ACCENT);
                if (over) hovered = entry;
            }
        }
        if (entries.isEmpty() && !(filter == Filter.PACKS && pack.isEmpty())) graphics.text(font, Component.translatable("formz.menu.empty_filtered"), gridX() + 4, gridY() + 6, MUTED);


        drawPlayerInventory(graphics);

        graphics.fill(infoX(), y + 31, infoX() + INFO_WIDTH, y + HEIGHT - 30, 0xFF293440);
        graphics.outline(infoX(), y + 31, INFO_WIDTH, HEIGHT - 61, BORDER);
        drawDetails(graphics, selected, infoX() + 7, y + 40);
        if (System.currentTimeMillis() < statusUntil) graphics.text(font, font.plainSubstrByWidth(status.getString(), WIDTH - 16), x + 8, y + HEIGHT - 12, MUTED);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void drawPlayerInventory(GuiGraphicsExtractor graphics) {
        if (minecraft.player == null) return;
        int x = gridX(), y = inventoryY();
        graphics.text(font, Component.translatable("formz.menu.inventory"), x, y - 11, MUTED);
        Inventory inventory = minecraft.player.getInventory();
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int slot = 9 + row * 9 + col;
                drawInventorySlot(graphics, inventory.getItem(slot), x + 1 + col * CELL, y + row * CELL);
            }
        }
        int hotbarY = y + 3 * CELL + 6;
        for (int col = 0; col < 9; col++) {
            drawInventorySlot(graphics, inventory.getItem(col), x + 1 + col * CELL, hotbarY);
        }
    }

    private void drawInventorySlot(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        boolean selectedSlot = minecraft.player != null && x == gridX() + 1 + minecraft.player.getInventory().getSelectedSlot() * CELL
                && y == inventoryY() + 3 * CELL + 6;
        graphics.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, selectedSlot ? HOVER : SLOT);
        if (!stack.isEmpty()) {
            graphics.item(stack, x + 2, y + 2);
            graphics.itemDecorations(font, stack, x + 2, y + 2);
        }
    }
    private void drawDetails(GuiGraphicsExtractor g, FormzContent.Entry e, int x, int y) {
        if (e == null) { g.text(font, Component.translatable("formz.menu.select"), x, y, MUTED); return; }
        g.text(font, font.plainSubstrByWidth(e.name(), INFO_WIDTH - 14), x, y, TEXT);
        g.text(font, Component.literal(e.kind().name()), x, y + 16, ACCENT);
        g.text(font, font.plainSubstrByWidth(e.packName(), INFO_WIDTH - 14), x, y + 31, MUTED);
        g.text(font, font.plainSubstrByWidth(e.key(), INFO_WIDTH - 14), x, y + 46, MUTED);
        String description = e.description().isBlank() ? Component.translatable("formz.menu.no_description").getString() : e.description();
        int line = y + 65;
        for (String part : wrap(description, 19)) { g.text(font, part, x, line, TEXT); line += 11; }
        if (!e.placeable()) g.text(font, Component.translatable("formz.menu.not_registered"), x, y + 125, 0xFFFFC070);
        else if (FAVORITES.contains(e.key())) g.text(font, Component.translatable("formz.menu.favorited"), x, y + 125, ACCENT);
    }

    private List<String> wrap(String text, int max) {
        List<String> result = new java.util.ArrayList<>();
        String[] words = text.split("\\s+"); String line = "";
        for (String word : words) { if ((line + " " + word).trim().length() > max && !line.isEmpty()) { result.add(line); line = word; } else line = (line + " " + word).trim(); }
        if (!line.isEmpty()) result.add(line); return result;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y(); int x = left(), y = top();
        for (int i = 0; i < Filter.values().length; i++) if (inside(mx, my, x + 6, y + 36 + i * 21, LEFT_WIDTH - 12, 18)) {
            filter = Filter.values()[i]; pack = ""; scroll = 0; selected = null; return true;
        }
        if (filter == Filter.PACKS && pack.isEmpty() && inside(mx, my, gridX(), gridY(), COLUMNS * CELL, ROWS * CELL)) {
            int index = (int)(my - gridY()) / 18;
            List<String> ids = List.copyOf(packs().keySet());
            if (index < ids.size() && index < 6) selectTab(ids.get(index));
            return true;
        }
        if (inside(mx, my, gridX(), gridY(), COLUMNS * CELL, ROWS * CELL)) {
            int cell = (int)(my - gridY()) / CELL * COLUMNS + (int)(mx - gridX()) / CELL;
            List<FormzContent.Entry> entries = shown(); int index = scroll * COLUMNS + cell;
            if (index < entries.size()) {
                selected = entries.get(index);
                if (event.button() == 0) {
                    if (selected.placeable()) give(new ItemStack(selected.item()));
                    else setStatus(Component.translatable("formz.menu.not_placeable"));
                }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void give(ItemStack source) {
        if (minecraft.player == null) { setStatus(Component.translatable("formz.menu.need_world")); return; }
        if (!minecraft.player.hasInfiniteMaterials()) { setStatus(Component.translatable("formz.menu.creative_only")); return; }

        Inventory inventory = minecraft.player.getInventory();
        int amount = Math.min(source.getMaxStackSize(), 64);
        int target = -1;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (!existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, source)
                    && existing.getCount() < existing.getMaxStackSize()) {
                target = slot;
                break;
            }
        }
        if (target < 0) {
            for (int slot = 0; slot < 36; slot++) {
                if (inventory.getItem(slot).isEmpty()) { target = slot; break; }
            }
        }
        if (target < 0) { setStatus(Component.translatable("formz.menu.inventory_full")); return; }

        ItemStack placed = inventory.getItem(target);
        if (placed.isEmpty()) {
            placed = source.copy();
            placed.setCount(amount);
        } else {
            placed.grow(Math.min(amount, placed.getMaxStackSize() - placed.getCount()));
        }
        inventory.setItem(target, placed);
        minecraft.gameMode.handleCreativeModeItemAdd(placed, target < 9 ? 36 + target : target);
        setStatus(Component.translatable("formz.menu.added_to_inventory"));
    }
    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = scrollY > 0 ? -1 : 1; List<FormzContent.Entry> entries = shown();
        scroll = Math.max(0, Math.min(scroll + step, Math.max(0, (entries.size() + COLUMNS - 1) / COLUMNS - ROWS))); return true;
    }
    @Override public boolean keyPressed(KeyEvent event) { if (FormzClient.openMenuKey().matches(event)) { onClose(); return true; } return super.keyPressed(event); }
    @Override public boolean isPauseScreen() { return false; }
    private static boolean inside(double px, double py, int x, int y, int w, int h) { return px >= x && py >= y && px < x + w && py < y + h; }
}
